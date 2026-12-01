package io.putdotio.android.playback

import io.putdotio.android.PutioFailure
import io.putdotio.android.apiReason
import io.putdotio.android.toPutioFailure
import io.putdotio.android.toTransportFailure
import io.putdotio.android.files.FilesItemId
import io.putdotio.android.files.PLAYED_START_FROM_SECONDS
import io.putdotio.android.files.PlayedThreshold
import io.putdotio.android.files.isPlayedMark
import io.putdotio.android.files.savedPosition
import io.putdotio.android.files.loadMediaAccount
import io.putdotio.android.settings.StreamingMethod
import io.putdotio.sdk.PutioClient
import io.putdotio.sdk.account.AccountInfo
import io.putdotio.sdk.errors.PutioApiException
import io.putdotio.sdk.errors.PutioConfigurationException
import io.putdotio.sdk.errors.PutioException
import io.putdotio.sdk.errors.PutioOperationErrorReason
import io.putdotio.sdk.errors.PutioOperationException
import io.putdotio.sdk.errors.PutioSerializationException
import io.putdotio.sdk.errors.PutioTransportException
import io.putdotio.sdk.files.FileDetailsQuery
import io.putdotio.sdk.files.FileMp4ConversionStatus
import io.putdotio.sdk.files.FilesContinueQuery
import io.putdotio.sdk.files.FilesListQuery
import io.putdotio.sdk.files.FilesListResponse
import io.putdotio.sdk.files.PlaybackCapabilities
import io.putdotio.sdk.files.PutioFile
import io.putdotio.sdk.files.PutioFileType
import io.putdotio.sdk.files.PlaybackConversionState
import io.putdotio.sdk.files.PlaybackMediaCredential
import io.putdotio.sdk.files.PlaybackPreference
import io.putdotio.sdk.files.PlaybackRequest
import io.putdotio.sdk.files.PlaybackSource
import io.putdotio.sdk.files.PlaybackSourceKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.concurrent.CancellationException

public sealed interface PlaybackRepositoryResult<out T> {
    public data class Success<T>(
        val value: T,
    ) : PlaybackRepositoryResult<T>

    public data class Failure(
        val failure: PlaybackFailure,
    ) : PlaybackRepositoryResult<Nothing>
}

public sealed interface PlaybackFailure {
    public val cause: Throwable

    public data class Putio(
        val failure: PutioFailure,
    ) : PlaybackFailure {
        override val cause: Throwable
            get() = failure.cause
    }

    public data class MediaCredentialUnavailable(
        override val cause: Throwable,
    ) : PlaybackFailure

    public data class MediaUnsupported(
        override val cause: Throwable,
    ) : PlaybackFailure
}

public val PlaybackFailure.putioFailure: PutioFailure?
    get() = (this as? PlaybackFailure.Putio)?.failure

public val PlaybackFailure.apiReason: String?
    get() = putioFailure?.apiReason

public val PlaybackFailure.retryable: Boolean
    get() = when (this) {
        is PlaybackFailure.MediaCredentialUnavailable -> true
        is PlaybackFailure.MediaUnsupported -> false
        is PlaybackFailure.Putio -> when (failure) {
            is PutioFailure.NetworkUnavailable,
            is PutioFailure.Timeout,
            is PutioFailure.RateLimited,
            is PutioFailure.ServerUnavailable,
            is PutioFailure.InvalidResponse,
            is PutioFailure.Unexpected,
            -> true

            is PutioFailure.ApiRejected -> failure.statusCode == HTTP_REQUEST_TIMEOUT

            is PutioFailure.AuthenticationRequired,
            is PutioFailure.AccessDenied,
            is PutioFailure.Misconfigured,
            -> false
        }
    }

public interface PlaybackRepository {
    public suspend fun resolve(
        target: PlaybackTarget,
        convertedOnly: Boolean = false,
    ): PlaybackRepositoryResult<PlaybackResolution>

    public suspend fun startConversion(
        target: PlaybackTarget,
        convertedOnly: Boolean = false,
    ): PlaybackRepositoryResult<PlaybackResolution> =
        PlaybackRepositoryResult.Failure(
            PlaybackFailure.Putio(
                PutioFailure.Unexpected(UnsupportedOperationException("This source cannot start a conversion")),
            ),
        )

    public suspend fun findNextVideo(target: PlaybackTarget): PlaybackNextResult

    public fun rememberSwitchedToConverted(target: PlaybackTarget): Unit = Unit

    public fun forgetSwitchedToConverted(target: PlaybackTarget): Unit = Unit

    public suspend fun findNeighbours(target: PlaybackTarget): PlaybackRepositoryResult<PlaybackNeighbours> =
        PlaybackRepositoryResult.Success(PlaybackNeighbours())

    public suspend fun castMedia(
        target: PlaybackTarget,
        source: PlaybackSource,
        activeSubtitleKey: String? = null,
    ): PlaybackRepositoryResult<PlaybackCastMedia> =
        PlaybackRepositoryResult.Failure(PlaybackFailure.MediaUnsupported(UncastableSourceException()))
}

public data class PlaybackNeighbours(
    val previous: PlaybackTarget? = null,
    val next: PlaybackTarget? = null,
    val folderName: String? = null,
)

public sealed interface PlaybackNextResult {
    public data class Found(
        val target: PlaybackTarget,
    ) : PlaybackNextResult

    public data object Ended : PlaybackNextResult

    public data class Failure(
        val failure: PlaybackFailure,
    ) : PlaybackNextResult
}

internal class PlaybackFiles(
    val loadFile: suspend (Long) -> PutioFile = { error("File lookup is not configured") },
    val loadDuration: suspend (Long) -> Double? = { null },
    val markPlayed: suspend (Long) -> Unit = {},
)

internal class SdkPlaybackRepository internal constructor(
    private val playbackPreference: () -> PlaybackPreference,
    private val loadAccount: suspend () -> AccountInfo,
    private val resolvePlayback: suspend (PlaybackRequest) -> io.putdotio.sdk.files.PlaybackResolution,
    private val files: PlaybackFiles = PlaybackFiles(),
    private val listFolder: suspend (Long, FilesListQuery) -> FilesListResponse = { _, _ ->
        error("Folder listing is not configured")
    },
    private val continueListing: suspend (String, FilesContinueQuery) -> FilesListResponse = { _, _ ->
        error("Folder pagination is not configured")
    },
) : PlaybackRepository {
    constructor(
        client: PutioClient,
        playbackPreference: () -> PlaybackPreference,
        originalVideoPolicy: () -> OriginalVideoPolicy = { OriginalVideoPolicy.Never },
        decoders: DecoderInventory = DecoderInventory { false },
    ) : this(
        playbackPreference = playbackPreference,
        loadAccount = client::loadMediaAccount,
        resolvePlayback = OriginalPlaybackDecision(decoders).let { decision ->
            { request ->
                withContext(Dispatchers.IO) {
                    val directPlay = request.preference == PlaybackPreference.MP4
                    val policy = if (directPlay) originalVideoPolicy() else OriginalVideoPolicy.Never
                    client.files.resolvePlayback(request.withOriginalVideo(policy, decision))
                }
            }
        },
        files = PlaybackFiles(
            loadFile = { fileId ->
                client.files.get(
                    fileId,
                    FileDetailsQuery(mp4Size = false, startFrom = false, streamUrl = false, mp4StreamUrl = false),
                )
            },
            loadDuration = { fileId ->
                client.files.get(
                    fileId,
                    FileDetailsQuery(
                        mp4Size = false,
                        startFrom = false,
                        streamUrl = false,
                        mp4StreamUrl = false,
                        videoMetadata = true,
                        mediaMetadata = true,
                    ),
                ).let { it.mediaMetadata ?: it.videoMetadata }?.duration
            },
            markPlayed = { fileId ->
                client.files.setStartFrom(fileId, PLAYED_START_FROM_SECONDS)
                Unit
            },
        ),
        listFolder = client.files::list,
        continueListing = client.files::continueList,
    )

    @Suppress("TooGenericExceptionCaught")
    override suspend fun resolve(
        target: PlaybackTarget,
        convertedOnly: Boolean,
    ): PlaybackRepositoryResult<PlaybackResolution> =
        try {
            val preference = target.method?.playbackPreference() ?: playbackPreference()
            val account = loadAccount()
            val downloadToken = account.downloadToken
                ?: return PlaybackRepositoryResult.Failure(
                    PlaybackFailure.MediaCredentialUnavailable(MissingPlaybackCredentialException()),
                )
            val hideSubtitles = account.settings.hideSubtitles
            val resolution = resolvePlayback(
                PlaybackRequest(
                    fileId = target.fileId.value,
                    mediaCredential = PlaybackMediaCredential.downloadToken(downloadToken),
                    preference = preference,
                    useStartFrom = account.settings.useStartFrom,
                    capabilities = PlaybackCapabilities(
                        originalVideoPlayable = !convertedOnly && target.mediaType == PlaybackMediaType.VIDEO,
                    ),
                    includeSidecarSubtitles = !hideSubtitles,
                    maxSubtitleCount = if (hideSubtitles) 0 else null,
                ),
            )
            val threshold = PlayedThreshold.fromServer(account.settings.playedThresholdPercent)
            val ready = resolution.toAppResolution(account.settings.useStartFrom, hideSubtitles, threshold)
            PlaybackRepositoryResult.Success(
                if (ready is PlaybackResolution.Ready) settlePlayed(target, ready) else ready,
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: PutioException) {
            PlaybackRepositoryResult.Failure(error.toPlaybackFailure())
        } catch (unexpected: Exception) {
            PlaybackRepositoryResult.Failure(PlaybackFailure.Putio(PutioFailure.Unexpected(unexpected)))
        }

    @Suppress("TooGenericExceptionCaught")
    override suspend fun castMedia(
        target: PlaybackTarget,
        source: PlaybackSource,
        activeSubtitleKey: String?,
    ): PlaybackRepositoryResult<PlaybackCastMedia> =
        try {
            val token = loadAccount().downloadToken
            val media = token?.let { source.toCastMedia(target, it.value, activeSubtitleKey) }
            when {
                token == null -> PlaybackRepositoryResult.Failure(
                    PlaybackFailure.MediaCredentialUnavailable(MissingPlaybackCredentialException()),
                )
                media == null ->
                    PlaybackRepositoryResult.Failure(PlaybackFailure.MediaUnsupported(UncastableSourceException()))
                else -> PlaybackRepositoryResult.Success(media)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: PutioException) {
            PlaybackRepositoryResult.Failure(error.toPlaybackFailure())
        } catch (unexpected: Exception) {
            PlaybackRepositoryResult.Failure(PlaybackFailure.Putio(PutioFailure.Unexpected(unexpected)))
        }

    private suspend fun settlePlayed(
        target: PlaybackTarget,
        ready: PlaybackResolution.Ready,
    ): PlaybackResolution.Ready {
        val duration = target.durationSeconds
            ?: ready.source.mediaInfo?.format?.duration?.takeIf { it.isFinite() && it > 0.0 }
            ?: optional { files.loadDuration(target.fileId.value) }?.takeIf { it.isFinite() && it > 0.0 }
        val settled = ready.copy(durationSeconds = duration.takeIf { target.durationSeconds == null })
            .withPlayedState(duration)
        if (settled.playedAtOpen && savedPosition(ready.source.startFromSeconds) != null) {
            optional { files.markPlayed(target.fileId.value) }
        }
        return settled
    }

    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private suspend fun <T> optional(block: suspend () -> T): T? =
        try {
            block()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            null
        }

    @Suppress("TooGenericExceptionCaught")
    override suspend fun findNextVideo(target: PlaybackTarget): PlaybackNextResult =
        try {
            val parentId = currentFile(target)?.parentId
            if (parentId == null) {
                PlaybackNextResult.Ended
            } else {
                findNextInFolder(target, parentId)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: PutioException) {
            PlaybackNextResult.Failure(error.toPlaybackFailure())
        } catch (unexpected: Exception) {
            PlaybackNextResult.Failure(PlaybackFailure.Putio(PutioFailure.Unexpected(unexpected)))
        }

    @Suppress("TooGenericExceptionCaught")
    override suspend fun findNeighbours(target: PlaybackTarget): PlaybackRepositoryResult<PlaybackNeighbours> =
        try {
            val parentId = currentFile(target)?.parentId
            PlaybackRepositoryResult.Success(parentId?.let { neighboursInFolder(target, it) } ?: PlaybackNeighbours())
        } catch (error: CancellationException) {
            throw error
        } catch (error: PutioException) {
            PlaybackRepositoryResult.Failure(error.toPlaybackFailure())
        } catch (unexpected: Exception) {
            PlaybackRepositoryResult.Failure(PlaybackFailure.Putio(PutioFailure.Unexpected(unexpected)))
        }

    private suspend fun currentFile(target: PlaybackTarget): PutioFile? =
        try {
            files.loadFile(target.fileId.value)
        } catch (error: PutioException) {
            if (!error.hasHttpStatusCode(HTTP_NOT_FOUND)) throw error
            null
        }

    private suspend fun findNextInFolder(target: PlaybackTarget, parentId: Long): PlaybackNextResult {
        var foundCurrent = false
        var next: PutioFile? = null
        walkFolder(parentId, PlaybackMediaType.VIDEO) { file ->
            if (file.id == target.fileId.value) {
                foundCurrent = true
            } else if (foundCurrent) {
                next = file
            }
            next != null
        }
        return next?.let { PlaybackNextResult.Found(it.toPlaybackTarget(PlaybackMediaType.VIDEO)) }
            ?: PlaybackNextResult.Ended
    }

    private suspend fun neighboursInFolder(target: PlaybackTarget, parentId: Long): PlaybackNeighbours {
        var previous: PutioFile? = null
        var foundCurrent = false
        var next: PutioFile? = null
        val folder = walkFolder(parentId, target.mediaType) { file ->
            when {
                file.id == target.fileId.value -> foundCurrent = true
                foundCurrent -> next = file
                else -> previous = file
            }
            next != null
        }
        return PlaybackNeighbours(
            previous = previous?.takeIf { foundCurrent }?.toPlaybackTarget(target.mediaType),
            next = next?.toPlaybackTarget(target.mediaType),
            folderName = folder?.name,
        )
    }

    private suspend fun walkFolder(
        parentId: Long,
        mediaType: PlaybackMediaType,
        visit: (PutioFile) -> Boolean,
    ): PutioFile? {
        val fileType = mediaType.fileType()
        var page = listFolder(
            parentId,
            FilesListQuery(
                perPage = AUTOPLAY_PAGE_SIZE,
                fileType = fileType,
                sortBy = "NAME_ASC",
            ),
        )
        val folder = page.parent?.takeIf { it.id == parentId }
        val cursors = mutableSetOf<String>()
        val seenFileIds = mutableSetOf<Long>()
        while (true) {
            currentCoroutineContext().ensureActive()
            val cursor = page.cursor?.takeIf(String::isNotBlank)
            check(cursor == null || cursors.add(cursor)) { "Folder listing repeated its cursor" }
            for (file in page.files) {
                if (file.fileType != fileType ||
                    file.parentId != parentId ||
                    !seenFileIds.add(file.id)
                ) continue
                if (visit(file)) return folder
            }
            if (cursor == null) break
            page = continueListing(cursor, FilesContinueQuery(perPage = AUTOPLAY_PAGE_SIZE))
        }
        return folder
    }
}

private fun PlaybackMediaType.fileType(): PutioFileType =
    when (this) {
        PlaybackMediaType.VIDEO -> PutioFileType.VIDEO
        PlaybackMediaType.AUDIO -> PutioFileType.AUDIO
    }

private fun PutioFile.toPlaybackTarget(mediaType: PlaybackMediaType): PlaybackTarget =
    PlaybackTarget(
        fileId = FilesItemId(id),
        name = name,
        mediaType = mediaType,
        posterUrl = screenshot?.takeIf(String::isNotBlank),
    )

public class ConvertingPlaybackRepository internal constructor(
    private val delegate: PlaybackRepository,
    private val startMp4Conversion: suspend (Long) -> Boolean,
    private val switchedToConverted: SwitchedToConvertedFiles = SwitchedToConvertedFiles.None,
) : PlaybackRepository by delegate {
    public constructor(
        client: PutioClient,
        playbackPreference: () -> PlaybackPreference,
        originalVideoPolicy: () -> OriginalVideoPolicy = { OriginalVideoPolicy.Never },
        decoders: DecoderInventory = DecoderInventory { false },
        switchedToConverted: SwitchedToConvertedFiles = SwitchedToConvertedFiles.None,
    ) : this(
        delegate = SdkPlaybackRepository(
            client,
            playbackPreference,
            originalVideoPolicy,
            decoders,
        ),
        startMp4Conversion = { fileId ->
            client.files.startMp4Conversion(fileId).status != FileMp4ConversionStatus.NOT_AVAILABLE
        },
        switchedToConverted = switchedToConverted,
    )

    override fun rememberSwitchedToConverted(target: PlaybackTarget) {
        if (target.mediaType == PlaybackMediaType.VIDEO) switchedToConverted.add(target.fileId.value)
    }

    override fun forgetSwitchedToConverted(target: PlaybackTarget) {
        switchedToConverted.remove(target.fileId.value)
    }

    override suspend fun resolve(
        target: PlaybackTarget,
        convertedOnly: Boolean,
    ): PlaybackRepositoryResult<PlaybackResolution> {
        val switched = target.followsRememberedSwitch()
        val resolved = delegate.resolve(target, convertedOnly || switched)
        val ready = (resolved as? PlaybackRepositoryResult.Success)?.value as? PlaybackResolution.Ready
        return if (switched && ready != null && ready.source.kind != PlaybackSourceKind.ORIGINAL) {
            PlaybackRepositoryResult.Success(ready.copy(switchedToConverted = true))
        } else {
            resolved
        }
    }

    private suspend fun PlaybackTarget.followsRememberedSwitch(): Boolean =
        mediaType == PlaybackMediaType.VIDEO && method != StreamingMethod.File &&
            switchedToConverted.contains(fileId.value)

    @Suppress("TooGenericExceptionCaught")
    override suspend fun startConversion(
        target: PlaybackTarget,
        convertedOnly: Boolean,
    ): PlaybackRepositoryResult<PlaybackResolution> =
        try {
            val accepted = startMp4Conversion(target.fileId.value)
            val resolved = delegate.resolve(target, convertedOnly = true)
            val read = (resolved as? PlaybackRepositoryResult.Success)?.value as? PlaybackResolution.Conversion
            val stillNotAvailable = read?.state == PlaybackConversionState.NotAvailable
            if (accepted && stillNotAvailable) {
                PlaybackRepositoryResult.Success(PlaybackResolution.Conversion(PlaybackConversionState.Queued))
            } else {
                resolved
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: PutioException) {
            PlaybackRepositoryResult.Failure(error.toPlaybackFailure())
        } catch (unexpected: Exception) {
            PlaybackRepositoryResult.Failure(PlaybackFailure.Putio(PutioFailure.Unexpected(unexpected)))
        }
}

private const val AUTOPLAY_PAGE_SIZE = 200

internal class MissingPlaybackCredentialException : IllegalStateException("Playback credential is unavailable")

internal class UncastableSourceException : IllegalStateException("This source cannot play on a Cast receiver")

private fun io.putdotio.sdk.files.PlaybackResolution.toAppResolution(
    useStartFrom: Boolean,
    subtitlesHidden: Boolean,
    playedThreshold: PlayedThreshold,
): PlaybackResolution =
    when (this) {
        is io.putdotio.sdk.files.PlaybackResolution.Ready ->
            PlaybackResolution.Ready(source, useStartFrom, subtitlesHidden, playedThreshold = playedThreshold)
        is io.putdotio.sdk.files.PlaybackResolution.Conversion -> PlaybackResolution.Conversion(state)
        is io.putdotio.sdk.files.PlaybackResolution.Unsupported -> PlaybackResolution.Unsupported(fileType)
    }

public sealed interface PlaybackResolution {
    public data class Ready(
        val source: PlaybackSource,
        val useStartFrom: Boolean = false,
        val subtitlesHidden: Boolean = false,
        val durationSeconds: Double? = null,
        val offline: Boolean = false,
        val switchedToConverted: Boolean = false,
        val playedThreshold: PlayedThreshold = PlayedThreshold.DEFAULT,
        val playedAtOpen: Boolean = false,
    ) : PlaybackResolution {
        public fun withPlayedState(durationSeconds: Double?): Ready {
            if (!useStartFrom) return this
            val start = source.startFromSeconds
            val saved = savedPosition(start)
            val played = isPlayedMark(start) || saved?.let { playedThreshold.reached(it, durationSeconds) } == true
            val resume = saved.takeUnless { played } ?: 0.0
            return copy(source = source.copy(startFromSeconds = resume), playedAtOpen = played)
        }
    }

    public data class Conversion(
        val state: PlaybackConversionState,
    ) : PlaybackResolution

    public data class Unsupported(
        val fileType: PutioFileType,
    ) : PlaybackResolution
}

public fun PutioException.toPlaybackFailure(): PlaybackFailure {
    var current: PutioException = this
    val visited = mutableSetOf<PutioException>()
    val wrappers = mutableListOf<PutioOperationException>()
    while (current is PutioOperationException && visited.add(current)) {
        wrappers += current
        current = current.underlyingError
    }
    val failure = if (current is PutioApiException) {
        current.leafFailure(context = this)
    } else {
        wrappers.firstNotNullOfOrNull { it.reasonFailure(context = this) }
            ?: current.leafFailure(context = this)
    }
    return PlaybackFailure.Putio(failure)
}

private fun PutioException.hasHttpStatusCode(statusCode: Int): Boolean {
    var current: PutioException = this
    val visited = mutableSetOf<PutioException>()
    while (current is PutioOperationException && visited.add(current)) {
        current = current.underlyingError
    }
    return (current as? PutioApiException)?.httpStatusCode == statusCode
}

private fun PutioOperationException.reasonFailure(context: PutioException): PutioFailure? =
    when ((reason as? PutioOperationErrorReason.StatusCode)?.statusCode) {
        HTTP_UNAUTHORIZED -> PutioFailure.AuthenticationRequired(context)
        HTTP_FORBIDDEN -> PutioFailure.AccessDenied(context)
        else -> null
    }

private fun PutioException.leafFailure(context: PutioException): PutioFailure =
    when (this) {
        is PutioApiException ->
            when (httpStatusCode) {
                HTTP_UNAUTHORIZED -> PutioFailure.AuthenticationRequired(context)
                HTTP_FORBIDDEN -> PutioFailure.AccessDenied(context)
                HTTP_TOO_MANY_REQUESTS -> PutioFailure.RateLimited(context)
                in HTTP_SERVER_ERROR_RANGE -> PutioFailure.ServerUnavailable(httpStatusCode, context)
                else -> PutioFailure.ApiRejected(httpStatusCode, errorType, context)
            }

        is PutioTransportException -> toTransportFailure(context)
        is PutioSerializationException -> PutioFailure.InvalidResponse(context)
        is PutioConfigurationException -> PutioFailure.Misconfigured(context)
        is PutioOperationException -> PutioFailure.Unexpected(context)
    }

private const val HTTP_UNAUTHORIZED = 401
private const val HTTP_FORBIDDEN = 403
private const val HTTP_NOT_FOUND = 404
private const val HTTP_REQUEST_TIMEOUT = 408
private const val HTTP_TOO_MANY_REQUESTS = 429
private val HTTP_SERVER_ERROR_RANGE = HTTP_SERVER_ERROR_START..HTTP_SERVER_ERROR_END
private const val HTTP_SERVER_ERROR_START = 500
private const val HTTP_SERVER_ERROR_END = 599

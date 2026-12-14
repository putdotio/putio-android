package io.putdotio.android.downloads

import io.putdotio.android.PutioFailure
import io.putdotio.android.files.FilesItemId
import io.putdotio.android.files.PlayedThreshold
import io.putdotio.android.playback.PlaybackCastMedia
import io.putdotio.android.playback.PlaybackFailure
import io.putdotio.android.playback.PlaybackMediaType
import io.putdotio.android.playback.PlaybackNeighbours
import io.putdotio.android.playback.PlaybackNextResult
import io.putdotio.android.playback.PlaybackRepository
import io.putdotio.android.playback.PlaybackRepositoryResult
import io.putdotio.android.playback.PlaybackResolution
import io.putdotio.android.playback.PlaybackSourcePolicy
import io.putdotio.android.playback.PlaybackTarget
import io.putdotio.android.settings.AccountSettingsState
import io.putdotio.android.settings.StreamingMethod
import io.putdotio.android.settings.confirmedResumePlayback
import io.putdotio.android.settings.savedPlayedThreshold
import io.putdotio.sdk.files.FilesApi
import io.putdotio.sdk.files.PlaybackSource
import io.putdotio.sdk.files.PlaybackSourceKind
import io.putdotio.sdk.files.PlaybackStreamFormat
import io.putdotio.sdk.files.PlaybackSubtitles
import io.putdotio.sdk.files.PutioCredentialUrl
import java.io.FileNotFoundException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

internal interface OfflineResume {
    suspend fun enabled(): Boolean

    suspend fun position(entry: DownloadEntry): Double

    fun threshold(): PlayedThreshold = PlayedThreshold.DEFAULT

    companion object {
        val Off: OfflineResume = object : OfflineResume {
            override suspend fun enabled(): Boolean = false

            override suspend fun position(entry: DownloadEntry): Double = 0.0
        }
    }
}

internal class OfflinePositionsResume(
    private val positions: OfflinePlaybackPositions,
    private val userId: Long,
    private val settings: StateFlow<AccountSettingsState>,
) : OfflineResume {
    override suspend fun enabled(): Boolean =
        settings.value.confirmedResumePlayback()
            ?: (positions.loadedStore(userId) ?: withContext(Dispatchers.IO) { positions.store(userId) })
                .resumeSetting
            ?: false

    override suspend fun position(entry: DownloadEntry): Double = positions.resumePosition(userId, entry)

    override fun threshold(): PlayedThreshold =
        settings.value.savedPlayedThreshold()
            ?: positions.loadedStore(userId)?.playedThreshold
            ?: PlayedThreshold.DEFAULT
}

internal data class OfflineRequest(
    val url: String,
    val subtitles: List<DownloadSubtitle> = emptyList(),
)

private fun DownloadEntry.servesNoConvertedStreamFor(target: PlaybackTarget): Boolean =
    target.mediaType == PlaybackMediaType.VIDEO &&
        (artifact.isOriginal || target.method == StreamingMethod.Hls && !artifact.isHls)

private fun DownloadEntry.servesAnotherMethodThan(target: PlaybackTarget): Boolean =
    target.mediaType == PlaybackMediaType.VIDEO && target.method != null && target.method != artifact.method

internal class OfflinePlaybackRepository(
    private val downloads: StateFlow<DownloadsState>,
    private val delegate: PlaybackRepository,
    private val files: FilesApi,
    private val localCopyAvailable: suspend (FilesItemId) -> Boolean = { true },
    private val resume: OfflineResume = OfflineResume.Off,
    private val requested: suspend (FilesItemId) -> OfflineRequest? = { null },
) : PlaybackRepository {
    override suspend fun resolve(
        target: PlaybackTarget,
        convertedOnly: Boolean,
    ): PlaybackRepositoryResult<PlaybackResolution> {
        if (target.sourcePolicy != PlaybackSourcePolicy.StreamOnly) {
            downloadFor(target, convertedOnly)?.let { return serve(it) }
        }
        return if (target.sourcePolicy == PlaybackSourcePolicy.DownloadOnly) {
            PlaybackRepositoryResult.Failure(
                PlaybackFailure.Putio(PutioFailure.Unexpected(FileNotFoundException("Download unavailable"))),
            )
        } else {
            delegate.resolve(target, convertedOnly)
        }
    }

    private suspend fun downloadFor(target: PlaybackTarget, convertedOnly: Boolean): DownloadEntry? {
        val state = downloads.value
        return state.entry(target.fileId)
            ?.takeIf { state.isAvailableOffline(target.fileId) && localCopyAvailable(it.fileId) }
            ?.takeUnless {
                if (convertedOnly) it.servesNoConvertedStreamFor(target) else it.servesAnotherMethodThan(target)
            }
    }

    private suspend fun serve(entry: DownloadEntry): PlaybackRepositoryResult<PlaybackResolution> {
        val hls = entry.artifact.isHls
        val subtitlesHidden = entry.subtitlesHidden == true
        val resumeEnabled = resume.enabled()
        val request = requested(entry.fileId)
        val sidecars = if (hls || subtitlesHidden) emptyList() else request?.subtitles.orEmpty()
        val source = PlaybackSource(
            fileId = entry.fileId.value,
            kind = entry.artifact.sourceKind,
            url = PutioCredentialUrl.of(request?.url ?: entry.artifact.apiUrl(entry.fileId, files, subtitlesHidden)),
            startFromSeconds = if (resumeEnabled) resume.position(entry) else 0.0,
            subtitles = when {
                hls && !subtitlesHidden -> PlaybackSubtitles.Embedded
                sidecars.isEmpty() -> PlaybackSubtitles.None
                else -> PlaybackSubtitles.Sidecar(
                    tracks = sidecars.map { it.toPlaybackSubtitle(PutioCredentialUrl::of) },
                    defaultKey = sidecars.firstOrNull { it.isDefault }?.key,
                )
            },
            format = if (hls) PlaybackStreamFormat.HLS else PlaybackStreamFormat.PROGRESSIVE,
        )
        return PlaybackRepositoryResult.Success(
            PlaybackResolution.Ready(
                source = source,
                useStartFrom = resumeEnabled,
                subtitlesHidden = subtitlesHidden,
                durationSeconds = entry.durationSeconds,
                offline = true,
                playedThreshold = resume.threshold(),
            ).withPlayedState(entry.durationSeconds),
        )
    }

    override suspend fun startConversion(
        target: PlaybackTarget,
        convertedOnly: Boolean,
    ): PlaybackRepositoryResult<PlaybackResolution> = delegate.startConversion(target, convertedOnly)

    override suspend fun castMedia(
        target: PlaybackTarget,
        source: PlaybackSource,
        activeSubtitleKey: String?,
    ): PlaybackRepositoryResult<PlaybackCastMedia> = delegate.castMedia(target, source, activeSubtitleKey)

    override suspend fun findNextVideo(target: PlaybackTarget): PlaybackNextResult = delegate.findNextVideo(target)

    override fun rememberSwitchedToConverted(target: PlaybackTarget): Unit =
        delegate.rememberSwitchedToConverted(target)

    override fun forgetSwitchedToConverted(target: PlaybackTarget): Unit =
        delegate.forgetSwitchedToConverted(target)

    override suspend fun findNeighbours(target: PlaybackTarget): PlaybackRepositoryResult<PlaybackNeighbours> =
        delegate.findNeighbours(target)
}

private val DownloadArtifact.isOriginal: Boolean
    get() = this == DownloadArtifact.ORIGINAL || this == DownloadArtifact.ORIGINAL_HLS

private val DownloadArtifact.sourceKind: PlaybackSourceKind
    get() = when (this) {
        DownloadArtifact.HLS -> PlaybackSourceKind.HLS
        DownloadArtifact.MP4 -> PlaybackSourceKind.MP4
        DownloadArtifact.ORIGINAL, DownloadArtifact.ORIGINAL_HLS -> PlaybackSourceKind.ORIGINAL
    }

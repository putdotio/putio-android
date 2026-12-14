package io.putdotio.android.playback

import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player as Media3Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.session.MediaController
import io.putdotio.android.MobilePlaybackService
import io.putdotio.android.auth.MobileOAuthRuntime
import io.putdotio.android.downloads.MobileDownloadCache
import io.putdotio.android.files.FilesItemId
import java.io.Closeable
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

internal fun interface MobilePlayerFactory {
    fun create(
        context: android.content.Context,
        mediaType: PlaybackMediaType,
    ): Media3Player

    fun createWithSourcePolicy(
        context: android.content.Context,
        mediaType: PlaybackMediaType,
        policy: PlaybackSourcePolicy,
    ): Media3Player = create(context, mediaType)

    fun reportableItem(item: MediaItem, useStartFrom: Boolean, playedAtOpen: Boolean = false): MediaItem = item

    fun observePositions(context: android.content.Context, player: Media3Player): Closeable = Closeable {}

    fun connectAudio(
        context: android.content.Context,
        onResult: (Result<Media3Player>) -> Unit,
    ): Closeable {
        val player = create(context, PlaybackMediaType.AUDIO)
        onResult(Result.success(player))
        return Closeable { player.release() }
    }

    fun stopAudio(context: android.content.Context) {}

    suspend fun activeAudio(context: android.content.Context): ActiveAudio? =
        suspendCancellableCoroutine { continuation ->
            var handle: Closeable? = null
            var delivered = false
            handle = connectAudio(context) { result ->
                val active = result.getOrNull()?.let { live ->
                    live.activeSessionFileId()?.let { id ->
                        ActiveAudio(FilesItemId(id), live.currentMediaItem?.mediaMetadata?.title?.toString().orEmpty())
                    }
                }
                delivered = true
                handle?.closeQuietly()
                if (continuation.isActive) continuation.resume(active)
            }
            if (delivered) handle?.closeQuietly()
            continuation.invokeOnCancellation { handle?.closeQuietly() }
        }
}

internal fun MobilePlayerFactory.create(
    context: android.content.Context,
    mediaType: PlaybackMediaType,
    policy: PlaybackSourcePolicy,
): Media3Player = when (policy) {
    PlaybackSourcePolicy.Automatic -> create(context, mediaType)
    PlaybackSourcePolicy.DownloadOnly, PlaybackSourcePolicy.StreamOnly ->
        createWithSourcePolicy(context, mediaType, policy)
}

// A failed detach must not take the caller's coroutine or composition down with it.
@Suppress("TooGenericExceptionCaught", "SwallowedException")
internal fun Closeable.closeQuietly() {
    try {
        close()
    } catch (_: Exception) {
    }
}

internal data class ActiveAudio(
    val fileId: FilesItemId,
    val title: String,
)

internal object DefaultMobilePlayerFactory : MobilePlayerFactory {
    override fun observePositions(context: android.content.Context, player: Media3Player): Closeable =
        MobileOAuthRuntime.get(context).playbackReporting.observe(player)

    override fun stopAudio(context: android.content.Context) {
        MobilePlaybackService.stop(context)
    }

    override fun connectAudio(
        context: android.content.Context,
        onResult: (Result<Media3Player>) -> Unit,
    ): Closeable {
        val appContext = context.applicationContext
        val future =
            MediaController.Builder(appContext, MobilePlaybackService.sessionToken(appContext)).buildAsync()
        future.addListener(
            { onResult(runCatching { future.get() }) },
            ContextCompat.getMainExecutor(appContext),
        )
        return Closeable { MediaController.releaseFuture(future) }
    }

    override fun create(context: android.content.Context, mediaType: PlaybackMediaType): Media3Player =
        createWithSourcePolicy(context, mediaType, PlaybackSourcePolicy.Automatic)

    @androidx.annotation.OptIn(markerClass = [UnstableApi::class])
    override fun createWithSourcePolicy(
        context: android.content.Context,
        mediaType: PlaybackMediaType,
        policy: PlaybackSourcePolicy,
    ): Media3Player {
        val dataSource = DefaultDataSource.Factory(
            context,
            MobileDownloadCache.get(context).playbackFactory(policy),
        )
        return playbackExoPlayer(
            context,
            libassSubtitles(context, mediaType, MOBILE_LIBASS_CACHE_MB),
            dataSource,
        ) {
            setLoadControl(playbackLoadControl(context).buildFloorGuarded())
                .setAudioAttributes(mediaType.audioAttributes(), true)
                .setHandleAudioBecomingNoisy(true)
        }
    }
}

private const val MOBILE_LIBASS_CACHE_MB = 128

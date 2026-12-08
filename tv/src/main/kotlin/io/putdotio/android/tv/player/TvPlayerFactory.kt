package io.putdotio.android.tv.player

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.LoadControl
import androidx.media3.session.MediaSession
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import io.putdotio.android.MainActivity
import io.putdotio.android.PutioHttpClient
import io.putdotio.android.files.loadMediaAccount
import io.putdotio.android.playback.PlaybackMediaType
import io.putdotio.android.playback.PlaybackTarget
import io.putdotio.android.playback.audioAttributes
import io.putdotio.android.playback.buildFloorGuarded
import io.putdotio.android.playback.playbackLoadControl
import io.putdotio.android.playback.libassSubtitles
import io.putdotio.android.playback.playbackExoPlayer
import io.putdotio.android.playback.renewingDownloadTokens
import io.putdotio.android.tv.auth.TvAuthRuntime
import io.putdotio.sdk.account.AccountDownloadToken
import java.io.Closeable
import java.util.UUID
import okhttp3.OkHttpClient

internal fun interface TvPlayerFactory {
    fun create(context: Context, mediaType: PlaybackMediaType): Player

    fun publish(context: Context, player: Player): Closeable = Closeable {}

    fun publishInBackground(context: Context, player: Player): Closeable = publish(context, player)

    fun publishQueue(context: Context, player: Player): TvQueueSession = object : TvQueueSession {
        override fun swap(player: Player) = Unit

        override fun close() = Unit
    }
}

internal interface TvQueueSession : Closeable {
    fun swap(player: Player)
}

internal object DefaultTvPlayerFactory : TvPlayerFactory {
    @androidx.annotation.OptIn(markerClass = [UnstableApi::class])
    override fun create(context: Context, mediaType: PlaybackMediaType): Player {
        val appContext = context.applicationContext
        return playbackExoPlayer(
            context = context,
            libass = libassSubtitles(context, mediaType, TV_LIBASS_CACHE_MB),
            dataSourceFactory = DefaultDataSource.Factory(
                context,
                OkHttpDataSource.Factory(tvPlaybackHttp).renewingDownloadTokens { renewedDownloadToken(appContext) },
            ),
        ) {
            setLoadControl(tvLoadControl(context))
                .setAudioAttributes(mediaType.audioAttributes(), true)
                .setHandleAudioBecomingNoisy(true)
                .setWakeMode(if (mediaType == PlaybackMediaType.AUDIO) C.WAKE_MODE_NETWORK else C.WAKE_MODE_NONE)
                .setSeekBackIncrementMs(TV_SKIP_MILLIS)
                .setSeekForwardIncrementMs(TV_SKIP_MILLIS)
        }
    }

    override fun publish(context: Context, player: Player): Closeable {
        val session = launchingSession(context, player)
        return Closeable { session.release() }
    }

    override fun publishInBackground(context: Context, player: Player): Closeable =
        TvBackgroundSessions.host(context, launchingSession(context, player))

    override fun publishQueue(context: Context, player: Player): TvQueueSession {
        val session = launchingSession(context, player, queue = true)
        val hosted = TvBackgroundSessions.host(context, session)
        return object : TvQueueSession {
            override fun swap(player: Player) {
                session.player = player
                TvBackgroundSessions.refresh(session)
            }

            override fun close() = hosted.close()
        }
    }

    private fun launchingSession(context: Context, player: Player, queue: Boolean = false): MediaSession {
        val launch = (
            context.packageManager.getLeanbackLaunchIntentForPackage(context.packageName)
                ?: Intent(context, MainActivity::class.java)
            ).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return tvMediaSession(context, player, queue)
            .setSessionActivity(
                PendingIntent.getActivity(
                    context,
                    0,
                    launch,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            .build()
    }
}

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
internal fun tvMediaSession(context: Context, player: Player, queue: Boolean = false): MediaSession.Builder =
    MediaSession.Builder(context, player)
        .setId("tv-player-${UUID.randomUUID()}")
        .setCallback(
            object : MediaSession.Callback {
                override fun onConnect(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo,
                ): MediaSession.ConnectionResult =
                    MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                        .setAvailablePlayerCommands(
                            if (queue || (session.player as? TvSessionPlayer)?.skipsTracks == true) {
                                TV_QUEUE_SESSION_PLAYER_COMMANDS
                            } else {
                                TV_SESSION_PLAYER_COMMANDS
                            },
                        )
                        .build()
            },
        )

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
internal fun tvSessionPlayer(
    player: Player,
    onSkipRequested: ((forward: Boolean) -> Unit)? = null,
    onStopRequested: (() -> Unit)? = null,
    onPlayingRequested: (Boolean) -> Unit,
): Player = TvSessionPlayer(
    if (onSkipRequested == null) player else SkipCommandsPlayer(player),
    onPlayingRequested,
    onSkipRequested,
    onStopRequested,
)

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
private class TvSessionPlayer(
    player: Player,
    private val onPlayingRequested: (Boolean) -> Unit,
    private val onSkipRequested: ((Boolean) -> Unit)?,
    private val onStopRequested: (() -> Unit)?,
) : ForwardingPlayer(player) {
    val skipsTracks: Boolean get() = onSkipRequested != null

    override fun getAvailableCommands(): Player.Commands =
        if (onStopRequested == null) {
            super.getAvailableCommands()
        } else {
            super.getAvailableCommands().buildUpon().add(Player.COMMAND_STOP).build()
        }

    override fun isCommandAvailable(command: Int): Boolean =
        (command == Player.COMMAND_STOP && onStopRequested != null) || super.isCommandAvailable(command)

    override fun play() = onPlayingRequested(true)

    override fun pause() = onPlayingRequested(false)

    override fun setPlayWhenReady(playWhenReady: Boolean) = onPlayingRequested(playWhenReady)

    override fun stop() = onStopRequested?.invoke() ?: super.stop()

    override fun seekToNext() = onSkipRequested?.invoke(true) ?: super.seekToNext()

    override fun seekToNextMediaItem() = onSkipRequested?.invoke(true) ?: super.seekToNextMediaItem()

    override fun seekToPrevious() = onSkipRequested?.invoke(false) ?: super.seekToPrevious()

    override fun seekToPreviousMediaItem() = onSkipRequested?.invoke(false) ?: super.seekToPreviousMediaItem()
}

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
private class SkipCommandsPlayer(player: Player) : ForwardingSimpleBasePlayer(player) {
    override fun getState(): State = super.getState().let { state ->
        state.buildUpon()
            .setAvailableCommands(withSkipCommands(state.availableCommands))
            .build()
    }
}

internal val TV_SESSION_PLAYER_COMMANDS: Player.Commands = tvSessionPlayerCommands()

private val TV_QUEUE_SESSION_PLAYER_COMMANDS: Player.Commands = withSkipCommands(TV_SESSION_PLAYER_COMMANDS)

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
internal class LoadingAudioPlayer(target: PlaybackTarget) : SimpleBasePlayer(Looper.getMainLooper()) {
    private var state = State.Builder()
        .setAvailableCommands(
            Player.Commands.Builder()
                .addAll(
                    COMMAND_PLAY_PAUSE,
                    COMMAND_STOP,
                    COMMAND_GET_CURRENT_MEDIA_ITEM,
                    COMMAND_GET_METADATA,
                )
                .build(),
        )
        .setPlaybackState(STATE_BUFFERING)
        .setPlayWhenReady(true, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        .setPlaylist(
            listOf(
                MediaItemData.Builder(target.fileId.value.toString())
                    .setMediaItem(
                        MediaItem.Builder()
                            .setMediaId(target.fileId.value.toString())
                            .setMediaMetadata(
                                MediaMetadata.Builder()
                                    .setTitle(target.name)
                                    .setDisplayTitle(target.name)
                                    .build(),
                            )
                            .build(),
                    )
                    .build(),
            ),
        )
        .setCurrentMediaItemIndex(0)
        .build()

    override fun getState(): State = state

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        state = state.buildUpon()
            .setPlayWhenReady(playWhenReady, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .build()
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        state = state.buildUpon().setPlaybackState(STATE_IDLE).build()
        return Futures.immediateVoidFuture()
    }
}

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
private fun withSkipCommands(commands: Player.Commands): Player.Commands = Player.Commands.Builder()
    .addAll(commands)
    .addAll(
        Player.COMMAND_SEEK_TO_NEXT,
        Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
        Player.COMMAND_SEEK_TO_PREVIOUS,
        Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
    )
    .build()

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
private fun tvSessionPlayerCommands(): Player.Commands = Player.Commands.Builder()
    .addAll(
        Player.COMMAND_PLAY_PAUSE,
        Player.COMMAND_PREPARE,
        Player.COMMAND_STOP,
        Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
        Player.COMMAND_SEEK_TO_DEFAULT_POSITION,
        Player.COMMAND_SEEK_BACK,
        Player.COMMAND_SEEK_FORWARD,
        Player.COMMAND_SET_SPEED_AND_PITCH,
        Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
        Player.COMMAND_GET_TIMELINE,
        Player.COMMAND_GET_METADATA,
        Player.COMMAND_GET_AUDIO_ATTRIBUTES,
        Player.COMMAND_GET_TRACKS,
    )
    .build()

private suspend fun renewedDownloadToken(context: Context): AccountDownloadToken? =
    TvAuthRuntime.get(context).putioClient.run { config.accessToken?.let { loadMediaAccount().downloadToken } }

internal val tvPlaybackHttp: OkHttpClient by lazy { PutioHttpClient.newBuilder().build() }

@UnstableApi
internal fun tvLoadControl(context: Context): LoadControl =
    playbackLoadControl(context)
        .setBufferDurationsMs(
            TV_MIN_BUFFER_MILLIS,
            TV_MAX_BUFFER_MILLIS,
            TV_BUFFER_FOR_PLAYBACK_MILLIS,
            TV_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MILLIS,
        )
        .buildFloorGuarded()

internal const val TV_MIN_BUFFER_MILLIS = 8_000
internal const val TV_MAX_BUFFER_MILLIS = 30_000
internal const val TV_BUFFER_FOR_PLAYBACK_MILLIS = 1_500
internal const val TV_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MILLIS = 3_000

private const val TV_LIBASS_CACHE_MB = 32

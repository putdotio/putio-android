package io.putdotio.android.tv.player

import io.putdotio.android.playback.R as PlaybackR
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.ui.SubtitleView
import androidx.media3.ui.compose.ContentFrame
import io.putdotio.android.playback.AudioSelection
import io.putdotio.android.playback.DelayedSubtitleCues
import io.putdotio.android.playback.PlaybackAnalyticsReporter
import io.putdotio.android.playback.PlaybackContent
import io.putdotio.android.playback.PlaybackFailure
import io.putdotio.android.playback.PlaybackFallbackReason
import io.putdotio.android.playback.PlaybackMediaType
import io.putdotio.android.playback.PlaybackNeighbours
import io.putdotio.android.playback.PlaybackStall
import io.putdotio.android.playback.PlaybackStream
import io.putdotio.android.playback.PlaybackStreamSwitch
import io.putdotio.android.playback.previousAt
import io.putdotio.android.playback.PlaybackState
import io.putdotio.android.playback.PlaybackTarget
import io.putdotio.android.playback.PlaybackUpNextLookup
import io.putdotio.android.playback.SubtitleCueOverlay
import io.putdotio.android.playback.SubtitleSelection
import io.putdotio.android.playback.SubtitleStartupPolicy
import io.putdotio.android.playback.whenAutoplaying
import io.putdotio.android.playback.directPlayVerdict
import io.putdotio.android.playback.displayAspectRatioOrNull
import io.putdotio.android.playback.orHiddenWhen
import io.putdotio.android.playback.originalRejection
import io.putdotio.android.playback.decoderFailure
import io.putdotio.android.playback.redrawAss
import io.putdotio.android.playback.playbackSurfaceType
import io.putdotio.android.playback.playerSubtitles
import io.putdotio.android.playback.preparePlayback
import io.putdotio.android.playback.rememberPlaybackStallWatch
import io.putdotio.android.playback.rememberSubtitleAppearanceStore
import io.putdotio.android.playback.rememberSubtitleLanguageStore
import io.putdotio.android.playback.restoreSubtitleSelection
import io.putdotio.android.playback.sameSubtitleChoice
import io.putdotio.android.playback.setSubtitleLead
import io.putdotio.android.playback.toPlaybackFailure
import io.putdotio.android.playback.toPlaybackMillis
import io.putdotio.android.playback.withAudioSelection
import io.putdotio.android.playback.withAudioTrack
import io.putdotio.android.playback.withReportingLease
import io.putdotio.android.playback.captionLanguages
import io.putdotio.android.playback.inFileSubtitleLanguage
import io.putdotio.android.playback.withSubtitleSelection
import io.putdotio.android.playback.PlaybackAudioSwitch
import io.putdotio.android.playback.PlaybackTrackRecovery
import io.putdotio.android.playback.PlaybackTrackRecoveryStep
import io.putdotio.android.playback.manifestAudioUris
import io.putdotio.android.playback.manifestSubtitleUris
import io.putdotio.android.playback.sidecarSubtitleUris
import io.putdotio.android.playback.sources
import io.putdotio.android.playback.toTrackFailure
import io.putdotio.android.playback.withAudioOf
import io.putdotio.sdk.files.PlaybackSource
import io.putdotio.sdk.files.PlaybackSourceKind
import io.putdotio.android.R
import io.putdotio.android.tv.TvSnackbarHost
import io.putdotio.android.tv.TvSnackbarMessage
import io.putdotio.android.tv.TvSnackbarState
import java.io.Closeable
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.delay

internal const val TV_PLAYER_TAG = "tv-player"
internal const val TV_PLAYER_CONTROLS_HIDE_DELAY_MILLIS = 3_000L
private val PROCESS_KEY = UUID.randomUUID().toString()

@Composable
internal fun TvPlayerScreen(
    state: PlaybackState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onPlayerFailure: (PlaybackFailure, Long) -> Unit,
    modifier: Modifier = Modifier,
    onOriginalRejected: (PlaybackFallbackReason, Long) -> Boolean = { _, _ -> false },
    onFirstFrame: () -> Unit = {},
    onOriginalChosen: (Long) -> Boolean = { false },
    onRefreshConversion: () -> Unit = {},
    onStartConversion: () -> Unit = {},
    playerFactory: TvPlayerFactory = DefaultTvPlayerFactory,
    reporter: TvPlaybackReporter = TvPlaybackReporter.None,
    subtitleStartupPolicy: SubtitleStartupPolicy? = null,
    autoplayNextVideo: Boolean = false,
    onPlaybackEnded: () -> Boolean = { false },
    nextEpisode: PlaybackTarget? = null,
    onNextEpisode: () -> Unit = {},
    onUpNext: (PlaybackTarget) -> Boolean = { false },
    analytics: PlaybackAnalyticsReporter = PlaybackAnalyticsReporter.None,
    upNext: PlaybackUpNextLookup = PlaybackUpNextLookup.Off,
    onOpenInVlc: (() -> Unit)? = null,
    onPlayInVlc: (() -> Unit)? = null,
    neighbours: PlaybackNeighbours? = PlaybackNeighbours(),
    background: Boolean = false,
    onBackground: (() -> Unit)? = null,
    onForeground: () -> Unit = {},
    miniPlayer: TvMiniPlayerState? = null,
    notices: TvSnackbarState? = null,
    queue: TvPlaybackQueue? = null,
) {
    BackHandler(enabled = !background && state.content !is PlaybackContent.Ready, onBack = onBack)
    val nowPlayingFocus = remember { mutableStateOf(TvPlayerControl.SeekBar) }
    val options = rememberSaveable(
        state.target.fileId.value,
        stateSaver = TvPlaybackOptionsSaver,
        key = "tv-player-options-${state.target.fileId.value}",
    ) { mutableStateOf(TvPlaybackOptions()) }
    val playIntent = rememberSaveable(state.target.fileId.value) { mutableStateOf(true) }
    val playerNotices = rememberPlayerNotices(notices)
    Box(modifier = modifier.fillMaxSize().then(if (background) Modifier else Modifier.background(Color.Black))) {
        val content = state.content
        when {
            content is PlaybackContent.Ready ->
                TvReadyPlayer(
                    source = content.source,
                    useStartFrom = content.useStartFrom,
                    playedAtOpen = content.playedAtOpen,
                    target = state.target,
                    resumePositionMillis = state.resumePositionMillis,
                    subtitleStartupPolicy = subtitleStartupPolicy.orHiddenWhen(content.subtitlesHidden),
                    playerFactory = playerFactory,
                    reporter = reporter,
                    onPlayerFailure = onPlayerFailure,
                    onOriginalRejected = onOriginalRejected,
                    onFirstFrame = onFirstFrame,
                    onOriginalChosen = onOriginalChosen.takeIf { state.offersOriginal },
                    onExit = onBack,
                    autoplayNextVideo = autoplayNextVideo,
                    onPlaybackEnded = onPlaybackEnded,
                    nextEpisode = nextEpisode != null && state.target.mediaType == PlaybackMediaType.VIDEO,
                    onNextEpisode = onNextEpisode,
                    onUpNext = onUpNext,
                    analytics = analytics,
                    upNext = upNext.whenAutoplaying(autoplayNextVideo, state.target.mediaType),
                    neighbours = neighbours,
                    nowPlayingFocus = nowPlayingFocus,
                    optionsState = options,
                    playIntent = playIntent,
                    backgroundAudio = TvBackgroundAudio(background, onBackground, miniPlayer),
                    snackbar = playerNotices,
                    queue = queue,
                )

            background -> TvBackgroundInterstitial(content, onEnded = onBack, onShow = onForeground)

            else ->
                TvPlaybackInterstitial(
                    state = state,
                    onBack = onBack,
                    onRetry = {
                        playIntent.value = true
                        onRetry()
                    },
                    onRefreshConversion = onRefreshConversion,
                    onStartConversion = onStartConversion,
                    onOpenInVlc = onOpenInVlc,
                    onPlayInVlc = onPlayInVlc,
                )
        }
        TvOwnNotices(shown = notices == null && !background, playerNotices)
    }
}

@Composable
private fun rememberPlayerNotices(shared: TvSnackbarState?): TvSnackbarState {
    val own = remember { TvSnackbarState() }
    return shared ?: own
}

@Composable
private fun TvOwnNotices(shown: Boolean, notices: TvSnackbarState) {
    if (shown) {
        Box(modifier = Modifier.fillMaxSize().tvPlayerEdges()) {
            TvSnackbarHost(notices, Modifier.align(Alignment.BottomStart), raised = true)
        }
    }
}

@Composable
private fun TvBackgroundInterstitial(content: PlaybackContent, onEnded: () -> Unit, onShow: () -> Unit) {
    when (content) {
        PlaybackContent.Ended -> LaunchedEffect(Unit) { onEnded() }
        is PlaybackContent.Failed,
        is PlaybackContent.NextFailed,
        is PlaybackContent.Conversion,
        is PlaybackContent.Unsupported,
        -> LaunchedEffect(content) { onShow() }
        else -> Unit
    }
}

@Composable
private fun TvPlaybackInterstitial(
    state: PlaybackState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onRefreshConversion: () -> Unit,
    onStartConversion: () -> Unit,
    onOpenInVlc: (() -> Unit)?,
    onPlayInVlc: (() -> Unit)?,
) {
    when (val content = state.content) {
        is PlaybackContent.Ready -> Unit

        is PlaybackContent.Loading,
        is PlaybackContent.AwaitingResume,
        is PlaybackContent.FindingNext,
        PlaybackContent.Session,
        -> TvPlayerLoading(state.target)

        is PlaybackContent.Conversion ->
            TvConversionScreen(
                target = state.target,
                conversion = content,
                onRefresh = onRefreshConversion,
                onStartConversion = onStartConversion,
                onCancel = onBack,
                onPlayInVlc = onPlayInVlc,
            )

        is PlaybackContent.Unsupported -> TvUnsupportedScreen(state.target, onPlayInVlc, onBack)

        is PlaybackContent.Failed ->
            TvPlaybackFailureScreen(
                state.target,
                content.failure,
                onRetry,
                if (content.failure.decoderFailure) onPlayInVlc else onOpenInVlc,
                onBack,
            )

        is PlaybackContent.NextFailed ->
            TvPlaybackFailureScreen(state.target, content.failure, onRetry, onOpenInVlc, onBack)

        PlaybackContent.Ended -> LaunchedEffect(Unit) { onBack() }
    }
}

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
@Composable
private fun TvReadyPlayer(
    source: PlaybackSource,
    useStartFrom: Boolean,
    playedAtOpen: Boolean,
    target: PlaybackTarget,
    resumePositionMillis: Long?,
    subtitleStartupPolicy: SubtitleStartupPolicy?,
    playerFactory: TvPlayerFactory,
    reporter: TvPlaybackReporter,
    onPlayerFailure: (PlaybackFailure, Long) -> Unit,
    onOriginalRejected: (PlaybackFallbackReason, Long) -> Boolean,
    onFirstFrame: () -> Unit,
    onOriginalChosen: ((Long) -> Boolean)?,
    onExit: () -> Unit,
    autoplayNextVideo: Boolean,
    onPlaybackEnded: () -> Boolean,
    nextEpisode: Boolean,
    onNextEpisode: () -> Unit,
    onUpNext: (PlaybackTarget) -> Boolean,
    analytics: PlaybackAnalyticsReporter,
    upNext: PlaybackUpNextLookup,
    neighbours: PlaybackNeighbours?,
    nowPlayingFocus: MutableState<TvPlayerControl>,
    optionsState: MutableState<TvPlaybackOptions>,
    playIntent: MutableState<Boolean>,
    backgroundAudio: TvBackgroundAudio,
    snackbar: TvSnackbarState,
    queue: TvPlaybackQueue?,
) {
    val nowPlaying = target.mediaType == PlaybackMediaType.AUDIO
    val keepsPlaying = backgroundAudio.keepsPlaying(target.mediaType)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lifecycleState by lifecycle.currentStateAsState()
    var stoppedAtMillis by rememberSaveable(source, key = "tv-player-stopped-at-$PROCESS_KEY-${target.fileId.value}") {
        mutableStateOf(resumePositionMillis?.takeUnless { playIntent.value })
    }
    val playerGeneration = remember(lifecycle, source) { mutableIntStateOf(0) }
    if (!keepsPlaying && !lifecycleState.isAtLeast(Lifecycle.State.STARTED)) return

    key(playerGeneration.intValue) {
        TvActiveReadyPlayer(
            source = source,
            useStartFrom = useStartFrom,
            playedAtOpen = playedAtOpen,
            target = target,
            resumePositionMillis = resumePositionMillis,
            stoppedAtMillis = stoppedAtMillis,
            onStoppedAtMillis = { stoppedAtMillis = it },
            onForegroundStopped = { playerGeneration.intValue += 1 },
            subtitleStartupPolicy = subtitleStartupPolicy,
            playerFactory = playerFactory,
            reporter = reporter,
            onPlayerFailure = onPlayerFailure,
            onOriginalRejected = onOriginalRejected,
            onFirstFrame = onFirstFrame,
            onOriginalChosen = onOriginalChosen,
            onExit = onExit,
            autoplayNextVideo = autoplayNextVideo,
            onPlaybackEnded = onPlaybackEnded,
            nextEpisode = nextEpisode,
            onNextEpisode = onNextEpisode,
            onUpNext = onUpNext,
            analytics = analytics,
            upNext = upNext,
            neighbours = neighbours,
            nowPlaying = nowPlaying,
            keepsPlaying = keepsPlaying,
            nowPlayingFocus = nowPlayingFocus,
            optionsState = optionsState,
            playIntent = playIntent,
            backgroundAudio = backgroundAudio,
            snackbar = snackbar,
            queue = queue,
        )
    }
}

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
@Composable
private fun TvActiveReadyPlayer(
    source: PlaybackSource,
    useStartFrom: Boolean,
    playedAtOpen: Boolean,
    target: PlaybackTarget,
    resumePositionMillis: Long?,
    stoppedAtMillis: Long?,
    onStoppedAtMillis: (Long) -> Unit,
    onForegroundStopped: () -> Unit,
    subtitleStartupPolicy: SubtitleStartupPolicy?,
    playerFactory: TvPlayerFactory,
    reporter: TvPlaybackReporter,
    onPlayerFailure: (PlaybackFailure, Long) -> Unit,
    onOriginalRejected: (PlaybackFallbackReason, Long) -> Boolean,
    onFirstFrame: () -> Unit,
    onOriginalChosen: ((Long) -> Boolean)?,
    onExit: () -> Unit,
    autoplayNextVideo: Boolean,
    onPlaybackEnded: () -> Boolean,
    nextEpisode: Boolean,
    onNextEpisode: () -> Unit,
    onUpNext: (PlaybackTarget) -> Boolean,
    analytics: PlaybackAnalyticsReporter,
    upNext: PlaybackUpNextLookup,
    neighbours: PlaybackNeighbours?,
    nowPlaying: Boolean,
    keepsPlaying: Boolean,
    nowPlayingFocus: MutableState<TvPlayerControl>,
    optionsState: MutableState<TvPlaybackOptions>,
    playIntent: MutableState<Boolean>,
    backgroundAudio: TvBackgroundAudio,
    snackbar: TvSnackbarState,
    queue: TvPlaybackQueue?,
) {
    val context = LocalContext.current
    val hidden = backgroundAudio.hidden
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var options by optionsState
    val subtitleMemory = rememberSubtitleLanguageStore()
    val held = rememberHeldPlayer(queue.takeIf { keepsPlaying }, source, playerFactory, target.mediaType)
    val player = held.player
    val stallWatch = rememberPlaybackStallWatch(player)
    val stall by stallWatch.stall.collectAsState()
    val stalled = stall == PlaybackStall.Stalled
    val defaultTrackSelection = remember(player) { player.trackSelectionParameters }
    val prepared = remember(player) {
        source.preparePlayback(target.name, target.mediaType, stoppedAtMillis ?: resumePositionMillis)
    }
    val recovery = remember(player) {
        PlaybackTrackRecovery(
            sidecarUris = prepared.mediaItem.sidecarSubtitleUris(),
            manifestAudioUris = player::manifestAudioUris,
            manifestSubtitleUris = player::manifestSubtitleUris,
        )
    }
    val subtitlesFailed by rememberUpdatedState(stringResource(PlaybackR.string.playback_subtitles_failed))
    val audioFailed by rememberUpdatedState(stringResource(PlaybackR.string.playback_audio_failed))
    val currentOnPlayerFailure by rememberUpdatedState(onPlayerFailure)
    val currentOnOriginalRejected by rememberUpdatedState(onOriginalRejected)
    val currentOnFirstFrame by rememberUpdatedState(onFirstFrame)
    val currentOnExit by rememberUpdatedState(onExit)
    val currentAutoplayNextVideo by rememberUpdatedState(autoplayNextVideo)
    val currentOnPlaybackEnded by rememberUpdatedState(onPlaybackEnded)
    val currentOnNextEpisode by rememberUpdatedState(onNextEpisode)
    val currentOnUpNext by rememberUpdatedState(onUpNext)
    val currentAnalytics by rememberUpdatedState(analytics)
    val currentUpNext by rememberUpdatedState(upNext)
    val currentNeighbours by rememberUpdatedState(neighbours)
    val currentOnBackground by rememberUpdatedState(backgroundAudio.onBackground)
    val currentKeepsPlaying by rememberUpdatedState(keepsPlaying)
    val currentOnStoppedAtMillis by rememberUpdatedState(onStoppedAtMillis)
    val currentOnForegroundStopped by rememberUpdatedState(onForegroundStopped)
    val startsPlaying = queue.startsPlaying(stoppedAtMillis)
    var released by remember(player) { mutableStateOf(false) }
    var detachListeners by remember(player) { mutableStateOf({}) }
    var releaseOwned by remember(player) { mutableStateOf({}) }
    var overlay by remember(player) { mutableStateOf(tvPlayerOverlay(nowPlaying, nowPlayingFocus.value)) }
    val apply: (TvPlayerTransition) -> Unit = remember(player) {
        apply@{ transition ->
            if (released) return@apply
            overlay = transition.overlay
            nowPlayingFocus.value = transition.overlay.focus
            transition.commands.forEach { command ->
                player.perform(
                    command,
                    TvPlayerHandlers(
                        exit = { currentOnExit() },
                        background = { (currentOnBackground ?: currentOnExit)() },
                        playNext = { currentOnPlaybackEnded() },
                        chooseNext = { currentOnNextEpisode() },
                        playChosen = { currentOnUpNext(it) },
                        neighbours = { currentNeighbours },
                    ),
                )
            }
        }
    }
    var playWhenReady by remember(player) { mutableStateOf(held.playsAtStart(startsPlaying)) }
    var playbackState by remember(player) { mutableIntStateOf(player.playbackState) }
    var tracks by remember(player) { mutableStateOf(player.currentTracks) }
    var parameters by remember(player) { mutableStateOf(player.trackSelectionParameters) }
    var speed by remember(player) { mutableFloatStateOf(player.playbackParameters.speed) }
    val cues = remember(player) { mutableStateOf(emptyList<Cue>()) }
    val cueHistory = remember(player) { DelayedSubtitleCues() }
    var videoSize by remember(player) { mutableStateOf(player.videoSize) }
    var firstFrameShown by remember(player) { mutableStateOf(false) }
    val currentSubtitlePolicy by rememberUpdatedState(subtitleStartupPolicy)
    DisposableEffect(player) {
        val dropSubtitles = { step: PlaybackTrackRecoveryStep.DropSubtitles ->
            options = options.copy(subtitles = SubtitleSelection.Off)
            cueHistory.clear()
            player.continueWithout(step, snackbar, subtitlesFailed)
        }
        val listener = object : Player.Listener {
            override fun onPlayWhenReadyChanged(value: Boolean, reason: Int) {
                playWhenReady = value
                playIntent.value = value
                apply(overlay.playingChanged(value))
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                    cueHistory.clear()
                    apply(overlay.soughtElsewhere())
                }
            }

            override fun onPlaybackStateChanged(value: Int) {
                playbackState = value
                if (value == Player.STATE_ENDED) {
                    if (held.queue == null) currentAnalytics.reachedEnd()
                    apply(overlay.ended(autoplayNext = currentAutoplayNextVideo, lookup = currentUpNext))
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (released) return
                val position = player.currentPosition.coerceAtLeast(0L)
                when (val step = recovery.recover(error.toTrackFailure(), SystemClock.elapsedRealtime())) {
                    is PlaybackTrackRecoveryStep.DropSubtitles -> dropSubtitles(step)
                    is PlaybackTrackRecoveryStep.RestoreAudio -> {
                        options = options.copy(audio = step.switch.selection)
                        player.trackSelectionParameters =
                            player.trackSelectionParameters.withAudioOf(step.switch.parameters)
                        player.prepare()
                        snackbar.show(TvSnackbarMessage(audioFailed))
                    }
                    null -> {
                        val rejection = error.originalRejection().takeUnless { firstFrameShown }
                        if (rejection == null || !currentOnOriginalRejected(rejection, position)) {
                            currentOnPlayerFailure(error.toPlaybackFailure(), position)
                        }
                    }
                }
            }

            override fun onTracksChanged(value: Tracks) {
                val rejection = directPlayVerdict(value).takeUnless { nowPlaying }
                val position = player.currentPosition.coerceAtLeast(0L)
                if (rejection != null && currentOnOriginalRejected(rejection, position)) return
                tracks = value
                player.keepChoices(
                    value,
                    options,
                    subtitleMemory.remembered,
                    currentSubtitlePolicy,
                    defaultTrackSelection,
                    context.captionLanguages(),
                )
            }

            override fun onTrackSelectionParametersChanged(value: TrackSelectionParameters) {
                if (!value.sameSubtitleChoice(parameters)) cueHistory.clear()
                parameters = value
            }

            override fun onPlaybackParametersChanged(value: PlaybackParameters) {
                speed = value.speed
                if (options.speed != value.speed) options = options.copy(speed = value.speed)
            }

            override fun onCues(cueGroup: CueGroup) {
                cues.value = cueGroup.cues
                cueHistory.record(player.currentPosition, cueGroup.cues)
            }

            override fun onVideoSizeChanged(value: VideoSize) {
                videoSize = value
            }

            override fun onRenderedFirstFrame() {
                firstFrameShown = true
                currentOnFirstFrame()
            }
        }
        player.addListener(listener)
        val loads = object : AnalyticsListener {
            override fun onLoadError(
                eventTime: AnalyticsListener.EventTime,
                loadEventInfo: LoadEventInfo,
                mediaLoadData: MediaLoadData,
                error: IOException,
                wasCanceled: Boolean,
            ) {
                recovery.loadFailed(
                    trackType = mediaLoadData.trackType,
                    uri = loadEventInfo.dataSpec.uri.toString(),
                    gaveUp = wasCanceled,
                    atMillis = SystemClock.elapsedRealtime(),
                )?.let(dropSubtitles)
            }

            override fun onLoadCompleted(
                eventTime: AnalyticsListener.EventTime,
                loadEventInfo: LoadEventInfo,
                mediaLoadData: MediaLoadData,
            ) {
                recovery.loadCompleted(loadEventInfo.dataSpec.uri.toString())
            }

            override fun onAudioPositionAdvancing(
                eventTime: AnalyticsListener.EventTime,
                playoutStartSystemTimeMs: Long,
            ) {
                recovery.audioPlaying()
            }
        }
        (player as? ExoPlayer)?.addAnalyticsListener(loads)
        held.configure {
            player.trackSelectionParameters =
                restoreSubtitleSelection(
                    defaults = defaultTrackSelection,
                    retained = options.subtitles,
                    startupPolicy = subtitleStartupPolicy,
                    remembered = subtitleMemory.remembered,
                ).withAudioSelection(options.audio, emptyList())
            player.setPlaybackSpeed(options.speed)
        }
        held.start(
            prepared.mediaItem.leasedBy(reporter, target.fileId.value, useStartFrom, playedAtOpen),
            prepared.startPositionMillis,
            startsPlaying,
        )
        val skip = { forward: Boolean -> apply(overlay.skipTrack(forward)) }
        val sessionPlaying = { play: Boolean -> apply(overlay.sessionPlaying(play)) }
        val published = held.publish(source, target, skip, sessionPlaying) {
            val positions = reporter.observe(player)
            val session = playerFactory.publishSession(
                context,
                lifecycle.sessionPlayer(
                    player = player,
                    keepsPlaying = keepsPlaying,
                    onSkip = skip.takeIf { nowPlaying },
                    onStop = { apply(overlay.exit()) },
                    onPlaying = sessionPlaying,
                ),
                inBackground = keepsPlaying,
            )
            Closeable {
                positions.close()
                session.close()
                player.release()
            }
        }
        val teardown = TvPlayerTeardown(
            onDetach = {
                released = true
                stallWatch.close()
                player.removeListener(listener)
                (player as? ExoPlayer)?.removeAnalyticsListener(loads)
            },
            onClose = published::close,
        )
        detachListeners = teardown::detach
        releaseOwned = teardown::close
        onDispose { teardown.close() }
    }
    TvPlayerLifecycleEffect(
        lifecycle = lifecycle,
        player = player,
        isReleased = { released },
        onPause = { currentOnStoppedAtMillis(player.currentPosition.coerceAtLeast(0L)) },
        onStop = {
            if (!currentKeepsPlaying) {
                currentOnStoppedAtMillis(player.currentPosition.coerceAtLeast(0L))
                leaveForeground({ overlay }, apply, keepsPlaying = false)
                playIntent.value = false
                releaseOwned()
                currentOnForegroundStopped()
            } else {
                leaveForeground({ overlay }, apply, keepsPlaying = true)
            }
        },
    )
    LaunchedEffect(player, subtitleStartupPolicy, options.subtitles == null) {
        player.followSubtitlePolicy(
            subtitleStartupPolicy,
            options.subtitles,
            subtitleMemory.remembered,
            defaultTrackSelection,
            context.captionLanguages(),
        )
    }
    BackHandler(enabled = !hidden) {
        apply(overlay.back(backgrounds = backgroundAudio.backgroundsOnBack(target.mediaType, playWhenReady)))
    }
    BindMiniPlayer(backgroundAudio.miniPlayer.takeIf { nowPlaying }, player, paused = !playWhenReady) { play ->
        apply(overlay.setPlaying(play))
    }
    val view = LocalView.current
    val keepScreenOn = keepsScreenOn(playWhenReady, playbackState, hidden).unless(stalled)
    DisposableEffect(view, keepScreenOn) {
        view.keepScreenOn = keepScreenOn
        onDispose { view.keepScreenOn = false }
    }

    val choices = TvTrackChoices(tracks, parameters, subtitleStartupPolicy)
    val subtitles = remember(source) { source.playerSubtitles() }
    val subtitleSources = remember(subtitles) { subtitles.sources() }
    TvSubtitlesUnavailableNotice(source, target, snackbar)
    val subtitlesHidden = choices.subtitlesHidden
    val stream = streamSwitch(source, target, player, currentOnOriginalRejected, onOriginalChosen)
    val chips = choices.chips(
        nextEpisode = nextEpisode,
        audioOnly = target.mediaType == PlaybackMediaType.AUDIO,
        stream = stream != null,
    )
    LaunchedEffect(subtitlesHidden, overlay.sheet) {
        val subtitleSheet = overlay.sheet == TvPlayerSheet.Subtitles || overlay.sheet == TvPlayerSheet.SizeAndTiming
        if (subtitlesHidden && subtitleSheet) apply(overlay.closeSheet())
    }
    val appearance = rememberSubtitleAppearanceStore()
    TvSubtitleOffsetEffect(player, options.subtitleOffsetMillis)

    LaunchedEffect(overlay.controlsVisible, overlay.activity, playWhenReady, overlay.sheet) {
        if (overlay.autoHides && playWhenReady) {
            delay(TV_PLAYER_CONTROLS_HIDE_DELAY_MILLIS)
            apply(overlay.hideTimedOut())
        }
    }
    val cueLayer: @Composable BoxScope.() -> Unit = {
        TvSubtitleCues(
            shown = target.mediaType == PlaybackMediaType.VIDEO && choices.subtitlesOn,
            player = player,
            cues = cues,
            history = cueHistory,
            delayMillis = options.subtitleOffsetMillis,
            preview = overlay.previewsTiming(playWhenReady),
            isReleased = { released },
            videoSize = videoSize,
            overlay = overlay,
            textScale = appearance.textSize.scale,
        )
    }
    val nextTrack = overlay.focusesNextTrack(neighbours)
    val focus = remember { FocusRequester() }
    val playerHoldsFocus = overlay.holdsFocusWhenShown(hidden).unless(stalled)
    LaunchedEffect(focus, playerHoldsFocus) { if (playerHoldsFocus) focus.requestFocus() }
    TvPlayerViewport(
        shown = !hidden,
        player = player,
        target = target,
        nowPlaying = nowPlaying,
        playWhenReady = playWhenReady,
        firstFrameShown = firstFrameShown,
        playbackState = playbackState,
        stall = stall,
        stalled = stalled,
        prepared = prepared,
        overlay = overlay,
        readOverlay = { overlay },
        chips = chips,
        chipLabels = tvPlayerChipLabels(choices, subtitleSources, speed, stream?.current),
        nextTrack = nextTrack,
        focus = focus,
        neighbours = neighbours,
        cueLayer = cueLayer,
        apply = apply,
        isReleased = { released },
        onStageDetach = { detachListeners() },
    )
    TvStalledOr(
        stalled = stalled.unless(hidden),
        target = target,
        sheetOpen = overlay.sheet != null,
        onCloseSheet = { apply(overlay.closeSheet()) },
        onRetry = stallWatch::retry,
        onBack = { currentOnExit() },
    ) {
        TvUpNextOverlay(overlay, upNext) { step -> apply(step(overlay)) }
    }
    TvQueueEndEffect(overlay, playbackState, playWhenReady, neighbours, advancesItself = held.queue != null) { next ->
        apply(overlay.queueEnded(next))
    }

    val closeSheet = { apply(overlay.closeSheet()) }
    TvPlayerSheets(
        sheet = overlay.sheet.takeUnless { hidden },
        backFromSizeAndTiming = overlay.backFromSizeAndTiming,
        returnFocus = focus,
        choices = choices,
        subtitles = subtitleSources,
        speed = speed,
        textSize = appearance.textSize,
        offsetMillis = options.subtitleOffsetMillis,
        actions = TvPlayerSheetActions(
            onAudio = { track ->
                recovery.audioSwitching(
                    PlaybackAudioSwitch(player.trackSelectionParameters, options.audio),
                    SystemClock.elapsedRealtime(),
                )
                options = options.copy(audio = AudioSelection.Track(track.identity))
                player.trackSelectionParameters = player.trackSelectionParameters.withAudioTrack(track)
                closeSheet()
            },
            onSubtitles = { selection ->
                options = options.copy(subtitles = selection)
                subtitleMemory.update(selection)
                player.trackSelectionParameters = player.trackSelectionParameters.withSubtitleSelection(
                    selection = selection,
                    tracks = choices.subtitles,
                    textDefaults = defaultTrackSelection,
                    captionLanguages = context.captionLanguages(),
                    inFileLanguage = player.inFileSubtitleLanguage(),
                )
                closeSheet()
            },
            onSizeAndTiming = { apply(overlay.openSizeAndTiming()) },
            onSpeed = { choice ->
                options = options.copy(speed = choice)
                player.setPlaybackSpeed(choice)
            },
            onTextSize = { size ->
                val previous = appearance.textSize
                appearance.update(size)
                player.redrawAss(context, previous, size)
            },
            onOffset = { offset -> options = options.copy(subtitleOffsetMillis = offset) },
        ),
        onDismiss = { apply(overlay.back()) },
        stream = stream,
        timingPreview = cueLayer,
    )
}

@Composable
private fun TvPlayerViewport(
    shown: Boolean,
    player: Player,
    target: PlaybackTarget,
    nowPlaying: Boolean,
    playWhenReady: Boolean,
    firstFrameShown: Boolean,
    playbackState: Int,
    stall: PlaybackStall,
    stalled: Boolean,
    prepared: io.putdotio.android.playback.PreparedPlayback,
    overlay: TvPlayerOverlay,
    readOverlay: () -> TvPlayerOverlay,
    chips: List<TvPlayerControl>,
    chipLabels: TvPlayerChipLabels,
    nextTrack: Boolean,
    focus: FocusRequester,
    neighbours: PlaybackNeighbours?,
    cueLayer: @Composable BoxScope.() -> Unit,
    apply: (TvPlayerTransition) -> Unit,
    isReleased: () -> Boolean,
    onStageDetach: () -> Unit,
) {
    if (!shown) return
    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag(TV_PLAYER_TAG)
            .focusRequester(focus)
            .onKeyEvent { event ->
                if (isReleased()) false else readOverlay().onPlayerKey(event, player, chips, nextTrack, apply)
            }
            .focusable(),
    ) {
        if (nowPlaying) {
            TvNowPlaying(
                player = player,
                state = TvNowPlayingState(
                    title = target.name,
                    neighbours = neighbours,
                    paused = !playWhenReady,
                    seeking = overlay.skipHold?.accelerating == true,
                    startPositionMillis = prepared.startPositionMillis,
                    listingDurationMillis = target.durationSeconds?.toPlaybackMillis(),
                ),
                chips = chips,
                chipLabels = chipLabels,
                focused = overlay.shownFocus(chips, nextTrack),
                isReleased = isReleased,
            )
        } else {
            TvPlayerStage(
                player = player,
                target = target,
                stage = TvStageState(firstFrameShown, playbackState, overlay.controlsVisible, stall),
                onDetach = onStageDetach,
            )
            cueLayer.takeUnless { overlay.sheet == TvPlayerSheet.SizeAndTiming }?.invoke(this)
            if (overlay.controlsVisible.unless(stalled)) {
                TvPlayerControls(
                    player = player,
                    title = target.name,
                    paused = !playWhenReady,
                    seeking = overlay.skipHold?.accelerating == true,
                    startPositionMillis = prepared.startPositionMillis,
                    listingDurationMillis = target.durationSeconds?.toPlaybackMillis(),
                    chips = chips,
                    chipLabels = chipLabels,
                    focused = overlay.shownFocus(chips),
                    circles = !overlay.upNext,
                    isReleased = isReleased,
                )
            }
        }
    }
}

@Composable
private fun TvPlayerLifecycleEffect(
    lifecycle: Lifecycle,
    player: Player,
    isReleased: () -> Boolean,
    onPause: () -> Unit,
    onStop: () -> Unit,
) {
    val currentIsReleased by rememberUpdatedState(isReleased)
    val currentOnPause by rememberUpdatedState(onPause)
    val currentOnStop by rememberUpdatedState(onStop)
    DisposableEffect(lifecycle, player) {
        val observer = LifecycleEventObserver { _, event ->
            if (!currentIsReleased()) {
                when (event) {
                    Lifecycle.Event.ON_PAUSE -> currentOnPause()
                    Lifecycle.Event.ON_STOP -> currentOnStop()
                    else -> Unit
                }
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
}

@Composable
private fun TvStalledOr(
    stalled: Boolean,
    target: PlaybackTarget,
    sheetOpen: Boolean,
    onCloseSheet: () -> Unit,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    otherwise: @Composable () -> Unit,
) {
    if (!stalled) {
        otherwise()
        return
    }
    BackHandler(onBack = onBack)
    LaunchedEffect(sheetOpen) { if (sheetOpen) onCloseSheet() }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        TvPlaybackStalledScreen(target, sheetOpen = sheetOpen, onRetry = onRetry, onBack = onBack)
    }
}

private fun streamSwitch(
    source: PlaybackSource,
    target: PlaybackTarget,
    player: Player,
    onOriginalRejected: (PlaybackFallbackReason, Long) -> Boolean,
    onOriginalChosen: ((Long) -> Boolean)?,
): PlaybackStreamSwitch? {
    val position = { player.currentPosition.coerceAtLeast(0L) }
    return when {
        source.kind == PlaybackSourceKind.ORIGINAL && target.mediaType == PlaybackMediaType.VIDEO ->
            PlaybackStreamSwitch(PlaybackStream.Original) {
                onOriginalRejected(PlaybackFallbackReason.UserSwitched, position())
            }
        onOriginalChosen != null -> PlaybackStreamSwitch(PlaybackStream.Converted) { onOriginalChosen(position()) }
        else -> null
    }
}

private class TvStageState(
    firstFrameShown: Boolean,
    playbackState: Int,
    val controlsVisible: Boolean,
    stall: PlaybackStall,
) {
    private val starting =
        !firstFrameShown && playbackState != Player.STATE_READY && playbackState != Player.STATE_ENDED
    val waiting = starting || stall == PlaybackStall.Waiting || stall == PlaybackStall.Buffering

    @get:StringRes
    val message: Int? = when {
        stall == PlaybackStall.Buffering -> PlaybackR.string.playback_buffering
        starting -> R.string.tv_player_loading
        else -> null
    }
}

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
@Composable
private fun TvPlayerStage(
    player: Player,
    target: PlaybackTarget,
    stage: TvStageState,
    onDetach: () -> Unit,
) {
    Box(Modifier.fillMaxSize().onNodeDetach(onDetach)) {
        ContentFrame(
            player = player,
            modifier = Modifier.fillMaxSize(),
            surfaceType = playbackSurfaceType(Build.VERSION.SDK_INT, Build.HARDWARE),
        )
        if (stage.waiting && !stage.controlsVisible) TvPlayerLoading(target, stage.message)
    }
}

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
@Composable
private fun TvSubtitleOffsetEffect(player: Player, offsetMillis: Long) {
    val lead = (-offsetMillis).coerceAtLeast(0L)
    val applied = remember(player) { mutableStateOf<Long?>(null) }
    LaunchedEffect(player, lead) {
        player.setSubtitleLead(lead, reread = applied.value != null)
        applied.value = lead
    }
}

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
@Composable
private fun BoxScope.TvSubtitleCues(
    shown: Boolean,
    player: Player,
    cues: State<List<Cue>>,
    history: DelayedSubtitleCues,
    delayMillis: Long,
    preview: Boolean,
    isReleased: () -> Boolean,
    videoSize: VideoSize,
    overlay: TvPlayerOverlay,
    textScale: Float,
) {
    if (!shown) return
    val shownCues = rememberShownCues(
        player = player,
        cues = cues.value,
        history = history,
        delayMillis = delayMillis,
        preview = preview,
        isReleased = isReleased,
    )
    SubtitleCueOverlay(
        cues = shownCues,
        videoAspectRatio = videoSize.displayAspectRatioOrNull(),
        modifier = Modifier
            .align(Alignment.Center)
            .offset { IntOffset(overlay.subtitleShift().roundToPx(), 0) },
        textScale = textScale,
        bottomPaddingFraction = subtitleBottomPadding(overlay.controlsVisible),
        textSizeFraction = TV_SUBTITLE_TEXT_FRACTION,
    )
}

@Composable
private fun rememberShownCues(
    player: Player,
    cues: List<Cue>,
    history: DelayedSubtitleCues,
    delayMillis: Long,
    preview: Boolean,
    isReleased: () -> Boolean,
): List<Cue> {
    if (delayMillis <= 0L) return cues
    val current by rememberUpdatedState(cues)
    val currentIsReleased by rememberUpdatedState(isReleased)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var shown by remember(player) { mutableStateOf(emptyList<Cue>()) }
    LaunchedEffect(player, lifecycle, delayMillis, preview) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (!currentIsReleased()) {
                val delayed = history.atOrNull(player.currentPosition, delayMillis)
                shown = if (preview) delayed ?: current else delayed.orEmpty()
                delay(DELAYED_CUE_TICK_MILLIS)
            }
        }
    }
    return shown
}

private const val DELAYED_CUE_TICK_MILLIS = 50L
private const val SUBTITLES_ABOVE_CONTROLS = 117f / 540f
private const val TV_SUBTITLE_TEXT_FRACTION = 22f / 540f
private val SUBTITLES_BESIDE_SHEET = 180.dp

private fun TvPlayerOverlay.previewsTiming(playing: Boolean): Boolean =
    sheet == TvPlayerSheet.SizeAndTiming && !playing

private fun TvPlayerOverlay.subtitleShift(): Dp = if (sheet != null) -SUBTITLES_BESIDE_SHEET else 0.dp

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
private fun subtitleBottomPadding(controlsVisible: Boolean): Float =
    if (controlsVisible) SUBTITLES_ABOVE_CONTROLS else SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION

private class TvPlayerHandlers(
    val exit: () -> Unit,
    val background: () -> Unit,
    val playNext: () -> Boolean,
    val chooseNext: () -> Unit,
    val playChosen: (PlaybackTarget) -> Boolean,
    val neighbours: () -> PlaybackNeighbours?,
)

private fun Player.perform(command: TvPlayerCommand, handlers: TvPlayerHandlers) {
    when (command) {
        TvPlayerCommand.Play -> play()
        TvPlayerCommand.Pause -> pause()
        is TvPlayerCommand.SeekTo -> seekTo(command.positionMillis)
        TvPlayerCommand.Exit -> handlers.exit()
        TvPlayerCommand.Background -> handlers.background()
        TvPlayerCommand.PlayNext -> if (!handlers.playNext()) handlers.exit()
        TvPlayerCommand.ChooseNext -> handlers.chooseNext()
        is TvPlayerCommand.PlayChosen -> if (!handlers.playChosen(command.target)) handlers.exit()
        TvPlayerCommand.PlayPrevious,
        TvPlayerCommand.PlayFollowing,
        -> skipInFolder(command, handlers)
    }
}

private fun Player.skipInFolder(command: TvPlayerCommand, handlers: TvPlayerHandlers) {
    val neighbours = handlers.neighbours()
    if (command == TvPlayerCommand.PlayFollowing) {
        neighbours?.next?.let(handlers.playChosen)
        return
    }
    val previous = neighbours?.previousAt(currentPosition.coerceAtLeast(0L))
    if (previous == null || !handlers.playChosen(previous)) seekTo(0L)
}

@Composable
private fun TvQueueEndEffect(
    overlay: TvPlayerOverlay,
    playbackState: Int,
    playWhenReady: Boolean,
    neighbours: PlaybackNeighbours?,
    advancesItself: Boolean,
    onQueueEnd: (PlaybackTarget?) -> Unit,
) {
    val started by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val finished = playbackState == Player.STATE_ENDED && playWhenReady && started.isAtLeast(Lifecycle.State.STARTED)
    val ended = overlay.nowPlaying && !overlay.exited && finished
    val currentOnQueueEnd by rememberUpdatedState(onQueueEnd)
    LaunchedEffect(ended, neighbours) {
        val queue = neighbours ?: return@LaunchedEffect
        if (ended && !(advancesItself && queue.next != null)) currentOnQueueEnd(queue.next)
    }
}

internal fun Lifecycle.whileStarted(block: (Boolean) -> Unit): (Boolean) -> Unit =
    { value -> if (currentState.isAtLeast(Lifecycle.State.STARTED)) block(value) }

private fun tvPlayerOverlay(nowPlaying: Boolean, nowPlayingFocus: TvPlayerControl) = TvPlayerOverlay(
    nowPlaying = nowPlaying,
    focus = if (nowPlaying) nowPlayingFocus else TvPlayerControl.PlayPause,
)

internal fun MediaItem.leasedBy(
    reporter: TvPlaybackReporter,
    fileId: Long,
    useStartFrom: Boolean,
    playedAtOpen: Boolean = false,
): MediaItem {
    val lease = if (useStartFrom) reporter.lease(fileId, playedAtOpen) else null
    return lease?.let(this::withReportingLease) ?: this
}

private fun keepsScreenOn(playWhenReady: Boolean, playbackState: Int, hidden: Boolean): Boolean =
    !hidden && playWhenReady && playbackState != Player.STATE_ENDED && playbackState != Player.STATE_IDLE

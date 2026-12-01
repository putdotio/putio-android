package io.putdotio.android.tv

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import io.putdotio.android.files.PlayedThreshold
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.putdotio.sdk.files.PutioFileType
import io.putdotio.android.settings.confirmedResumePlayback
import io.putdotio.android.settings.loadedPlayedThreshold
import io.putdotio.android.files.PLAYED_START_FROM_SECONDS
import io.putdotio.android.files.ContinueWatching
import io.putdotio.android.files.ContinueWatchingEntry
import io.putdotio.android.files.ContinueWatchingStore
import io.putdotio.android.files.FilesBrowserController
import io.putdotio.android.files.FilesBrowserEvent
import io.putdotio.android.PutioFailure
import io.putdotio.android.isFeatureDisabled
import io.putdotio.android.settings.AccountSettingsEvent
import io.putdotio.android.PutioResult
import io.putdotio.android.files.FilesFolderCounts
import io.putdotio.android.files.FilesFolderState
import io.putdotio.android.files.FilesItem
import io.putdotio.android.files.FilesMoveStatus
import io.putdotio.android.files.PinnedItems
import io.putdotio.android.tv.files.TvFilesEdits
import io.putdotio.android.tv.files.isConfirmedTrash
import io.putdotio.android.tv.files.TvItemChanges
import io.putdotio.android.tv.files.TvItemThumbnails
import io.putdotio.android.files.FilesItemId
import io.putdotio.android.files.FilesItemResolver
import io.putdotio.android.files.FilesOpenOrigin
import io.putdotio.android.files.FilesRepository
import io.putdotio.android.files.FilesRequestId
import io.putdotio.android.files.FilesStreamUrlResult
import io.putdotio.android.files.FilesStreamUrls
import io.putdotio.android.files.FilesSubtitleLanguages
import io.putdotio.android.files.FilesWatchedRepository
import io.putdotio.android.files.PinnedFiles
import io.putdotio.android.files.confirmedGone
import io.putdotio.android.tv.home.TvHomeReturn
import io.putdotio.android.tv.home.TvMemoryContinueWatchingStore
import io.putdotio.android.tv.home.TvNoPinnedFiles
import io.putdotio.android.tv.home.TvShowHomeSetting
import io.putdotio.android.tv.home.TvShowHomeStore
import io.putdotio.android.history.HistoryController
import io.putdotio.android.history.HistoryFileOpener
import io.putdotio.android.history.HistoryOpenTarget
import io.putdotio.android.history.HistoryRepository
import io.putdotio.android.tv.history.TvHistoryFiles
import io.putdotio.android.settings.AndroidAppConfigState
import io.putdotio.android.settings.captureSavedAppConfig
import io.putdotio.android.settings.captureSavedSettings
import io.putdotio.android.playback.PlaybackController
import io.putdotio.android.playback.PlaybackMediaType
import io.putdotio.android.playback.PlaybackNeighbours
import io.putdotio.android.playback.PlaybackNextResult
import io.putdotio.android.playback.PlaybackRepository
import io.putdotio.android.playback.PlaybackRepositoryResult
import io.putdotio.android.playback.putioFailure
import io.putdotio.android.playback.PlaybackTarget
import io.putdotio.android.search.RecentSearchStoreOwner
import io.putdotio.android.search.SearchController
import io.putdotio.android.search.SearchFolderNames
import io.putdotio.android.search.SearchRepository
import io.putdotio.android.session.SessionScopedHolder
import io.putdotio.android.settings.AccountSettingsController
import io.putdotio.android.settings.AccountSettingsRepository
import io.putdotio.android.settings.AndroidAppConfigController
import io.putdotio.android.settings.AndroidAppConfigRepository
import io.putdotio.android.settings.StreamingMethod
import io.putdotio.android.settings.diagnosticsAllowed
import io.putdotio.android.settings.productAnalyticsAnswers
import io.putdotio.android.telemetry.ProductAnalytics
import io.putdotio.android.telemetry.PutioDiagnostics
import io.putdotio.android.trash.TrashController
import io.putdotio.android.trash.TrashRepository
import io.putdotio.android.tv.auth.TvAccount
import io.putdotio.android.tv.auth.TvAuthSessionId
import io.putdotio.android.tv.auth.TvAuthState
import io.putdotio.android.tv.player.TvAudioMedia
import io.putdotio.android.tv.player.TvAudioPlaybackHost
import io.putdotio.android.tv.player.TvAudioSessionAttachments
import io.putdotio.android.tv.player.TvAudioSessionCallbacks
import io.putdotio.android.tv.player.TvAudioSessionIdentity
import io.putdotio.android.tv.player.TvAudioStartRequest
import io.putdotio.android.tv.player.TvBackgroundSessions
import io.putdotio.android.tv.player.TvPlaybackReporting
import io.putdotio.android.tv.player.TvPlaybackService
import io.putdotio.android.tv.watchnext.TvWatchNextPlayback
import io.putdotio.android.tv.watchnext.TvWatchNextRecorder
import io.putdotio.android.playback.PlaybackContent
import io.putdotio.android.playback.PlaybackEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

internal data class TvSessionDependencies(
    val filesRepository: FilesRepository,
    val searchRepository: SearchRepository,
    val historyRepository: HistoryRepository,
    val trashRepository: TrashRepository,
    val settingsRepository: AccountSettingsRepository,
    val appConfigRepository: AndroidAppConfigRepository,
    val watchedRepository: FilesWatchedRepository,
    val streamUrls: FilesStreamUrls,
    val filesItemResolver: FilesItemResolver,
    val recentSearchStore: (CoroutineScope) -> RecentSearchStoreOwner,
    val playbackRepository: (appConfig: () -> AndroidAppConfigState) -> PlaybackRepository,
    val writePlaybackPosition: suspend (fileId: Long, seconds: Double) -> PlaybackRepositoryResult<Unit>,
    val watchNext: (userId: Long, sessionId: TvAuthSessionId) -> TvWatchNextRecorder =
        { _, _ -> TvWatchNextRecorder.None },
    val folderCounts: FilesFolderCounts? = null,
    val subtitleLanguages: FilesSubtitleLanguages? = null,
    val pinnedFiles: (CoroutineScope) -> PinnedFiles = { TvNoPinnedFiles },
    val continueWatchingStore: (userId: Long) -> ContinueWatchingStore = { TvMemoryContinueWatchingStore() },
    val showHomeStore: (userId: Long) -> TvShowHomeStore = { TvShowHomeStore.Memory() },
)

internal enum class TvExternalOpen {
    PLAYING,

    IN_FILES,

    REFUSED,
}

internal class TvSessionAudio(
    val host: TvAudioPlaybackHost = TvAudioPlaybackHost(),
    val key: TvSessionKey? = null,
    val authState: StateFlow<TvAuthState>? = null,
    val application: Context? = null,
    val attachOnInit: Boolean = true,
)

/**
 * The controllers of one signed-in session. They survive navigation and configuration
 * changes together and are closed together when the session ends.
 */
// One entry point per change the viewer makes to the signed-in session, which owns the state they share.
@Suppress("TooManyFunctions", "LongParameterList")
internal class TvSession internal constructor(
    dependencies: TvSessionDependencies,
    historyEnabled: Boolean,
    sessionCurrent: () -> Boolean,
    parentScope: CoroutineScope,
    private val watchNext: TvWatchNextRecorder = TvWatchNextRecorder.None,
    accountId: Long? = null,
    private val audio: TvSessionAudio = TvSessionAudio(),
) {
    private val recentSearches = dependencies.recentSearchStore(parentScope)
    val continueWatching = ContinueWatching(
        dependencies.continueWatchingStore(accountId ?: 0L),
        threshold = { settings.state.value.loadedPlayedThreshold() },
    )
    val pins: PinnedFiles = dependencies.pinnedFiles(parentScope)
    val showHome = TvShowHomeSetting(dependencies.showHomeStore(accountId ?: 0L))
    val files = FilesBrowserController(dependencies.filesRepository, parentScope)
    val search = SearchController(dependencies.searchRepository, recentSearches, parentScope)
    val history = HistoryController(dependencies.historyRepository, historyEnabled, parentScope)
    val trash = TrashController(dependencies.trashRepository, parentScope)

    val settings = AccountSettingsController(dependencies.settingsRepository, parentScope)

    val appConfig = AndroidAppConfigController(dependencies.appConfigRepository, parentScope)
    private val filesRepository = dependencies.filesRepository
    val folderCounts = dependencies.folderCounts
    val subtitleLanguages = dependencies.subtitleLanguages
    private val filesItemResolver = dependencies.filesItemResolver
    private val watchedRepository = dependencies.watchedRepository
    private val streamUrls = dependencies.streamUrls
    private val writePlaybackPosition = dependencies.writePlaybackPosition
    private val writeAudioPosition: suspend (Long, Double) -> PlaybackRepositoryResult<Unit> = { fileId, seconds ->
        writePlaybackPosition(fileId, seconds).also { result ->
            val failure = (result as? PlaybackRepositoryResult.Failure)?.failure?.putioFailure
            if (failure?.isFeatureDisabled == true) resumeTurnedOffElsewhere()
        }
    }
    private val sessionJob = SupervisorJob(parentScope.coroutineContext[Job])
    private val scope = CoroutineScope(parentScope.coroutineContext + sessionJob)
    private val historyOpenChannel = Channel<TvExternalOpen>(Channel.BUFFERED)
    private val historyOpener = HistoryFileOpener(
        history.navigation,
        dependencies.filesItemResolver,
        { item, origin, target ->
            historyOpenChannel.send(openExternal(item, origin, playMedia = target == HistoryOpenTarget.File))
        },
        scope,
    )
    private val fileActionFailures = TvActionFailure()
    private val watchedJobs = mutableMapOf<FilesItemId, Job>()
    private val handledBrowserEdits = mutableSetOf<FilesRequestId>()
    private val itemChanges = TvItemChangeBus()
    private val playbackRepository = dependencies.playbackRepository { appConfig.state.value }
    private val mutablePlayback = MutableStateFlow<PlaybackController?>(null)
    private val mutablePlaybackInBackground = MutableStateFlow(false)
    private var attachedAudio: PlaybackController? = null
    private var playbackStart: FilesItem? = null
    private var continueSaved: Job? = null
    private var continueWatchingFollow: Job? = null
    private var playingFromHome = false
    val homeReturn = TvHomeReturn()

    internal val watchNextPlayback = TvWatchNextPlayback(watchNext, scope) {
        settings.state.value.loadedPlayedThreshold() ?: PlayedThreshold.DEFAULT
    }

    val trashUndo: TvTrashUndo = TvTrashUndo(
        dependencies.trashRepository,
        files,
        scope,
        onUndone = { itemChanges.publish(TvItemChange.Restored(it)) },
    )

    val trashUndoOffer = TvTrashUndoOffer(scope, trashUndo::undo)

    val homePins = PinnedItems(pins, dependencies.filesItemResolver, dependencies.folderCounts, scope)

    val searchFolderNames = SearchFolderNames(dependencies.filesItemResolver, search.state, scope)

    internal val positionSaved: (fileId: Long, seconds: Double) -> Unit = { fileId, seconds ->
        itemChanges.publish(TvItemChange.PositionSaved(FilesItemId(fileId), seconds))
    }

    val playbackReporting = TvPlaybackReporting(
        scope = scope,
        settings = settings.state,
        sessionCurrent = sessionCurrent,
        write = dependencies.writePlaybackPosition,
        onSaved = positionSaved,
        onFeatureDisabled = ::resumeTurnedOffElsewhere,
    )

    val filesFocusMemory: MutableMap<Long, Long> = mutableMapOf()

    val searchPickedRow = TvPickedRow()
    val historyPickedRow = TvPickedRow()

    val historyFiles = TvHistoryFiles(dependencies.filesItemResolver)

    val itemThumbnails = TvItemThumbnails(::originalStreamUrl)

    val filesEdits = TvFilesEdits(
        repository = filesRepository,
        scope = scope,
        changes = TvItemChanges(
            onUpdated = { itemChanges.publish(TvItemChange.Edited(it)) },
            onRemoved = { _, outcome ->
                itemChanges.publish(TvItemChange.Removed(outcome, byFiles = false))
                if (outcome.isConfirmedTrash) trashUndoOffer.offer(outcome)
            },
            onSessionRejected = fileActionFailures::report,
        ),
    )

    val recentSearchFailure = recentSearches.failure

    val historyOpens: Flow<TvExternalOpen> = historyOpenChannel.receiveAsFlow()

    val historyOpenFailure: StateFlow<PutioFailure?> = historyOpener.failure

    val fileActionFailure: StateFlow<PutioFailure?> = fileActionFailures.failure

    val links = TvLinkOpener(
        resolver = filesItemResolver,
        scope = scope,
        open = { item -> openExternal(item, FilesOpenOrigin.LINK) },
        onCardGone = watchNext::fileGone,
    )

    init {
        scope.launch {
            val threshold = settings.state.mapNotNull { it.loadedPlayedThreshold() }.first()
            watchNext.reconcile(filesItemResolver::resolveItem, threshold)
                ?.let(fileActionFailures::report)
        }
        itemChanges.listen(files::hear)
        itemChanges.listen(TvSearchChanges(search))
        itemChanges.listen(historyFiles::hear)
        itemChanges.listen(homePins::hear)
        itemChanges.listen(continueWatching::hear)
        itemChanges.listen { watchNext.hear(it, watchNextPlayback) }
        itemChanges.listen(trash::hear)
        scope.launch {
            files.state
                .map { state -> state.stack.flatMap { it.browserChanges() } }
                .distinctUntilChanged()
                .collect { edits ->
                    edits.filter { handledBrowserEdits.add(it.first) }
                        .forEach { (_, changes) -> changes.forEach(itemChanges::publish) }
                }
        }
        scope.launch {
            continueWatching.recheckAfterDeletes(filesItemResolver::resolveItem)?.let {
                fileActionFailures.report(it)
            }
        }
        scope.launch { settings.state.captureSavedSettings() }
        scope.launch { appConfig.state.captureSavedAppConfig() }
        scope.launch {
            settings.state.collect { state -> state.diagnosticsAllowed()?.let(PutioDiagnostics::update) }
        }
        if (accountId != null) {
            scope.launch { settings.state.productAnalyticsAnswers().collect { ProductAnalytics.update(accountId, it) } }
        }
        if (audio.attachOnInit) attachAudioHost()
    }

    private var audioHostAttached = false

    internal fun attachAudioHost() {
        if (audioHostAttached) return
        audioHostAttached = true
        val audioKey = audio.key ?: return
        TvBackgroundSessions.markAppForeground()
        scope.launch { settings.state.collect { audio.host.updateSettings(audioKey, it) } }
        val hosted = audio.host.reattach(
            TvAudioSessionAttachments(
                sessionKey = audioKey,
                settings = settings.state,
                onSaved = positionSaved,
                onAuthenticationRejected = playbackReporting::markAuthenticationRejected,
            ),
        )
        if (hosted != null) {
            attachedAudio = hosted.controller
            mutablePlayback.value = hosted.controller
            mutablePlaybackInBackground.value = hosted.inBackground
            playbackStart = hosted.startItem
            playingFromHome = hosted.playingFromHome
            watchNextPlayback.follow(hosted.controller)
            followContinuePlaying(hosted.controller)
        }
        scope.launch {
            audio.host.active.collect { currentHosted ->
                val audioController = attachedAudio
                if (currentHosted == null && audioController != null) {
                    attachedAudio = null
                    if (mutablePlayback.value === audioController) {
                        mutablePlayback.value = null
                        mutablePlaybackInBackground.value = false
                    }
                }
            }
        }
    }

    fun retryRecentSearches() = recentSearches.retry()

    val playback: StateFlow<PlaybackController?> = mutablePlayback.asStateFlow()

    val playbackInBackground: StateFlow<Boolean> = mutablePlaybackInBackground.asStateFlow()

    val findNextVideo: suspend (PlaybackTarget) -> PlaybackNextResult = playbackRepository::findNextVideo

    val findNeighbours: suspend (PlaybackTarget) -> PlaybackRepositoryResult<PlaybackNeighbours> =
        playbackRepository::findNeighbours

    fun play(item: FilesItem, start: TvPlayStart = TvPlayStart.Resume, method: StreamingMethod? = null) {
        startPlayback(item, start, fromHome = false, method)
    }

    fun openExternal(
        item: FilesItem,
        origin: FilesOpenOrigin,
        playMedia: Boolean = true,
    ): TvExternalOpen {
        return when {
            item.isPlayable && playMedia -> {
                startPlayback(item, TvPlayStart.Resume, fromHome = origin == FilesOpenOrigin.HOME)
                TvExternalOpen.PLAYING
            }
            !files.dispatch(FilesBrowserEvent.OpenExternalItem(item, origin)) -> TvExternalOpen.REFUSED
            else -> {
                if (!item.isFolder) item.parentId?.let { filesFocusMemory[it.value] = item.id.value }
                homeReturn.opened(item.id.takeIf { origin == FilesOpenOrigin.HOME })
                TvExternalOpen.IN_FILES
            }
        }
    }

    private fun startPlayback(
        item: FilesItem,
        start: TvPlayStart,
        fromHome: Boolean,
        method: StreamingMethod? = null,
    ) {
        val mediaType = PlaybackMediaType.fromFileType(item.type) ?: return
        if (!scope.isActive) return
        playingFromHome = fromHome
        val target = PlaybackTarget(
            item.id,
            item.name,
            mediaType,
            item.playback?.durationSeconds,
            item.screenshotUrl,
            method,
        )
        playbackReporting.startPlayback()
        mutablePlaybackInBackground.value = false
        playbackStart = item
        continueWatchingFollow?.cancel()
        continueSaved?.cancel()
        val authState = audio.authState
        if (mediaType == PlaybackMediaType.AUDIO && audio.key != null && authState != null) {
            val controller = audio.host.start(
                TvAudioStartRequest(
                    identity = TvAudioSessionIdentity(audio.key, authState, audio.application),
                    media = TvAudioMedia(target, item, fromHome, start.answer),
                    callbacks = TvAudioSessionCallbacks(
                        playbackRepository = playbackRepository,
                        settings = settings.state,
                        writePlaybackPosition = writeAudioPosition,
                        onSaved = positionSaved,
                        onAuthenticationRejected = playbackReporting::markAuthenticationRejected,
                    ),
                ),
            )
            attachedAudio = controller
            mutablePlayback.getAndUpdate { controller }?.let { previous ->
                if (previous !== controller) previous.close()
            }
            watchNextPlayback.follow(controller)
            followContinuePlaying(controller)
        } else {
            audio.host.stop()
            attachedAudio = null
            val controller = PlaybackController(target, playbackRepository, scope, analytics = true)
            mutablePlayback.getAndUpdate { controller }?.close()
            watchNextPlayback.follow(controller)
            followContinuePlaying(controller)
            continueSaved = scope.launch { controller.answerResumePrompts(item.id, start.answer) }
        }
    }

    private fun followContinuePlaying(controller: PlaybackController) {
        continueWatchingFollow?.cancel()
        continueWatchingFollow = scope.launch {
            controller.state.map { it.target }.distinctUntilChanged().collect { target ->
                val type = when (target.mediaType) {
                    PlaybackMediaType.VIDEO -> PutioFileType.VIDEO
                    PlaybackMediaType.AUDIO -> PutioFileType.AUDIO
                }
                continueWatching.opened(target.fileId, target.name, target.durationSeconds, type)
            }
        }
    }

    fun stopPlayback() {
        continueSaved?.cancel()
        watchNextPlayback.stopFollowing()
        continueWatchingFollow?.cancel()
        val stopped = mutablePlayback.value ?: return
        val shellShown = mutablePlaybackInBackground.value
        mutablePlaybackInBackground.value = false
        if (shellShown) {
            mutablePlayback.value = null
        } else {
            returnToShell(stopped)
        }
        attachedAudio = null
        if (audio.host.owns(stopped)) audio.host.stop() else stopped.close()
    }

    fun backgroundPlayback() {
        val playing = mutablePlayback.value ?: return
        if (mutablePlaybackInBackground.value) return
        mutablePlaybackInBackground.value = true
        if (audio.host.owns(playing)) audio.host.setBackground(true)
        returnToShell(playing, keepPlaying = true)
    }

    fun foregroundPlayback() {
        val playing = mutablePlayback.value ?: return
        mutablePlaybackInBackground.value = false
        if (audio.host.owns(playing)) audio.host.setBackground(false)
    }

    private fun returnToShell(playing: PlaybackController, keepPlaying: Boolean = false) {
        val last = playing.state.value.target.fileId
        if (playingFromHome) homeReturn.played(last)
        if (!keepPlaying) mutablePlayback.value = null
        val start = playbackStart
        val folder = start?.parentId
        if (folder != null && last != start.id) {
            filesFocusMemory[folder.value] = last.value
            files.dispatch(FilesBrowserEvent.RevealItem(folder, last))
        }
    }

    fun foregrounded() {
        scope.launch {
            continueWatching.reconcile(filesItemResolver::resolveItem, watchedRepository::markPlayed)
                ?.let(fileActionFailures::report)
        }
    }

    fun setWatched(item: FilesItem, watched: Boolean) {
        val seconds = if (watched) PLAYED_START_FROM_SECONDS else 0.0
        fileActionFailures.dismiss()
        watchedJobs.remove(item.id)?.cancel()
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val result = audio.host.supersede(item.id.value) {
                playbackReporting.supersede(item.id.value) {
                    if (watched) watchedRepository.markPlayed(item.id) else watchedRepository.clearPosition(item.id)
                }
            }
            if (!isActive || watchedJobs[item.id] !== coroutineContext[Job]) return@launch
            when (result) {
                is PutioResult.Success -> itemChanges.publish(TvItemChange.PositionSaved(item.id, seconds, item))
                is PutioResult.Failure -> {
                    if (result.failure.isFeatureDisabled) resumeTurnedOffElsewhere()
                    fileActionFailures.report(result.failure)
                }
            }
        }
        watchedJobs[item.id] = job
        job.invokeOnCompletion { if (watchedJobs[item.id] === job) watchedJobs.remove(item.id) }
        job.start()
    }

    suspend fun playableDetails(id: FilesItemId): PutioResult<FilesItem> = filesRepository.resolveItem(id)

    fun healPlayed(item: FilesItem) {
        if (settings.state.value.confirmedResumePlayback() == true) setWatched(item, watched = true)
    }

    private fun resumeTurnedOffElsewhere() {
        settings.dispatch(AccountSettingsEvent.ReloadRequested)
        continueWatching.clear()
    }

    suspend fun originalStreamUrl(id: FilesItemId): FilesStreamUrlResult =
        streamUrls.originalStreamUrl(id).also { result ->
            val failure = (result as? FilesStreamUrlResult.Failure)?.failure
            if (failure is PutioFailure.AuthenticationRequired) fileActionFailures.report(failure)
        }

    fun dismissFileActionFailure() = fileActionFailures.dismiss()

    fun dismissHistoryOpenFailure() = historyOpener.dismissFailure()

    internal fun closeOnSessionEnded() {
        audio.host.stop(cancelWrites = true)
        close()
    }

    internal fun close() {
        audio.host.detachCallbacks(positionSaved)
        val current = mutablePlayback.value
        if (current != null && audio.host.owns(current)) {
            continueSaved?.cancel()
            watchNextPlayback.stopFollowing()
            continueWatchingFollow?.cancel()
            attachedAudio = null
        } else {
            stopPlayback()
        }
        playbackReporting.close()
        scope.cancel()
        historyOpener.close()
        historyOpenChannel.close()
        links.close()
        searchFolderNames.close()
        search.close()
        recentSearches.close()
        pins.close()
        continueWatching.close()
        history.close()
        trash.close()
        appConfig.close()
        settings.close()
        files.close()
    }
}

internal data class TvSessionKey(
    val userId: Long,
    val sessionId: TvAuthSessionId,
)

internal class TvSessionViewModel(
    private val authState: StateFlow<TvAuthState>,
    private val buildContext: CoroutineContext = Dispatchers.Default,
    private val application: Context? = null,
    private val audioHost: TvAudioPlaybackHost = TvAudioPlaybackHost(),
) : ViewModel() {
    private val active = SessionScopedHolder<TvAuthState, TvSessionKey, TvSession>(
        authState = authState,
        keyOf = { it.sessionKey() },
        scope = viewModelScope,
        close = TvSession::close,
        onSessionEnded = TvSession::closeOnSessionEnded,
    )
    private val mutablePrepared = MutableStateFlow<TvSessionKey?>(null)
    private var preparing: TvSessionKey? = null

    val prepared: StateFlow<TvSessionKey?> = mutablePrepared.asStateFlow()

    fun prepare(
        account: TvAccount,
        sessionId: TvAuthSessionId,
        dependencies: TvSessionDependencies,
    ) {
        val key = TvSessionKey(account.userId, sessionId)
        if (preparing == key) return
        preparing = key
        viewModelScope.launch {
            val session = withContext(buildContext) { newSession(account, key, dependencies) }
            var adopted = false
            val held = active.valueFor(key) { session.also { adopted = true } }
            if (adopted) session.attachAudioHost() else session.close()
            if (held != null) mutablePrepared.value = key
        }
    }

    fun sessionFor(
        account: TvAccount,
        sessionId: TvAuthSessionId,
        dependencies: TvSessionDependencies,
    ): TvSession? {
        val key = TvSessionKey(account.userId, sessionId)
        var created = false
        val held = active.valueFor(key) { newSession(account, key, dependencies).also { created = true } }
        if (created) held?.attachAudioHost()
        return held
    }

    private fun newSession(account: TvAccount, key: TvSessionKey, dependencies: TvSessionDependencies) =
        TvSession(
            dependencies = dependencies,
            historyEnabled = account.historyEnabled,
            sessionCurrent = { authState.value.sessionKey() == key },
            parentScope = viewModelScope,
            watchNext = dependencies.watchNext(key.userId, key.sessionId),
            accountId = key.userId,
            audio = TvSessionAudio(audioHost, key, authState, application, attachOnInit = false),
        )

    override fun onCleared() {
        active.clear()
    }

    private fun TvAuthState.sessionKey(): TvSessionKey? =
        (this as? TvAuthState.SignedIn)?.let { TvSessionKey(it.account.userId, it.sessionId) }
}

internal enum class TvPlayStart(val answer: PlaybackEvent) {
    Resume(PlaybackEvent.Resume),

    StartOver(PlaybackEvent.Restart),
}

internal suspend fun PlaybackController.answerResumePrompts(opened: FilesItemId, answer: PlaybackEvent) {
    var movedOn = false
    state.collect { playing ->
        if (playing.target.fileId != opened) movedOn = true
        if (playing.content is PlaybackContent.AwaitingResume) {
            dispatch(if (movedOn) PlaybackEvent.Resume else answer)
        }
    }
}

internal fun TvSession.removeFromContinueWatching(entry: ContinueWatchingEntry) {
    continueWatching.removed(entry.fileId)
    watchNextPlayback.hidden(entry.fileId.value)
}

internal fun tvSessionViewModelFactory(authState: StateFlow<TvAuthState>): ViewModelProvider.Factory =
    viewModelFactory {
        initializer {
            val application = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]
            TvSessionViewModel(authState, application = application, audioHost = TvPlaybackService.audioHost)
        }
    }

internal class TvActionFailure {
    private val mutableFailure = MutableStateFlow<PutioFailure?>(null)
    val failure: StateFlow<PutioFailure?> = mutableFailure.asStateFlow()

    fun report(failure: PutioFailure) {
        mutableFailure.update { current -> if (current is PutioFailure.AuthenticationRequired) current else failure }
    }

    fun dismiss() {
        mutableFailure.update { it?.takeIf { failure -> failure is PutioFailure.AuthenticationRequired } }
    }
}

private fun FilesFolderState.browserChanges(): List<Pair<FilesRequestId, List<TvItemChange>>> = listOfNotNull(
    deleteOutcome?.takeIf { it.confirmedGone().isNotEmpty() }?.let {
        it.requestId to listOf(TvItemChange.Removed(it, byFiles = true))
    },
    renameCompletion?.let { it.requestId to listOf(TvItemChange.Renamed(it.intent.itemId, it.intent.name)) },
    moveOutcome?.takeIf { it.status == FilesMoveStatus.MOVED }?.let { move ->
        move.requestId to move.intent.itemIds.map { TvItemChange.Moved(it, move.intent.destinationId) }
    },
)

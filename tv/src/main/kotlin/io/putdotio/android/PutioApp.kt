package io.putdotio.android

import io.putdotio.android.files.PlayedThreshold
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.Lifecycle
import androidx.compose.runtime.CompositionLocalProvider
import io.putdotio.android.settings.savedPlayedThreshold
import io.putdotio.android.tv.files.TvPlayedRules
import io.putdotio.android.tv.files.LocalTvPlayedRules
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.ExperimentalTvMaterial3Api
import io.putdotio.android.design.PutioTvTheme
import io.putdotio.android.files.AppConfigPinnedFiles
import io.putdotio.android.files.DeviceContinueWatchingStore
import io.putdotio.android.files.FilesBrowserEvent
import io.putdotio.android.files.FilesBrowserState
import io.putdotio.android.files.FilesContent
import io.putdotio.android.files.FilesItem
import io.putdotio.android.files.FilesItemId
import io.putdotio.android.tv.TvPlayStart
import androidx.compose.runtime.rememberUpdatedState
import io.putdotio.android.files.FilesOpenOrigin
import io.putdotio.android.files.FilesStreamUrlResult
import io.putdotio.android.files.SdkFilesFolderCounts
import io.putdotio.android.files.SdkFilesRepository
import io.putdotio.android.files.SdkFilesStreamUrls
import io.putdotio.android.files.SdkFilesSubtitleLanguages
import io.putdotio.android.files.SdkFilesWatchedRepository
import io.putdotio.android.files.authoritativeSessionFailure
import io.putdotio.android.files.canStartOperation
import io.putdotio.android.history.HistoryEvent
import io.putdotio.android.history.HistoryState
import io.putdotio.android.history.SdkHistoryRepository
import io.putdotio.android.history.authoritativeSessionFailure
import io.putdotio.android.search.AppConfigRecentSearchStore
import io.putdotio.android.search.SdkSearchRepository
import io.putdotio.android.search.SearchFilter
import io.putdotio.android.search.SearchOutput
import io.putdotio.android.search.SearchState
import io.putdotio.android.search.authoritativeSessionFailure
import io.putdotio.android.playback.confirmedAutoplayNextVideo
import io.putdotio.android.playback.confirmedStreamingMethod
import io.putdotio.android.playback.nextEpisodeEnabled
import io.putdotio.android.playback.subtitleStartupPolicy
import io.putdotio.android.settings.AccountSettingsRepositoryResult
import io.putdotio.android.settings.AccountSettingsState
import io.putdotio.android.settings.AndroidAppConfigState
import io.putdotio.android.settings.SdkAccountSettingsRepository
import io.putdotio.android.settings.SdkAndroidAppConfigRepository
import io.putdotio.android.settings.StreamingMethod
import io.putdotio.android.settings.TunnelRouteOption
import io.putdotio.android.settings.authoritativeSessionFailure
import io.putdotio.android.files.FilesSort
import io.putdotio.android.settings.confirmedDefaultSort
import io.putdotio.android.settings.confirmedHistoryEnabled
import io.putdotio.android.settings.AccountSettingsEvent
import io.putdotio.android.settings.historyOpen
import io.putdotio.android.settings.historyTabShown
import io.putdotio.android.settings.confirmedResumePlayback
import io.putdotio.android.settings.confirmedTrashEnabled
import io.putdotio.android.tv.files.openInVlc
import io.putdotio.android.tv.files.tvMessageText
import androidx.compose.ui.platform.LocalContext
import io.putdotio.android.trash.TrashContent
import io.putdotio.android.trash.TrashState
import io.putdotio.android.playback.SdkPlaybackPositionRepository
import io.putdotio.android.playback.ConvertingPlaybackRepository
import io.putdotio.android.playback.DataStoreSwitchedToConvertedFiles
import io.putdotio.android.playback.MediaCodecDecoderInventory
import io.putdotio.android.playback.OriginalVideoPolicy
import io.putdotio.android.playback.playbackPreference
import io.putdotio.android.tv.player.TvMiniPlayer
import io.putdotio.android.tv.player.TvMiniPlayerState
import io.putdotio.android.tv.player.TvPlaybackLayer
import io.putdotio.android.tv.player.TvPlaybackRoute
import io.putdotio.android.tv.player.openPlaybackInVlc
import io.putdotio.android.tv.account.TvAccountScreen
import io.putdotio.android.tv.TvDestination
import io.putdotio.android.tv.returnDestination
import io.putdotio.android.tv.TvExternalOpen
import io.putdotio.android.tv.TvLaunchRequest
import io.putdotio.android.tv.TvLaunchRequests
import io.putdotio.android.tv.TvConnectivity
import io.putdotio.android.tv.TvLinkRoute
import io.putdotio.android.tv.TvOfflineScreen
import io.putdotio.android.tv.TvSession
import io.putdotio.android.tv.TvUndoFailure
import io.putdotio.android.tv.TvBrief
import io.putdotio.android.tv.TvSessionDependencies
import io.putdotio.android.tv.TvSessionKey
import io.putdotio.android.tv.TvSessionViewModel
import io.putdotio.android.tv.TvShell
import io.putdotio.android.tv.TvStartupScreen
import io.putdotio.android.tv.auth.TvAccount
import io.putdotio.android.tv.auth.TvAuthRuntime
import io.putdotio.android.tv.auth.TvAuthState
import io.putdotio.android.tv.auth.TvLinkPhase
import io.putdotio.android.tv.auth.TvSessionValidationSource
import io.putdotio.android.design.Moonrise
import io.putdotio.android.design.MoonriseIdentity
import io.putdotio.android.design.MoonrisePlayback
import io.putdotio.android.design.rememberMoonrise
import io.putdotio.android.tv.files.TvFilesDetailSources
import io.putdotio.android.tv.files.TvFilesScreen
import io.putdotio.android.tv.history.TvHistoryEditing
import io.putdotio.android.tv.history.TvHistoryItemActions
import io.putdotio.android.tv.history.TvHistoryScreen
import io.putdotio.android.tv.account.TvShowHome
import io.putdotio.android.tv.home.TvDeviceShowHomeStore
import io.putdotio.android.tv.home.TvHomeActions
import io.putdotio.android.tv.home.TvHomeScreen
import io.putdotio.android.tv.rememberTvConnectivity
import io.putdotio.android.tv.removeFromContinueWatching
import io.putdotio.android.tv.retryFailedLoadsOnReturn
import io.putdotio.android.tv.trash.TvTrashScreen
import io.putdotio.android.trash.SdkTrashRepository
import io.putdotio.android.trash.TrashEvent
import io.putdotio.android.tv.search.TvRecentSearchActions
import io.putdotio.android.tv.search.TvSearchActions
import io.putdotio.android.tv.search.TvSearchScreen
import io.putdotio.android.tv.search.TvSearchDetail
import io.putdotio.android.tv.search.TvSearchItemActions
import io.putdotio.android.tv.search.TvSearchResultActions
import io.putdotio.android.tv.files.TvFilesActionContext
import io.putdotio.android.tv.files.TvFilesActionHandlers
import io.putdotio.android.tv.files.tvActions
import io.putdotio.android.tv.tvSessionViewModelFactory
import io.putdotio.sdk.files.PutioFileType
import kotlinx.coroutines.launch
import io.putdotio.android.settings.putioFailure

@Composable
private fun rememberTvIntro(state: TvAuthState, requests: TvLaunchRequests): MoonrisePlayback? {
    val request by requests.pending.collectAsStateWithLifecycle()
    val restoring = state == TvAuthState.Initializing || state == TvAuthState.RestoringSession ||
        (state as? TvAuthState.ValidatingSession)?.source == TvSessionValidationSource.RESTORE
    val ready = when (state) {
        is TvAuthState.SignedIn -> true
        is TvAuthState.Linking -> !state.sessionExpired && state.phase !is TvLinkPhase.Stopped
        else -> false
    }
    return rememberMoonrise(restoring, request != null || (!restoring && !ready))
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun PutioApp(runtime: TvAuthRuntime, launchRequests: TvLaunchRequests) {
    val authController = runtime.authController
    val sessionViewModel: TvSessionViewModel = viewModel(factory = tvSessionViewModelFactory(authController.state))
    val authState by authController.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    LaunchedEffect(authController) {
        authController.state.collect { if (it == TvAuthState.Initializing) authController.restoreSession() }
    }

    val intro = rememberTvIntro(authState, launchRequests)
    PutioTvTheme {
        if (intro != null) {
            Moonrise(
                MoonriseIdentity.valueOf(BuildConfig.ARTWORK), stringResource(R.string.tv_session_checking),
                television = true, playback = intro,
            )
            return@PutioTvTheme
        }
        when (val state = authState) {
            TvAuthState.Initializing, TvAuthState.RestoringSession, is TvAuthState.ValidatingSession ->
                TvStartupScreen(stringResource(R.string.tv_session_checking))
            TvAuthState.SigningOut -> TvStartupScreen(stringResource(R.string.tv_session_signing_out))
            is TvAuthState.ValidationUnavailable ->
                TvOfflineScreen(onTryNow = { scope.launch { authController.retryValidation() } })
            is TvAuthState.Linking ->
                TvLinkRoute(
                    linking = state,
                    onRequestNewCode = { scope.launch { authController.requestNewCode() } },
                    onTryAgain = { scope.launch { authController.retryValidation() } },
                )
            is TvAuthState.SignedIn ->
                TvSignedInApp(
                    signedIn = state,
                    runtime = runtime,
                    sessionViewModel = sessionViewModel,
                    launchRequests = launchRequests,
                    onSignOut = { scope.launch { authController.logout() } },
                    onSessionRejected = { authController.rejectAuthoritativeSession(state.sessionId) },
                )
        }
    }
}

@Composable
private fun TvSignedInApp(
    signedIn: TvAuthState.SignedIn,
    runtime: TvAuthRuntime,
    sessionViewModel: TvSessionViewModel,
    launchRequests: TvLaunchRequests,
    onSignOut: () -> Unit,
    onSessionRejected: suspend () -> Unit,
) {
    val appContext = LocalContext.current.applicationContext
    val dependencies = remember(runtime.putioClient, appContext) {
        val filesRepository = SdkFilesRepository(runtime.putioClient)
        TvSessionDependencies(
            filesRepository = filesRepository,
            searchRepository = SdkSearchRepository(runtime.putioClient),
            historyRepository = SdkHistoryRepository(runtime.putioClient),
            trashRepository = SdkTrashRepository(runtime.putioClient),
            settingsRepository = SdkAccountSettingsRepository(runtime.putioClient),
            appConfigRepository = SdkAndroidAppConfigRepository(runtime.putioClient),
            watchedRepository = SdkFilesWatchedRepository(runtime.putioClient),
            streamUrls = SdkFilesStreamUrls(runtime.putioClient),
            filesItemResolver = filesRepository,
            recentSearchStore = { scope -> AppConfigRecentSearchStore(runtime.putioClient, scope) },
            playbackRepository = { appConfig ->
                ConvertingPlaybackRepository(
                    runtime.putioClient,
                    playbackPreference = { appConfig().playbackPreference() },
                    originalVideoPolicy = { OriginalVideoPolicy.valueOf(BuildConfig.PUTIO_ORIGINAL_VIDEO) },
                    decoders = MediaCodecDecoderInventory(appContext),
                    switchedToConverted = DataStoreSwitchedToConvertedFiles.get(appContext),
                )
            },
            writePlaybackPosition = SdkPlaybackPositionRepository(runtime.putioClient)::write,
            watchNext = runtime.watchNext::recorder,
            folderCounts = SdkFilesFolderCounts(runtime.putioClient),
            subtitleLanguages = SdkFilesSubtitleLanguages(runtime.putioClient),
            pinnedFiles = { scope -> AppConfigPinnedFiles(runtime.putioClient, scope) },
            continueWatchingStore = { userId -> DeviceContinueWatchingStore(appContext, userId) },
            showHomeStore = { userId -> TvDeviceShowHomeStore(appContext, userId) },
        )
    }
    val pendingLaunch by launchRequests.pending.collectAsStateWithLifecycle()
    LaunchedEffect(sessionViewModel, signedIn.account, signedIn.sessionId, dependencies) {
        sessionViewModel.prepare(signedIn.account, signedIn.sessionId, dependencies)
    }
    val prepared by sessionViewModel.prepared.collectAsStateWithLifecycle()
    val session = sessionViewModel
        .takeIf { prepared == TvSessionKey(signedIn.account.userId, signedIn.sessionId) }
        ?.sessionFor(signedIn.account, signedIn.sessionId, dependencies)
    if (session == null) {
        TvStartupScreen(stringResource(R.string.tv_session_checking))
        return
    }
    TvSessionShell(
        session = session,
        account = signedIn.account,
        sessionKey = signedIn.account.userId to signedIn.sessionId.value,
        onSignOut = onSignOut,
        onSessionRejected = onSessionRejected,
        loadTunnelRoutes = dependencies.settingsRepository::loadTunnelRoutes,
        pendingLaunch = pendingLaunch,
        onLaunchHandled = launchRequests::acknowledge,
    )
}

@Composable
internal fun TvSessionShell(
    session: TvSession,
    account: TvAccount,
    sessionKey: Any,
    onSignOut: () -> Unit,
    onSessionRejected: suspend () -> Unit,
    loadTunnelRoutes: suspend () -> AccountSettingsRepositoryResult<List<TunnelRouteOption>>,
    pendingLaunch: TvLaunchRequest? = null,
    onLaunchHandled: (TvLaunchRequest) -> Unit = {},
    connectivity: TvConnectivity = rememberTvConnectivity(),
) {
    val settingsState by session.settings.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(session, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { session.foregrounded() }
    }
    CompositionLocalProvider(
        LocalTvPlayedRules provides TvPlayedRules(
            threshold = settingsState.savedPlayedThreshold() ?: PlayedThreshold.DEFAULT,
            canMarkPlayed = account.inactiveNotice == null,
        ),
    ) {
        TvSessionShellContent(
            session = session,
            account = account,
            sessionKey = sessionKey,
            onSignOut = onSignOut,
            onSessionRejected = onSessionRejected,
            loadTunnelRoutes = loadTunnelRoutes,
            pendingLaunch = pendingLaunch,
            onLaunchHandled = onLaunchHandled,
            connectivity = connectivity,
        )
    }
}

@Composable
private fun TvSessionShellContent(
    session: TvSession,
    account: TvAccount,
    sessionKey: Any,
    onSignOut: () -> Unit,
    onSessionRejected: suspend () -> Unit,
    loadTunnelRoutes: suspend () -> AccountSettingsRepositoryResult<List<TunnelRouteOption>>,
    pendingLaunch: TvLaunchRequest? = null,
    onLaunchHandled: (TvLaunchRequest) -> Unit = {},
    connectivity: TvConnectivity = rememberTvConnectivity(),
) {
    val online by connectivity.online.collectAsStateWithLifecycle()
    LaunchedEffect(session, connectivity) { session.retryFailedLoadsOnReturn(connectivity.online) }
    val filesState by session.files.state.collectAsStateWithLifecycle()
    val searchState by session.search.state.collectAsStateWithLifecycle()
    val searchFolderNamesRejected by session.searchFolderNames.authenticationFailure.collectAsStateWithLifecycle()
    val historyState by session.history.state.collectAsStateWithLifecycle()
    val recentSearchFailure by session.recentSearchFailure.collectAsStateWithLifecycle()
    val historyOpenFailure by session.historyOpenFailure.collectAsStateWithLifecycle()
    val linkOpenFailure by session.links.failure.collectAsStateWithLifecycle()
    val fileActionFailure by session.fileActionFailure.collectAsStateWithLifecycle()
    val trashState by session.trash.state.collectAsStateWithLifecycle()
    val settingsState by session.settings.state.collectAsStateWithLifecycle()
    val appConfigState by session.appConfig.state.collectAsStateWithLifecycle()
    val positionWriteRejected by session.playbackReporting.authenticationRejected.collectAsStateWithLifecycle()
    val continueWatching by session.continueWatching.entries.collectAsStateWithLifecycle()
    val pinnedRow by session.homePins.row.collectAsStateWithLifecycle()
    val pinsFailure by session.pins.failure.collectAsStateWithLifecycle()
    val pinRejected by session.homePins.rejected.collectAsStateWithLifecycle()
    val undoFailure by session.trashUndo.failure.collectAsStateWithLifecycle()
    val showHome by session.showHome.shown.collectAsStateWithLifecycle()
    val homeReturn by session.homeReturn.file.collectAsStateWithLifecycle()
    var tunnelRoutesRejected by remember(session) { mutableStateOf(false) }
    val controllerRejected = listOf(
        filesState.authoritativeSessionFailure(),
        trashState.authenticationFailure,
        settingsState.authoritativeSessionFailure(),
        appConfigState.authoritativeSessionFailure(),
        searchState.authoritativeSessionFailure(),
        historyState.authoritativeSessionFailure(),
    ).any { it != null }
    val sideActionRejected =
        listOf(
            recentSearchFailure,
            fileActionFailure,
            historyOpenFailure,
            linkOpenFailure,
            pinsFailure,
            pinRejected,
            undoFailure?.failure,
            searchFolderNamesRejected,
        ).any { it is PutioFailure.AuthenticationRequired }
    val sessionRejected = controllerRejected || tunnelRoutesRejected || positionWriteRejected || sideActionRejected
    LaunchedEffect(sessionRejected) { if (sessionRejected) onSessionRejected() }
    val confirmedHistoryEnabled = settingsState.confirmedHistoryEnabled()
    LaunchedEffect(session, confirmedHistoryEnabled) {
        confirmedHistoryEnabled?.let { session.history.dispatch(HistoryEvent.SetEnabled(it)) }
    }

    var requestedDestination by remember(session) { mutableStateOf<TvDestination?>(null) }
    var openRejected by remember(session) { mutableStateOf(false) }
    var historyOpenRejected by remember(session) { mutableStateOf(false) }
    var searchLaunches by remember(session) { mutableIntStateOf(0) }
    val searchPlayStart = remember(session) { TvSearchPlayStart() }
    val openExternal: (FilesItem, FilesOpenOrigin) -> Boolean = { item, origin ->
        session.openPick(item, origin, onInFiles = { requestedDestination = TvDestination.Files })
    }
    LaunchedEffect(session) {
        session.search.outputs.collect { output ->
            when (output) {
                is SearchOutput.OpenResult -> {
                    val play = searchPlayStart.take(output.item)
                    if (play != null) {
                        openRejected = false
                        play(output.item)
                    } else {
                        openRejected = !openExternal(output.item, FilesOpenOrigin.SEARCH)
                    }
                }
            }
        }
    }
    LaunchedEffect(session) {
        session.historyOpens.collect { opened ->
            historyOpenRejected = opened == TvExternalOpen.REFUSED
            if (opened == TvExternalOpen.IN_FILES) requestedDestination = TvDestination.Files
        }
    }
    val linkNotice = rememberTvLaunchHandling(
        session = session,
        pendingLaunch = pendingLaunch,
        onLaunchHandled = onLaunchHandled,
        linkOpenFailure = linkOpenFailure,
        onDestination = { requestedDestination = it },
        onSearchLaunched = {
            openRejected = false
            searchLaunches++
        },
    )
    InvalidateFilesOnRestore(session, trashState)
    val accountDefaultSort = rememberAccountDefaultSort(session, settingsState)
    val playback by session.playback.collectAsStateWithLifecycle()
    val playbackInBackground by session.playbackInBackground.collectAsStateWithLifecycle()
    val miniPlayer = remember(session) { TvMiniPlayerState() }
    val miniPlayerFocus = remember { FocusRequester() }
    val context = LocalContext.current

    TvPlaybackLayer(
        playing = playback != null,
        background = playbackInBackground,
        player = {
            playback?.let { controller ->
                TvPlaybackRoute(
                    controller = controller,
                    onExit = session::stopPlayback,
                    onSessionRejected = onSessionRejected,
                    reporter = session.playbackReporting,
                    subtitleStartupPolicy = settingsState.subtitleStartupPolicy(),
                    autoplayNextVideo = appConfigState.confirmedAutoplayNextVideo(),
                    findNextEpisode = session.findNextVideo.takeIf { settingsState.nextEpisodeEnabled() },
                    findUpNext = session.findNeighbours,
                    openInVlc = { target ->
                        session.originalStreamUrl(target.fileId).openPlaybackInVlc(context, target)
                    },
                    background = playbackInBackground,
                    onBackground = session::backgroundPlayback,
                    onForeground = session::foregroundPlayback,
                    miniPlayer = miniPlayer,
                )
            }
        },
    ) {
        TvShell(
            account = account,
            onSignOut = onSignOut,
            showHome = showHome,
            showHistory = settingsState.historyTabShown(),
            focusHomePane = homeReturn != null,
            offline = !online,
            trailingFocus = miniPlayer.returnFocusRequester(playback, playbackInBackground, miniPlayerFocus),
            onTrailingFocusHandled = miniPlayer::returnFocusHandled,
            trailing = {
                TvMiniPlayer(
                    playback = playback.takeIf { playbackInBackground },
                    state = miniPlayer,
                    onOpen = session::foregroundPlayback,
                    openFocus = miniPlayerFocus,
                )
            },
            homePane = { paneFocus ->
                val pinFailure by session.pins.editFailure.collectAsStateWithLifecycle()
                TvHomeScreen(
                    continueWatching = continueWatching,
                    pinned = pinnedRow,
                    actions = remember(session) {
                        TvHomeActions(
                            onResume = { entry ->
                                session.openExternal(entry.toFilesItem(), FilesOpenOrigin.HOME)
                            },
                            onOpen = { item ->
                                session.openPick(item, FilesOpenOrigin.HOME) {
                                    requestedDestination = TvDestination.Files
                                }
                            },
                            onBrowseFiles = { requestedDestination = TvDestination.Files },
                            onRetryPinned = session.homePins::retry,
                            onUnpin = { item -> session.pins.unpin(item.id) },
                            onRemoveFromContinueWatching = session::removeFromContinueWatching,
                        )
                    },
                    paneFocus = paneFocus,
                    onShown = session.homePins::refresh,
                    returnTo = homeReturn,
                    onReturned = session.homeReturn::handled,
                    pinFailure = pinFailure,
                    onDismissPinFailure = session.pins::dismissEditFailure,
                )
            },
            requestedDestination = requestedDestination,
            onDestinationRequestHandled = { requestedDestination = null },
            onFilesBack = if (filesState.canNavigateBack) {
                {
                    val returnTo = filesState.current.openedFrom.returnDestination()
                    if (session.files.dispatch(FilesBrowserEvent.NavigateBack) && returnTo != null) {
                        if (returnTo == TvDestination.Home) session.homeReturn.leftFiles()
                        requestedDestination = returnTo
                    }
                }
            } else {
                null
            },
            filesPane = { paneFocus ->
                TvFilesPane(
                    session = session,
                    filesState = filesState,
                    settingsState = settingsState,
                    playbackMethod = appConfigState.confirmedStreamingMethod(),
                    accountDefaultSort = accountDefaultSort,
                    fileActionFailure = fileActionFailure,
                    undoFailure = undoFailure,
                    linkNotice = linkNotice,
                    sessionKey = sessionKey,
                    paneFocus = paneFocus,
                    onSessionRejected = onSessionRejected,
                )
            },
            searchPane = { paneFocus ->
                TvSearchPane(
                    session = session,
                    searchState = searchState,
                    settingsState = settingsState,
                    playbackMethod = appConfigState.confirmedStreamingMethod(),
                    openRejected = openRejected,
                    recentSearchFailure = recentSearchFailure,
                    fileActionFailure = fileActionFailure,
                    onQueryEdited = { openRejected = false },
                    playStart = searchPlayStart,
                    sessionKey = sessionKey to searchLaunches,
                    paneFocus = paneFocus,
                    onSessionRejected = onSessionRejected,
                )
            },
            historyPane = { paneFocus ->
                TvHistoryPane(
                    session = session,
                    settingsState = settingsState,
                    historyState = historyState,
                    openRejected = historyOpenRejected,
                    openFailure = historyOpenFailure,
                    onClearOpenRejection = { historyOpenRejected = false },
                    onSessionRejected = onSessionRejected,
                    sessionKey = sessionKey,
                    paneFocus = paneFocus,
                )
            },
            accountPane = { paneFocus ->
                TvAccountPane(
                    session = session,
                    account = account,
                    settingsState = settingsState,
                    appConfigState = appConfigState,
                    trashState = trashState,
                    showHome = showHome,
                    onSignOut = onSignOut,
                    loadTunnelRoutes = loadTunnelRoutes,
                    onTunnelRoutesRejected = { tunnelRoutesRejected = true },
                    sessionKey = sessionKey,
                    paneFocus = paneFocus,
                )
            },
        )
    }
}

@Composable
private fun InvalidateFilesOnRestore(session: TvSession, trashState: TrashState) {
    LaunchedEffect(session, trashState.restoredVersion) {
        trashState.lastRestoredItem?.let {
            session.homePins.trashRestored()
            session.files.dispatch(FilesBrowserEvent.InvalidateRestoredItem(it))
        }
    }
    LaunchedEffect(session, trashState.bulkRestoreVersion) {
        if (trashState.bulkRestoreVersion > 0L) {
            session.homePins.trashRestored()
            session.files.dispatch(FilesBrowserEvent.InvalidateAllFolders)
        }
    }
}

@Composable
private fun rememberAccountDefaultSort(session: TvSession, settingsState: AccountSettingsState): FilesSort? {
    val confirmed = settingsState.confirmedDefaultSort()
    var known by remember(session) { mutableStateOf(confirmed) }
    LaunchedEffect(session, confirmed) {
        if (confirmed == null) return@LaunchedEffect
        if (known != null && known != confirmed) session.files.dispatch(FilesBrowserEvent.InvalidateSortOrder)
        known = confirmed
    }
    return (confirmed ?: known)?.sort
}

private fun TvSession.openPick(item: FilesItem, origin: FilesOpenOrigin, onInFiles: () -> Unit): Boolean =
    when (openExternal(item, origin)) {
        TvExternalOpen.PLAYING -> true
        TvExternalOpen.IN_FILES -> {
            onInFiles()
            true
        }
        TvExternalOpen.REFUSED -> false
    }

@Composable
private fun TvFilesPane(
    session: TvSession,
    filesState: FilesBrowserState,
    settingsState: AccountSettingsState,
    playbackMethod: StreamingMethod,
    accountDefaultSort: FilesSort?,
    fileActionFailure: PutioFailure?,
    undoFailure: TvUndoFailure?,
    linkNotice: TvLinkNotice,
    sessionKey: Any,
    paneFocus: FocusRequester,
    onSessionRejected: suspend () -> Unit,
) {
    val current = filesState.current
    LaunchedEffect(
        session,
        current.folder.id,
        current.needsReload,
        current.operation,
        current.content is FilesContent.Loading,
    ) {
        if (current.needsReload &&
            current.operation.canStartOperation &&
            current.content !is FilesContent.Loading
        ) {
            session.files.dispatch(FilesBrowserEvent.ReloadIfStale)
        }
    }
    val context = LocalContext.current
    val streamScope = rememberCoroutineScope()
    var filesNotice by remember(session) { mutableStateOf<Int?>(null) }
    var streamFailure by remember(session) { mutableStateOf<PutioFailure?>(null) }
    val pins by session.pins.pins.collectAsStateWithLifecycle()
    val pinFailure by session.pins.editFailure.collectAsStateWithLifecycle()
    TvFilesScreen(
        state = filesState,
        onEvent = session.files::dispatch,
        onPlayMedia = { session.play(it) },
        onPlay = session::play,
        playbackMethod = playbackMethod,
        onPlayWith = { item, method -> session.play(item, method = method) },
        modifier = Modifier.focusRequester(paneFocus),
        sessionKey = sessionKey,
        focusMemory = session.filesFocusMemory,
        confirmedTrashEnabled = settingsState.confirmedTrashEnabled(),
        watchedToggleEnabled = settingsState.confirmedResumePlayback() == true,
        resumePlayback = settingsState.confirmedResumePlayback() != false,
        detailSources = remember(session) {
            TvFilesDetailSources(
                session.folderCounts,
                session.subtitleLanguages,
                onSessionRejected,
                session.itemThumbnails,
                details = session::playableDetails,
                heal = session::healPlayed,
            )
        },
        viewerUrl = session::originalStreamUrl,
        accountDefaultSort = accountDefaultSort,
        edits = session.filesEdits,
        onAuthenticationRequired = onSessionRejected,
        onOpenInVlc = { item ->
            streamScope.launch {
                val stream = session.originalStreamUrl(item.id)
                filesNotice = stream.openInVlc(context, item.name, audio = item.type == PutioFileType.AUDIO) { null }
                streamFailure = (stream as? FilesStreamUrlResult.Failure)?.failure
                    ?.takeUnless { it is PutioFailure.AuthenticationRequired }
            }
        },
        onSetWatched = session::setWatched,
        pinnedIds = pins,
        onSetPinned = { item, pinned -> if (pinned) session.pins.pin(item.id) else session.pins.unpin(item.id) },
        trashUndo = session.trashUndoOffer,
        notice = linkNotice.text() ?: undoFailureText(undoFailure),
        onDismissNotice = {
            if (linkNotice.shown) linkNotice.onDismiss() else session.trashUndo.dismissFailure()
        },
        brief = filesBrief(filesNotice, streamFailure, pinFailure, fileActionFailure) {
            when {
                filesNotice != null -> filesNotice = null
                streamFailure != null -> streamFailure = null
                pinFailure.shown() -> session.pins.dismissEditFailure()
                else -> session.dismissFileActionFailure()
            }
        },
    )
}

@Composable
private fun rememberTvLaunchHandling(
    session: TvSession,
    pendingLaunch: TvLaunchRequest?,
    onLaunchHandled: (TvLaunchRequest) -> Unit,
    linkOpenFailure: PutioFailure?,
    onDestination: (TvDestination) -> Unit,
    onSearchLaunched: () -> Unit,
): TvLinkNotice {
    var rejected by remember(session) { mutableStateOf(false) }
    LaunchedEffect(session) {
        session.links.opens.collect { opened ->
            rejected = opened == TvExternalOpen.REFUSED
            if (opened != TvExternalOpen.PLAYING) {
                session.stopPlayback()
                onDestination(TvDestination.Files)
            }
        }
    }
    LaunchedEffect(session, pendingLaunch) {
        val request = pendingLaunch ?: return@LaunchedEffect
        when (request) {
            is TvLaunchRequest.OpenFile -> {
                rejected = false
                session.links.dismissFailure()
                session.links.open(request.id, request.continueWatching)
            }
            is TvLaunchRequest.Search -> {
                rejected = false
                session.links.cancel()
                session.stopPlayback()
                onSearchLaunched()
                session.search.updateQuery("")
                session.search.filter = SearchFilter.All
                session.search.updateQuery(request.term.value)
                session.search.submit()
                onDestination(TvDestination.Search)
            }
        }
        onLaunchHandled(request)
    }
    LaunchedEffect(linkOpenFailure) {
        if (linkOpenFailure != null) {
            session.stopPlayback()
            onDestination(TvDestination.Files)
        }
    }
    return TvLinkNotice(
        rejected = rejected,
        failure = linkOpenFailure,
        onDismiss = {
            rejected = false
            session.links.dismissFailure()
        },
    )
}

private class TvLinkNotice(
    rejected: Boolean,
    failure: PutioFailure?,
    val onDismiss: () -> Unit,
) {
    private val shownFailure: FilesFailure? = when {
        rejected -> FilesFailure.NavigationBlocked
        else -> failure?.takeUnless { it is PutioFailure.AuthenticationRequired }
    }
    val shown: Boolean get() = shownFailure != null

    @Composable
    fun text(): String? = shownFailure?.let { stringResource(R.string.tv_link_open_error, it.tvMessageText()) }
}

private fun TvUndoFailure?.shown(): Boolean = this != null && failure !is PutioFailure.AuthenticationRequired

internal fun PutioFailure?.shown(): Boolean = this != null && this !is PutioFailure.AuthenticationRequired

@Composable
private fun undoFailureText(undoFailure: TvUndoFailure?): String? =
    undoFailure?.takeIf { it.shown() }
        ?.let { stringResource(R.string.tv_files_undo_failed, it.itemName, it.failure.tvMessageText()) }

@Composable
private fun filesBrief(
    vlcNotice: Int?,
    streamFailure: PutioFailure?,
    pinFailure: PutioFailure?,
    fileActionFailure: PutioFailure?,
    onShown: () -> Unit,
): TvBrief? {
    val text = vlcNotice?.let { stringResource(it) }
        ?: streamFailure?.let { stringResource(R.string.tv_files_stream_error, it.tvMessageText()) }
        ?: pinFailure?.takeIf { it.shown() }?.let { stringResource(R.string.tv_files_pin_error, it.tvMessageText()) }
        ?: fileActionFailure?.takeIf { it.shown() }
            ?.let { stringResource(R.string.tv_files_played_error, it.tvMessageText()) }
    return text?.let { TvBrief(it, onShown) }
}

@Composable
private fun TvSearchPane(
    session: TvSession,
    searchState: SearchState,
    settingsState: AccountSettingsState,
    playbackMethod: StreamingMethod,
    openRejected: Boolean,
    recentSearchFailure: PutioFailure?,
    fileActionFailure: PutioFailure?,
    onQueryEdited: () -> Unit,
    playStart: TvSearchPlayStart,
    sessionKey: Any,
    paneFocus: FocusRequester,
    onSessionRejected: suspend () -> Unit,
) {
    val context = LocalContext.current
    val streamScope = rememberCoroutineScope()
    var vlcNotice by remember(session) { mutableStateOf<Int?>(null) }
    var streamFailure by remember(session) { mutableStateOf<PutioFailure?>(null) }
    val folderNames by session.searchFolderNames.names.collectAsStateWithLifecycle()
    val pins by session.pins.pins.collectAsStateWithLifecycle()
    val pinFailure by session.pins.editFailure.collectAsStateWithLifecycle()
    val resumePlayback = settingsState.confirmedResumePlayback() != false
    val actionContext = TvFilesActionContext(
        watchedToggleEnabled = settingsState.confirmedResumePlayback() == true,
        trashEnabled = settingsState.confirmedTrashEnabled(),
        canDelete = true,
        resumePlayback = resumePlayback,
        playbackMethod = playbackMethod,
        canRename = true,
        canMove = true,
        played = LocalTvPlayedRules.current,
    )
    val currentPins by rememberUpdatedState(pins)
    val currentContext by rememberUpdatedState(actionContext)
    TvSearchScreen(
        state = searchState,
        actions = remember(session) { tvSearchActions(session, onQueryEdited = onQueryEdited) },
        results = remember(session, actionContext.trashEnabled) {
            TvSearchResultActions(
                onFilter = { session.search.filter = it },
                onPlay = { item, start -> playStart.open(session, item, start) },
                itemActions = TvSearchItemActions(
                    actionsOf = { item ->
                        item.tvActions(currentContext.copy(pinned = currentPins?.let { item.id in it }))
                    },
                    handlers = TvFilesActionHandlers(
                        onPlay = { item, start -> playStart.open(session, item, start) },
                        onPlayWith = { item, method ->
                            playStart.open(session, item) { session.play(it, method = method) }
                        },
                        onOpenInVlc = { item ->
                            playStart.open(session, item) { picked ->
                                streamScope.launch {
                                    val stream = session.originalStreamUrl(picked.id)
                                    vlcNotice = stream.openInVlc(
                                        context,
                                        picked.name,
                                        audio = picked.type == PutioFileType.AUDIO,
                                    ) { null }
                                    streamFailure = (stream as? FilesStreamUrlResult.Failure)?.failure
                                        ?.takeUnless { it is PutioFailure.AuthenticationRequired }
                                }
                            }
                        },
                        onSetWatched = session::setWatched,
                        onSetPinned = { item, pinned ->
                            if (pinned) session.pins.pin(item.id) else session.pins.unpin(item.id)
                        },
                    ),
                    edits = session.filesEdits,
                    trashEnabled = actionContext.trashEnabled,
                    trashUndo = session.trashUndoOffer,
                    onAuthenticationRequired = onSessionRejected,
                ),
            )
        },
        notice = when {
            openRejected -> FilesFailure.NavigationBlocked
            else -> recentSearchFailure?.takeUnless { it is PutioFailure.AuthenticationRequired }
        },
        modifier = Modifier.focusRequester(paneFocus),
        sessionKey = sessionKey,
        pickedRow = session.searchPickedRow,
        detail = TvSearchDetail(
            folderNames = folderNames,
            sources = remember(session) {
                TvFilesDetailSources(
                    session.folderCounts,
                    session.subtitleLanguages,
                    onSessionRejected,
                    session.itemThumbnails,
                    details = session::playableDetails,
                    heal = session::healPlayed,
                )
            },
            resumePlayback = resumePlayback,
            viewerUrl = session::originalStreamUrl,
        ),
        brief = filesBrief(vlcNotice, streamFailure, pinFailure, fileActionFailure) {
            when {
                vlcNotice != null -> vlcNotice = null
                streamFailure != null -> streamFailure = null
                pinFailure.shown() -> session.pins.dismissEditFailure()
                else -> session.dismissFileActionFailure()
            }
        },
    )
}

internal class TvSearchPlayStart {
    private var pending: Pair<FilesItemId, (FilesItem) -> Unit>? = null

    fun open(session: TvSession, item: FilesItem, start: TvPlayStart) {
        open(session, item) { session.play(it, start) }
    }

    fun open(session: TvSession, item: FilesItem, play: (FilesItem) -> Unit) {
        pending = item.id to play
        if (!session.search.openResult(item.id)) {
            pending = null
            play(item)
        }
    }

    fun take(item: FilesItem): ((FilesItem) -> Unit)? {
        val play = pending?.takeIf { it.first == item.id && item.isPlayable }?.second
        pending = null
        return play
    }
}

@Composable
private fun TvHistoryPane(
    session: TvSession,
    historyState: HistoryState,
    openRejected: Boolean,
    openFailure: PutioFailure?,
    onClearOpenRejection: () -> Unit,
    onSessionRejected: suspend () -> Unit,
    settingsState: AccountSettingsState,
    sessionKey: Any,
    paneFocus: FocusRequester,
) {
    val pins by session.pins.pins.collectAsStateWithLifecycle()
    val trashEnabled = settingsState.confirmedTrashEnabled()
    DisposableEffect(session) {
        onClearOpenRejection()
        session.dismissHistoryOpenFailure()
        onDispose {
            onClearOpenRejection()
            session.dismissHistoryOpenFailure()
        }
    }
    TvHistoryScreen(
        state = historyState,
        onEvent = { event ->
            if (event is HistoryEvent.OpenFile || event is HistoryEvent.GoToFolder) onClearOpenRejection()
            session.history.dispatch(event)
        },
        notice = when {
            openRejected -> FilesFailure.NavigationBlocked
            else -> openFailure?.takeUnless { it is PutioFailure.AuthenticationRequired }
        },
        modifier = Modifier.focusRequester(paneFocus),
        sessionKey = sessionKey,
        open = settingsState.historyOpen(),
        onRetryOpen = { session.settings.dispatch(AccountSettingsEvent.RetryLoad) },
        pickedRow = session.historyPickedRow,
        files = session.historyFiles,
        onAuthenticationRequired = onSessionRejected,
        itemActions = TvHistoryItemActions(
            resumePlayback = settingsState.confirmedResumePlayback() != false,
            thumbnails = session.itemThumbnails,
            onPlay = { session.openExternal(it, FilesOpenOrigin.HISTORY) },
            actionsOf = { item ->
                item.tvActions(
                    TvFilesActionContext(
                        watchedToggleEnabled = false,
                        trashEnabled = trashEnabled,
                        canDelete = true,
                        pinned = pins?.let { item.id in it },
                    ),
                )
            },
            handlers = TvFilesActionHandlers(
                onPlay = { _, _ -> },
                onPlayWith = { _, _ -> },
                onOpenInVlc = {},
                onSetWatched = { _, _ -> },
                onSetPinned = { item, pinned ->
                    if (pinned) session.pins.pin(item.id) else session.pins.unpin(item.id)
                },
            ),
            editing = TvHistoryEditing(session.filesEdits, trashEnabled, session.trashUndoOffer),
        ),
    )
}

@Composable
private fun TvAccountPane(
    session: TvSession,
    account: TvAccount,
    settingsState: AccountSettingsState,
    appConfigState: AndroidAppConfigState,
    trashState: TrashState,
    showHome: Boolean,
    onSignOut: () -> Unit,
    loadTunnelRoutes: suspend () -> AccountSettingsRepositoryResult<List<TunnelRouteOption>>,
    onTunnelRoutesRejected: () -> Unit,
    sessionKey: Any,
    paneFocus: FocusRequester,
) {
    LaunchedEffect(session) { session.trash.dispatch(TrashEvent.Open) }
    TvAccountScreen(
        account = account,
        settingsState = settingsState,
        appConfigState = appConfigState,
        onSettingsEvent = session.settings::dispatch,
        onAppConfigEvent = session.appConfig::dispatch,
        onSignOut = onSignOut,
        showHome = TvShowHome(showHome, session.showHome::set),
        paneFocus = paneFocus,
        trashSizeBytes = (trashState.content as? TrashContent.Loaded)?.trashSizeBytes,
        trashPane = { trashFocus ->
            TvTrashScreen(
                state = trashState,
                onEvent = session.trash::dispatch,
                modifier = Modifier.focusRequester(trashFocus),
                sessionKey = sessionKey,
            )
        },
        loadTunnelRoutes = {
            loadTunnelRoutes().also { result ->
                if (result is AccountSettingsRepositoryResult.Failure &&
                    result.failure.putioFailure is PutioFailure.AuthenticationRequired
                ) {
                    onTunnelRoutesRejected()
                }
            }
        },
        sessionKey = sessionKey,
    )
}

private fun tvSearchActions(
    session: TvSession,
    onQueryEdited: () -> Unit,
): TvSearchActions =
    TvSearchActions(
        onQueryChanged = { query ->
            onQueryEdited()
            session.search.updateQuery(query)
        },
        onSubmit = { session.search.submit() },
        onResult = { item -> session.search.openResult(item.id) },
        onNextPage = { session.search.loadNextPage() },
        onRetry = { session.search.retry() },
        recent = TvRecentSearchActions(
            onSearch = { term ->
                onQueryEdited()
                session.search.updateQuery(term.value)
                session.search.submit()
            },
            onEdit = { session.search.editRecentSearches(it) },
            onRetry = session::retryRecentSearches,
        ),
    )

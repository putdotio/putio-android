package io.putdotio.android

import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.Lifecycle
import io.putdotio.android.settings.savedPlayedThreshold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.putdotio.android.account.MobileAccountSettingsViewModel
import io.putdotio.android.account.MobileAndroidAppConfigViewModel
import io.putdotio.android.account.LocalMobileProductAnalyticsPromptMode
import io.putdotio.android.account.MobileProductAnalyticsPrompt
import io.putdotio.android.account.MobileProductAnalyticsPromptMode
import io.putdotio.android.auth.MobileAuthController
import io.putdotio.android.auth.MobileAuthSessionId
import io.putdotio.android.auth.MobileAuthState
import io.putdotio.android.auth.MobileOAuthRuntime
import io.putdotio.android.auth.MobileSessionKey
import io.putdotio.android.design.R as DesignR
import io.putdotio.android.downloads.DownloadSources
import io.putdotio.android.downloads.DownloadsController
import io.putdotio.android.downloads.DownloadsEvent
import io.putdotio.android.downloads.MobileDownloadCache
import io.putdotio.android.downloads.mobileDirectPlayDownloads
import io.putdotio.android.downloads.MobileDownloadsViewModel
import io.putdotio.android.downloads.OfflinePlaybackRepository
import io.putdotio.android.downloads.OfflinePositionsResume
import io.putdotio.android.downloads.OfflineResume
import io.putdotio.android.downloads.validatedNetwork
import io.putdotio.android.files.FilesBrowserController
import io.putdotio.android.files.FilesBrowserEvent
import io.putdotio.android.files.FilesBrowserState
import io.putdotio.android.files.FilesDeleteOutcome
import io.putdotio.android.files.FilesItemId
import io.putdotio.android.files.AppConfigPinnedFiles
import io.putdotio.android.files.ContinueWatching
import io.putdotio.android.files.DeviceContinueWatchingStore
import io.putdotio.android.files.MobileFilesAccountHooks
import io.putdotio.android.files.MobileFilesActionSources
import io.putdotio.android.files.MobileFilesActionsController
import io.putdotio.android.files.LocalMobileFilesViewports
import io.putdotio.android.files.MobileFilesViewModel
import io.putdotio.android.files.MobileFilesViewports
import io.putdotio.android.files.viewportOf
import io.putdotio.android.files.MobilePinnedFiles
import io.putdotio.android.files.MobileVlcIntentHandoff
import io.putdotio.android.files.SdkFilesRepository
import io.putdotio.android.files.SdkFilesSubtitleLanguages
import io.putdotio.android.files.SdkFilesStreamUrls
import io.putdotio.android.files.SdkFilesWatchedRepository
import io.putdotio.android.files.authoritativeSessionFailure
import io.putdotio.android.files.confirmedGone
import io.putdotio.android.files.sameExceptViewports
import io.putdotio.android.history.HistoryEvent
import io.putdotio.android.history.SdkHistoryRepository
import io.putdotio.android.history.authoritativeSessionFailure
import io.putdotio.android.playback.ConvertingPlaybackRepository
import io.putdotio.android.playback.DataStoreSwitchedToConvertedFiles
import io.putdotio.android.playback.MediaCodecDecoderInventory
import io.putdotio.android.playback.OriginalVideoPolicy
import io.putdotio.android.playback.DefaultMobilePlayerFactory
import io.putdotio.android.playback.MobileCast
import io.putdotio.android.playback.MobilePlayerFactory
import io.putdotio.android.playback.PlaybackRepository
import io.putdotio.android.playback.SignedInCastAccount
import io.putdotio.android.playback.useReceiver
import io.putdotio.android.playback.dispatch
import io.putdotio.android.playback.playbackPreference
import io.putdotio.android.playback.confirmedStreamingMethod
import io.putdotio.android.search.ActiveSearchHistorySession
import io.putdotio.android.search.MobileSearchHistoryViewModel
import io.putdotio.android.search.SdkSearchRepository
import io.putdotio.android.search.SearchController
import io.putdotio.android.search.authoritativeSessionFailure
import io.putdotio.android.settings.AccountSettingsController
import io.putdotio.android.settings.AccountSettingsEvent
import io.putdotio.android.settings.AccountSettingsRepositoryResult
import io.putdotio.android.settings.AccountSettingsState
import io.putdotio.android.settings.AndroidAppConfigChange
import io.putdotio.android.settings.AndroidAppConfigEvent
import io.putdotio.android.settings.AndroidAppConfigController
import io.putdotio.android.settings.AndroidAppConfigState
import io.putdotio.android.settings.SdkAccountSettingsRepository
import io.putdotio.android.settings.acceptedProductAnalyticsChoices
import io.putdotio.android.settings.canRecordProductAnalyticsAnswer
import io.putdotio.android.settings.SdkAndroidAppConfigRepository
import io.putdotio.android.settings.authoritativeSessionFailure
import io.putdotio.android.settings.captureSavedAppConfig
import io.putdotio.android.settings.captureSavedSettings
import io.putdotio.android.settings.confirmedHistoryEnabled
import io.putdotio.android.settings.confirmedResumePlayback
import io.putdotio.android.settings.diagnosticsAllowed
import io.putdotio.android.settings.productAnalyticsAnswers
import io.putdotio.android.settings.productAnalyticsPromptDue
import io.putdotio.android.settings.putioFailure
import io.putdotio.android.share.MobileFileDragOut
import io.putdotio.android.share.MobileFileShareService
import io.putdotio.android.sharing.MobilePublicLinksViewModel
import io.putdotio.android.sharing.PublicLinksController
import io.putdotio.android.sharing.SdkPublicLinksRepository
import io.putdotio.android.account.LoggedInAppsController
import io.putdotio.android.account.MobileLoggedInAppsViewModel
import io.putdotio.android.account.SdkLoggedInAppsRepository
import io.putdotio.android.telemetry.ProductAnalytics
import io.putdotio.android.telemetry.PutioDiagnostics
import io.putdotio.android.transfers.MobileTransferDraft
import io.putdotio.android.transfers.MobileTransfersViewModel
import io.putdotio.android.transfers.SdkTransfersRepository
import io.putdotio.android.transfers.TransferMutation
import io.putdotio.android.transfers.TransferRetryOutcome
import io.putdotio.android.transfers.TransfersContent
import io.putdotio.android.transfers.TransfersController
import io.putdotio.android.transfers.TransfersPaging
import io.putdotio.android.transfers.TransfersRefresh
import io.putdotio.android.transfers.TransfersState
import io.putdotio.android.trash.MobileTrashViewModel
import io.putdotio.android.trash.SdkTrashRepository
import io.putdotio.android.trash.TrashController
import io.putdotio.android.trash.TrashRepository
import io.putdotio.android.widgets.MobileWidgets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import io.putdotio.android.playback.PlaybackRepositoryResult

@Composable
internal fun SignedInMobileRoot(
    runtime: MobileOAuthRuntime,
    signedIn: MobileAuthState.SignedIn,
    filesViewModel: MobileFilesViewModel,
    accountSettingsViewModel: MobileAccountSettingsViewModel,
    appConfigViewModel: MobileAndroidAppConfigViewModel,
    searchHistoryViewModel: MobileSearchHistoryViewModel,
    transfersViewModel: MobileTransfersViewModel,
    trashViewModel: MobileTrashViewModel,
    authController: MobileAuthController,
    rootScope: CoroutineScope,
    downloadsViewModel: MobileDownloadsViewModel? = null,
    publicLinksViewModel: MobilePublicLinksViewModel? = null,
    loggedInAppsViewModel: MobileLoggedInAppsViewModel? = null,
    playbackPlayerFactory: MobilePlayerFactory = DefaultMobilePlayerFactory,
    nowPlayingRequests: NowPlayingRequests = NowPlayingRequests.None,
    deepLinkRequests: MobileDeepLinkRequests = MobileDeepLinkRequests.None,
    transferDraft: MobileTransferDraft = remember { MobileTransferDraft() },
) {
    val account = signedIn.account
    val sessionId = signedIn.sessionId
    val filesRepository = remember(runtime.putioClient) {
        SdkFilesRepository(runtime.putioClient)
    }
    val filesController = remember(filesViewModel, filesRepository, account.userId, sessionId) {
        filesViewModel.controllerFor(
            userId = account.userId,
            sessionId = sessionId,
            repository = filesRepository,
        )
    }
    val accountSettingsRepository = remember(runtime.putioClient) {
        SdkAccountSettingsRepository(runtime.putioClient)
    }
    val accountSettingsController =
        remember(accountSettingsViewModel, accountSettingsRepository, account.userId, sessionId) {
            accountSettingsViewModel.controllerFor(
                userId = account.userId,
                sessionId = sessionId,
                repository = accountSettingsRepository,
            )
        }
    val appConfigRepository = remember(runtime.putioClient) {
        SdkAndroidAppConfigRepository(runtime.putioClient)
    }
    val appConfigController =
        remember(appConfigViewModel, appConfigRepository, account.userId, sessionId) {
            appConfigViewModel.controllerFor(
                userId = account.userId,
                sessionId = sessionId,
                repository = appConfigRepository,
            )
        }
    val searchRepository = remember(runtime.putioClient) { SdkSearchRepository(runtime.putioClient) }
    val historyRepository = remember(runtime.putioClient) { SdkHistoryRepository(runtime.putioClient) }
    val transfersRepository = remember(runtime.putioClient, runtime.uploadClient) {
        SdkTransfersRepository(runtime.putioClient, runtime.uploadClient)
    }
    val searchHistorySession =
        remember(searchHistoryViewModel, runtime.putioClient, account, sessionId) {
            searchHistoryViewModel.controllersFor(
                session = signedIn,
                putioClient = runtime.putioClient,
                searchRepository = searchRepository,
                historyRepository = historyRepository,
                filesItemResolver = filesRepository,
            )
        }
    val transfersController = remember(transfersViewModel, transfersRepository, account.userId, sessionId) {
        transfersViewModel.controllerFor(
            userId = account.userId,
            sessionId = sessionId,
            repository = transfersRepository,
        )
    }
    val trashRepository = remember(runtime.putioClient) { SdkTrashRepository(runtime.putioClient) }
    val trashController = remember(trashViewModel, trashRepository, account.userId, sessionId) {
        trashViewModel.controllerFor(account.userId, sessionId, trashRepository)
    }
    val downloadsContext = LocalContext.current.applicationContext
    val downloadsController =
        remember(
            downloadsViewModel,
            downloadsContext,
            appConfigController,
            filesRepository,
            account.userId,
            sessionId,
        ) {
            appConfigController?.let { config ->
                val directPlay = mobileDirectPlayDownloads(downloadsContext, runtime.putioClient)
                val sources = DownloadSources(
                    setting = { config.state.value.confirmedStreamingMethod() },
                    online = validatedNetwork(downloadsContext),
                    directPlay = { id, subtitles, chosen -> directPlay.resolve(id, subtitles, chosen = chosen) },
                    durationSeconds = { id ->
                        (filesRepository.resolveItem(id) as? PutioResult.Success)?.value?.playback?.durationSeconds
                    },
                )
                downloadsViewModel?.controllerFor(
                    downloadsContext,
                    account.userId,
                    sessionId,
                    sources,
                    runtime.putioClient.files,
                )
            }
        }
    val publicLinksRepository = remember(runtime.putioClient) { SdkPublicLinksRepository(runtime.putioClient) }
    val publicLinksController =
        remember(publicLinksViewModel, publicLinksRepository, account.userId, sessionId) {
            publicLinksViewModel?.controllerFor(account.userId, sessionId, publicLinksRepository)
        }
    val loggedInAppsRepository = remember(runtime.putioClient) { SdkLoggedInAppsRepository(runtime.putioClient) }
    val loggedInAppsController =
        remember(loggedInAppsViewModel, loggedInAppsRepository, account.userId, sessionId) {
            loggedInAppsViewModel?.controllerFor(account.userId, sessionId, loggedInAppsRepository)
        }
    LaunchedEffect(filesViewModel, downloadsContext, account.userId, sessionId) {
        filesViewModel.prepareContinueWatching(
            account.userId,
            sessionId,
            threshold = { accountSettingsController?.state?.value?.savedPlayedThreshold() },
        ) {
            DeviceContinueWatchingStore(downloadsContext, account.userId)
        }
    }
    val preparedContinueWatching by filesViewModel.preparedContinueWatching.collectAsStateWithLifecycle()
    val continueWatching = remember(filesViewModel, preparedContinueWatching, account.userId, sessionId) {
        filesViewModel.continueWatchingIfPrepared(account.userId, sessionId)
    }
    val pinnedFiles = remember(filesViewModel, filesRepository, account.userId, sessionId) {
        filesViewModel.pinnedFilesFor(account.userId, sessionId) { scope ->
            MobilePinnedFiles(AppConfigPinnedFiles(runtime.putioClient, scope), filesRepository, scope)
        }
    }
    val filesActions =
        remember(
            filesViewModel, filesController, trashRepository, pinnedFiles, searchHistorySession,
            accountSettingsController, account.userId, sessionId,
        ) {
            filesController?.let { browser ->
                filesViewModel.actionsFor(account.userId, sessionId) { scope ->
                    MobileFilesActionsController(
                        scope = scope,
                        sources = MobileFilesActionSources(
                            watched = SdkFilesWatchedRepository(runtime.putioClient),
                            streamUrls = SdkFilesStreamUrls(runtime.putioClient),
                            trash = trashRepository,
                            positionWrites = { ids, write ->
                                runtime.playbackReporting.supersede(ids.map(FilesItemId::value), write)
                            },
                        ),
                        onFilesEvent = { event ->
                            if (event is FilesBrowserEvent.TrashUndone) pinnedFiles?.trashRestored()
                            browser.dispatch(event)
                        },
                        onPositionSaved = { fileId, seconds ->
                            filesViewModel.continueWatchingIfPrepared(account.userId, sessionId)
                                ?.positionSaved(fileId, seconds)
                            searchHistorySession?.search?.positionSaved(fileId, seconds)
                            runtime.offlinePositions?.afterWrite(
                                account.userId, fileId.value, seconds, PlaybackRepositoryResult.Success(Unit),
                            )
                        },
                        account = MobileFilesAccountHooks(
                            onAuthenticationRequired = { authController.rejectAuthoritativeSession(sessionId) },
                            onFeatureDisabled = {
                                accountSettingsController?.dispatch(AccountSettingsEvent.ReloadRequested)
                                filesViewModel.continueWatchingIfPrepared(account.userId, sessionId)?.clear()
                            },
                        ),
                        handoff = MobileVlcIntentHandoff(downloadsContext),
                    )
                }
            }
        }
    val controllersReady = trashController != null && filesController != null &&
        accountSettingsController != null && appConfigController != null &&
        searchHistorySession != null && transfersController != null
    if (!controllersReady) {
        MobileLoadingState(stringResource(R.string.mobile_state_loading))
        return
    }
    key(sessionId) {
        SignedInMobileSession(
            runtime = runtime,
            signedIn = signedIn,
            filesRepository = filesRepository,
            accountSettingsRepository = accountSettingsRepository,
            filesController = filesController,
            accountSettingsController = accountSettingsController,
            appConfigController = appConfigController,
            searchHistorySession = searchHistorySession,
            transfersController = transfersController,
            trashController = trashController,
            downloadsController = downloadsController,
            publicLinksController = publicLinksController,
            loggedInAppsController = loggedInAppsController,
            authController = authController,
            rootScope = rootScope,
            playbackPlayerFactory = playbackPlayerFactory,
            nowPlayingRequests = nowPlayingRequests,
            deepLinkRequests = deepLinkRequests,
            transferDraft = transferDraft,
            continueWatching = continueWatching,
            pinnedFiles = pinnedFiles,
            filesActions = filesActions,
        )
    }
}

@Composable
private fun SignedInMobileSession(
    runtime: MobileOAuthRuntime,
    signedIn: MobileAuthState.SignedIn,
    filesRepository: SdkFilesRepository,
    accountSettingsRepository: SdkAccountSettingsRepository,
    filesController: FilesBrowserController,
    accountSettingsController: AccountSettingsController,
    appConfigController: AndroidAppConfigController,
    searchHistorySession: ActiveSearchHistorySession,
    transfersController: TransfersController,
    trashController: TrashController,
    downloadsController: DownloadsController?,
    publicLinksController: PublicLinksController?,
    loggedInAppsController: LoggedInAppsController?,
    authController: MobileAuthController,
    rootScope: CoroutineScope,
    playbackPlayerFactory: MobilePlayerFactory,
    nowPlayingRequests: NowPlayingRequests,
    deepLinkRequests: MobileDeepLinkRequests,
    transferDraft: MobileTransferDraft,
    continueWatching: ContinueWatching?,
    pinnedFiles: MobilePinnedFiles?,
    filesActions: MobileFilesActionsController?,
) {
    val account = signedIn.account
    val sessionId = signedIn.sessionId
    val rejectSession: suspend () -> Unit = remember(authController, sessionId) {
        { authController.rejectAuthoritativeSession(sessionId) }
    }
    val appContext = LocalContext.current.applicationContext
    val signOut = remember(authController, sessionId, downloadsController) {
        MobileSignOut(authController, sessionId, downloadsController)
    }
    val playbackRepository = remember(
        runtime,
        appConfigController,
        accountSettingsController,
        downloadsController,
        account.userId,
    ) {
        val streaming = ConvertingPlaybackRepository(
            runtime.putioClient,
            playbackPreference = { appConfigController.state.value.playbackPreference() },
            originalVideoPolicy = { OriginalVideoPolicy.valueOf(BuildConfig.PUTIO_ORIGINAL_VIDEO) },
            decoders = MediaCodecDecoderInventory(appContext),
            switchedToConverted = DataStoreSwitchedToConvertedFiles.get(appContext),
        )
        downloadsController?.offlineFirstPlayback(
            MobileDownloadCache.get(appContext),
            runtime,
            account.userId,
            accountSettingsController,
            streaming,
        ) ?: streaming
    }
    RememberResumeSettingEffect(runtime, account.userId, accountSettingsController)
    LaunchedEffect(accountSettingsController) { accountSettingsController.state.captureSavedSettings() }
    LaunchedEffect(appConfigController) { appConfigController.state.captureSavedAppConfig() }
    LaunchedEffect(accountSettingsController) {
        accountSettingsController.state.collect { state -> state.diagnosticsAllowed()?.let(PutioDiagnostics::update) }
    }
    LaunchedEffect(accountSettingsController) {
        accountSettingsController.state.productAnalyticsAnswers().collect {
            ProductAnalytics.update(account.userId, it)
        }
    }
    ProductAnalyticsAnswerEffect(sessionId, accountSettingsController, appConfigController)
    val reportingPlayerFactory = remember(runtime, sessionId, accountSettingsController, playbackPlayerFactory) {
        runtime.playbackReporting.factoryFor(sessionId, accountSettingsController.state, playbackPlayerFactory)
    }
    LaunchedEffect(appContext, appConfigController) {
        appConfigController.state
            .mapNotNull { it.confirmedPreferences?.putioCastReceiver }
            .distinctUntilChanged()
            .collect { MobileCast.useReceiver(appContext, it) }
    }
    LaunchedEffect(appContext, sessionId, playbackRepository, reportingPlayerFactory) {
        MobileCast.controller(appContext)?.autoplay?.follow(
            sessionId,
            SignedInCastAccount(
                playbackRepository,
                reportingPlayerFactory,
                appConfigController.state,
                accountSettingsController.state,
                appContext.getString(DesignR.string.app_name),
            ),
        )
    }
    SavedPositionEffects(
        runtime,
        sessionId,
        filesController,
        filesRepository,
        continueWatching,
        searchHistorySession.search,
        authController,
    )
    LaunchedEffect(runtime, accountSettingsController, continueWatching) {
        runtime.playbackReporting.featureDisabled.collect {
            accountSettingsController.dispatch(AccountSettingsEvent.ReloadRequested)
            continueWatching?.clear()
        }
    }
    LaunchedEffect(pinnedFiles, filesController) { pinnedFiles?.follow(filesController.state) }
    val pinsRejected = pinnedFiles?.sessionRejected?.collectAsStateWithLifecycle()?.value
    val trashState = trashController.state.collectAsStateWithLifecycle()
    val filesStates = filesController.collectStateIgnoringViewports()
    val accountSettingsState by accountSettingsController.state.collectAsStateWithLifecycle()
    val appConfigState by appConfigController.state.collectAsStateWithLifecycle()
    val searchState = searchHistorySession.search.state.collectAsStateWithLifecycle()
    val historyState = searchHistorySession.history.state.collectAsStateWithLifecycle()
    val searchFolderNames = searchHistorySession.folderNames.names.collectAsStateWithLifecycle()
    val folderNameFailure by searchHistorySession.folderNames.authenticationFailure.collectAsStateWithLifecycle()
    val transfersStates = transfersController.state.collectAsStateWithLifecycle()
    TransfersWidgetEffect(transfersStates, MobileSessionKey(account.userId, sessionId))
    val publicLinksState = publicLinksController?.state?.collectAsStateWithLifecycle()?.value
    val navigationFailure by searchHistorySession.navigationFailure.collectAsStateWithLifecycle()
    val recentSearchFailure = searchHistorySession.recentSearchFailure.collectAsStateWithLifecycle()
    val listFailure by remember(filesStates, transfersStates, trashState, searchState, historyState) {
        derivedStateOf {
            filesStates.value.authoritativeSessionFailure()
                ?: trashState.value.authenticationFailure
                ?: transfersStates.value.authoritativeSessionFailure()
                ?: searchState.value.authoritativeSessionFailure()
                ?: historyState.value.authoritativeSessionFailure()
        }
    }
    val searchHistoryState = remember(searchState, historyState, recentSearchFailure, searchFolderNames) {
        MobileSearchHistoryState(
            searchState = searchState,
            historyState = historyState,
            recentSearchFailureState = derivedStateOf {
                recentSearchFailure.value?.takeUnless { it is PutioFailure.AuthenticationRequired }
            },
            folderNamesState = searchFolderNames,
        )
    }
    val confirmedHistoryEnabled = accountSettingsState.confirmedHistoryEnabled()
    val recentSearchSessionFailure by remember(recentSearchFailure) {
        derivedStateOf { recentSearchFailure.value?.takeIf { it is PutioFailure.AuthenticationRequired } }
    }
    val authoritativeFailure = listOfNotNull(
        listFailure,
        publicLinksState?.authenticationFailure,
        recentSearchSessionFailure,
        navigationFailure?.takeIf { it is PutioFailure.AuthenticationRequired },
        folderNameFailure,
        pinsRejected,
    ).firstOrNull()

    AuthoritativeSessionFailureEffect(
        shouldReject = authoritativeFailure != null ||
            settingsRequireSessionRejection(
                accountSettingsState = accountSettingsState,
                appConfigState = appConfigState,
            ),
        onReject = rejectSession,
    )

    LaunchedEffect(searchHistorySession, confirmedHistoryEnabled) {
        confirmedHistoryEnabled?.let { enabled ->
            searchHistorySession.history.dispatch(HistoryEvent.SetEnabled(enabled))
        }
    }

    val filesViewports = remember(filesController) {
        MobileFilesViewports { filesController.state.value.viewportOf(it) }
    }
    CompositionLocalProvider(LocalMobileFilesViewports provides filesViewports) {
        MobileShell(
            transferDraft = transferDraft,
            trashController = trashController,
            filesStates = filesStates,
            filesRepository = filesRepository,
            accountSettingsState = accountSettingsState,
            appConfigState = appConfigState,
            searchHistoryState = searchHistoryState,
            transfersStates = transfersStates,
            transfersSessionId = sessionId,
            account = account,
            playbackRepository = playbackRepository,
            playbackPlayerFactory = reportingPlayerFactory,
            nowPlayingRequests = nowPlayingRequests,
            deepLinkRequests = deepLinkRequests,
            onOpenFile = searchHistorySession::openFile,
            onShareItem = { item -> MobileFileShareService.start(appContext, item.id, item.name) },
            fileDragOut = remember(appContext, account.userId, sessionId) {
                MobileFileDragOut(appContext, MobileSessionKey(account.userId, sessionId))
            },
            downloadsController = downloadsController,
            publicLinksController = publicLinksController,
            loggedInAppsController = loggedInAppsController,
            folderCreator = filesRepository,
            continueWatching = continueWatching,
            pinnedFiles = pinnedFiles,
            subtitleLanguages = remember(runtime.putioClient) { SdkFilesSubtitleLanguages(runtime.putioClient) },
            filesActions = filesActions,
            sessionId = sessionId,
            onFilesEvent = filesController::dispatch,
            onAccountSettingsEvent = accountSettingsController::dispatch,
            loadTunnelRoutes = {
                accountSettingsRepository.loadTunnelRoutes().also { result ->
                    if (result is AccountSettingsRepositoryResult.Failure &&
                        result.failure.putioFailure is PutioFailure.AuthenticationRequired
                    ) {
                        authController.rejectAuthoritativeSession(sessionId)
                    }
                }
            },
            onAppConfigEvent = appConfigController::dispatch,
            onPlaybackAuthenticationRequired = rejectSession,
            onFilesAuthenticationRequired = rejectSession,
            searchHistoryActions =
                MobileSearchHistoryActions(
                    onQueryChanged = { searchHistorySession.search.updateQuery(it) },
                    onSubmit = { searchHistorySession.search.submit() },
                    onResult = { searchHistorySession.search.openResult(it.id) },
                    onNextPage = { searchHistorySession.search.loadNextPage() },
                    onRetry = { searchHistorySession.search.retry() },
                    onRecentSearch = { term ->
                        searchHistorySession.search.updateQuery(term.value)
                        searchHistorySession.search.submit()
                    },
                    onRecentEdit = { searchHistorySession.search.editRecentSearches(it) },
                    onRecentRetry = searchHistorySession::retryRecentSearches,
                    onHistoryEvent = { searchHistorySession.history.dispatch(it) },
                    onScopeChanged = { searchHistorySession.search.scope = it },
                    onFilterSelected = { searchHistorySession.search.filter = it },
                ),
            onTransfersEvent = transfersController::dispatch,
            resolveTransferFile = { fileId -> filesRepository.resolveItem(FilesItemId(fileId.value)) },
            onTransferAuthenticationRequired = rejectSession,
            contentNavigation = searchHistorySession.navigation,
            navigationFailure = navigationFailure,
            onDismissNavigationFailure = searchHistorySession::dismissNavigationFailure,
            onSignOut = { removeDownloads ->
                MobilePlaybackService.stop(appContext)
                signOut.start(rootScope, removeDownloads)
            },
        )
    }
    ProductAnalyticsPromptHost(
        sessionId = sessionId,
        accountSettingsState = accountSettingsState,
        appConfigState = appConfigState,
        opensLaunchLink = {
            deepLinkRequests.receivedLink || transferDraft.receivedShare || transferDraft.state.value.open
        },
        onSettingsEvent = { accountSettingsController.dispatch(it) },
        onAppConfigEvent = { appConfigController.dispatch(it) },
    )
}

@Composable
private fun ProductAnalyticsAnswerEffect(
    sessionId: MobileAuthSessionId,
    accountSettingsController: AccountSettingsController,
    appConfigController: AndroidAppConfigController,
) {
    var answerPending by rememberSaveable(sessionId) { mutableStateOf(false) }
    LaunchedEffect(accountSettingsController) {
        accountSettingsController.state.acceptedProductAnalyticsChoices().collect { answerPending = true }
    }
    LaunchedEffect(appConfigController, answerPending) {
        if (!answerPending) return@LaunchedEffect
        appConfigController.state.collect { state ->
            when (state.canRecordProductAnalyticsAnswer()) {
                null -> answerPending = false
                true -> appConfigController.dispatch(
                    AndroidAppConfigEvent.ChangeRequested(AndroidAppConfigChange.ProductAnalyticsPromptAnswered),
                )
                false -> Unit
            }
        }
    }
}

@Composable
internal fun ProductAnalyticsPromptHost(
    sessionId: MobileAuthSessionId,
    accountSettingsState: AccountSettingsState,
    appConfigState: AndroidAppConfigState,
    opensLaunchLink: () -> Boolean,
    onSettingsEvent: (AccountSettingsEvent) -> Unit,
    onAppConfigEvent: (AndroidAppConfigEvent) -> Unit,
) {
    val mode = LocalMobileProductAnalyticsPromptMode.current
    if (mode == MobileProductAnalyticsPromptMode.Suppressed) return
    var asking by rememberSaveable(sessionId) { mutableStateOf<Boolean?>(null) }
    val due = productAnalyticsPromptDue(accountSettingsState, appConfigState)
    LaunchedEffect(due) {
        if (asking == null && due != null) {
            asking = mode == MobileProductAnalyticsPromptMode.Forced || (due && !opensLaunchLink())
        }
    }
    if (asking == true) {
        MobileProductAnalyticsPrompt(
            settingsState = accountSettingsState,
            appConfigState = appConfigState,
            onSettingsEvent = onSettingsEvent,
            onAppConfigEvent = onAppConfigEvent,
            onDismiss = { asking = false },
        )
    }
}

@Composable
private fun SavedPositionEffects(
    runtime: MobileOAuthRuntime,
    sessionId: MobileAuthSessionId,
    filesController: FilesBrowserController,
    filesRepository: SdkFilesRepository,
    continueWatching: ContinueWatching?,
    search: SearchController,
    authController: MobileAuthController,
) {
    LaunchedEffect(runtime, filesController, continueWatching, search) {
        runtime.playbackReporting.savedPositions.collect { saved ->
            val fileId = FilesItemId(saved.fileId)
            filesController.dispatch(FilesBrowserEvent.PlaybackPositionReported(fileId, saved.seconds))
            continueWatching?.positionSaved(fileId, saved.seconds)
            search.positionSaved(fileId, saved.seconds)
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(continueWatching, filesRepository, sessionId, lifecycle) {
        val row = continueWatching ?: return@LaunchedEffect
        val watched = SdkFilesWatchedRepository(runtime.putioClient)
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (row.reconcile(filesRepository::resolveItem, watched::markPlayed) != null) {
                authController.rejectAuthoritativeSession(sessionId)
            }
        }
    }
    LaunchedEffect(filesController, continueWatching) {
        val row = continueWatching ?: return@LaunchedEffect
        filesController.state
            .map { state ->
                state.stack.mapNotNull { folder ->
                    folder.deleteOutcome?.takeIf { it.confirmedGone().isNotEmpty() }
                }
            }
            .distinctUntilChanged()
            .collect { gone -> row.removed(gone) }
    }
    LaunchedEffect(continueWatching, filesRepository, sessionId) {
        if (continueWatching?.recheckAfterDeletes(filesRepository::resolveItem) != null) {
            authController.rejectAuthoritativeSession(sessionId)
        }
    }
}

private class MobileSignOut(
    private val authController: MobileAuthController,
    private val sessionId: MobileAuthSessionId,
    private val downloads: DownloadsController?,
) {
    private val started = AtomicBoolean(false)

    fun start(scope: CoroutineScope, removeDownloads: Boolean) {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            withContext(NonCancellable) {
                if (removeDownloads) downloads?.removeAll()
                val current = authController.state.value
                if (current is MobileAuthState.SignedIn && current.sessionId == sessionId) authController.logout()
            }
        }
    }
}

@Composable
private fun RememberResumeSettingEffect(
    runtime: MobileOAuthRuntime,
    userId: Long,
    accountSettingsController: AccountSettingsController,
) {
    val settings by accountSettingsController.state.collectAsStateWithLifecycle()
    val confirmed = settings.confirmedResumePlayback()
    val threshold = settings.savedPlayedThreshold()
    LaunchedEffect(runtime, userId, confirmed, threshold) {
        if (confirmed == null && threshold == null) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            val store = runtime.offlinePositions?.store(userId)
            confirmed?.let { store?.rememberResumeSetting(it) }
            threshold?.let { store?.rememberPlayedThreshold(it) }
        }
    }
}

private fun DownloadsController.offlineFirstPlayback(
    downloads: MobileDownloadCache,
    runtime: MobileOAuthRuntime,
    userId: Long,
    accountSettingsController: AccountSettingsController,
    streaming: PlaybackRepository,
): PlaybackRepository =
    OfflinePlaybackRepository(
        downloads = state,
        delegate = streaming,
        files = runtime.putioClient.files,
        localCopyAvailable = { fileId ->
            withContext(Dispatchers.IO) { downloads.hasLocalCopy(userId, fileId) }.also { present ->
                if (!present) dispatch(DownloadsEvent.LocalCopyMissing(fileId))
            }
        },
        resume = runtime.offlinePositions?.let { positions ->
            OfflinePositionsResume(positions, userId, accountSettingsController.state)
        } ?: OfflineResume.Off,
        requested = { fileId -> withContext(Dispatchers.IO) { downloads.offlineRequest(userId, fileId) } },
    )

internal fun settingsRequireSessionRejection(
    accountSettingsState: AccountSettingsState,
    appConfigState: AndroidAppConfigState,
): Boolean =
    accountSettingsState.authoritativeSessionFailure() != null ||
        appConfigState.authoritativeSessionFailure() != null

@Composable
internal fun AuthoritativeSessionFailureEffect(
    shouldReject: Boolean,
    onReject: suspend () -> Unit,
) {
    LaunchedEffect(shouldReject) {
        if (shouldReject) onReject()
    }
}

internal fun TransfersState.authoritativeSessionFailure(): PutioFailure? =
    listOfNotNull(
        when (val value = content) {
            is TransfersContent.Failed -> value.failure
            is TransfersContent.Ready -> (value.paging as? TransfersPaging.Failed)?.failure
            TransfersContent.Empty,
            is TransfersContent.InitialLoading,
            -> null
        },
        (refresh as? TransfersRefresh.Failed)?.failure,
        (mutation as? TransferMutation.Failed)?.failure,
        (retryOutcome as? TransferRetryOutcome.Failed)?.failure,
    ).firstOrNull { it is PutioFailure.AuthenticationRequired }

@Composable
private fun TransfersWidgetEffect(states: State<TransfersState>, session: MobileSessionKey) {
    val appContext = LocalContext.current.applicationContext
    LaunchedEffect(states, session) {
        snapshotFlow { states.value.content }.collectLatest { content ->
            val items = when (content) {
                is TransfersContent.Ready -> content.items
                TransfersContent.Empty -> emptyList()
                else -> return@collectLatest
            }
            MobileWidgets.transfers(appContext).show(session, items)
        }
    }
}

@Composable
private fun FilesBrowserController.collectStateIgnoringViewports(): State<FilesBrowserState> {
    val changes = remember(this) { state.distinctUntilChanged(FilesBrowserState::sameExceptViewports) }
    val initial = remember(this) { state.value }
    return changes.collectAsStateWithLifecycle(initial)
}

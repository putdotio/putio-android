package io.putdotio.android.tv.account

import io.putdotio.android.playback.R as PlaybackR
import android.os.Build
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import io.putdotio.android.BuildConfig
import io.putdotio.android.LibraryNotice
import io.putdotio.android.PutioFailure
import io.putdotio.android.R
import io.putdotio.android.account.PrivacyLinks
import io.putdotio.android.appSourceNotice
import io.putdotio.android.design.PutioDesignTokens
import io.putdotio.android.design.PutioRadius
import io.putdotio.android.design.R as DesignR
import io.putdotio.android.isSupportedAvatarUrl
import io.putdotio.android.libraryNotices
import io.putdotio.android.playback.confirmedStreamingMethod
import io.putdotio.android.playback.playbackNotices
import io.putdotio.android.playback.playbackPreference
import io.putdotio.android.settings.AccountSettingsChange
import io.putdotio.android.settings.AccountSettingsContent
import io.putdotio.android.settings.AccountSettingsEvent
import io.putdotio.android.settings.AccountSettingsFailure
import io.putdotio.android.settings.AccountSettingsKey
import io.putdotio.android.settings.AccountSettingsMutation
import io.putdotio.android.settings.AccountSettingsPreferences
import io.putdotio.android.settings.AccountSettingsRepositoryResult
import io.putdotio.android.settings.AccountSettingsState
import io.putdotio.android.settings.AndroidAppConfigChange
import io.putdotio.android.settings.AndroidAppConfigContent
import io.putdotio.android.settings.AndroidAppConfigEvent
import io.putdotio.android.settings.AndroidAppConfigMutation
import io.putdotio.android.settings.AndroidAppConfigState
import io.putdotio.android.settings.AppDiagnostics
import io.putdotio.android.settings.StreamingMethod
import io.putdotio.android.settings.TunnelRouteOption
import io.putdotio.android.settings.putioFailure
import io.putdotio.android.settings.trashOff
import io.putdotio.android.telemetry.AnalyticsEvent
import io.putdotio.android.telemetry.ProductAnalytics
import io.putdotio.android.telemetry.telemetryNotices
import io.putdotio.android.tv.TvConfirmDialog
import io.putdotio.android.tv.TvQrCode
import io.putdotio.android.tv.auth.TvAccount
import io.putdotio.android.tv.files.TvSortSheet
import io.putdotio.android.tv.files.tvLabel
import io.putdotio.android.tv.rememberTvPaneHasFocus
import io.putdotio.sdk.files.PlaybackPreference
import io.putdotio.android.account.R as AccountR
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal const val TV_ACCOUNT_STORAGE_TAG = "tv-account-storage"

internal enum class TvAccountGroup(@StringRes val label: Int, @DrawableRes val icon: Int) {
    Library(R.string.tv_account_group_library, R.drawable.ic_ph_books),
    Playback(R.string.tv_account_group_playback, R.drawable.ic_ph_play_circle),
    Subtitles(R.string.tv_account_group_subtitles, R.drawable.ic_ph_subtitles),
    Privacy(R.string.tv_account_group_privacy, R.drawable.ic_ph_shield_check),
    About(R.string.tv_account_group_about, R.drawable.ic_ph_info),
    ;

    val focusKey: String get() = "group:$name"
}

internal enum class TvAccountSheet {
    Proxy,
    PlayedAfter,
    PlaybackMethod,
    DefaultSort,
    PrivacyPolicy,
    ServicesWeUse,
    OpenSourceNotice,
    Libraries,
    LibraryLicense,
    ManageAccount,
    TrashOff,
    ResumeOff,
    ResetSorts,
    SignOut,
}

private object RowKey {
    const val SIGN_OUT = "sign-out"
    const val MANAGE_ACCOUNT = "manage-account"
    const val MANAGE_TRASH = "manage-trash"
    const val TRASH = "trash"
    const val DEFAULT_SORT = "default-sort"
    const val RESET_SORTS = "reset-sorts"
    const val HISTORY = "history"
    const val SHOW_HOME = "show-home"
    const val RESUME = "resume"
    const val AUTOPLAY = "autoplay"
    const val PLAYBACK_METHOD = "playback-method"
    const val PROXY = "proxy"
    const val PLAYED_AFTER = "played-after"
    const val SHOW_SUBTITLES = "show-subtitles"
    const val PICK_SUBTITLES = "pick-subtitles"
    const val DIAGNOSTICS = "diagnostics"
    const val ANALYTICS = "analytics"
    const val PRIVACY_POLICY = "privacy-policy"
    const val SERVICES = "services"
    const val VERSION = "version"
    const val CHANNEL = "channel"
    const val DEVICE = "device"
    const val ANDROID = "android"
    const val PLAYER = "player"
    const val RETRY_SETTINGS = "retry-settings"
    const val RETRY_CONFIG = "retry-config"
    const val RETRY_CHANGE = "retry-change"
    const val RETRY_CONFIG_CHANGE = "retry-config-change"

    const val LIBRARIES = "open-source-libraries"

    fun notice(index: Int): String = "open-source-notice-$index"
}

@Composable
internal fun TvAccountScreen(
    account: TvAccount,
    settingsState: AccountSettingsState,
    appConfigState: AndroidAppConfigState,
    onSettingsEvent: (AccountSettingsEvent) -> Boolean,
    onAppConfigEvent: (AndroidAppConfigEvent) -> Boolean,
    onSignOut: () -> Unit,
    paneFocus: FocusRequester,
    modifier: Modifier = Modifier,
    trashSizeBytes: Long? = null,
    trashPane: (@Composable (paneFocus: FocusRequester) -> Unit)? = null,
    loadTunnelRoutes: suspend () -> AccountSettingsRepositoryResult<List<TunnelRouteOption>> = {
        AccountSettingsRepositoryResult.Failure(
            AccountSettingsFailure.Putio(
                PutioFailure.Unexpected(IllegalStateException("Tunnel routes are unavailable")),
            ),
        )
    },
    sessionKey: Any? = null,
    showHome: TvShowHome? = null,
) = key(sessionKey) {
    var showingTrash by rememberSaveable { mutableStateOf(false) }
    val group = rememberSaveable { mutableStateOf(TvAccountGroup.Library) }
    val opened = rememberSaveable { mutableStateOf(TvAccountGroup.Library) }
    val lastFocus = rememberSaveable { mutableStateOf<String?>(null) }
    if (trashPane != null && showingTrash) {
        LaunchedEffect(Unit) { ProductAnalytics.capture(AnalyticsEvent.ScreenViewed(AnalyticsEvent.Screen.Trash)) }
        BackHandler { showingTrash = false }
        trashPane(paneFocus)
    } else {
        TvAccountBody(
            account = account,
            settingsState = settingsState,
            appConfigState = appConfigState,
            onSettingsEvent = onSettingsEvent,
            onAppConfigEvent = onAppConfigEvent,
            onSignOut = onSignOut,
            paneFocus = paneFocus,
            modifier = modifier,
            trashSizeBytes = trashSizeBytes,
            onManageTrash = if (trashPane == null) null else ({ showingTrash = true }),
            group = group,
            opened = opened,
            lastFocus = lastFocus,
            loadTunnelRoutes = loadTunnelRoutes,
            showHome = showHome,
        )
    }
}

internal class TvShowHome(val shown: Boolean, val onChange: (Boolean) -> Unit)

private class TvLibraryRows(val trashSizeBytes: Long?, val onManageTrash: (() -> Unit)?, val showHome: TvShowHome?)

private class TvAccountFocus {
    private val requesters = mutableMapOf<String, FocusRequester>()
    private val present = mutableSetOf<String>()
    private val fallbacks = mutableMapOf<String, String>()

    fun requester(key: String): FocusRequester = requesters.getOrPut(key) { FocusRequester() }

    fun attach(key: String, fallback: String?) {
        present += key
        if (fallback != null) fallbacks[key] = fallback
    }

    fun detach(key: String) {
        present -= key
    }

    fun resolve(key: String?, home: String): FocusRequester {
        var current = key
        while (current != null && current !in present) current = fallbacks[current]
        return requester(current ?: home)
    }
}

private class TvAccountContext(
    val focus: TvAccountFocus,
    val lastFocus: MutableState<String?>,
    val refocus: MutableIntState,
    val hasFocus: () -> Boolean,
)

@Composable
private fun Modifier.accountFocus(context: TvAccountContext, key: String, fallback: String? = null): Modifier {
    DisposableEffect(key) {
        context.focus.attach(key, fallback)
        onDispose {
            context.focus.detach(key)
            if (context.lastFocus.value == key && context.hasFocus()) context.refocus.intValue += 1
        }
    }
    return focusRequester(context.focus.requester(key))
        .onFocusChanged { if (it.isFocused) context.lastFocus.value = key }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
// The body owns the pane's focus and sheet state, so it takes the screen's hoisted state and callbacks directly.
@Suppress("LongParameterList")
private fun TvAccountBody(
    account: TvAccount,
    settingsState: AccountSettingsState,
    appConfigState: AndroidAppConfigState,
    onSettingsEvent: (AccountSettingsEvent) -> Boolean,
    onAppConfigEvent: (AndroidAppConfigEvent) -> Boolean,
    onSignOut: () -> Unit,
    paneFocus: FocusRequester,
    modifier: Modifier,
    trashSizeBytes: Long?,
    onManageTrash: (() -> Unit)?,
    group: MutableState<TvAccountGroup>,
    opened: MutableState<TvAccountGroup>,
    lastFocus: MutableState<String?>,
    loadTunnelRoutes: suspend () -> AccountSettingsRepositoryResult<List<TunnelRouteOption>>,
    showHome: TvShowHome?,
) {
    var sheet by rememberSaveable { mutableStateOf<TvAccountSheet?>(null) }
    var notice by rememberSaveable { mutableIntStateOf(0) }
    var library by rememberSaveable { mutableIntStateOf(0) }
    val resources = LocalResources.current
    val libraries by produceState(emptyList<LibraryNotice>()) {
        value = withContext(Dispatchers.IO) {
            libraryNotices(resources.openRawResource(R.raw.aboutlibraries).bufferedReader().use { it.readText() })
        }
    }
    val focus = remember { TvAccountFocus() }
    val paneHasFocus = rememberTvPaneHasFocus()
    val refocus = remember { mutableIntStateOf(0) }
    val context = remember { TvAccountContext(focus, lastFocus, refocus) { paneHasFocus.value } }
    val sheetOpen = rememberUpdatedState(sheet != null)
    val entry = { focus.resolve(lastFocus.value, group.value.focusKey) }
    val rightPane = remember { FocusRequester() }
    val shownTrashSize = trashSizeBytes.takeUnless { settingsState.trashOff }
    val open = { next: TvAccountSheet, from: String ->
        lastFocus.value = from
        notice = OPEN_SOURCE_NOTICES.indices.firstOrNull { RowKey.notice(it) == from } ?: notice
        sheet = next
    }

    val wasOpen = remember { mutableStateOf(false) }
    LaunchedEffect(sheet != null) {
        val closing = wasOpen.value && sheet == null
        wasOpen.value = sheet != null
        if (!closing || !paneHasFocus.value) return@LaunchedEffect
        withFrameNanos {}
        if (paneHasFocus.value) entry().requestFocus()
    }
    LaunchedEffect(refocus.intValue) {
        if (refocus.intValue == 0) return@LaunchedEffect
        withFrameNanos {}
        if (paneHasFocus.value && !sheetOpen.value) entry().requestFocus()
    }
    LaunchedEffect(Unit) {
        withFrameNanos {}
        if (paneHasFocus.value && !sheetOpen.value) entry().requestFocus()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(top = PANE_TOP)
            .focusRequester(paneFocus)
            .onFocusChanged { if (it.hasFocus) paneHasFocus.value = true }
            .focusProperties {
                enter = { entry() }
                exit = {
                    paneHasFocus.value = false
                    FocusRequester.Default
                }
            }
            .focusGroup(),
    ) {
        TvAccountGroups(
            account = account,
            trashSizeBytes = shownTrashSize,
            group = group,
            opened = opened,
            context = context,
            rightPane = rightPane,
            onSignOut = { open(TvAccountSheet.SignOut, RowKey.SIGN_OUT) },
        )
        TvAccountGroupRows(
            group = group,
            opened = opened,
            focus = focus,
            rightPane = rightPane,
            rows = TvAccountRowsScope(
                context = context,
                settingsState = settingsState,
                appConfigState = appConfigState,
                onSettingsEvent = onSettingsEvent,
                onAppConfigEvent = onAppConfigEvent,
                open = open,
            ),
            library = TvLibraryRows(shownTrashSize, onManageTrash.takeUnless { settingsState.trashOff }, showHome),
            playbackPreference = appConfigState.playbackPreference(),
        )
    }

    TvAccountSheets(
        sheet = sheet,
        settingsState = settingsState,
        appConfigState = appConfigState,
        onSettingsEvent = onSettingsEvent,
        onAppConfigEvent = onAppConfigEvent,
        onSignOut = onSignOut,
        loadTunnelRoutes = loadTunnelRoutes,
        notice = notice,
        libraries = libraries,
        library = library,
        onOpenLibrary = { index ->
            library = index
            sheet = TvAccountSheet.LibraryLicense
        },
        onCloseLibrary = { sheet = TvAccountSheet.Libraries },
        returnFocus = { key -> focus.requester(key) },
        onClose = { sheet = null },
    )
}

@Composable
private fun TvAccountGroups(
    account: TvAccount,
    trashSizeBytes: Long?,
    group: MutableState<TvAccountGroup>,
    opened: MutableState<TvAccountGroup>,
    context: TvAccountContext,
    rightPane: FocusRequester,
    onSignOut: () -> Unit,
) {
    Column(
        modifier = Modifier
            .offset(x = -GROUP_INSET)
            .width(LEFT_WIDTH)
            .focusProperties { right = rightPane },
    ) {
        TvAccountIdentity(account)
        TvStorageCard(account)
        Spacer(Modifier.height(12.dp))
        val androidContext = LocalContext.current
        val libraryValue = trashSizeBytes?.let {
            val size = Formatter.formatShortFileSize(androidContext, it.coerceAtLeast(0L))
            tvMonoArguments(R.string.tv_account_library_value, size)
        }
        TvAccountGroup.entries.forEach { item ->
            TvAccountGroupRow(
                title = stringResource(item.label),
                icon = item.icon,
                selected = group.value == item,
                onClick = { rightPane.requestFocus() },
                value = when (item) {
                    TvAccountGroup.Library -> libraryValue
                    TvAccountGroup.About -> monoText(BuildConfig.VERSION_NAME)
                    else -> null
                },
                modifier = Modifier
                    .accountFocus(context, item.focusKey)
                    .onFocusChanged { if (it.isFocused) group.value = item },
            )
        }
        Spacer(Modifier.height(8.dp))
        TvAccountGroupRow(
            title = stringResource(R.string.tv_account_sign_out),
            icon = null,
            selected = false,
            onClick = onSignOut,
            danger = true,
            caret = false,
            modifier = Modifier
                .accountFocus(context, RowKey.SIGN_OUT, group.value.focusKey)
                .onFocusChanged { if (it.isFocused) group.value = opened.value },
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TvAccountGroupRows(
    group: MutableState<TvAccountGroup>,
    opened: MutableState<TvAccountGroup>,
    focus: TvAccountFocus,
    rightPane: FocusRequester,
    rows: TvAccountRowsScope,
    library: TvLibraryRows,
    playbackPreference: PlaybackPreference,
) {
    Column(
        modifier = Modifier
            .padding(start = RIGHT_START)
            .fillMaxWidth()
            .focusRequester(rightPane)
            .onFocusChanged { if (it.hasFocus) opened.value = group.value }
            .focusProperties {
                exit = { direction ->
                    if (direction == FocusDirection.Left) {
                        focus.requester(group.value.focusKey)
                    } else {
                        FocusRequester.Default
                    }
                }
            }
            .focusGroup()
            .verticalScroll(rememberScrollState()),
    ) {
        TvGroupLabel(stringResource(group.value.label))
        when (group.value) {
            TvAccountGroup.Library -> rows.Library(library)
            TvAccountGroup.Playback -> rows.Playback()
            TvAccountGroup.Subtitles -> rows.Subtitles()
            TvAccountGroup.Privacy -> rows.Privacy(rows.open)
            TvAccountGroup.About -> rows.About(playbackPreference)
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
// One exhaustive when maps every TvAccountSheet to its sheet; each branch needs the settings and config callbacks.
@Suppress("LongParameterList", "CyclomaticComplexMethod")
private fun TvAccountSheets(
    sheet: TvAccountSheet?,
    settingsState: AccountSettingsState,
    appConfigState: AndroidAppConfigState,
    onSettingsEvent: (AccountSettingsEvent) -> Boolean,
    onAppConfigEvent: (AndroidAppConfigEvent) -> Boolean,
    onSignOut: () -> Unit,
    loadTunnelRoutes: suspend () -> AccountSettingsRepositoryResult<List<TunnelRouteOption>>,
    notice: Int,
    libraries: List<LibraryNotice>,
    library: Int,
    onOpenLibrary: (Int) -> Unit,
    onCloseLibrary: () -> Unit,
    returnFocus: (String) -> FocusRequester,
    onClose: () -> Unit,
) {
    val settings = (settingsState.content as? AccountSettingsContent.Ready)?.preferences
    val config = (appConfigState.content as? AndroidAppConfigContent.Ready)?.preferences
    val change = { change: AccountSettingsChange ->
        onClose()
        onSettingsEvent(AccountSettingsEvent.ChangeRequested(change))
    }
    when (sheet) {
        TvAccountSheet.Proxy -> if (settings != null) {
            TvTunnelRouteSheet(
                selected = settings.tunnelRoute,
                loadRoutes = loadTunnelRoutes,
                onSelect = { change(AccountSettingsChange.Route(it)) },
                onDismiss = onClose,
                returnFocus = returnFocus(RowKey.PROXY),
            )
        }
        TvAccountSheet.PlayedAfter -> if (settings != null) {
            TvPlayedThresholdSheet(
                selected = settings.playedThreshold,
                onSelect = { change(AccountSettingsChange.PlayedAfter(it)) },
                onDismiss = onClose,
                returnFocus = returnFocus(RowKey.PLAYED_AFTER),
            )
        }
        TvAccountSheet.PlaybackMethod -> if (config != null) {
            TvPlaybackMethodSheet(
                selected = config.streamingMethod,
                onSelect = {
                    onClose()
                    onAppConfigEvent(AndroidAppConfigEvent.ChangeRequested(AndroidAppConfigChange.PlaybackMethod(it)))
                },
                onDismiss = onClose,
                returnFocus = returnFocus(RowKey.PLAYBACK_METHOD),
            )
        }
        TvAccountSheet.DefaultSort -> if (settings != null) {
            TvSortSheet(
                title = stringResource(R.string.tv_account_default_sort),
                selected = settings.defaultSort,
                onSelect = { change(AccountSettingsChange.Sort(it)) },
                onDismiss = onClose,
                returnFocus = returnFocus(RowKey.DEFAULT_SORT),
            )
        }
        TvAccountSheet.PrivacyPolicy -> TvQrSheet(
            title = stringResource(AccountR.string.privacy_policy),
            url = PrivacyLinks.POLICY,
            onDismiss = onClose,
            returnFocus = returnFocus(RowKey.PRIVACY_POLICY),
        )
        TvAccountSheet.ServicesWeUse -> TvQrSheet(
            title = stringResource(AccountR.string.privacy_services_we_use),
            url = PrivacyLinks.SERVICES_WE_USE,
            onDismiss = onClose,
            returnFocus = returnFocus(RowKey.SERVICES),
        )
        TvAccountSheet.OpenSourceNotice -> OPEN_SOURCE_NOTICES.getOrNull(notice)?.let {
            val styledTitle = tvOpenSourceName(it.name, it.version)
            TvQrSheet(
                title = styledTitle.text,
                styledTitle = styledTitle,
                url = it.sourceUrl,
                onDismiss = onClose,
                returnFocus = returnFocus(RowKey.notice(notice)),
            )
        }
        TvAccountSheet.Libraries -> if (libraries.isNotEmpty()) {
            TvLibrariesSheet(
                libraries = libraries,
                selected = library,
                onOpen = onOpenLibrary,
                onDismiss = onClose,
                returnFocus = returnFocus(RowKey.LIBRARIES),
            )
        }
        TvAccountSheet.LibraryLicense -> libraries.getOrNull(library)?.let { notice ->
            notice.url?.let { url ->
                val styledTitle = tvOpenSourceName(notice.name, notice.version)
                TvQrSheet(
                    title = styledTitle.text,
                    styledTitle = styledTitle,
                    url = url,
                    onDismiss = onCloseLibrary,
                    returnFocus = null,
                )
            }
        }
        TvAccountSheet.ManageAccount -> TvQrSheet(
            title = stringResource(R.string.tv_account_manage_account),
            url = MANAGE_ACCOUNT_URL,
            onDismiss = onClose,
            returnFocus = returnFocus(RowKey.MANAGE_ACCOUNT),
        )
        TvAccountSheet.TrashOff -> TvConfirmDialog(
            title = stringResource(R.string.tv_account_trash_disable_title),
            message = stringResource(R.string.tv_account_trash_disable_message),
            confirmLabel = stringResource(R.string.tv_account_turn_off),
            onConfirm = { change(AccountSettingsChange(AccountSettingsKey.Trash, enabled = false)) },
            onDismiss = onClose,
            destructive = true,
            titleStyle = TvAccountType.dialogTitle,
        )
        TvAccountSheet.ResumeOff -> TvConfirmDialog(
            title = stringResource(R.string.tv_account_resume_disable_title),
            message = stringResource(R.string.tv_account_resume_disable_message),
            confirmLabel = stringResource(R.string.tv_account_turn_off),
            onConfirm = { change(AccountSettingsChange(AccountSettingsKey.ResumePlayback, enabled = false)) },
            onDismiss = onClose,
            destructive = true,
            titleStyle = TvAccountType.dialogTitle,
        )
        TvAccountSheet.ResetSorts -> TvConfirmDialog(
            title = stringResource(R.string.tv_account_reset_sorts_title),
            message = stringResource(R.string.tv_account_reset_sorts_message),
            confirmLabel = stringResource(R.string.tv_account_reset),
            onConfirm = { change(AccountSettingsChange.ResetFolderSorts) },
            onDismiss = onClose,
            destructive = true,
            titleStyle = TvAccountType.dialogTitle,
        )
        TvAccountSheet.SignOut -> TvConfirmDialog(
            title = stringResource(R.string.tv_account_sign_out_title),
            message = stringResource(R.string.tv_account_sign_out_message),
            confirmLabel = stringResource(R.string.tv_account_sign_out),
            onConfirm = {
                onClose()
                onSignOut()
            },
            onDismiss = onClose,
            destructive = true,
            titleStyle = TvAccountType.dialogTitle,
        )
        null -> Unit
    }
}

private class TvAccountRowsScope(
    val context: TvAccountContext,
    val settingsState: AccountSettingsState,
    val appConfigState: AndroidAppConfigState,
    val onSettingsEvent: (AccountSettingsEvent) -> Boolean,
    val onAppConfigEvent: (AndroidAppConfigEvent) -> Boolean,
    val open: (TvAccountSheet, String) -> Unit,
) {
    private val settings = (settingsState.content as? AccountSettingsContent.Ready)?.preferences
    private val config = (appConfigState.content as? AndroidAppConfigContent.Ready)?.preferences
    private val settingsControls = settingsState.controlsEnabled()
    private val configControls = appConfigState.controlsEnabled()

    private fun toggle(key: AccountSettingsKey, enabled: Boolean) {
        if (settingsControls) onSettingsEvent(AccountSettingsEvent.ChangeRequested(AccountSettingsChange(key, enabled)))
    }

    @Composable
    fun Library(library: TvLibraryRows) {
        val trashSizeBytes = library.trashSizeBytes
        val onManageTrash = library.onManageTrash
        val showHome = library.showHome
        val context = LocalContext.current
        val rows = buildList<@Composable (TvSegment) -> Unit> {
            if (onManageTrash != null) {
                add { segment ->
                    TvSettingRow(
                        title = stringResource(R.string.tv_account_manage_trash),
                        icon = R.drawable.ic_ph_trash,
                        segment = segment,
                        onClick = onManageTrash,
                        modifier = Modifier.accountFocus(this@TvAccountRowsScope.context, RowKey.MANAGE_TRASH),
                    ) { focused ->
                        trashSizeBytes?.let {
                            val size = Formatter.formatShortFileSize(context, it.coerceAtLeast(0L))
                            TvSettingValue(monoText(size), focused)
                        }
                    }
                }
            }
            settings?.let { preferences ->
                add { segment ->
                    TvSwitchSettingRow(
                        title = stringResource(R.string.tv_account_trash_enabled),
                        icon = R.drawable.ic_ph_trash_simple,
                        checked = preferences.trashEnabled,
                        segment = segment,
                        onToggle = { enabled ->
                            when {
                                !settingsControls -> Unit
                                enabled -> toggle(AccountSettingsKey.Trash, true)
                                else -> open(TvAccountSheet.TrashOff, RowKey.TRASH)
                            }
                        },
                        modifier = Modifier.accountFocus(this@TvAccountRowsScope.context, RowKey.TRASH),
                    )
                }
                add { segment ->
                    TvSettingRow(
                        title = stringResource(R.string.tv_account_default_sort),
                        icon = R.drawable.ic_ph_sort_ascending,
                        segment = segment,
                        onClick = { if (settingsControls) open(TvAccountSheet.DefaultSort, RowKey.DEFAULT_SORT) },
                        modifier = Modifier.accountFocus(this@TvAccountRowsScope.context, RowKey.DEFAULT_SORT),
                    ) { focused ->
                        val sort = preferences.defaultSort?.tvLabel() ?: R.string.tv_account_default_sort_unset
                        TvSettingValue(AnnotatedString(stringResource(sort)), focused)
                    }
                }
                add { segment ->
                    TvSettingRow(
                        title = stringResource(R.string.tv_account_reset_sorts),
                        icon = R.drawable.ic_ph_arrow_counter_clockwise,
                        segment = segment,
                        onClick = { if (settingsControls) open(TvAccountSheet.ResetSorts, RowKey.RESET_SORTS) },
                        modifier = Modifier.accountFocus(this@TvAccountRowsScope.context, RowKey.RESET_SORTS),
                    )
                }
                add { segment ->
                    TvSwitchSettingRow(
                        title = stringResource(R.string.tv_account_history_enabled),
                        icon = R.drawable.ic_ph_clock_counter_clockwise,
                        checked = preferences.historyEnabled,
                        segment = segment,
                        onToggle = { toggle(AccountSettingsKey.History, it) },
                        modifier = Modifier.accountFocus(this@TvAccountRowsScope.context, RowKey.HISTORY),
                    )
                }
            }
            showHome?.let { home ->
                add { segment ->
                    TvSwitchSettingRow(
                        title = stringResource(R.string.tv_account_show_home),
                        icon = R.drawable.ic_ph_house,
                        checked = home.shown,
                        segment = segment,
                        onToggle = home.onChange,
                        modifier = Modifier.accountFocus(this@TvAccountRowsScope.context, RowKey.SHOW_HOME),
                    )
                }
            }
        }
        Segments(rows)
        SettingsStatus()
        ChangeFailure(LIBRARY_KEYS)
    }

    @Composable
    fun Playback() {
        val rows = buildList<@Composable (TvSegment) -> Unit> {
            settings?.let { preferences ->
                add { segment ->
                    TvSwitchSettingRow(
                        title = stringResource(R.string.tv_account_resume_playback),
                        icon = R.drawable.ic_ph_play_circle,
                        checked = preferences.resumePlayback,
                        segment = segment,
                        onToggle = { enabled ->
                            when {
                                !settingsControls -> Unit
                                enabled -> toggle(AccountSettingsKey.ResumePlayback, true)
                                else -> open(TvAccountSheet.ResumeOff, RowKey.RESUME)
                            }
                        },
                        modifier = Modifier.accountFocus(context, RowKey.RESUME),
                    )
                }
                if (preferences.resumePlayback) {
                    add { segment ->
                        TvSettingRow(
                            title = stringResource(R.string.tv_account_played_after),
                            icon = DesignR.drawable.ic_ph_eye,
                            segment = segment,
                            onClick = { if (settingsControls) open(TvAccountSheet.PlayedAfter, RowKey.PLAYED_AFTER) },
                            modifier = Modifier.accountFocus(context, RowKey.PLAYED_AFTER),
                        ) { focused ->
                            val label = tvPlayedThresholdLabel(preferences.playedThreshold)
                            val value = if (preferences.playedThreshold.percent == 0) {
                                AnnotatedString(label)
                            } else {
                                AnnotatedString(label, listOf(AnnotatedString.Range(monoSpan(), 0, label.length)))
                            }
                            TvSettingValue(value, focused)
                        }
                    }
                }
            }
            config?.let { preferences ->
                add { segment ->
                    TvSwitchSettingRow(
                        title = stringResource(R.string.tv_account_autoplay_next),
                        icon = R.drawable.ic_ph_skip_forward,
                        checked = preferences.autoplayNextVideo,
                        segment = segment,
                        onToggle = {
                            if (configControls) {
                                onAppConfigEvent(
                                    AndroidAppConfigEvent.ChangeRequested(AndroidAppConfigChange.AutoplayNextVideo(it)),
                                )
                            }
                        },
                        modifier = Modifier.accountFocus(context, RowKey.AUTOPLAY),
                    )
                }
                add { segment ->
                    TvSettingRow(
                        title = stringResource(PlaybackR.string.playback_method),
                        icon = R.drawable.ic_ph_film_strip,
                        segment = segment,
                        onClick = { if (configControls) open(TvAccountSheet.PlaybackMethod, RowKey.PLAYBACK_METHOD) },
                        modifier = Modifier.accountFocus(context, RowKey.PLAYBACK_METHOD),
                    ) { focused ->
                        val method = stringResource(preferences.streamingMethod.tvLabel())
                        TvSettingValue(AnnotatedString(method), focused)
                    }
                }
            }
            settings?.let { preferences ->
                add { segment ->
                    TvSettingRow(
                        title = stringResource(R.string.tv_account_proxy),
                        icon = R.drawable.ic_ph_globe_simple,
                        segment = segment,
                        onClick = { if (settingsControls) open(TvAccountSheet.Proxy, RowKey.PROXY) },
                        modifier = Modifier.accountFocus(context, RowKey.PROXY),
                    ) { focused ->
                        TvSettingValue(AnnotatedString(preferences.tunnelRoute.tvLabel()), focused)
                    }
                }
            }
        }
        Segments(rows)
        SettingsStatus()
        ConfigStatus()
        ChangeFailure(PLAYBACK_KEYS)
        ConfigChangeFailure()
    }

    @Composable
    fun Subtitles() {
        val rows = buildList<@Composable (TvSegment) -> Unit> {
            settings?.let { preferences ->
                add { segment ->
                    TvSwitchSettingRow(
                        title = stringResource(R.string.tv_account_show_subtitles),
                        icon = R.drawable.ic_ph_subtitles,
                        checked = preferences.showSubtitles,
                        segment = segment,
                        onToggle = { toggle(AccountSettingsKey.ShowSubtitles, it) },
                        modifier = Modifier.accountFocus(context, RowKey.SHOW_SUBTITLES),
                    )
                }
                if (preferences.showSubtitles) {
                    add { segment ->
                        TvSwitchSettingRow(
                            title = stringResource(R.string.tv_account_auto_select_subtitles),
                            icon = R.drawable.ic_ph_list_checks,
                            checked = preferences.autoSelectSubtitles,
                            segment = segment,
                            onToggle = { toggle(AccountSettingsKey.AutoSelectSubtitles, it) },
                            modifier = Modifier.accountFocus(context, RowKey.PICK_SUBTITLES),
                        )
                    }
                }
            }
        }
        Segments(rows)
        SettingsStatus()
        ChangeFailure(SUBTITLE_KEYS)
    }

    @Composable
    fun Privacy(open: (TvAccountSheet, String) -> Unit) {
        val rows = buildList<@Composable (TvSegment) -> Unit> {
            add { segment ->
                TvSettingRow(
                    title = stringResource(AccountR.string.privacy_strictly_necessary),
                    description = stringResource(AccountR.string.privacy_strictly_necessary_description),
                    icon = R.drawable.ic_ph_lock_simple,
                    segment = segment,
                    focusable = false,
                ) { focused ->
                    val state = stringResource(AccountR.string.privacy_strictly_necessary_state)
                    TvSettingValue(AnnotatedString(state), focused)
                }
            }
            settings?.let { preferences ->
                add { segment ->
                    TvSwitchSettingRow(
                        title = stringResource(AccountR.string.privacy_diagnostics),
                        description = stringResource(AccountR.string.privacy_diagnostics_description),
                        icon = R.drawable.ic_ph_bug,
                        checked = preferences.diagnosticsEnabled,
                        segment = segment,
                        onToggle = { toggle(AccountSettingsKey.Diagnostics, it) },
                        modifier = Modifier.accountFocus(context, RowKey.DIAGNOSTICS),
                    )
                }
                add { segment ->
                    TvSwitchSettingRow(
                        title = stringResource(AccountR.string.privacy_product_analytics),
                        description = stringResource(AccountR.string.privacy_product_analytics_description),
                        icon = R.drawable.ic_ph_chart_bar,
                        checked = preferences.productAnalyticsEnabled,
                        segment = segment,
                        onToggle = { toggle(AccountSettingsKey.ProductAnalytics, it) },
                        modifier = Modifier.accountFocus(context, RowKey.ANALYTICS),
                    )
                }
            }
        }
        Segments(rows)
        SettingsStatus()
        ChangeFailure(PRIVACY_KEYS)
        Text(
            text = stringResource(AccountR.string.privacy_controls_footer),
            style = TvAccountType.footnote,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        val qr = AnnotatedString(stringResource(R.string.tv_account_qr_value))
        TvSegments {
            TvSettingRow(
                title = stringResource(AccountR.string.privacy_policy),
                icon = R.drawable.ic_ph_file_text,
                segment = TvSegment.First,
                onClick = { open(TvAccountSheet.PrivacyPolicy, RowKey.PRIVACY_POLICY) },
                modifier = Modifier.accountFocus(context, RowKey.PRIVACY_POLICY),
            ) { focused -> TvSettingValue(qr, focused) }
            TvSettingRow(
                title = stringResource(AccountR.string.privacy_services_we_use),
                icon = R.drawable.ic_ph_list_bullets,
                segment = TvSegment.Last,
                onClick = { open(TvAccountSheet.ServicesWeUse, RowKey.SERVICES) },
                modifier = Modifier.accountFocus(context, RowKey.SERVICES),
            ) { focused -> TvSettingValue(qr, focused) }
        }
    }

    @Composable
    fun About(playbackPreference: PlaybackPreference) {
        val diagnostics = tvAppDiagnostics(playbackPreference, appConfigState.confirmedStreamingMethod())
        val channel = when (diagnostics.releaseChannel) {
            AppDiagnostics.ReleaseChannel.Stable -> R.string.tv_account_about_channel_stable
            AppDiagnostics.ReleaseChannel.Internal -> R.string.tv_account_about_channel_internal
        }
        val version =
            stringResource(R.string.tv_account_about_version_value, diagnostics.appVersion, diagnostics.versionCode)
        val facts = listOf(
            Triple(RowKey.VERSION, R.drawable.ic_ph_info, R.string.tv_account_about_version) to monoText(version),
            Triple(RowKey.CHANNEL, R.drawable.ic_ph_broadcast, R.string.tv_account_about_channel) to
                AnnotatedString(stringResource(channel)),
            Triple(RowKey.DEVICE, R.drawable.ic_ph_television, R.string.tv_account_device) to
                AnnotatedString(stringResource(R.string.tv_account_device_value, Build.MANUFACTURER, Build.MODEL)),
            Triple(RowKey.ANDROID, R.drawable.ic_ph_android_logo, R.string.tv_account_about_android_tv) to
                monoText(Build.VERSION.RELEASE),
            Triple(RowKey.PLAYER, R.drawable.ic_ph_play, R.string.tv_account_about_player) to
                AnnotatedString(stringResource(PlaybackR.string.playback_player_name)),
        )
        TvSegments {
            facts.forEachIndexed { index, (fact, value) ->
                val (rowKey, icon, title) = fact
                TvSettingRow(
                    title = stringResource(title),
                    icon = icon,
                    segment = segmentOf(index, facts.size + 1),
                    modifier = Modifier.accountFocus(context, rowKey),
                ) { focused -> TvSettingValue(value, focused) }
            }
            TvSupportQr(diagnostics.supportText(), segmentOf(facts.size, facts.size + 1))
        }
        OpenSourceNotices()
        Spacer(Modifier.height(16.dp))
        TvSegments {
            TvSettingRow(
                title = stringResource(R.string.tv_account_manage_account),
                icon = R.drawable.ic_ph_user_circle,
                segment = TvSegment.Only,
                onClick = { open(TvAccountSheet.ManageAccount, RowKey.MANAGE_ACCOUNT) },
                modifier = Modifier.accountFocus(context, RowKey.MANAGE_ACCOUNT),
            ) { focused -> TvSettingValue(AnnotatedString(stringResource(R.string.tv_account_qr_value)), focused) }
        }
    }

    @Composable
    private fun OpenSourceNotices() {
        Text(
            text = stringResource(R.string.tv_account_open_source_licenses),
            style = TvAccountType.footnote,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
        )
        val qr = AnnotatedString(stringResource(R.string.tv_account_qr_value))
        val rows = OPEN_SOURCE_NOTICES.size + 1
        TvSegments {
            OPEN_SOURCE_NOTICES.forEachIndexed { index, notice ->
                val styledTitle = tvOpenSourceName(notice.name, notice.version)
                TvSettingRow(
                    title = styledTitle.text,
                    styledTitle = styledTitle,
                    icon = R.drawable.ic_ph_file_text,
                    segment = segmentOf(index, rows),
                    description = stringResource(
                        R.string.tv_account_open_source_terms,
                        notice.license,
                        notice.copyright,
                    ),
                    onClick = { open(TvAccountSheet.OpenSourceNotice, RowKey.notice(index)) },
                    modifier = Modifier.accountFocus(context, RowKey.notice(index)),
                ) { focused -> TvSettingValue(qr, focused) }
            }
            TvSettingRow(
                title = stringResource(R.string.tv_account_open_source_libraries),
                icon = R.drawable.ic_ph_file_text,
                segment = segmentOf(OPEN_SOURCE_NOTICES.size, rows),
                onClick = { open(TvAccountSheet.Libraries, RowKey.LIBRARIES) },
                modifier = Modifier.accountFocus(context, RowKey.LIBRARIES),
            )
        }
    }

    @Composable
    private fun Segments(rows: List<@Composable (TvSegment) -> Unit>) {
        if (rows.isEmpty()) return
        TvSegments { rows.forEachIndexed { index, row -> row(segmentOf(index, rows.size)) } }
    }

    @Composable
    private fun SettingsStatus() {
        when (val content = settingsState.content) {
            is AccountSettingsContent.Loading -> TvAccountStatus(stringResource(R.string.tv_account_settings_loading))
            is AccountSettingsContent.Failed -> TvAccountNotice(
                text = stringResource(R.string.tv_account_settings_error, content.failure.tvMessageText()),
                action = stringResource(R.string.tv_state_try_again).takeUnless {
                    content.failure.putioFailure is PutioFailure.AuthenticationRequired
                },
                onAction = { onSettingsEvent(AccountSettingsEvent.RetryLoad) },
                modifier = Modifier.accountFocus(context, RowKey.RETRY_SETTINGS),
            )
            is AccountSettingsContent.Ready -> Unit
        }
    }

    @Composable
    private fun ConfigStatus() {
        when (val content = appConfigState.content) {
            is AndroidAppConfigContent.Loading -> TvAccountStatus(stringResource(R.string.tv_account_playback_loading))
            is AndroidAppConfigContent.Failed -> TvAccountNotice(
                text = stringResource(R.string.tv_account_playback_error, content.failure.tvAppConfigMessageText()),
                action = stringResource(R.string.tv_state_try_again).takeUnless {
                    content.failure is PutioFailure.AuthenticationRequired
                },
                onAction = { onAppConfigEvent(AndroidAppConfigEvent.RetryLoad) },
                modifier = Modifier.accountFocus(context, RowKey.RETRY_CONFIG),
            )
            is AndroidAppConfigContent.Ready -> Unit
        }
    }

    @Composable
    private fun ChangeFailure(keys: Map<AccountSettingsKey, String>) {
        val failed = (settingsState.mutation as? AccountSettingsMutation.Failed) ?: return
        val rowKey = keys[failed.change.key] ?: return
        val message = when (failed.operation) {
            AccountSettingsMutation.Operation.Save -> R.string.tv_account_save_error
            AccountSettingsMutation.Operation.Refresh -> R.string.tv_account_refresh_error
        }
        TvAccountNotice(
            text = stringResource(message, failed.failure.tvMessageText()),
            action = stringResource(R.string.tv_state_try_again).takeUnless {
                failed.failure.putioFailure is PutioFailure.AuthenticationRequired
            },
            onAction = { onSettingsEvent(AccountSettingsEvent.RetryChange) },
            modifier = Modifier.accountFocus(context, RowKey.RETRY_CHANGE, fallback = rowKey),
        )
    }

    @Composable
    private fun ConfigChangeFailure() {
        val failed = (appConfigState.mutation as? AndroidAppConfigMutation.Failed) ?: return
        val rowKey = when (failed.change) {
            is AndroidAppConfigChange.PlaybackMethod -> RowKey.PLAYBACK_METHOD
            is AndroidAppConfigChange.AutoplayNextVideo -> RowKey.AUTOPLAY
            is AndroidAppConfigChange.RotateToLandscape,
            is AndroidAppConfigChange.PutioCastReceiver,
            AndroidAppConfigChange.ProductAnalyticsPromptAnswered,
            -> return
        }
        val message = when (failed.operation) {
            AndroidAppConfigMutation.Operation.Save -> R.string.tv_account_save_error
            AndroidAppConfigMutation.Operation.Refresh -> R.string.tv_account_refresh_error
        }
        TvAccountNotice(
            text = stringResource(message, failed.failure.tvAppConfigMessageText()),
            action = stringResource(R.string.tv_state_try_again).takeUnless {
                failed.failure is PutioFailure.AuthenticationRequired
            },
            onAction = { onAppConfigEvent(AndroidAppConfigEvent.RetryChange) },
            modifier = Modifier.accountFocus(context, RowKey.RETRY_CONFIG_CHANGE, fallback = rowKey),
        )
    }
}

@Composable
private fun TvAccountIdentity(account: TvAccount) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TvAccountAvatar(account)
        Column(Modifier.weight(1f)) {
            Text(
                account.username,
                style = TvAccountType.name,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                account.email,
                style = TvAccountType.email,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 1.5.dp),
            )
        }
    }
}

@Composable
private fun TvAccountAvatar(account: TvAccount) {
    val avatar = Modifier
        .size(AVATAR_SIZE)
        .clip(CircleShape)
        .background(PutioDesignTokens.componentBgActive)
    val resolved = account.avatarUrl?.takeIf(String::isSupportedAvatarUrl)
    Box(avatar, contentAlignment = Alignment.Center) {
        Text(
            account.username.take(1).uppercase(),
            style = TvAccountType.initial,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (resolved != null) {
            AsyncImage(
                model = resolved,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

@Composable
private fun TvStorageCard(account: TvAccount) {
    val context = LocalContext.current
    val storage = account.storage
    val size = Formatter.formatShortFileSize(context, storage.sizeBytes.coerceAtLeast(0L))
    val full = storage.isFull
    val (template, shown) = when {
        full -> AccountR.string.account_storage_full_value to storage.usedBytes
        storage.showOptimisticUsage -> R.string.tv_account_storage_free to storage.availableBytes
        else -> R.string.tv_account_storage_used to storage.usedBytes
    }
    val label = tvMonoArguments(template, Formatter.formatShortFileSize(context, shown.coerceAtLeast(0L)), size)
    val usedPercent = (storage.usedFraction * PERCENT).toInt()
    val warning = stringResource(AccountR.string.account_storage_full)
    val usage = stringResource(R.string.tv_account_storage_description, label.text, usedPercent)
    val description = if (full) "$usage. $warning" else usage
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(PutioRadius.large))
            .padding(start = 16.dp, top = 13.dp, end = 16.dp, bottom = 14.dp)
            .semantics(mergeDescendants = true) { contentDescription = "${account.username}. $description" },
    ) {
        Row {
            Text(
                stringResource(R.string.tv_account_storage),
                style = TvAccountType.storageTitle,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f).alignByBaseline(),
            )
            Text(
                label,
                style = TvAccountType.storageValue,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.alignByBaseline(),
            )
        }
        Box(
            modifier = Modifier
                .padding(top = STORAGE_BAR_TOP)
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(PutioRadius.progress))
                .background(PutioDesignTokens.componentBgActive)
                .testTag(TV_ACCOUNT_STORAGE_TAG),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(storage.usedFraction)
                    .height(4.dp)
                    .background(if (full) MaterialTheme.colorScheme.error else PutioDesignTokens.yellowSolid),
            )
        }
        if (full) TvStorageWarning(warning)
    }
}

@Composable
private fun TvStorageWarning(text: String) {
    Row(
        modifier = Modifier.padding(top = STORAGE_WARNING_TOP),
        horizontalArrangement = Arrangement.spacedBy(STORAGE_WARNING_GAP),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_ph_warning_circle_fill),
            contentDescription = null,
            tint = PutioDesignTokens.redTextSecondary,
            modifier = Modifier.padding(top = STORAGE_WARNING_GLYPH_TOP).size(STORAGE_WARNING_GLYPH),
        )
        Text(
            text,
            style = TvAccountType.footnote,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun TvSupportQr(supportText: String, segment: TvSegment) {
    val light = MaterialTheme.colorScheme.inverseSurface
    TvStaticSegment(segment) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TvQrCode(
                text = supportText,
                description = stringResource(R.string.tv_account_about_support_description),
                dark = MaterialTheme.colorScheme.background,
                light = light,
                quietZone = SUPPORT_QR_QUIET_ZONE,
                modifier = Modifier
                    .size(SUPPORT_QR_SIZE)
                    .clip(RoundedCornerShape(SUPPORT_QR_RADIUS))
                    .background(light)
                    .padding(SUPPORT_QR_PADDING),
            )
            Text(
                stringResource(R.string.tv_account_about_support),
                style = TvAccountType.footnote,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun monoText(text: String): AnnotatedString =
    AnnotatedString(text, spanStyles = listOf(AnnotatedString.Range(monoSpan(), 0, text.length)))

private fun monoSpan(): SpanStyle = TvAccountType.mono.toSpanStyle()

private fun AccountSettingsState.controlsEnabled(): Boolean =
    when (val current = mutation) {
        AccountSettingsMutation.Idle -> true
        is AccountSettingsMutation.Saving -> false
        is AccountSettingsMutation.Failed -> current.failure.putioFailure !is PutioFailure.AuthenticationRequired
    }

private fun AndroidAppConfigState.controlsEnabled(): Boolean =
    when (val current = mutation) {
        AndroidAppConfigMutation.Idle -> true
        is AndroidAppConfigMutation.Saving -> false
        is AndroidAppConfigMutation.Failed -> current.failure !is PutioFailure.AuthenticationRequired
    }

internal fun tvAppDiagnostics(
    playbackPreference: PlaybackPreference,
    streamingMethod: StreamingMethod,
): AppDiagnostics =
    AppDiagnostics(
        appVersion = BuildConfig.VERSION_NAME,
        versionCode = BuildConfig.VERSION_CODE,
        releaseChannel = AppDiagnostics.ReleaseChannel.fromFlavor(BuildConfig.FLAVOR),
        buildType = BuildConfig.BUILD_TYPE,
        runtime = AppDiagnostics.Runtime.AndroidTv,
        runtimeVersion = Build.VERSION.SDK_INT,
        deviceClass = AppDiagnostics.DeviceClass.Tv,
        player = when (playbackPreference) {
            PlaybackPreference.HLS -> "media3/hls"
            PlaybackPreference.MP4 -> "media3/mp4"
        },
        streamingMethod = streamingMethod,
    )

private val OPEN_SOURCE_NOTICES = listOf(appSourceNotice(BuildConfig.VERSION_NAME)) + playbackNotices + telemetryNotices
private val LIBRARY_KEYS = mapOf(
    AccountSettingsKey.Trash to RowKey.TRASH,
    AccountSettingsKey.DefaultSort to RowKey.DEFAULT_SORT,
    AccountSettingsKey.FolderSorts to RowKey.RESET_SORTS,
    AccountSettingsKey.History to RowKey.HISTORY,
)
private val PLAYBACK_KEYS = mapOf(
    AccountSettingsKey.ResumePlayback to RowKey.RESUME,
    AccountSettingsKey.PlayedThreshold to RowKey.PLAYED_AFTER,
    AccountSettingsKey.TunnelRoute to RowKey.PROXY,
)
private val SUBTITLE_KEYS = mapOf(
    AccountSettingsKey.ShowSubtitles to RowKey.SHOW_SUBTITLES,
    AccountSettingsKey.AutoSelectSubtitles to RowKey.PICK_SUBTITLES,
)
private val PRIVACY_KEYS = mapOf(
    AccountSettingsKey.Diagnostics to RowKey.DIAGNOSTICS,
    AccountSettingsKey.ProductAnalytics to RowKey.ANALYTICS,
)

private val PANE_TOP = 4.dp
private val GROUP_INSET = 12.dp
private val LEFT_WIDTH = 372.dp
private val RIGHT_START = 432.dp
private val AVATAR_SIZE = 40.dp
private val STORAGE_BAR_TOP = 11.dp
private val STORAGE_WARNING_TOP = 10.dp
private val STORAGE_WARNING_GAP = 8.dp
private val STORAGE_WARNING_GLYPH = 14.dp
private val STORAGE_WARNING_GLYPH_TOP = 0.5.dp
private val SUPPORT_QR_SIZE = 72.dp
private val SUPPORT_QR_RADIUS = 8.dp
private val SUPPORT_QR_PADDING = 4.dp
private val SUPPORT_QR_QUIET_ZONE = 6.dp
private const val PERCENT = 100
private const val MANAGE_ACCOUNT_URL = "https://app.put.io/account"

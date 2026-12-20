package io.putdotio.android.account

import io.putdotio.android.playback.R as PlaybackR
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import coil3.compose.SubcomposeAsyncImage
import coil3.compose.SubcomposeAsyncImageContent
import io.putdotio.android.AccountStorage
import io.putdotio.android.BuildConfig
import io.putdotio.android.PutioFailure
import io.putdotio.android.R
import io.putdotio.android.files.formatFileSize
import io.putdotio.android.account.R as AccountR
import io.putdotio.android.apiReason
import io.putdotio.android.monoArguments
import io.putdotio.android.auth.MobileAccount
import io.putdotio.android.auth.MobileAuthSessionId
import io.putdotio.android.design.PutioDesignTokens
import io.putdotio.android.design.PutioTypeScale
import io.putdotio.android.design.putioMono
import io.putdotio.android.design.R as DesignR
import io.putdotio.android.files.MobileSortMenu
import io.putdotio.android.files.labelResource
import io.putdotio.android.isSupportedAvatarUrl
import io.putdotio.android.support.LocalSupportMessenger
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
import io.putdotio.android.settings.AndroidAppConfigPreferences
import io.putdotio.android.settings.AndroidAppConfigState
import io.putdotio.android.settings.TunnelRouteName
import io.putdotio.android.settings.TunnelRouteOption
import io.putdotio.android.settings.apiReason
import io.putdotio.android.settings.putioFailure
import io.putdotio.android.settings.trashOff
import io.putdotio.android.neutralTextButtonColors
import io.putdotio.android.trash.MOBILE_MANAGE_TRASH_TAG

internal const val MOBILE_ACCOUNT_LIST_TAG = "mobile-account-list"
internal const val MOBILE_MANAGE_PUBLIC_LINKS_TAG = "mobile-manage-public-links"
internal const val MOBILE_ACCOUNT_AVATAR_FALLBACK_TAG = "mobile-account-avatar-fallback"
internal const val MOBILE_ACCOUNT_STORAGE_PROGRESS_TAG = "mobile-account-storage-progress"
internal const val MOBILE_ACCOUNT_SIGN_OUT_TAG = "mobile-account-sign-out"
internal const val MOBILE_TUNNEL_ROUTE_ROW_TAG = "mobile-tunnel-route-row"
internal const val MOBILE_PLAYED_THRESHOLD_ROW_TAG = "mobile-played-threshold-row"
internal const val MOBILE_PLAYBACK_METHOD_ROW_TAG = "mobile-playback-method-row"
internal const val MOBILE_PRIVACY_POLICY_ROW_TAG = "mobile-privacy-policy-row"
internal const val MOBILE_CONTACT_ROW_TAG = "mobile-contact-row"
internal const val MOBILE_RESET_SORTS_ROW_TAG = "mobile-reset-sorts-row"

internal data class MobileAccountLibrary(
    val exclusiveLinkCount: Int? = null,
    val trashSizeBytes: Long? = null,
)

@Composable
internal fun MobileAccountScreen(
    account: MobileAccount,
    sessionId: MobileAuthSessionId,
    settingsState: AccountSettingsState,
    appConfigState: AndroidAppConfigState,
    onSettingsEvent: (AccountSettingsEvent) -> Unit,
    onAppConfigEvent: (AndroidAppConfigEvent) -> Unit,
    onSignOut: (removeDownloads: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    onManageTrash: () -> Unit = {},
    onManagePublicLinks: (() -> Unit)? = null,
    onPrivacyControls: () -> Unit = {},
    onLoggedInApps: (() -> Unit)? = null,
    onAppInfo: () -> Unit = {},
    onOpenSourceLicenses: () -> Unit = {},
    open: MobileAccountPage? = null,
    listState: LazyListState = rememberLazyListState(),
    library: MobileAccountLibrary = MobileAccountLibrary(),
    downloadsOnDeviceBytes: Long? = null,
    loadTunnelRoutes: suspend () -> AccountSettingsRepositoryResult<List<TunnelRouteOption>> = {
        AccountSettingsRepositoryResult.Failure(
            AccountSettingsFailure.Putio(
                PutioFailure.Unexpected(IllegalStateException("Tunnel routes are unavailable")),
            ),
        )
    },
) {
    var dialog by rememberSaveable(sessionId) { mutableStateOf(AccountDialog.None) }
    val rows = AccountRows(
        settingsState = settingsState,
        appConfigState = appConfigState,
        onSettingsEvent = { event ->
            val change = (event as? AccountSettingsEvent.ChangeRequested)?.change
            when {
                change?.turnsOff(AccountSettingsKey.Trash) == true -> dialog = AccountDialog.TrashOff
                change?.turnsOff(AccountSettingsKey.ResumePlayback) == true -> dialog = AccountDialog.ResumeOff
                else -> onSettingsEvent(event)
            }
        },
        onAppConfigEvent = onAppConfigEvent,
        onOpen = { dialog = it },
        open = open,
    )
    BoxWithConstraints(modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .testTag(MOBILE_ACCOUNT_LIST_TAG),
            contentPadding = PaddingValues(end = (maxWidth - ACCOUNT_MAX_WIDTH).coerceAtLeast(0.dp)),
        ) {
            item(key = IDENTITY_KEY) { MobileAccountIdentity(account) }
            item(key = STORAGE_KEY) { MobileAccountStorage(account.storage) }
            libraryGroup(rows, library, onManagePublicLinks, onManageTrash.takeUnless { settingsState.trashOff })
            filesItems(settingsState, rows, onRetryLoad = { onSettingsEvent(AccountSettingsEvent.RetryLoad) })
            playbackItems(settingsState, appConfigState, rows, onRetryLoad = {
                onAppConfigEvent(AndroidAppConfigEvent.RetryLoad)
            })
            privacyItems(settingsState, rows, onPrivacyControls, onLoggedInApps)
            aboutItems(
                rows = rows,
                sessionId = sessionId,
                onAppInfo = onAppInfo,
                onOpenSourceLicenses = onOpenSourceLicenses,
                onSignOut = { dialog = AccountDialog.SignOut },
            )
        }
    }
    MobileAccountDialogs(
        dialog = dialog,
        settingsState = settingsState,
        appConfigState = appConfigState,
        onDismiss = { dialog = AccountDialog.None },
        onSettingsEvent = onSettingsEvent,
        onAppConfigEvent = onAppConfigEvent,
        onSignOut = onSignOut,
        downloadsOnDeviceBytes = downloadsOnDeviceBytes,
        loadTunnelRoutes = loadTunnelRoutes,
    )
}

private enum class AccountDialog { None, TrashOff, ResumeOff, ResetSorts, SignOut, Proxy, PlaybackMethod, PlayedAfter }

private fun LazyListScope.libraryGroup(
    rows: AccountRows,
    library: MobileAccountLibrary,
    onManagePublicLinks: (() -> Unit)?,
    onManageTrash: (() -> Unit)?,
) {
    val links = onManagePublicLinks?.let { open ->
        SettingsRow { segment ->
            rows.Link(
                segment = segment,
                title = R.string.mobile_settings_exclusive_links,
                icon = R.drawable.ic_ph_link,
                value = library.exclusiveLinkCount?.let { settingsValue(it.toString(), mono = true) },
                onClick = open,
                tag = MOBILE_MANAGE_PUBLIC_LINKS_TAG,
                page = MobileAccountPage.ExclusiveLinks,
            )
        }
    }
    val trash = onManageTrash?.let { open ->
        SettingsRow { segment ->
            rows.Link(
                segment = segment,
                title = R.string.mobile_settings_trash_row,
                icon = R.drawable.ic_ph_trash,
                value = library.trashSizeBytes?.let {
                    settingsValue(formatFileSize(it.coerceAtLeast(0L)), mono = true)
                },
                onClick = open,
                tag = MOBILE_MANAGE_TRASH_TAG,
                page = MobileAccountPage.Trash,
            )
        }
    }
    settingsGroup(LIBRARY_KEY, R.string.mobile_settings_section_library, listOfNotNull(links, trash))
}

private fun LazyListScope.filesItems(settingsState: AccountSettingsState, rows: AccountRows, onRetryLoad: () -> Unit) {
    when (val content = settingsState.content) {
        is AccountSettingsContent.Loading -> item(key = SETTINGS_LOADING_KEY) { MobileAccountSettingsLoading() }
        is AccountSettingsContent.Failed -> item(key = SETTINGS_ERROR_KEY) {
            MobileAccountSettingsError(failure = content.failure, onRetry = onRetryLoad)
        }
        is AccountSettingsContent.Ready -> settingsGroup(
            key = FILES_KEY,
            label = R.string.mobile_settings_section_files,
            rows = listOf(
                SettingsRow { rows.DefaultSort(it, content.preferences) },
                SettingsRow { rows.ResetSorts(it) },
                SettingsRow {
                    rows.AccountSwitch(it, R.string.mobile_settings_trash, R.drawable.ic_ph_trash_simple,
                        AccountSettingsKey.Trash, content.preferences.trashEnabled)
                },
            ),
        )
    }
}

private fun LazyListScope.playbackItems(
    settingsState: AccountSettingsState,
    appConfigState: AndroidAppConfigState,
    rows: AccountRows,
    onRetryLoad: () -> Unit,
) {
    val settings = (settingsState.content as? AccountSettingsContent.Ready)?.preferences
    val config = (appConfigState.content as? AndroidAppConfigContent.Ready)?.preferences
    settingsGroup(
        key = PLAYBACK_KEY,
        label = R.string.mobile_settings_section_playback,
        rows = listOfNotNull(
            settings?.let { preferences ->
                SettingsRow {
                    rows.AccountSwitch(it, R.string.mobile_settings_resume_playback, R.drawable.ic_ph_play_circle,
                        AccountSettingsKey.ResumePlayback, preferences.resumePlayback)
                }
            },
            settings?.takeIf { it.resumePlayback }?.let { preferences ->
                SettingsRow { rows.PlayedAfter(it, preferences) }
            },
            config?.let { preferences -> SettingsRow { rows.AutoplayNext(it, preferences) } },
            config?.let { preferences -> SettingsRow { rows.RotateToLandscape(it, preferences) } },
            config?.let { preferences -> SettingsRow { rows.PlaybackMethod(it, preferences) } },
            config?.let { preferences -> SettingsRow { rows.PutioCastReceiver(it, preferences) } },
            settings?.let { preferences -> SettingsRow { rows.Proxy(it, preferences) } },
        ),
    )
    when (val content = appConfigState.content) {
        is AndroidAppConfigContent.Loading -> item(key = APP_CONFIG_LOADING_KEY) {
            MobileAccountLoadingRow(R.string.mobile_settings_playback_loading)
        }
        is AndroidAppConfigContent.Failed -> item(key = APP_CONFIG_ERROR_KEY) {
            MobileAppConfigLoadError(content.failure, onRetry = onRetryLoad)
        }
        is AndroidAppConfigContent.Ready -> Unit
    }
}

private fun LazyListScope.privacyItems(
    settingsState: AccountSettingsState,
    rows: AccountRows,
    onPrivacyControls: () -> Unit,
    onLoggedInApps: (() -> Unit)?,
) {
    val preferences = (settingsState.content as? AccountSettingsContent.Ready)?.preferences
    if (preferences != null) {
        val pickSubtitles = SettingsRow {
            rows.AccountSwitch(it, R.string.mobile_settings_auto_select_subtitles, R.drawable.ic_ph_list_checks,
                AccountSettingsKey.AutoSelectSubtitles, preferences.autoSelectSubtitles)
        }.takeIf { preferences.showSubtitles }
        settingsGroup(
            key = SUBTITLES_KEY,
            label = R.string.mobile_settings_section_subtitles,
            rows = listOfNotNull(
                SettingsRow {
                    rows.AccountSwitch(it, R.string.mobile_settings_show_subtitles, R.drawable.ic_ph_subtitles,
                        AccountSettingsKey.ShowSubtitles, preferences.showSubtitles)
                },
                pickSubtitles,
            ),
        )
    }
    settingsGroup(
        key = PRIVACY_KEY,
        label = R.string.mobile_settings_section_privacy,
        rows = listOfNotNull(
            preferences?.let {
                SettingsRow { segment ->
                    rows.AccountSwitch(segment, R.string.mobile_settings_history,
                        R.drawable.ic_ph_clock_counter_clockwise, AccountSettingsKey.History, it.historyEnabled)
                }
            },
            SettingsRow { rows.PrivacyControls(it, preferences, onPrivacyControls) },
            onLoggedInApps?.let { open ->
                SettingsRow {
                    rows.Link(it, R.string.mobile_settings_logged_in_apps, R.drawable.ic_ph_devices, null, open,
                        MOBILE_LOGGED_IN_APPS_ROW_TAG, MobileAccountPage.LoggedInApps)
                }
            },
        ),
    )
}

private fun LazyListScope.aboutItems(
    rows: AccountRows,
    sessionId: MobileAuthSessionId,
    onAppInfo: () -> Unit,
    onOpenSourceLicenses: () -> Unit,
    onSignOut: () -> Unit,
) {
    settingsGroup(
        key = ABOUT_KEY,
        label = R.string.mobile_settings_section_about,
        rows = listOf(
            SettingsRow { ContactSupport(it, sessionId) },
            SettingsRow {
                rows.Link(it, R.string.mobile_settings_about, R.drawable.ic_ph_info,
                    settingsValue(BuildConfig.VERSION_NAME, mono = true), onAppInfo, MOBILE_ABOUT_ROW_TAG,
                    MobileAccountPage.AppInfo)
            },
            SettingsRow {
                val uriHandler = LocalUriHandler.current
                rows.Link(it, AccountR.string.privacy_policy, R.drawable.ic_ph_file_text, null,
                    { uriHandler.openSafely(PrivacyLinks.POLICY) }, MOBILE_PRIVACY_POLICY_ROW_TAG)
            },
            SettingsRow {
                rows.Link(it, R.string.mobile_settings_open_source_licenses, R.drawable.ic_ph_list_bullets, null,
                    onOpenSourceLicenses, MOBILE_OPEN_SOURCE_LICENSES_ROW_TAG, MobileAccountPage.OpenSourceLicenses)
            },
        ),
    )
    item(key = SIGN_OUT_KEY) {
        Column(Modifier.padding(top = 16.dp, bottom = 24.dp)) {
            MobileSettingsGroup {
                MobileSettingsSegment(
                    segment = SettingsSegment.Only,
                    interaction = Modifier
                        .clickable(role = Role.Button, onClick = onSignOut)
                        .testTag(MOBILE_ACCOUNT_SIGN_OUT_TAG),
                ) {
                    MobileSettingsLine(
                        title = stringResource(R.string.mobile_account_sign_out),
                        icon = null,
                        trailing = SettingsTrailing.None,
                        titleColor = PutioDesignTokens.redTextSecondary,
                        alignTitleWithIcons = true,
                    )
                }
            }
        }
    }
}

@Composable
private fun MobileAccountDialogs(
    dialog: AccountDialog,
    settingsState: AccountSettingsState,
    appConfigState: AndroidAppConfigState,
    onDismiss: () -> Unit,
    onSettingsEvent: (AccountSettingsEvent) -> Unit,
    onAppConfigEvent: (AndroidAppConfigEvent) -> Unit,
    onSignOut: (removeDownloads: Boolean) -> Unit,
    downloadsOnDeviceBytes: Long?,
    loadTunnelRoutes: suspend () -> AccountSettingsRepositoryResult<List<TunnelRouteOption>>,
) {
    val settings = (settingsState.content as? AccountSettingsContent.Ready)?.preferences
        ?.takeIf { settingsState.accountControlsEnabled() }
    val config = (appConfigState.content as? AndroidAppConfigContent.Ready)?.preferences
        ?.takeIf { appConfigState.appConfigControlsEnabled() }
    val change = { settingsChange: AccountSettingsChange ->
        onDismiss()
        onSettingsEvent(AccountSettingsEvent.ChangeRequested(settingsChange))
    }
    when (dialog) {
        AccountDialog.None -> Unit
        AccountDialog.SignOut -> MobileSignOutDialog(
            downloadsOnDeviceBytes = downloadsOnDeviceBytes,
            onDismiss = onDismiss,
            onSignOut = { removeDownloads ->
                onDismiss()
                onSignOut(removeDownloads)
            },
        )
        AccountDialog.PlaybackMethod -> if (config != null) {
            MobilePlaybackMethodDialog(
                selected = config.streamingMethod,
                onSelect = {
                    onDismiss()
                    onAppConfigEvent(AndroidAppConfigEvent.ChangeRequested(AndroidAppConfigChange.PlaybackMethod(it)))
                },
                onDismiss = onDismiss,
            )
        }
        else -> if (settings != null) {
            MobileSettingsDialog(dialog, settings, change, onDismiss, loadTunnelRoutes)
        }
    }
}

@Composable
private fun MobileSettingsDialog(
    dialog: AccountDialog,
    settings: AccountSettingsPreferences,
    change: (AccountSettingsChange) -> Unit,
    onDismiss: () -> Unit,
    loadTunnelRoutes: suspend () -> AccountSettingsRepositoryResult<List<TunnelRouteOption>>,
) {
    when (dialog) {
        AccountDialog.TrashOff -> MobileConfirmDialog(
            title = R.string.mobile_settings_trash_confirm_title,
            message = R.string.mobile_settings_trash_confirm_message,
            confirm = R.string.mobile_settings_turn_off,
            onDismiss = onDismiss,
            onConfirm = { change(AccountSettingsChange(AccountSettingsKey.Trash, enabled = false)) },
        )
        AccountDialog.ResumeOff -> MobileConfirmDialog(
            title = R.string.mobile_settings_resume_confirm_title,
            message = R.string.mobile_settings_resume_confirm_message,
            confirm = R.string.mobile_settings_turn_off,
            onDismiss = onDismiss,
            onConfirm = { change(AccountSettingsChange(AccountSettingsKey.ResumePlayback, enabled = false)) },
        )
        AccountDialog.ResetSorts -> MobileConfirmDialog(
            title = R.string.mobile_settings_reset_sorts_confirm_title,
            message = R.string.mobile_settings_reset_sorts_confirm_message,
            confirm = R.string.mobile_settings_reset,
            onDismiss = onDismiss,
            onConfirm = { change(AccountSettingsChange.ResetFolderSorts) },
        )
        AccountDialog.Proxy -> MobileTunnelRouteDialog(
            selected = settings.tunnelRoute,
            loadRoutes = loadTunnelRoutes,
            onSelect = { change(AccountSettingsChange.Route(it)) },
            onDismiss = onDismiss,
        )
        AccountDialog.PlayedAfter -> MobilePlayedThresholdDialog(
            selected = settings.playedThreshold,
            onSelect = { change(AccountSettingsChange.PlayedAfter(it)) },
            onDismiss = onDismiss,
        )
        else -> Unit
    }
}

@Composable
private fun ContactSupport(segment: SettingsSegment, sessionId: MobileAuthSessionId) {
    val support = LocalSupportMessenger.current
    val uriHandler = LocalUriHandler.current
    val unread = support?.unread(sessionId) ?: 0
    var showAddress by rememberSaveable(sessionId) { mutableStateOf(false) }
    val contact = {
        if (support?.present(sessionId) != true) {
            try {
                uriHandler.openUri("mailto:support@put.io")
            } catch (_: IllegalArgumentException) {
                showAddress = true
            }
        }
    }
    MobileSettingsSegment(
        segment = segment,
        interaction = Modifier.clickable(role = Role.Button, onClick = contact).testTag(MOBILE_CONTACT_ROW_TAG),
    ) {
        MobileSettingsLine(
            title = stringResource(R.string.mobile_settings_contact),
            icon = R.drawable.ic_ph_chat_circle,
            trailing = when {
                showAddress -> settingsValue("support@put.io")
                unread > 0 -> SettingsTrailing.Unread(unread)
                else -> SettingsTrailing.None
            },
        )
    }
}

private class SettingsRow(val content: @Composable (SettingsSegment) -> Unit)

private fun LazyListScope.settingsGroup(key: String, @StringRes label: Int, rows: List<SettingsRow>) {
    if (rows.isEmpty()) return
    item(key = key) {
        Column {
            MobileSettingsLabel(stringResource(label))
            MobileSettingsGroup {
                rows.forEachIndexed { index, row -> row.content(settingsSegment(index, rows.size)) }
            }
        }
    }
}

private class AccountRows(
    private val settingsState: AccountSettingsState,
    private val appConfigState: AndroidAppConfigState,
    private val onSettingsEvent: (AccountSettingsEvent) -> Unit,
    private val onAppConfigEvent: (AndroidAppConfigEvent) -> Unit,
    private val onOpen: (AccountDialog) -> Unit,
    private val open: MobileAccountPage?,
) {
    private val settingsEnabled = settingsState.accountControlsEnabled()
    private val configEnabled = appConfigState.appConfigControlsEnabled()

    @Composable
    fun Link(
        segment: SettingsSegment,
        @StringRes title: Int,
        icon: Int,
        value: SettingsTrailing.Value?,
        onClick: () -> Unit,
        tag: String,
        page: MobileAccountPage? = null,
    ) {
        MobileSettingsSegment(
            segment = segment,
            interaction = Modifier.clickable(role = Role.Button, onClick = onClick).testTag(tag),
            selected = page != null && page == open,
        ) {
            MobileSettingsLine(stringResource(title), icon, value ?: SettingsTrailing.None)
        }
    }

    @Composable
    fun AccountSwitch(
        segment: SettingsSegment,
        @StringRes title: Int,
        icon: Int,
        key: AccountSettingsKey,
        checked: Boolean,
    ) {
        val mutation = settingsState.mutation
        val saving = (mutation as? AccountSettingsMutation.Saving)?.change?.key == key
        val failure = (mutation as? AccountSettingsMutation.Failed)?.takeIf { it.change.key == key }
        SwitchSegment(
            segment = segment,
            title = title,
            icon = icon,
            checked = checked,
            enabled = settingsEnabled,
            saving = saving,
            onToggle = { onSettingsChange(AccountSettingsChange(key, it)) },
            failure = failure?.let { { MobileAccountMutationError(it.failure, it.operation, ::onRetrySettings) } },
        )
    }

    @Composable
    fun AutoplayNext(segment: SettingsSegment, preferences: AndroidAppConfigPreferences) {
        ConfigSwitch(
            segment = segment,
            title = R.string.mobile_settings_autoplay_next,
            icon = R.drawable.ic_ph_skip_forward,
            checked = preferences.autoplayNextVideo,
            change = AndroidAppConfigChange::AutoplayNextVideo,
        )
    }

    @Composable
    fun RotateToLandscape(segment: SettingsSegment, preferences: AndroidAppConfigPreferences) {
        ConfigSwitch(
            segment = segment,
            title = R.string.mobile_settings_rotate_to_landscape,
            icon = R.drawable.ic_ph_device_rotate,
            checked = preferences.rotateToLandscape,
            change = AndroidAppConfigChange::RotateToLandscape,
        )
    }

    @Composable
    fun PutioCastReceiver(segment: SettingsSegment, preferences: AndroidAppConfigPreferences) {
        ConfigSwitch(
            segment = segment,
            title = R.string.mobile_settings_putio_cast_receiver,
            icon = R.drawable.ic_ph_screencast,
            checked = preferences.putioCastReceiver,
            change = AndroidAppConfigChange::PutioCastReceiver,
        )
    }

    @Composable
    private fun ConfigSwitch(
        segment: SettingsSegment,
        @StringRes title: Int,
        icon: Int,
        checked: Boolean,
        change: (Boolean) -> AndroidAppConfigChange,
    ) {
        val mutation = appConfigState.mutation
        val kind = change(checked)::class
        val matches = { candidate: AndroidAppConfigChange? -> candidate != null && candidate::class == kind }
        SwitchSegment(
            segment = segment,
            title = title,
            icon = icon,
            checked = checked,
            enabled = configEnabled,
            saving = matches((mutation as? AndroidAppConfigMutation.Saving)?.change),
            onToggle = { onAppConfigEvent(AndroidAppConfigEvent.ChangeRequested(change(it))) },
            failure = (mutation as? AndroidAppConfigMutation.Failed)?.takeIf { matches(it.change) }?.let { failed ->
                { MobileAppConfigMutationError(failed.failure, failed.operation) { onRetryConfig() } }
            },
        )
    }

    @Composable
    fun PlaybackMethod(segment: SettingsSegment, preferences: AndroidAppConfigPreferences) {
        val mutation = appConfigState.mutation
        val change = { candidate: AndroidAppConfigChange? -> candidate is AndroidAppConfigChange.PlaybackMethod }
        ChoiceSegment(
            segment = segment,
            title = PlaybackR.string.playback_method,
            icon = R.drawable.ic_ph_film_strip,
            value = stringResource(preferences.streamingMethod.labelResource()),
            enabled = configEnabled,
            saving = change((mutation as? AndroidAppConfigMutation.Saving)?.change),
            onChoose = { onOpen(AccountDialog.PlaybackMethod) },
            tag = MOBILE_PLAYBACK_METHOD_ROW_TAG,
            failure = (mutation as? AndroidAppConfigMutation.Failed)?.takeIf { change(it.change) }?.let { failed ->
                { MobileAppConfigMutationError(failed.failure, failed.operation) { onRetryConfig() } }
            },
        )
    }

    @Composable
    fun DefaultSort(segment: SettingsSegment, preferences: AccountSettingsPreferences) {
        var choosing by remember { mutableStateOf(false) }
        LaunchedEffect(settingsEnabled) { if (!settingsEnabled) choosing = false }
        Box {
            AccountChoice(
                segment = segment,
                title = R.string.mobile_settings_default_sort,
                icon = R.drawable.ic_ph_sort_ascending,
                value = preferences.defaultSort.displayName(),
                onChoose = { choosing = true },
                tag = MOBILE_DEFAULT_SORT_ROW_TAG,
            ) { it is AccountSettingsChange.Sort }
            Box(Modifier.align(Alignment.BottomEnd)) {
                MobileSortMenu(
                    expanded = choosing && settingsEnabled,
                    current = preferences.defaultSort,
                    onSelect = { sort ->
                        choosing = false
                        onSettingsChange(AccountSettingsChange.Sort(sort))
                    },
                    onDismiss = { choosing = false },
                )
            }
        }
    }

    @Composable
    fun ResetSorts(segment: SettingsSegment) {
        val mutation = settingsState.mutation
        val reset = { change: AccountSettingsChange? -> change == AccountSettingsChange.ResetFolderSorts }
        val failure = (mutation as? AccountSettingsMutation.Failed)?.takeIf { reset(it.change) }
        MobileSettingsSegment(
            segment = segment,
            interaction = Modifier
                .clickable(enabled = settingsEnabled, role = Role.Button) { onOpen(AccountDialog.ResetSorts) }
                .testTag(MOBILE_RESET_SORTS_ROW_TAG),
            below = failure?.let { { MobileAccountMutationError(it.failure, it.operation, ::onRetrySettings) } },
        ) {
            MobileSettingsLine(
                title = stringResource(R.string.mobile_settings_reset_sorts),
                icon = R.drawable.ic_ph_arrow_counter_clockwise,
                trailing = SettingsTrailing.None,
                saving = reset((mutation as? AccountSettingsMutation.Saving)?.change),
            )
        }
    }

    @Composable
    fun PlayedAfter(segment: SettingsSegment, preferences: AccountSettingsPreferences) {
        AccountChoice(
            segment = segment,
            title = R.string.mobile_settings_played_after,
            icon = DesignR.drawable.ic_ph_eye,
            value = playedThresholdLabel(preferences.playedThreshold),
            mono = preferences.playedThreshold.percent > 0,
            onChoose = { onOpen(AccountDialog.PlayedAfter) },
            tag = MOBILE_PLAYED_THRESHOLD_ROW_TAG,
        ) { it is AccountSettingsChange.PlayedAfter }
    }

    @Composable
    fun Proxy(segment: SettingsSegment, preferences: AccountSettingsPreferences) {
        AccountChoice(
            segment = segment,
            title = R.string.mobile_settings_proxy,
            icon = R.drawable.ic_ph_globe_simple,
            value = preferences.tunnelRoute.displayName(),
            onChoose = { onOpen(AccountDialog.Proxy) },
            tag = MOBILE_TUNNEL_ROUTE_ROW_TAG,
        ) { it is AccountSettingsChange.Route }
    }

    @Composable
    fun PrivacyControls(segment: SettingsSegment, preferences: AccountSettingsPreferences?, onOpen: () -> Unit) {
        val state = preferences?.let {
            val diagnostics = stringResource(
                if (it.diagnosticsEnabled) R.string.mobile_settings_diagnostics_on
                else R.string.mobile_settings_diagnostics_off,
            )
            val analytics = stringResource(
                if (it.productAnalyticsEnabled) R.string.mobile_settings_analytics_on
                else R.string.mobile_settings_analytics_off,
            )
            settingsValue(stringResource(R.string.mobile_settings_privacy_controls_state, diagnostics, analytics))
        }
        Link(
            segment = segment,
            title = R.string.mobile_settings_privacy_controls,
            icon = R.drawable.ic_ph_shield_check,
            value = state,
            onClick = onOpen,
            tag = MOBILE_PRIVACY_CONTROLS_ROW_TAG,
            page = MobileAccountPage.PrivacyControls,
        )
    }

    @Composable
    private fun AccountChoice(
        segment: SettingsSegment,
        @StringRes title: Int,
        icon: Int,
        value: String,
        onChoose: () -> Unit,
        tag: String,
        mono: Boolean = false,
        matches: (AccountSettingsChange) -> Boolean,
    ) {
        val mutation = settingsState.mutation
        val failure = (mutation as? AccountSettingsMutation.Failed)?.takeIf { matches(it.change) }
        ChoiceSegment(
            segment = segment,
            title = title,
            icon = icon,
            value = value,
            mono = mono,
            enabled = settingsEnabled,
            saving = (mutation as? AccountSettingsMutation.Saving)?.change?.let(matches) == true,
            onChoose = onChoose,
            tag = tag,
            failure = failure?.let { { MobileAccountMutationError(it.failure, it.operation, ::onRetrySettings) } },
        )
    }

    private fun onRetryConfig() = onAppConfigEvent(AndroidAppConfigEvent.RetryChange)

    private fun onSettingsChange(change: AccountSettingsChange) =
        onSettingsEvent(AccountSettingsEvent.ChangeRequested(change))

    private fun onRetrySettings() = onSettingsEvent(AccountSettingsEvent.RetryChange)
}

@Composable
private fun SwitchSegment(
    segment: SettingsSegment,
    @StringRes title: Int,
    icon: Int,
    checked: Boolean,
    enabled: Boolean,
    saving: Boolean,
    onToggle: (Boolean) -> Unit,
    failure: (@Composable () -> Unit)?,
) {
    MobileSettingsSegment(
        segment = segment,
        interaction = Modifier.toggleable(
            value = checked,
            enabled = enabled,
            role = Role.Switch,
            onValueChange = onToggle,
        ),
        below = failure?.let { { it() } },
    ) {
        MobileSettingsLine(
            title = stringResource(title),
            icon = icon,
            trailing = SettingsTrailing.Switch(checked, enabled),
            saving = saving,
        )
    }
}

@Composable
private fun ChoiceSegment(
    segment: SettingsSegment,
    @StringRes title: Int,
    icon: Int,
    value: String,
    enabled: Boolean,
    saving: Boolean,
    onChoose: () -> Unit,
    tag: String,
    failure: (@Composable () -> Unit)?,
    mono: Boolean = false,
) {
    MobileSettingsSegment(
        segment = segment,
        interaction = Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onChoose).testTag(tag),
        below = failure?.let { { it() } },
    ) {
        MobileSettingsLine(
            title = stringResource(title),
            icon = icon,
            trailing = settingsValue(value, mono = mono),
            saving = saving,
        )
    }
}

@Composable
private fun MobileAccountIdentity(account: MobileAccount) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp)
            .semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MobileAccountAvatar(account.avatarUrl, account.username)
        Column {
            Text(account.username, style = PutioTypeScale.bodyLg.copy(fontWeight = FontWeight.Medium))
            Text(
                account.email,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MobileAccountAvatar(avatarUrl: String?, username: String) {
    val resolvedUrl = avatarUrl?.takeIf(String::isSupportedAvatarUrl)
    val avatarModifier = Modifier
        .size(40.dp)
        .clip(CircleShape)
        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
    if (resolvedUrl == null) {
        MobileAccountAvatarFallback(username, avatarModifier)
        return
    }
    SubcomposeAsyncImage(
        model = resolvedUrl,
        contentDescription = null,
        modifier = avatarModifier,
        contentScale = ContentScale.Crop,
        loading = { MobileAccountAvatarFallback(username, Modifier.fillMaxSize()) },
        error = { MobileAccountAvatarFallback(username, Modifier.fillMaxSize()) },
        success = { SubcomposeAsyncImageContent() },
    )
}

@Composable
private fun MobileAccountAvatarFallback(username: String, modifier: Modifier) {
    Box(modifier = modifier.testTag(MOBILE_ACCOUNT_AVATAR_FALLBACK_TAG), contentAlignment = Alignment.Center) {
        Text(
            text = username.firstOrNull()?.uppercase().orEmpty(),
            style = PutioTypeScale.bodyLg.copy(fontWeight = FontWeight.Medium),
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

@Composable
private fun MobileAccountStorage(storage: AccountStorage) {
    val mono = MaterialTheme.typography.bodySmall.putioMono().toSpanStyle()
    fun size(bytes: Long) = formatFileSize(bytes.coerceAtLeast(0L))
    val full = storage.isFull
    val (template, shown) = when {
        full -> AccountR.string.account_storage_full_value to storage.usedBytes
        storage.showOptimisticUsage -> R.string.mobile_account_storage_free to storage.availableBytes
        else -> R.string.mobile_account_storage_used to storage.usedBytes
    }
    val value = monoArguments(stringResource(template), mono, size(shown), size(storage.sizeBytes))
    MobileSettingsGroup(Modifier.semantics(mergeDescendants = true) {}) {
        MobileSettingsSegment(SettingsSegment.Only) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.mobile_account_storage),
                        style = PutioTypeScale.bodyMd,
                        modifier = Modifier.weight(1f).padding(end = 16.dp),
                    )
                    Text(
                        value,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                LinearProgressIndicator(
                    progress = { storage.usedFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .testTag(MOBILE_ACCOUNT_STORAGE_PROGRESS_TAG),
                    color = if (full) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    strokeCap = StrokeCap.Round,
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
                if (full) {
                    Text(
                        stringResource(AccountR.string.account_storage_full),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                }
            }
        }
    }
}

private val ACCOUNT_MAX_WIDTH = 640.dp
private const val IDENTITY_KEY = "account-identity"
private const val STORAGE_KEY = "account-storage"
private const val LIBRARY_KEY = "account-library"
private const val SETTINGS_LOADING_KEY = "account-settings-loading"
private const val SETTINGS_ERROR_KEY = "account-settings-error"
private const val FILES_KEY = "account-files"
private const val PLAYBACK_KEY = "account-playback"
private const val APP_CONFIG_LOADING_KEY = "app-config-loading"
private const val APP_CONFIG_ERROR_KEY = "app-config-error"
private const val SUBTITLES_KEY = "account-subtitles"
private const val PRIVACY_KEY = "account-privacy"
private const val ABOUT_KEY = "account-about"
private const val SIGN_OUT_KEY = "account-sign-out"

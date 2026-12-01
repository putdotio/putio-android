package io.putdotio.android.settings

import io.putdotio.android.PutioFailure
import io.putdotio.android.files.FilesSort
import io.putdotio.android.files.PlayedThreshold

@JvmInline
public value class AccountSettingsRequestId(
    internal val value: Long,
)

public data class AccountSettingsPreferences(
    val historyEnabled: Boolean,
    val trashEnabled: Boolean,
    val showSubtitles: Boolean,
    val autoSelectSubtitles: Boolean,
    val resumePlayback: Boolean = true,
    val tunnelRoute: TunnelRouteName = TunnelRouteName.DEFAULT,
    val defaultSort: FilesSort? = null,
    val diagnosticsEnabled: Boolean = true,
    val productAnalyticsEnabled: Boolean = false,
    val nextEpisode: Boolean = false,
    val playedThreshold: PlayedThreshold = PlayedThreshold.DEFAULT,
)

@JvmInline
public value class TunnelRouteName(public val value: String) {
    init {
        require(value.isNotBlank() && value == value.trim()) { "Tunnel route names are non-blank and trimmed" }
    }

    public companion object {
        public val DEFAULT: TunnelRouteName = TunnelRouteName("default")

        internal fun fromServer(raw: String?): TunnelRouteName =
            raw?.trim()?.takeIf { it.isNotEmpty() }?.let(::TunnelRouteName) ?: DEFAULT
    }
}

public data class TunnelRouteOption(
    val name: TunnelRouteName,
    val description: String,
)

public enum class AccountSettingsKey {
    History,
    Trash,
    ShowSubtitles,
    AutoSelectSubtitles,
    ResumePlayback,
    PlayedThreshold,
    TunnelRoute,
    DefaultSort,
    FolderSorts,
    Diagnostics,
    ProductAnalytics,
}

public sealed interface AccountSettingsChange {
    public val key: AccountSettingsKey

    public data class Toggle(
        override val key: AccountSettingsKey,
        val enabled: Boolean,
    ) : AccountSettingsChange {
        init {
            require(key !in NON_TOGGLE_KEYS) { "$key is not a toggle" }
        }
    }

    public data class Route(
        val name: TunnelRouteName,
    ) : AccountSettingsChange {
        override val key: AccountSettingsKey get() = AccountSettingsKey.TunnelRoute
    }

    public data class Sort(
        val sort: FilesSort,
    ) : AccountSettingsChange {
        override val key: AccountSettingsKey get() = AccountSettingsKey.DefaultSort
    }

    public data class PlayedAfter(
        val threshold: PlayedThreshold,
    ) : AccountSettingsChange {
        override val key: AccountSettingsKey get() = AccountSettingsKey.PlayedThreshold
    }

    public data object ResetFolderSorts : AccountSettingsChange {
        override val key: AccountSettingsKey get() = AccountSettingsKey.FolderSorts
    }

    public companion object {
        public operator fun invoke(key: AccountSettingsKey, enabled: Boolean): AccountSettingsChange =
            Toggle(key, enabled)
    }
}

public sealed interface AccountSettingsContent {
    public data class Loading(
        val requestId: AccountSettingsRequestId,
    ) : AccountSettingsContent

    public data class Ready(
        val preferences: AccountSettingsPreferences,
    ) : AccountSettingsContent

    public data class Failed(
        val failure: AccountSettingsFailure,
    ) : AccountSettingsContent
}

public sealed interface AccountSettingsMutation {
    public enum class Operation {
        Save,
        Refresh,
    }

    public data object Idle : AccountSettingsMutation

    public data class Saving(
        val requestId: AccountSettingsRequestId,
        val change: AccountSettingsChange,
        val previousPreferences: AccountSettingsPreferences,
        val operation: Operation,
    ) : AccountSettingsMutation

    public data class Failed(
        val change: AccountSettingsChange,
        val failure: AccountSettingsFailure,
        val previousPreferences: AccountSettingsPreferences,
        val operation: Operation,
    ) : AccountSettingsMutation
}

@ConsistentCopyVisibility
public data class AccountSettingsState internal constructor(
    val content: AccountSettingsContent,
    val mutation: AccountSettingsMutation,
    internal val nextRequestValue: Long,
    internal val folderSortResets: Long = 0,
)

public sealed interface AccountSettingsEvent {
    public data object RetryLoad : AccountSettingsEvent

    public data object ReloadRequested : AccountSettingsEvent

    public data class ChangeRequested(
        val change: AccountSettingsChange,
    ) : AccountSettingsEvent

    public data object RetryChange : AccountSettingsEvent

    public data class LoadSucceeded(
        val requestId: AccountSettingsRequestId,
        val preferences: AccountSettingsPreferences,
    ) : AccountSettingsEvent

    public data class LoadFailed(
        val requestId: AccountSettingsRequestId,
        val failure: AccountSettingsFailure,
    ) : AccountSettingsEvent

    public data class SaveSucceeded(
        val requestId: AccountSettingsRequestId,
    ) : AccountSettingsEvent

    public data class SaveFailed(
        val requestId: AccountSettingsRequestId,
        val failure: AccountSettingsFailure,
    ) : AccountSettingsEvent

    public data class RefreshSucceeded(
        val requestId: AccountSettingsRequestId,
        val preferences: AccountSettingsPreferences,
    ) : AccountSettingsEvent

    public data class RefreshFailed(
        val requestId: AccountSettingsRequestId,
        val failure: AccountSettingsFailure,
    ) : AccountSettingsEvent
}

public sealed interface AccountSettingsEffect {
    public val requestId: AccountSettingsRequestId

    public data class Load(
        override val requestId: AccountSettingsRequestId,
    ) : AccountSettingsEffect

    public data class Save(
        override val requestId: AccountSettingsRequestId,
        val change: AccountSettingsChange,
    ) : AccountSettingsEffect

    public data class Refresh(
        override val requestId: AccountSettingsRequestId,
    ) : AccountSettingsEffect
}

public data class AccountSettingsTransition(
    val state: AccountSettingsState,
    val effect: AccountSettingsEffect? = null,
    val consumed: Boolean = true,
)

public object AccountSettingsReducer {
    public fun start(): AccountSettingsTransition {
        val requestId = AccountSettingsRequestId(INITIAL_REQUEST_VALUE)
        return AccountSettingsTransition(
            state =
                AccountSettingsState(
                    content = AccountSettingsContent.Loading(requestId),
                    mutation = AccountSettingsMutation.Idle,
                    nextRequestValue = INITIAL_REQUEST_VALUE + 1,
                ),
            effect = AccountSettingsEffect.Load(requestId),
        )
    }

    public fun reduce(
        state: AccountSettingsState,
        event: AccountSettingsEvent,
    ): AccountSettingsTransition =
        when (event) {
            AccountSettingsEvent.RetryLoad -> state.loadAgain(reload = false)
            AccountSettingsEvent.ReloadRequested -> state.loadAgain(reload = true)
            is AccountSettingsEvent.ChangeRequested -> state.requestChange(event.change)
            AccountSettingsEvent.RetryChange -> state.retryChange()
            is AccountSettingsEvent.LoadSucceeded -> state.loadSucceeded(event)
            is AccountSettingsEvent.LoadFailed -> state.loadFailed(event)
            is AccountSettingsEvent.SaveSucceeded -> state.saveSucceeded(event)
            is AccountSettingsEvent.SaveFailed -> state.saveFailed(event)
            is AccountSettingsEvent.RefreshSucceeded -> state.refreshSucceeded(event)
            is AccountSettingsEvent.RefreshFailed -> state.refreshFailed(event)
        }
}

public fun AccountSettingsState.authoritativeSessionFailure(): AccountSettingsFailure? =
    listOfNotNull(
        (content as? AccountSettingsContent.Failed)?.failure,
        (mutation as? AccountSettingsMutation.Failed)?.failure,
    ).firstOrNull { it.putioFailure is PutioFailure.AuthenticationRequired }

public fun AccountSettingsState.confirmedHistoryEnabled(): Boolean? =
    confirmedPreferences(AccountSettingsKey.History)?.historyEnabled

public fun AccountSettingsState.confirmedTrashEnabled(): Boolean? =
    confirmedPreferences(AccountSettingsKey.Trash)?.trashEnabled

public val AccountSettingsState.trashOff: Boolean
    get() = (content as? AccountSettingsContent.Ready)?.preferences?.trashEnabled == false

public fun AccountSettingsState.confirmedResumePlayback(): Boolean? =
    confirmedPreferences(AccountSettingsKey.ResumePlayback)?.resumePlayback

public fun AccountSettingsState.savedPlayedThreshold(): PlayedThreshold? {
    val ready = content as? AccountSettingsContent.Ready ?: return null
    val saving = mutation as? AccountSettingsMutation.Saving
    val unsaved = saving?.change?.key == AccountSettingsKey.PlayedThreshold &&
        saving.operation == AccountSettingsMutation.Operation.Save
    return if (unsaved) saving.previousPreferences.playedThreshold else ready.preferences.playedThreshold
}

public fun AccountSettingsState.confirmedShowSubtitles(): Boolean? =
    confirmedPreferences(AccountSettingsKey.ShowSubtitles)?.showSubtitles

public fun AccountSettingsState.confirmedDefaultSort(): ConfirmedDefaultSort? {
    val ready = content as? AccountSettingsContent.Ready ?: return null
    val unsettledWrite = mutation.pending in UNSETTLED_SORT_WRITES
    return ConfirmedDefaultSort(ready.preferences.defaultSort, folderSortResets).takeUnless { unsettledWrite }
}

public fun AccountSettingsState.diagnosticsAllowed(): Boolean? =
    (content as? AccountSettingsContent.Ready)?.let {
        confirmedPreferences(AccountSettingsKey.Diagnostics)?.diagnosticsEnabled == true
    }

public fun AccountSettingsState.productAnalyticsAllowed(): Boolean? =
    (content as? AccountSettingsContent.Ready)?.let {
        confirmedPreferences(AccountSettingsKey.ProductAnalytics)?.productAnalyticsEnabled == true
    }

@ConsistentCopyVisibility
public data class ConfirmedDefaultSort internal constructor(
    public val sort: FilesSort?,
    internal val folderSortResets: Long = 0,
)

private fun AccountSettingsState.confirmedPreferences(key: AccountSettingsKey): AccountSettingsPreferences? {
    val ready = content as? AccountSettingsContent.Ready ?: return null
    return ready.preferences.takeUnless { mutation.pending?.first == key }
}

internal val AccountSettingsMutation.pending: Pair<AccountSettingsKey, AccountSettingsMutation.Operation>?
    get() = when (this) {
        AccountSettingsMutation.Idle -> null
        is AccountSettingsMutation.Saving -> change.key to operation
        is AccountSettingsMutation.Failed -> change.key to operation
    }

private const val INITIAL_REQUEST_VALUE = 1L
private val NON_TOGGLE_KEYS =
    setOf(
        AccountSettingsKey.TunnelRoute,
        AccountSettingsKey.PlayedThreshold,
        AccountSettingsKey.DefaultSort,
        AccountSettingsKey.FolderSorts,
    )
private val UNSETTLED_SORT_WRITES = setOf(
    AccountSettingsKey.DefaultSort to AccountSettingsMutation.Operation.Save,
    AccountSettingsKey.FolderSorts to AccountSettingsMutation.Operation.Save,
)

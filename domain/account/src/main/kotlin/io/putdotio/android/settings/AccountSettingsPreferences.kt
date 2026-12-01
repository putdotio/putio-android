package io.putdotio.android.settings

internal fun AccountSettingsPreferences.matches(change: AccountSettingsChange): Boolean =
    when (change) {
        is AccountSettingsChange.Toggle -> toggleValue(change.key) == change.enabled
        is AccountSettingsChange.Route -> tunnelRoute == change.name
        is AccountSettingsChange.Sort -> defaultSort == change.sort
        is AccountSettingsChange.PlayedAfter -> playedThreshold == change.threshold
        AccountSettingsChange.ResetFolderSorts -> false
    }

internal fun AccountSettingsPreferences.applying(change: AccountSettingsChange): AccountSettingsPreferences =
    when (change) {
        is AccountSettingsChange.Toggle -> applyingToggle(change)
        is AccountSettingsChange.Route -> copy(tunnelRoute = change.name)
        is AccountSettingsChange.Sort -> copy(defaultSort = change.sort)
        is AccountSettingsChange.PlayedAfter -> copy(playedThreshold = change.threshold)
        AccountSettingsChange.ResetFolderSorts -> this
    }

private fun AccountSettingsPreferences.toggleValue(key: AccountSettingsKey): Boolean =
    when (key) {
        AccountSettingsKey.History -> historyEnabled
        AccountSettingsKey.Trash -> trashEnabled
        AccountSettingsKey.ShowSubtitles -> showSubtitles
        AccountSettingsKey.AutoSelectSubtitles -> autoSelectSubtitles
        AccountSettingsKey.ResumePlayback -> resumePlayback
        AccountSettingsKey.Diagnostics -> diagnosticsEnabled
        AccountSettingsKey.ProductAnalytics -> productAnalyticsEnabled
        AccountSettingsKey.TunnelRoute,
        AccountSettingsKey.PlayedThreshold,
        AccountSettingsKey.DefaultSort,
        AccountSettingsKey.FolderSorts,
        -> error("$key is not a toggle")
    }

private fun AccountSettingsPreferences.applyingToggle(
    change: AccountSettingsChange.Toggle,
): AccountSettingsPreferences =
    when (change.key) {
        AccountSettingsKey.History -> copy(historyEnabled = change.enabled)
        AccountSettingsKey.Trash -> copy(trashEnabled = change.enabled)
        AccountSettingsKey.ShowSubtitles -> copy(showSubtitles = change.enabled)
        AccountSettingsKey.AutoSelectSubtitles -> copy(autoSelectSubtitles = change.enabled)
        AccountSettingsKey.ResumePlayback -> copy(resumePlayback = change.enabled)
        AccountSettingsKey.Diagnostics -> copy(diagnosticsEnabled = change.enabled)
        AccountSettingsKey.ProductAnalytics -> copy(productAnalyticsEnabled = change.enabled)
        AccountSettingsKey.TunnelRoute,
        AccountSettingsKey.PlayedThreshold,
        AccountSettingsKey.DefaultSort,
        AccountSettingsKey.FolderSorts,
        -> error("${change.key} is not a toggle")
    }

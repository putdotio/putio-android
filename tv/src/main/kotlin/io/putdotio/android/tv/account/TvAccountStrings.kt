package io.putdotio.android.tv.account

import io.putdotio.android.playback.R as PlaybackR
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.buildAnnotatedString
import io.putdotio.android.PutioFailure
import io.putdotio.android.R
import io.putdotio.android.apiReason
import io.putdotio.android.settings.AccountSettingsFailure
import io.putdotio.android.settings.StreamingMethod
import io.putdotio.android.tv.TV_MONO_RUN
import io.putdotio.android.tv.isUnknown
import io.putdotio.android.tv.tvLine
import io.putdotio.android.tv.tvUnknownLine

@Composable
internal fun AccountSettingsFailure.tvMessageText(): String =
    when (this) {
        is AccountSettingsFailure.Putio -> failure.tvAppConfigMessageText()
        is AccountSettingsFailure.RouteUnavailable -> stringResource(tvMessage())
    }

@StringRes
internal fun AccountSettingsFailure.tvMessage(): Int =
    when (this) {
        is AccountSettingsFailure.RouteUnavailable -> R.string.tv_account_error_route_unavailable
        is AccountSettingsFailure.Putio -> failure.tvAppConfigMessage()
    }

@Composable
internal fun PutioFailure.tvAppConfigMessageText(): String =
    apiReason ?: takeIf { it.isUnknown }?.tvUnknownLine() ?: stringResource(tvAppConfigMessage())

@StringRes
internal fun PutioFailure.tvAppConfigMessage(): Int =
    if (this is PutioFailure.AccessDenied) R.string.tv_account_error_access_denied else tvLine()

@StringRes
internal fun StreamingMethod.tvLabel(): Int =
    when (this) {
        StreamingMethod.Hls -> PlaybackR.string.playback_method_standard
        StreamingMethod.File -> PlaybackR.string.playback_method_direct
    }

@StringRes
internal fun StreamingMethod.tvDescription(): Int =
    when (this) {
        StreamingMethod.Hls -> PlaybackR.string.playback_method_standard_description
        StreamingMethod.File -> PlaybackR.string.playback_method_direct_description
    }

@Composable
internal fun tvMonoArguments(@StringRes template: Int, vararg values: String): AnnotatedString {
    val text = stringResource(template, *values)
    val mono = TvAccountType.mono.toSpanStyle()
    return buildAnnotatedString {
        append(text)
        var from = 0
        values.forEach { value ->
            val start = text.indexOf(value, from)
            if (start >= 0) {
                addStyle(mono, start, start + value.length)
                from = start + value.length
            }
        }
    }
}

@Composable
internal fun tvOpenSourceName(name: String, version: String): AnnotatedString {
    val text = stringResource(R.string.tv_account_open_source_name, name, version)
    val start = text.lastIndexOf(version)
    if (start < 0 || version.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        addStyle(TV_MONO_RUN, start, start + version.length)
    }
}

package io.putdotio.android.support

import android.app.Application
import android.content.Context
import io.intercom.android.sdk.Intercom
import io.intercom.android.sdk.IntercomError
import io.intercom.android.sdk.IntercomStatusCallback
import io.intercom.android.sdk.UnreadConversationCountListener
import io.intercom.android.sdk.identity.Registration
import io.putdotio.android.BuildConfig
import io.putdotio.android.telemetry.PutioDiagnostics
import io.putdotio.android.telemetry.TelemetryFailure
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private const val FORGOTTEN_USER_HASH = "signed-out"

internal val chatConfigured: Boolean
    get() = BuildConfig.PUTIO_INTERCOM_APP_ID.isNotBlank() && BuildConfig.PUTIO_INTERCOM_API_KEY.isNotBlank()

internal fun supportMessenger(context: Context, scope: CoroutineScope): SupportMessenger? {
    if (!chatConfigured || context !is Application) return null
    return SupportMessenger(IntercomSupportClient(context, scope), scope)
}

private class IntercomSupportClient(
    private val application: Application,
    private val scope: CoroutineScope,
) : SupportClient {
    private var listener: UnreadConversationCountListener? = null
    private var sdk: Intercom? = null

    private fun start(): Intercom {
        sdk?.let { return it }
        Intercom.initialize(application, BuildConfig.PUTIO_INTERCOM_API_KEY, BuildConfig.PUTIO_INTERCOM_APP_ID)
        return Intercom.client().also {
            it.setLauncherVisibility(Intercom.GONE)
            it.setInAppMessageVisibility(Intercom.GONE)
            it.forgetUser()
            sdk = it
        }
    }

    override fun login(userId: Long, hash: SupportHash, complete: (Boolean) -> Unit) {
        val started = attempt("login") {
            val client = start()
            client.setUserHash(hash.value)
            client.loginIdentifiedUser(
                Registration.create().withUserId(userId.toString()),
                object : IntercomStatusCallback {
                    override fun onSuccess() {
                        scope.launch { complete(true) }
                    }

                    override fun onFailure(intercomError: IntercomError) {
                        scope.launch {
                            report("login")
                            complete(false)
                        }
                    }
                },
            )
        }
        if (!started) complete(false)
    }

    override fun listen(update: (Int) -> Unit) {
        val client = sdk ?: return
        attempt("unread") {
            val observer = UnreadConversationCountListener { count -> scope.launch { update(count) } }
            listener = observer
            client.addUnreadConversationCountListener(observer)
            update(client.unreadConversationCount)
        }
    }

    override fun logout() {
        val client = sdk ?: return
        listener?.let { attempt("unread") { client.removeUnreadConversationCountListener(it) } }
        listener = null
        attempt("hide") { client.hideIntercom() }
        attempt("logout") { client.forgetUser() }
    }

    private fun Intercom.forgetUser() {
        logout()
        setUserHash(FORGOTTEN_USER_HASH)
    }

    override fun present(): Boolean {
        val client = sdk ?: return false
        return attempt("present") { client.present() }
    }

    // The vendor SDK throws unchecked exceptions; support must never interrupt account access.
    @Suppress("TooGenericExceptionCaught")
    private fun attempt(operation: String, call: () -> Unit): Boolean =
        try {
            call()
            true
        } catch (_: RuntimeException) {
            report(operation)
            false
        }

    private fun report(operation: String) {
        PutioDiagnostics.capture(TelemetryFailure("support", listOf(operation), emptyMap()))
    }
}

package io.putdotio.android.support

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import io.putdotio.android.auth.MobileAuthSessionId
import io.putdotio.android.auth.MobileAuthState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val LOGIN_TIMEOUT_MILLIS = 30_000L

internal val LocalSupportMessenger = staticCompositionLocalOf<SupportMessenger?> { null }

internal class SupportHash private constructor(val value: String) {
    companion object {
        private val format = Regex("[0-9a-f]{64}")

        fun parse(value: String?): SupportHash? = value?.takeIf(format::matches)?.let(::SupportHash)
    }
}

internal interface SupportClient {
    fun login(userId: Long, hash: SupportHash, complete: (Boolean) -> Unit)
    fun listen(update: (Int) -> Unit)
    fun logout()
    fun present(): Boolean
}

internal class SupportMessenger(private val client: SupportClient, private val scope: CoroutineScope) {
    private class Login(val session: MobileAuthSessionId, val userId: Long, val hash: SupportHash)

    private sealed interface State {
        data object Idle : State
        class Connecting(val request: Login) : State
        class Disconnecting(val request: Login) : State
        class Ready(val request: Login, val unread: Int) : State
        data object Failed : State
    }

    private var wanted: Login? = null
    private var timeout: Job? = null
    private var state by mutableStateOf<State>(State.Idle)

    fun sessionChanged(auth: MobileAuthState) {
        val signedIn = (auth as? MobileAuthState.SignedIn)?.takeIf { it.validated && it.account.userId > 0 }
        val next = signedIn?.account?.supportHash?.let { Login(signedIn.sessionId, signedIn.account.userId, it) }
        val sameUser = next?.session == wanted?.session && next?.userId == wanted?.userId
        if (sameUser && next?.hash?.value == wanted?.hash?.value) return
        wanted = next
        when (val current = state) {
            is State.Connecting -> {
                state = State.Disconnecting(current.request)
                client.logout()
            }
            is State.Disconnecting -> Unit
            else -> reset()
        }
    }

    fun retryFailed(session: MobileAuthSessionId) {
        if (state != State.Failed || wanted?.session != session) return
        reset()
    }

    private fun reset() {
        timeout?.cancel()
        val previous = state
        state = State.Idle
        if (previous is State.Ready || previous is State.Disconnecting) client.logout()
        val identity = wanted ?: return
        val request = Login(identity.session, identity.userId, identity.hash)
        wanted = request
        state = State.Connecting(request)
        timeout = scope.launch {
            delay(LOGIN_TIMEOUT_MILLIS)
            finish(request, false)
        }
        client.login(request.userId, request.hash) { success -> finish(request, success) }
    }

    private fun finish(request: Login, success: Boolean) {
        when (val current = state) {
            is State.Connecting -> if (current.request === request) completed(request, success)
            is State.Disconnecting -> if (current.request === request) reset()
            else -> Unit
        }
    }

    private fun completed(request: Login, success: Boolean) {
        timeout?.cancel()
        if (!success) {
            state = State.Failed
            client.logout()
            return
        }
        state = State.Ready(request, 0)
        client.listen { count ->
            if (request === wanted) state = State.Ready(request, count.coerceAtLeast(0))
        }
    }

    fun unread(session: MobileAuthSessionId): Int =
        (state as? State.Ready)?.takeIf { it.request.session == session }?.unread ?: 0

    fun present(session: MobileAuthSessionId): Boolean {
        retryFailed(session)
        return (state as? State.Ready)?.request?.session == session && client.present()
    }
}

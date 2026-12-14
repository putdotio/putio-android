package io.putdotio.android.auth

import kotlinx.coroutines.CompletableDeferred
import java.util.ArrayDeque

public object NoTokenRevocations : TokenRevocations {
    override suspend fun revoke(accessToken: AccessToken): Boolean = true

    override suspend fun keep(accessToken: AccessToken, store: suspend () -> Unit): Boolean {
        store()
        return true
    }

    override suspend fun isSignedOut(accessToken: AccessToken): Boolean = false

    override fun resume(): Unit = Unit
}

public class InMemoryAuthTokenStore(
    public var token: AccessToken? = null,
) : AuthTokenStore {
    internal var failWrite = false
    internal var failClear = false
    internal var failedReads = 0

    override suspend fun read(): AccessToken? {
        if (failedReads > 0) {
            failedReads--
            throw AuthTokenStorageException("read")
        }
        return token
    }

    override suspend fun write(accessToken: AccessToken) {
        if (failWrite) throw AuthTokenStorageException("write")
        token = accessToken
    }

    override suspend fun clear() {
        if (failClear) throw AuthTokenStorageException("clear")
        token = null
    }
}

public class ScriptedTokenRevoker(
    vararg results: TokenRevocationResult,
) : AuthTokenRevoker {
    private val remaining = ArrayDeque(results.toList())
    private var last = TokenRevocationResult.REVOKED
    public val attempts: MutableList<String> = mutableListOf()
    public var gate: CompletableDeferred<Unit>? = null

    override suspend fun revoke(accessToken: AccessToken): TokenRevocationResult {
        attempts += accessToken.reveal()
        gate?.await()
        if (remaining.isNotEmpty()) last = remaining.removeFirst()
        return last
    }
}

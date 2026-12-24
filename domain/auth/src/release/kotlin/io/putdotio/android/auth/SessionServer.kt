package io.putdotio.android.auth

import android.content.Context
import io.putdotio.sdk.PutioConfig

public class SessionServer private constructor(public val context: Context) {
    public val tokenStore: AuthTokenStore = KeystoreAuthTokenStore(context)

    public fun configure(config: PutioConfig): PutioConfig = config

    public companion object {
        public fun of(context: Context): SessionServer = SessionServer(context)
    }
}

package io.putdotio.android.auth

import android.content.Context
import io.putdotio.sdk.PutioConfig

public object SessionServer {
    public fun configure(config: PutioConfig): PutioConfig = config

    public fun tokenStore(context: Context): AuthTokenStore = KeystoreAuthTokenStore(context)
}

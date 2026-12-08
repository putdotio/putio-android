package io.putdotio.android

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowConnectivityManager

@Implements(ConnectivityManager::class)
public class ThrowingConnectivityManagerShadow : ShadowConnectivityManager() {
    @Implementation(minSdk = 24)
    public override fun registerDefaultNetworkCallback(
        networkCallback: ConnectivityManager.NetworkCallback,
    ) {
        throwOnRegister?.let { throw it }
        super.registerDefaultNetworkCallback(networkCallback)
    }

    @Implementation
    public override fun registerNetworkCallback(
        request: NetworkRequest,
        networkCallback: ConnectivityManager.NetworkCallback,
    ) {
        throwOnRegister?.let { throw it }
        super.registerNetworkCallback(request, networkCallback)
    }

    @Implementation
    public override fun unregisterNetworkCallback(
        networkCallback: ConnectivityManager.NetworkCallback,
    ) {
        unregisterCalls += 1
        throwOnUnregister?.let { throw it }
        super.unregisterNetworkCallback(networkCallback)
    }

    @Implementation
    public override fun getActiveNetwork(): Network? {
        throwOnActiveNetwork?.let { throw it }
        return super.getActiveNetwork()
    }

    @Implementation
    public override fun getNetworkCapabilities(network: Network?): NetworkCapabilities? {
        throwOnGetCapabilities?.let { throw it }
        return super.getNetworkCapabilities(network)
    }

    public companion object {
        public var throwOnRegister: Throwable? = null
        public var throwOnUnregister: Throwable? = null
        public var throwOnActiveNetwork: Throwable? = null
        public var throwOnGetCapabilities: Throwable? = null
        public var unregisterCalls: Int = 0

        public fun reset() {
            throwOnRegister = null
            throwOnUnregister = null
            throwOnActiveNetwork = null
            throwOnGetCapabilities = null
            unregisterCalls = 0
        }
    }
}

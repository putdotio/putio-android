package io.putdotio.android.tv

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowConnectivityManager

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], shadows = [TvConnectivityTest.ThrowingConnectivityManagerShadow::class])
class TvConnectivityTest {
    @Before
    @After
    fun clearShadowFailures() {
        ThrowingConnectivityManagerShadow.reset()
    }

    @Test
    fun activeNetworkSecurityExceptionFailsOpen() {
        ThrowingConnectivityManagerShadow.throwOnActiveNetwork = SecurityException("b/175055271")
        val context: Context = RuntimeEnvironment.getApplication()

        val connectivity = SystemTvConnectivity(context)

        assertTrue(connectivity.online.value)
    }

    @Test
    fun getNetworkCapabilitiesSecurityExceptionFailsOpen() {
        ThrowingConnectivityManagerShadow.throwOnGetCapabilities = SecurityException("b/175055271")
        val context: Context = RuntimeEnvironment.getApplication()

        val connectivity = SystemTvConnectivity(context)

        assertTrue(connectivity.online.value)
    }

    @Test
    fun registerDefaultNetworkCallbackSecurityExceptionFailsOpen() {
        ThrowingConnectivityManagerShadow.throwOnRegister = SecurityException("b/175055271")
        val context: Context = RuntimeEnvironment.getApplication()

        val connectivity = SystemTvConnectivity(context)
        connectivity.start()
        connectivity.stop()

        assertTrue(connectivity.online.value)
    }

    @Implements(ConnectivityManager::class)
    class ThrowingConnectivityManagerShadow : ShadowConnectivityManager() {
        @Implementation(minSdk = 24)
        public override fun registerDefaultNetworkCallback(
            networkCallback: ConnectivityManager.NetworkCallback,
        ) {
            throwOnRegister?.let { throw it }
            super.registerDefaultNetworkCallback(networkCallback)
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

        companion object {
            var throwOnRegister: Throwable? = null
            var throwOnActiveNetwork: Throwable? = null
            var throwOnGetCapabilities: Throwable? = null

            fun reset() {
                throwOnRegister = null
                throwOnActiveNetwork = null
                throwOnGetCapabilities = null
            }
        }
    }
}

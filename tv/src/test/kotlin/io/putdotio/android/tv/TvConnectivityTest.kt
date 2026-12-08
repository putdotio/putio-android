package io.putdotio.android.tv

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.putdotio.android.ThrowingConnectivityManagerShadow
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], shadows = [ThrowingConnectivityManagerShadow::class])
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
}

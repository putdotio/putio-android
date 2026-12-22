package io.putdotio.android.tv.auth

import io.putdotio.android.PutioHttpClient
import io.putdotio.android.auth.AccessToken
import io.putdotio.android.baselineprofile.TvBaselineProfileApiInterceptor
import io.putdotio.sdk.PutioClient
import io.putdotio.sdk.PutioConfig
import io.putdotio.sdk.auth.DeviceCodeAuthOptions
import io.putdotio.sdk.auth.DeviceCodeAuthState
import io.putdotio.sdk.config.AppConfigUpdate
import io.putdotio.sdk.files.FilesSearchQuery
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvBaselineProfileApiInterceptorTest {
    private var linkApproved = true

    private val httpClient = PutioHttpClient.newBuilder()
        .addInterceptor(TvBaselineProfileApiInterceptor(linkApproved = { linkApproved }))
        .build()

    private val sdk = PutioClient(
        PutioConfig(
            clientId = "6221",
            clientName = "put.io Android TV",
        ),
        okHttpClient = httpClient,
    )

    @Test
    fun deviceCodeLinkProducesValidAccessTokenAndAccountOffline() = runBlocking {
        val states = sdk.deviceCodeAuth.link(
            DeviceCodeAuthOptions(pollInterval = 1.milliseconds, budget = 1_000.milliseconds),
        ).toList()

        assertTrue(states.any { it is DeviceCodeAuthState.AwaitingLink })
        val linked = states.filterIsInstance<DeviceCodeAuthState.Linked>().single()
        val parsedToken = AccessToken.parse(linked.accessToken)
        assertNotNull(parsedToken)
        assertEquals(1001L, linked.account.userId)
        assertTrue(linked.account.settings.historyEnabled)
        assertFalse(linked.account.settings.diagnosticsEnabled)
        assertFalse(linked.account.settings.productAnalyticsEnabled)
    }

    @Test
    fun deviceCodeLinkStaysPendingUntilApproved() = runBlocking {
        linkApproved = false
        val states = sdk.deviceCodeAuth.link(
            DeviceCodeAuthOptions(pollInterval = 1.milliseconds, budget = 100.milliseconds),
        ).toList()

        assertTrue(states.any { it is DeviceCodeAuthState.AwaitingLink })
        assertEquals(
            DeviceCodeAuthState.Expired(DeviceCodeAuthState.Expired.Reason.BUDGET_ELAPSED),
            states.last(),
        )
    }

    @Test
    fun primaryEndpointsDeserializeThroughRealPutioSdk() = runBlocking {
        sdk.setAccessToken("BP_OFFLINE_TOKEN_00000001")

        assertTrue(sdk.auth.validateToken().result)
        val info = sdk.account.getInfo()
        assertEquals("baseline-profile", info.username)
        assertNotNull(info.downloadToken)

        val settings = sdk.account.getSettings()
        assertTrue(settings.historyEnabled)
        assertTrue(settings.trashEnabled)

        val config = sdk.appConfig.get()
        assertEquals(true, (config["dismissed.product_analytics_prompt"] as? JsonPrimitive)?.booleanOrNull)
        sdk.appConfig.save(AppConfigUpdate("test_key", JsonPrimitive(true)))

        val root = sdk.files.list(parentId = 0L)
        assertTrue(root.files.size >= 20)
        val folder = sdk.files.list(parentId = 101L)
        assertEquals(3, folder.files.size)
        assertEquals(101L, sdk.files.get(101L).id)
        assertTrue(sdk.files.listSubtitles(105L).subtitles.isEmpty())
        assertEquals(0.0, sdk.files.getStartFrom(105L), 0.0)
        assertTrue(sdk.files.search(FilesSearchQuery(keyword = "Film")).files.isNotEmpty())

        val history = sdk.history.list()
        assertTrue(history.events.size >= 20)
        assertFalse(history.hasMore)

        val routes = sdk.routes.list()
        assertTrue(routes.any { it.name == "default" })
        assertTrue(sdk.grants.list().isEmpty())
        assertTrue(sdk.grants.clients().isEmpty())
        assertTrue(sdk.trash.list().files.isEmpty())
        assertEquals("OK", sdk.auth.logout().status)
    }

    @Test
    fun unknownRouteFailsClosedWithoutTouchingNetwork() {
        val request = Request.Builder().url("https://api.put.io/v2/does-not-exist").build()
        httpClient.newCall(request).execute().use { response ->
            assertEquals(404, response.code)
            assertTrue(response.body.string().contains("BASELINE_PROFILE_UNHANDLED_ROUTE"))
        }
    }

    @Test
    fun debugTvHttpClientDoesNotInstallBaselineProfileInterceptor() {
        val client = tvHttpClient()
        assertTrue(client.interceptors.none { it is TvBaselineProfileApiInterceptor })
    }
}

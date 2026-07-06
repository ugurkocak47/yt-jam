package com.syncstream.app

import com.syncstream.app.sync.AuthApi
import com.syncstream.app.sync.AuthSession
import com.syncstream.app.sync.SessionRefresher
import com.syncstream.app.sync.StoreApi
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 401 → refresh → tek yeniden deneme akışını doğrular. */
class TokenRefreshTest {

    @BeforeTest
    @AfterTest
    fun resetSession() = AuthSession.signOut()   // AuthSession global — testler arası sızıntı olmasın

    /** İlk N isteğe 401, sonrasına 200 dönen sahte mağaza sunucusu. */
    private class FlakyServer(private val failFirst: Int) {
        var requestCount = 0
        val authHeaders = mutableListOf<String?>()
        val client = HttpClient(MockEngine { request ->
            requestCount++
            authHeaders += request.headers[HttpHeaders.Authorization]
            if (requestCount <= failFirst) {
                respond("", HttpStatusCode.Unauthorized)
            } else {
                respond("[]", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }
        })
    }

    @Test
    fun on401_refreshesAndRetriesOnceWithFreshToken() = runTest {
        AuthSession.accessToken = "bayat"
        val server = FlakyServer(failFirst = 1)
        val api = StoreApi(
            "http://h", server.client,
            tokenProvider = AuthSession.tokenProvider,
            onUnauthorized = { AuthSession.accessToken = "taze"; true },
        )

        api.getCatalog()

        assertEquals(2, server.requestCount)                     // 401 + tek retry
        assertEquals("Bearer bayat", server.authHeaders[0])
        assertEquals("Bearer taze", server.authHeaders[1])       // retry taze token'la gider
    }

    @Test
    fun on401_whenRefreshFails_doesNotRetry() = runTest {
        val server = FlakyServer(failFirst = 99)
        val api = StoreApi("http://h", server.client,
            onUnauthorized = { false })

        val catalog = api.getCatalog()

        assertEquals(1, server.requestCount)                     // retry yok
        assertTrue(catalog.isEmpty())
    }

    @Test
    fun persistent401_retriesExactlyOnce_noLoop() = runTest {
        val server = FlakyServer(failFirst = 99)
        val api = StoreApi("http://h", server.client,
            onUnauthorized = { true })                           // "tazeledim" dese de 401 sürüyor

        api.getCatalog()

        assertEquals(2, server.requestCount)                     // sonsuz döngü YOK
    }

    @Test
    fun withoutHandler_401IsReturnedAsIs() = runTest {
        val server = FlakyServer(failFirst = 99)
        val api = StoreApi("http://h", server.client)

        assertNull(api.getProfile("ayse"))
        assertEquals(1, server.requestCount)
    }

    // -- SessionRefresher ------------------------------------------------------

    private fun authApi(status: HttpStatusCode, body: String) = AuthApi(
        "https://proj.supabase.co", "anon",
        HttpClient(MockEngine {
            respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
        }),
    )

    @Test
    fun refresher_appliesNewSessionOnSuccess() = runTest {
        AuthSession.refreshToken = "refresh-1"
        val refresher = SessionRefresher(authApi(HttpStatusCode.OK,
            """{"access_token":"yeni-jwt","refresh_token":"refresh-2",
                "user":{"id":"u1","email":"a@b.co"}}"""))

        assertTrue(refresher.tryRefresh())
        assertEquals("yeni-jwt", AuthSession.accessToken)
        assertEquals("refresh-2", AuthSession.refreshToken)      // rotasyonlu refresh token
    }

    @Test
    fun refresher_signsOutWhenRefreshTokenRejected() = runTest {
        AuthSession.accessToken = "bayat"
        AuthSession.refreshToken = "iptal-edilmis"
        val refresher = SessionRefresher(authApi(HttpStatusCode.BadRequest,
            """{"error":"invalid_grant","error_description":"Invalid Refresh Token"}"""))

        assertFalse(refresher.tryRefresh())
        assertNull(AuthSession.accessToken)                      // oturum düştü → anonim devam
        assertNull(AuthSession.refreshToken)
    }

    @Test
    fun refresher_noopWithoutApiOrToken() = runTest {
        assertFalse(SessionRefresher(null).tryRefresh())         // Supabase yapılandırılmamış

        AuthSession.signOut()
        val refresher = SessionRefresher(authApi(HttpStatusCode.OK, "{}"))
        assertFalse(refresher.tryRefresh())                      // refresh token yok
    }
}

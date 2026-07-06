package com.syncstream.app

import com.syncstream.app.sync.SignalRProtocol
import com.syncstream.app.sync.StoreApi
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Supabase Auth token'ının istemci isteklerine doğru şekilde eklendiğini doğrular. */
class AuthWiringTest {

    // -- SignalR hub URL'si: access_token query parametresi --------------------

    @Test
    fun hubUrl_unchangedWithoutToken() {
        val url = "ws://localhost:8080/hubs/room"
        assertEquals(url, SignalRProtocol.appendAccessToken(url, null))
        assertEquals(url, SignalRProtocol.appendAccessToken(url, ""))
        assertEquals(url, SignalRProtocol.appendAccessToken(url, "  "))
    }

    @Test
    fun hubUrl_appendsTokenAsQueryParameter() {
        assertEquals(
            "ws://localhost:8080/hubs/room?access_token=abc123",
            SignalRProtocol.appendAccessToken("ws://localhost:8080/hubs/room", "abc123"),
        )
    }

    @Test
    fun hubUrl_usesAmpersandWhenQueryExists() {
        assertEquals(
            "ws://h/hubs/room?x=1&access_token=abc",
            SignalRProtocol.appendAccessToken("ws://h/hubs/room?x=1", "abc"),
        )
    }

    @Test
    fun hubUrl_urlEncodesToken() {
        // JWT'ler nokta içerir; özel karakterler query'de güvenli olmalı.
        val encoded = SignalRProtocol.appendAccessToken("ws://h/hub", "a+b/c=")
        assertEquals("ws://h/hub?access_token=a%2Bb%2Fc%3D", encoded)
    }

    // -- StoreApi: Authorization başlığı ---------------------------------------

    private class RecordingServer {
        var lastAuthHeader: String? = null
        val client = HttpClient(MockEngine { request ->
            lastAuthHeader = request.headers[HttpHeaders.Authorization]
            respond("[]", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        })
    }

    @Test
    fun storeApi_sendsBearerHeaderWhenTokenPresent() = runTest {
        val server = RecordingServer()
        val api = StoreApi("http://localhost", server.client, tokenProvider = { "jwt-token" })

        api.getCatalog()

        assertEquals("Bearer jwt-token", server.lastAuthHeader)
    }

    @Test
    fun storeApi_staysAnonymousWithoutToken() = runTest {
        val server = RecordingServer()
        val api = StoreApi("http://localhost", server.client)

        api.getCatalog()

        assertNull(server.lastAuthHeader)
    }

    @Test
    fun storeApi_readsTokenPerRequest_soLoginActivatesWithoutRebuild() = runTest {
        val server = RecordingServer()
        var token: String? = null
        val api = StoreApi("http://localhost", server.client, tokenProvider = { token })

        api.getCatalog()
        assertNull(server.lastAuthHeader)

        token = "fresh"                       // login sonrası
        api.getCatalog()
        assertEquals("Bearer fresh", server.lastAuthHeader)
    }
}

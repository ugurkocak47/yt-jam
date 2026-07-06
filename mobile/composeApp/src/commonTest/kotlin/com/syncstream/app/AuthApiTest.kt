package com.syncstream.app

import com.syncstream.app.sync.AuthApi
import com.syncstream.app.sync.AuthResult
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** GoTrue (Supabase Auth) istemcisinin istek/yanıt davranışını doğrular. */
class AuthApiTest {

    private class Recorded {
        var url: String = ""
        var apiKey: String? = null
        var body: String = ""
    }

    private fun api(
        status: HttpStatusCode,
        responseBody: String,
        recorded: Recorded = Recorded(),
    ): Pair<AuthApi, Recorded> {
        val client = HttpClient(MockEngine { request ->
            recorded.url = request.url.toString()
            recorded.apiKey = request.headers["apikey"]
            recorded.body = request.body.toByteArray().decodeToString()
            respond(responseBody, status, headersOf(HttpHeaders.ContentType, "application/json"))
        })
        return AuthApi("https://proj.supabase.co/", "anon-key", client) to recorded
    }

    private val sessionJson = """
        {"access_token":"jwt-abc","token_type":"bearer","expires_in":3600,
         "refresh_token":"refresh-1",
         "user":{"id":"user-1","email":"ayse@example.com"}}
    """.trimIndent()

    @Test
    fun signIn_parsesSessionAndSendsCredentials() = runTest {
        val (api, recorded) = api(HttpStatusCode.OK, sessionJson)

        val result = api.signIn("ayse@example.com", "s3cret!")

        val success = assertIs<AuthResult.Success>(result)
        assertEquals("jwt-abc", success.session.accessToken)
        assertEquals("refresh-1", success.session.refreshToken)
        assertEquals("user-1", success.session.userId)
        assertEquals("ayse@example.com", success.session.email)

        // URL, apikey ve gövde doğru kurulmalı (url'deki çift / normalize edilir).
        assertEquals("https://proj.supabase.co/auth/v1/token?grant_type=password", recorded.url)
        assertEquals("anon-key", recorded.apiKey)
        assertTrue("\"email\":\"ayse@example.com\"" in recorded.body)
        assertTrue("\"password\":\"s3cret!\"" in recorded.body)
    }

    @Test
    fun signIn_mapsGoTrueErrorBody() = runTest {
        val (api, _) = api(HttpStatusCode.BadRequest,
            """{"error":"invalid_grant","error_description":"Invalid login credentials"}""")

        val result = api.signIn("ayse@example.com", "yanlis")

        assertEquals(AuthResult.Failure("Invalid login credentials"), result)
    }

    @Test
    fun signIn_mapsMsgStyleErrorBody() = runTest {
        val (api, _) = api(HttpStatusCode.UnprocessableEntity,
            """{"code":422,"msg":"Password should be at least 6 characters"}""")

        val result = api.signIn("a@b.co", "123")

        assertEquals(AuthResult.Failure("Password should be at least 6 characters"), result)
    }

    @Test
    fun signUp_withEmailConfirmation_returnsNeedsConfirmation() = runTest {
        // Doğrulama açıkken GoTrue token'sız user döndürür.
        val (api, recorded) = api(HttpStatusCode.OK,
            """{"id":"user-2","email":"yeni@example.com","confirmation_sent_at":"2026-07-05T12:00:00Z"}""")

        val result = api.signUp("yeni@example.com", "s3cret!")

        assertEquals(AuthResult.NeedsEmailConfirmation, result)
        assertEquals("https://proj.supabase.co/auth/v1/signup", recorded.url)
    }

    @Test
    fun refresh_postsRefreshTokenGrant() = runTest {
        val (api, recorded) = api(HttpStatusCode.OK, sessionJson)

        val result = api.refresh("refresh-1")

        assertIs<AuthResult.Success>(result)
        assertEquals("https://proj.supabase.co/auth/v1/token?grant_type=refresh_token", recorded.url)
        assertTrue("\"refresh_token\":\"refresh-1\"" in recorded.body)
    }

    @Test
    fun malformedSuccessBody_isFailureNotCrash() {
        assertIs<AuthResult.Failure>(AuthApi.parseSuccess("degil json"))
        assertEquals("Giriş başarısız", AuthApi.parseErrorMessage("degil json"))
    }
}

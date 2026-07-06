package com.syncstream.app.sync

import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Başarılı GoTrue oturumu. */
data class AuthSessionData(
    val accessToken: String,
    val refreshToken: String?,
    val userId: String?,
    val email: String?,
)

sealed interface AuthResult {
    data class Success(val session: AuthSessionData) : AuthResult

    /** Signup başarılı ama e-posta doğrulaması bekleniyor (henüz token yok). */
    data object NeedsEmailConfirmation : AuthResult

    data class Failure(val message: String) : AuthResult
}

/**
 * Supabase Auth (GoTrue) REST istemcisi — e-posta/şifre akışı.
 * JSON ayrıştırma saf fonksiyonlarda (companion) — birim testli.
 */
class AuthApi(
    private val supabaseUrl: String,
    private val anonKey: String,
    private val http: HttpClient = HttpClient(),
) {
    private val authBase = supabaseUrl.trimEnd('/') + "/auth/v1"

    suspend fun signIn(email: String, password: String): AuthResult =
        request("$authBase/token?grant_type=password") {
            put("email", email)
            put("password", password)
        }

    suspend fun signUp(email: String, password: String): AuthResult =
        request("$authBase/signup") {
            put("email", email)
            put("password", password)
        }

    suspend fun refresh(refreshToken: String): AuthResult =
        request("$authBase/token?grant_type=refresh_token") {
            put("refresh_token", refreshToken)
        }

    private suspend fun request(
        url: String,
        bodyBuilder: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit,
    ): AuthResult {
        val response = runCatching {
            http.post(url) {
                header("apikey", anonKey)
                header(HttpHeaders.Authorization, "Bearer $anonKey")
                contentType(ContentType.Application.Json)
                setBody(buildJsonObject(bodyBuilder).toString())
            }
        }.getOrElse { return AuthResult.Failure(it.message ?: "Ağ hatası") }

        val body = response.bodyAsText()
        return if (response.status.isSuccess()) parseSuccess(body)
        else AuthResult.Failure(parseErrorMessage(body))
    }

    companion object {
        private val json = SignalRProtocol.json

        /**
         * 2xx gövdesini ayrıştırır. E-posta doğrulaması açıkken signup,
         * token'sız bir user nesnesi döndürür → NeedsEmailConfirmation.
         */
        fun parseSuccess(body: String): AuthResult = runCatching {
            val obj = json.parseToJsonElement(body).jsonObject
            val accessToken = obj["access_token"]?.jsonPrimitive?.contentOrNull
                ?: return AuthResult.NeedsEmailConfirmation
            val user = obj["user"]?.jsonObject
            AuthResult.Success(AuthSessionData(
                accessToken = accessToken,
                refreshToken = obj["refresh_token"]?.jsonPrimitive?.contentOrNull,
                userId = user?.get("id")?.jsonPrimitive?.contentOrNull,
                email = user?.get("email")?.jsonPrimitive?.contentOrNull,
            ))
        }.getOrElse { AuthResult.Failure("Beklenmeyen yanıt") }

        /** GoTrue hata gövdeleri sürüme göre değişir; bilinen alanlar sırayla denenir. */
        fun parseErrorMessage(body: String): String = runCatching {
            val obj = json.parseToJsonElement(body).jsonObject
            obj["error_description"]?.jsonPrimitive?.contentOrNull
                ?: obj["msg"]?.jsonPrimitive?.contentOrNull
                ?: obj["message"]?.jsonPrimitive?.contentOrNull
                ?: obj["error"]?.jsonPrimitive?.contentOrNull
                ?: "Giriş başarısız"
        }.getOrDefault("Giriş başarısız")
    }
}

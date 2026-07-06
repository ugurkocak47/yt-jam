package com.syncstream.app.sync

import com.syncstream.app.model.CustomizationItem
import com.syncstream.app.model.CustomizationKind
import com.syncstream.app.model.StoreProfile
import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Mağaza REST istemcisi. JSON ayrıştırma saf fonksiyonlarda — birim testli.
 *
 * [tokenProvider] null olmayan bir Supabase Auth JWT'si döndürürse her isteğe
 * `Authorization: Bearer` başlığı eklenir (backend SUPABASE_JWT_SECRET ile
 * çalışırken zorunlu); null dönerse istek anonim gider (geliştirme modu).
 *
 * [onUnauthorized] verilmişse 401 yanıtında bir kez çağrılır; true dönerse
 * (oturum tazelendi) istek taze token'la BİR kez yeniden denenir.
 */
class StoreApi(
    private val baseUrl: String,
    private val http: HttpClient = HttpClient(),
    private val tokenProvider: () -> String? = { null },
    private val onUnauthorized: (suspend () -> Boolean)? = null,
) {
    private fun HttpRequestBuilder.auth() {
        tokenProvider()?.takeIf { it.isNotBlank() }?.let {
            header(HttpHeaders.Authorization, "Bearer $it")
        }
    }

    private suspend fun execute(request: suspend () -> HttpResponse): HttpResponse {
        val response = request()
        if (response.status != HttpStatusCode.Unauthorized) return response
        val refreshed = onUnauthorized?.invoke() ?: false
        return if (refreshed) request() else response
    }

    suspend fun getCatalog(): List<CustomizationItem> =
        parseCatalog(execute { http.get("$baseUrl/api/customizations") { auth() } }.bodyAsText())

    suspend fun getProfile(username: String): StoreProfile? =
        parseProfile(execute { http.get("$baseUrl/api/users/$username/profile") { auth() } }.bodyAsText())

    /** Başarıda güncel profil döner; hata durumunda null. */
    suspend fun purchase(username: String, slug: String): StoreProfile? {
        val response = execute { http.post("$baseUrl/api/users/$username/purchase/$slug") { auth() } }
        return if (response.status.isSuccess()) parseProfile(response.bodyAsText()) else null
    }

    suspend fun equip(username: String, slug: String): StoreProfile? {
        val response = execute { http.post("$baseUrl/api/users/$username/equip/$slug") { auth() } }
        return if (response.status.isSuccess()) parseProfile(response.bodyAsText()) else null
    }

    companion object {
        private val json = SignalRProtocol.json

        fun parseCatalog(body: String): List<CustomizationItem> = runCatching {
            json.parseToJsonElement(body).jsonArray.mapNotNull(::parseItem)
        }.getOrDefault(emptyList())

        fun parseItem(element: JsonElement): CustomizationItem? = runCatching {
            val obj = element.jsonObject
            CustomizationItem(
                slug = obj["slug"]?.jsonPrimitive?.contentOrNull ?: return null,
                kind = parseKind(obj["kind"]),
                title = obj["title"]?.jsonPrimitive?.contentOrNull ?: "",
                priceCoins = obj["priceCoins"]?.jsonPrimitive?.intOrNull ?: 0,
                payload = (obj["payload"] as? kotlinx.serialization.json.JsonObject)
                    ?.mapValues { (_, v) -> v.jsonPrimitive.contentOrNull ?: "" }
                    ?: emptyMap(),
            )
        }.getOrNull()

        fun parseKind(element: JsonElement?): CustomizationKind {
            val primitive = element?.jsonPrimitive ?: return CustomizationKind.UNKNOWN
            primitive.intOrNull?.let { return CustomizationKind.fromCode(it) }
            return CustomizationKind.fromName(primitive.contentOrNull ?: "")
        }

        fun parseProfile(body: String): StoreProfile? = runCatching {
            val obj = json.parseToJsonElement(body).jsonObject
            StoreProfile(
                username = obj["username"]?.jsonPrimitive?.contentOrNull ?: return null,
                coins = obj["coins"]?.jsonPrimitive?.intOrNull ?: 0,
                ownedSlugs = obj["ownedSlugs"].toStringSet(),
                equippedSlugs = obj["equippedSlugs"].toStringSet(),
            )
        }.getOrNull()

        private fun JsonElement?.toStringSet(): Set<String> =
            (this as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }?.toSet() ?: emptySet()
    }
}

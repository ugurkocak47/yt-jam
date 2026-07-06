package com.syncstream.app.sync

import io.ktor.http.encodeURLParameter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * ASP.NET Core SignalR JSON hub protokolünün saf (IO'suz) kodlama/çözme katmanı.
 * Kayıtlar 0x1E (Record Separator) ile ayrılır. Yalnızca ihtiyacımız olan
 * mesaj tipleri desteklenir: Invocation(1), Completion(3), Ping(6), Close(7).
 */
object SignalRProtocol {
    val RECORD_SEPARATOR: Char = 0x1E.toChar()

    val json: Json = Json { ignoreUnknownKeys = true; isLenient = true }

    sealed interface Message {
        /** Sunucudan istemciye hedef metot çağrısı (veya istemciden sunucuya). */
        data class Invocation(
            val target: String,
            val arguments: List<JsonElement>,
            val invocationId: String? = null,
        ) : Message

        /** invocationId'li çağrının sonucu. */
        data class Completion(
            val invocationId: String,
            val result: JsonElement?,
            val error: String?,
        ) : Message

        data object Ping : Message
        data class Close(val error: String?) : Message
        data class Unknown(val type: Int) : Message
    }

    /**
     * Hub URL'sine `access_token` query parametresi ekler.
     * WebSocket el sıkışması Authorization başlığı taşıyamadığı için backend
     * (JWT etkinken) token'ı bu parametreden okur. Token null/boş ise URL değişmez.
     */
    fun appendAccessToken(hubUrl: String, token: String?): String {
        if (token.isNullOrBlank()) return hubUrl
        val separator = if ('?' in hubUrl) '&' else '?'
        return "$hubUrl${separator}access_token=${token.encodeURLParameter()}"
    }

    /** Bağlantı açılır açılmaz gönderilen el sıkışma kaydı. */
    fun encodeHandshake(): String = """{"protocol":"json","version":1}""" + RECORD_SEPARATOR

    fun encodePing(): String = """{"type":6}""" + RECORD_SEPARATOR

    fun encodeInvocation(
        target: String,
        arguments: List<JsonElement>,
        invocationId: String? = null,
    ): String {
        val obj = buildJsonObject {
            put("type", 1)
            if (invocationId != null) put("invocationId", invocationId)
            put("target", target)
            put("arguments", JsonArray(arguments))
        }
        return obj.toString() + RECORD_SEPARATOR
    }

    /**
     * Gelen ham metni 0x1E sınırlarından kayıtlara böler.
     * @return Pair(tam kayıtlar, arta kalan tamamlanmamış parça)
     */
    fun splitRecords(buffer: String): Pair<List<String>, String> {
        if (!buffer.contains(RECORD_SEPARATOR)) return emptyList<String>() to buffer
        val parts = buffer.split(RECORD_SEPARATOR)
        return parts.dropLast(1).filter { it.isNotBlank() } to parts.last()
    }

    /** El sıkışma yanıtı: boş obje `{}` başarı, `error` alanı varsa hata. */
    fun parseHandshakeResponse(record: String): String? =
        (json.parseToJsonElement(record) as? JsonObject)
            ?.get("error")?.jsonPrimitive?.contentOrNull

    fun parseMessage(record: String): Message {
        val obj = json.parseToJsonElement(record).jsonObject
        return when (obj["type"]?.jsonPrimitive?.intOrNull) {
            1 -> Message.Invocation(
                target = obj["target"]?.jsonPrimitive?.contentOrNull ?: "",
                arguments = (obj["arguments"] as? JsonArray)?.toList() ?: emptyList(),
                invocationId = obj["invocationId"]?.jsonPrimitive?.contentOrNull,
            )
            3 -> Message.Completion(
                invocationId = obj["invocationId"]?.jsonPrimitive?.contentOrNull ?: "",
                result = obj["result"],
                error = obj["error"]?.jsonPrimitive?.contentOrNull,
            )
            6 -> Message.Ping
            7 -> Message.Close(obj["error"]?.jsonPrimitive?.contentOrNull)
            else -> Message.Unknown(obj["type"]?.jsonPrimitive?.intOrNull ?: -1)
        }
    }

    // ---- Argüman kurucular ----

    fun arg(value: String): JsonElement = JsonPrimitive(value)
    fun arg(value: Double): JsonElement = JsonPrimitive(value)
    fun arg(value: Boolean): JsonElement = JsonPrimitive(value)
}

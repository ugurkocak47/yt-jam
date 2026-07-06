package com.syncstream.app.sync

import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement

/**
 * Ktor WebSocket üzerinde çalışan minimal SignalR JSON istemcisi.
 * `skipNegotiation` benzeri şekilde doğrudan hub WebSocket ucuna bağlanır.
 * İki platformda da (OkHttp / Darwin engine) aynı kod çalışır.
 */
class SignalRConnection(
    private val hubUrl: String,                      // örn. ws://10.0.2.2:8080/hubs/room
    private val scope: CoroutineScope,
    private val client: HttpClient = HttpClient { install(WebSockets) },
    // Supabase Auth JWT'si; null ise anonim bağlanılır (backend JWT'siz geliştirme modu).
    // Her connect()'te çağrılır — yeniden bağlanmada taze token alınır.
    private val tokenProvider: () -> String? = { null },
) {
    /** Sunucudan gelen hedef metot çağrıları (ör. "Play", "Pause"). */
    var onInvocation: ((target: String, arguments: List<JsonElement>) -> Unit)? = null
    var onClosed: ((error: String?) -> Unit)? = null

    private var session: DefaultClientWebSocketSession? = null
    private var receiveJob: Job? = null
    private var pingJob: Job? = null
    private var nextInvocationId = 1
    private val pendingCompletions = mutableMapOf<String, CompletableDeferred<JsonElement?>>()

    val isConnected: Boolean get() = session?.isActive == true

    suspend fun connect() {
        val ws = client.webSocketSession(SignalRProtocol.appendAccessToken(hubUrl, tokenProvider()))
        session = ws

        // El sıkışma: yanıt tek kayıt olarak gelir.
        ws.send(Frame.Text(SignalRProtocol.encodeHandshake()))
        val first = (ws.incoming.receive() as Frame.Text).readText()
        val (records, _) = SignalRProtocol.splitRecords(first)
        val error = records.firstOrNull()?.let(SignalRProtocol::parseHandshakeResponse)
        check(error == null) { "SignalR el sıkışma hatası: $error" }

        receiveJob = scope.launch {
            var buffer = ""
            try {
                for (frame in ws.incoming) {
                    if (frame !is Frame.Text) continue
                    buffer += frame.readText()
                    val (complete, rest) = SignalRProtocol.splitRecords(buffer)
                    buffer = rest
                    complete.forEach(::dispatchRecord)
                }
                handleClosed(null)
            } catch (e: Exception) {
                handleClosed(e.message)
            }
        }

        // Sunucu varsayılan client timeout'u (30 sn) için periyodik ping.
        pingJob = scope.launch {
            while (isActive) {
                delay(15_000)
                runCatching { ws.send(Frame.Text(SignalRProtocol.encodePing())) }
            }
        }
    }

    private fun dispatchRecord(record: String) {
        when (val message = SignalRProtocol.parseMessage(record)) {
            is SignalRProtocol.Message.Invocation ->
                onInvocation?.invoke(message.target, message.arguments)
            is SignalRProtocol.Message.Completion -> {
                val waiter = pendingCompletions.remove(message.invocationId) ?: return
                if (message.error != null) {
                    waiter.completeExceptionally(IllegalStateException(message.error))
                } else {
                    waiter.complete(message.result)
                }
            }
            is SignalRProtocol.Message.Close -> handleClosed(message.error)
            SignalRProtocol.Message.Ping, is SignalRProtocol.Message.Unknown -> Unit
        }
    }

    private fun handleClosed(error: String?) {
        if (session == null) return
        session = null
        pingJob?.cancel()
        pendingCompletions.values.forEach {
            it.completeExceptionally(IllegalStateException("Bağlantı kapandı"))
        }
        pendingCompletions.clear()
        onClosed?.invoke(error)
    }

    /** Sonuç beklemeyen hub çağrısı (fire-and-forget). */
    suspend fun send(target: String, vararg arguments: JsonElement) {
        session?.send(Frame.Text(SignalRProtocol.encodeInvocation(target, arguments.toList())))
    }

    /** Sonuç dönen hub çağrısı (ör. JoinRoom → RoomStateSnapshot). */
    suspend fun invoke(target: String, vararg arguments: JsonElement): JsonElement? {
        val ws = session ?: error("Bağlı değil")
        val id = (nextInvocationId++).toString()
        val waiter = CompletableDeferred<JsonElement?>()
        pendingCompletions[id] = waiter
        ws.send(Frame.Text(SignalRProtocol.encodeInvocation(target, arguments.toList(), id)))
        return waiter.await()
    }

    suspend fun close() {
        receiveJob?.cancel()
        pingJob?.cancel()
        runCatching { session?.close() }
        session = null
    }
}

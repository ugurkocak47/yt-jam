package com.syncstream.app.sync

import com.syncstream.app.model.ChatMessage
import com.syncstream.app.model.PlaybackStatus
import com.syncstream.app.model.QueueItem
import com.syncstream.app.model.RoomState
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * RoomHub'ın istemci tarafı sözleşmesi. RoomSession bu arayüze bağlanır;
 * testlerde sahte (fake) implementasyonla değiştirilir.
 */
interface RoomSyncApi {
    suspend fun connect()
    suspend fun close()
    suspend fun joinRoom(roomCode: String, username: String): RoomState?
    suspend fun setVideo(roomCode: String, videoId: String)
    suspend fun play(roomCode: String, positionSeconds: Double)
    suspend fun pause(roomCode: String, positionSeconds: Double)
    suspend fun seek(roomCode: String, positionSeconds: Double)
    suspend fun reportAdStarted(roomCode: String, positionSeconds: Double)
    suspend fun reportAdEnded(roomCode: String, positionSeconds: Double)
    suspend fun sendChat(roomCode: String, username: String, text: String)

    /** false: priority istendi ama kullanıcının priority-song hakkı yok (kuyruk değişmedi). */
    suspend fun enqueueVideo(roomCode: String, videoId: String, username: String, priority: Boolean): Boolean
    suspend fun playNextVideo(roomCode: String)

    var events: RoomSyncEvents?
}

/** Sunucudan gelen olaylar (RoomHub → istemci). */
interface RoomSyncEvents {
    fun onPlay(positionSeconds: Double)
    fun onPause(positionSeconds: Double)
    fun onSeekTo(positionSeconds: Double)
    fun onVideoChanged(videoId: String)
    fun onAdWaitStarted(pendingCount: Int)
    fun onAdWaitEnded(positionSeconds: Double)
    fun onMemberJoined(username: String)
    fun onMemberLeft(username: String)
    fun onChat(message: ChatMessage)
    fun onQueueUpdated(queue: List<QueueItem>)
    fun onDisconnected(error: String?)
}

/** SignalRConnection üzerinden RoomHub sözleşmesini konuşan gerçek istemci. */
class RoomSyncClient(private val connection: SignalRConnection) : RoomSyncApi {

    override var events: RoomSyncEvents? = null

    init {
        connection.onInvocation = { target, args -> dispatch(target, args) }
        connection.onClosed = { error -> events?.onDisconnected(error) }
    }

    override suspend fun connect() = connection.connect()
    override suspend fun close() = connection.close()

    override suspend fun joinRoom(roomCode: String, username: String): RoomState? {
        val result = connection.invoke(
            "JoinRoom",
            SignalRProtocol.arg(roomCode),
            SignalRProtocol.arg(username),
        )
        return result?.let(::parseRoomState)
    }

    override suspend fun setVideo(roomCode: String, videoId: String) =
        connection.send("SetVideo", SignalRProtocol.arg(roomCode), SignalRProtocol.arg(videoId))

    override suspend fun play(roomCode: String, positionSeconds: Double) =
        connection.send("Play", SignalRProtocol.arg(roomCode), SignalRProtocol.arg(positionSeconds))

    override suspend fun pause(roomCode: String, positionSeconds: Double) =
        connection.send("Pause", SignalRProtocol.arg(roomCode), SignalRProtocol.arg(positionSeconds))

    override suspend fun seek(roomCode: String, positionSeconds: Double) =
        connection.send("Seek", SignalRProtocol.arg(roomCode), SignalRProtocol.arg(positionSeconds))

    override suspend fun reportAdStarted(roomCode: String, positionSeconds: Double) =
        connection.send("ReportAdStarted", SignalRProtocol.arg(roomCode), SignalRProtocol.arg(positionSeconds))

    override suspend fun reportAdEnded(roomCode: String, positionSeconds: Double) =
        connection.send("ReportAdEnded", SignalRProtocol.arg(roomCode), SignalRProtocol.arg(positionSeconds))

    override suspend fun sendChat(roomCode: String, username: String, text: String) =
        connection.send(
            "SendChat",
            SignalRProtocol.arg(roomCode),
            SignalRProtocol.arg(username),
            SignalRProtocol.arg(text),
        )

    override suspend fun enqueueVideo(
        roomCode: String,
        videoId: String,
        username: String,
        priority: Boolean,
    ): Boolean {
        val result = connection.invoke(
            "EnqueueVideo",
            SignalRProtocol.arg(roomCode),
            SignalRProtocol.arg(videoId),
            SignalRProtocol.arg(username),
            SignalRProtocol.arg(priority),
        )
        return result?.jsonPrimitive?.booleanOrNull ?: false
    }

    override suspend fun playNextVideo(roomCode: String) =
        connection.send("PlayNextVideo", SignalRProtocol.arg(roomCode))

    private fun dispatch(target: String, args: List<JsonElement>) {
        val events = events ?: return
        when (target) {
            "Play" -> events.onPlay(args.firstDouble())
            "Pause" -> events.onPause(args.firstDouble())
            "SeekTo" -> events.onSeekTo(args.firstDouble())
            "VideoChanged" -> events.onVideoChanged(args.firstString())
            "AdWaitStarted" -> events.onAdWaitStarted(args.firstInt())
            "AdWaitEnded" -> events.onAdWaitEnded(args.firstDouble())
            "MemberJoined" -> events.onMemberJoined(args.firstString())
            "MemberLeft" -> events.onMemberLeft(args.firstString())
            "ChatReceived" -> parseChat(args.firstOrNull())?.let(events::onChat)
            "QueueUpdated" -> events.onQueueUpdated(parseQueue(args.firstOrNull()))
            // StateSnapshot şimdilik JoinRoom dönüşüyle geliyor.
        }
    }

    private fun List<JsonElement>.firstDouble(): Double =
        firstOrNull()?.jsonPrimitive?.doubleOrNull ?: 0.0

    private fun List<JsonElement>.firstInt(): Int =
        firstOrNull()?.jsonPrimitive?.intOrNull ?: 0

    private fun List<JsonElement>.firstString(): String =
        firstOrNull()?.jsonPrimitive?.contentOrNull ?: ""

    companion object {
        /** System.Text.Json camelCase üretir; enum sayı veya string gelebilir. */
        fun parseRoomState(element: JsonElement): RoomState? = runCatching {
            val obj = element.jsonObject
            RoomState(
                roomCode = obj["roomCode"]?.jsonPrimitive?.contentOrNull ?: return null,
                videoId = obj["videoId"]?.jsonPrimitive?.contentOrNull,
                status = parseStatus(obj["status"]),
                positionSeconds = obj["positionSeconds"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                members = (obj["members"] as? JsonArray)?.mapNotNull {
                    it.jsonPrimitive.contentOrNull
                } ?: emptyList(),
                queue = parseQueue(obj["queue"]),
            )
        }.getOrNull()

        fun parseQueue(element: JsonElement?): List<QueueItem> = runCatching {
            (element as? JsonArray)?.mapNotNull(::parseQueueItem) ?: emptyList()
        }.getOrDefault(emptyList())

        fun parseQueueItem(element: JsonElement): QueueItem? = runCatching {
            val obj = element.jsonObject
            QueueItem(
                videoId = obj["videoId"]?.jsonPrimitive?.contentOrNull ?: return null,
                requestedBy = obj["requestedBy"]?.jsonPrimitive?.contentOrNull ?: "",
                priority = obj["priority"]?.jsonPrimitive?.booleanOrNull ?: false,
            )
        }.getOrNull()

        fun parseStatus(element: JsonElement?): PlaybackStatus {
            val primitive = element?.jsonPrimitive ?: return PlaybackStatus.IDLE
            primitive.intOrNull?.let { code ->
                return PlaybackStatus.entries.getOrElse(code) { PlaybackStatus.IDLE }
            }
            return when (primitive.contentOrNull?.uppercase()) {
                "PLAYING" -> PlaybackStatus.PLAYING
                "PAUSED" -> PlaybackStatus.PAUSED
                "ADWAIT", "AD_WAIT" -> PlaybackStatus.AD_WAIT
                else -> PlaybackStatus.IDLE
            }
        }

        fun parseChat(element: JsonElement?): ChatMessage? = runCatching {
            val obj = element?.jsonObject ?: return null
            ChatMessage(
                username = obj["username"]?.jsonPrimitive?.contentOrNull ?: return null,
                text = obj["text"]?.jsonPrimitive?.contentOrNull ?: "",
                sentAtEpochMs = 0L,
            )
        }.getOrNull()
    }
}

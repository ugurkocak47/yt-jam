package com.syncstream.app.model

/**
 * Backend `RoomHub` sözleşmesinin istemci tarafı karşılığı.
 * Müzik dosyası değil, yalnızca oynatıcı DURUMU senkronize edilir (State Sync).
 */
enum class PlaybackStatus { IDLE, PLAYING, PAUSED, AD_WAIT }

/** Şarkı kuyruğu öğesi. priority=true olanlar normal isteklerin önüne yerleşir. */
data class QueueItem(
    val videoId: String,
    val requestedBy: String,
    val priority: Boolean = false,
)

data class RoomState(
    val roomCode: String,
    val videoId: String? = null,
    val status: PlaybackStatus = PlaybackStatus.IDLE,
    val positionSeconds: Double = 0.0,
    val members: List<String> = emptyList(),
    val queue: List<QueueItem> = emptyList(),
)

data class ChatMessage(
    val username: String,
    val text: String,
    val sentAtEpochMs: Long,
    val isOwn: Boolean = false,
)

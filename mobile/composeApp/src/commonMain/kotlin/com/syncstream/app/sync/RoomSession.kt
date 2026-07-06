package com.syncstream.app.sync

import com.syncstream.app.model.ChatMessage
import com.syncstream.app.model.PlaybackStatus
import com.syncstream.app.model.QueueItem
import com.syncstream.app.model.RoomState
import com.syncstream.app.player.AdDetector
import com.syncstream.app.player.AdSignal
import com.syncstream.app.player.PlayerState
import com.syncstream.app.player.YouTubePlayerController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Oda oturumu: YouTube oynatıcısı ↔ SignalR arasındaki State Sync köprüsü.
 *
 * Ad-Compensation (istemci tarafı):
 *  - AdDetector reklam tespit ederse → `ReportAdStarted` (PAUSE_SYNC_AD) gönderilir.
 *  - Reklam bitince → `ReportAdEnded`; backend herkesi en güncel timestamp'e eşitler.
 *  - Sunucudan `AdWaitEnded(pos)` gelince → seekTo(pos) + play.
 *
 * Echo önleme: uzaktan uygulanan komutların tetiklediği yerel onStateChange
 * olayları SyncPolicy.echoWindowMs penceresinde sunucuya geri yayınlanmaz.
 */
class RoomSession(
    val roomCode: String,
    val username: String,
    private val player: YouTubePlayerController,
    private val sync: RoomSyncApi,
    private val scope: CoroutineScope,
    private val policy: SyncPolicy = SyncPolicy(),
    private val adDetector: AdDetector = AdDetector(),
    private val nowMs: () -> Long,
) : RoomSyncEvents {

    // ---- UI'nin dinlediği olaylar ----
    var onChatMessage: ((ChatMessage) -> Unit)? = null
    var onMemberEvent: ((username: String, joined: Boolean) -> Unit)? = null
    var onAdWaitChanged: ((waiting: Boolean) -> Unit)? = null
    var onConnectionState: ((connected: Boolean, error: String?) -> Unit)? = null
    var onQueueChanged: ((List<QueueItem>) -> Unit)? = null

    fun start() {
        sync.events = this
        wirePlayer()
        scope.launch {
            try {
                sync.connect()
                val snapshot = sync.joinRoom(roomCode, username)
                onConnectionState?.invoke(true, null)
                snapshot?.let(::applySnapshot)
            } catch (e: Exception) {
                onConnectionState?.invoke(false, e.message)
            }
        }
    }

    fun stop() {
        scope.launch { sync.close() }
    }

    // ---- Geç katılım: sunucu anlık görüntüsünü oynatıcıya uygula ----

    private fun applySnapshot(state: RoomState) {
        policy.markRemoteApplied(nowMs())
        onQueueChanged?.invoke(state.queue)   // geç katılan mevcut kuyruğu görür
        state.videoId?.let { player.loadVideo(it, state.positionSeconds) }
        when (state.status) {
            PlaybackStatus.PLAYING -> player.play()
            PlaybackStatus.PAUSED, PlaybackStatus.AD_WAIT -> player.pause()
            PlaybackStatus.IDLE -> Unit
        }
    }

    // ---- Yerel oynatıcı → sunucu ----

    private fun wirePlayer() {
        player.onStateChange = { state, position ->
            handleLocalStateChange(state, position)
        }
        player.onTimeUpdate = { position ->
            handleTimeUpdate(position)
        }
    }

    internal fun handleLocalStateChange(state: PlayerState, position: Double) {
        if (!policy.shouldBroadcastLocalEvent(nowMs())) return
        scope.launch {
            when (state) {
                PlayerState.PLAYING -> sync.play(roomCode, position)
                PlayerState.PAUSED -> sync.pause(roomCode, position)
                else -> Unit // BUFFERING/ENDED yayınlanmaz; reklam AdDetector'ün işi
            }
        }
    }

    internal fun handleTimeUpdate(position: Double) {
        when (val signal = adDetector.tick(nowMs(), player.currentState, position)) {
            is AdSignal.AdStarted -> scope.launch {
                sync.reportAdStarted(roomCode, signal.positionSeconds)   // PAUSE_SYNC_AD
            }
            is AdSignal.AdEnded -> scope.launch {
                sync.reportAdEnded(roomCode, signal.positionSeconds)
            }
            null -> Unit
        }
    }

    /** UI'den kullanıcı eylemi: video seçimi tüm odaya yayınlanır. */
    fun requestVideo(videoId: String) {
        scope.launch { sync.setVideo(roomCode, videoId) }
    }

    /**
     * Kuyruğa ekleme. priority=true satın alınmış bir "priority-song" hakkı harcar;
     * hak yoksa sunucu reddeder ve [onResult] false alır (UI kullanıcıyı bilgilendirir).
     */
    fun enqueueVideo(videoId: String, priority: Boolean, onResult: (Boolean) -> Unit = {}) {
        scope.launch { onResult(sync.enqueueVideo(roomCode, videoId, username, priority)) }
    }

    /** Kuyruğun başındaki videoya geç (örn. mevcut şarkı bittiğinde). */
    fun playNext() {
        scope.launch { sync.playNextVideo(roomCode) }
    }

    fun sendChat(text: String) {
        scope.launch { sync.sendChat(roomCode, username, text) }
    }

    // ---- Sunucu → yerel oynatıcı (RoomSyncEvents) ----

    override fun onPlay(positionSeconds: Double) {
        policy.markRemoteApplied(nowMs())
        if (policy.shouldSeek(player.currentTimeSeconds, positionSeconds)) {
            player.seekTo(positionSeconds)
        }
        player.play()
    }

    override fun onPause(positionSeconds: Double) {
        policy.markRemoteApplied(nowMs())
        player.pause()
        if (policy.shouldSeek(player.currentTimeSeconds, positionSeconds)) {
            player.seekTo(positionSeconds)
        }
    }

    override fun onSeekTo(positionSeconds: Double) {
        policy.markRemoteApplied(nowMs())
        if (policy.shouldSeek(player.currentTimeSeconds, positionSeconds)) {
            player.seekTo(positionSeconds)
        }
    }

    override fun onVideoChanged(videoId: String) {
        policy.markRemoteApplied(nowMs())
        adDetector.reset()
        player.loadVideo(videoId)
    }

    override fun onAdWaitStarted(pendingCount: Int) {
        onAdWaitChanged?.invoke(true)
    }

    override fun onAdWaitEnded(positionSeconds: Double) {
        onAdWaitChanged?.invoke(false)
        policy.markRemoteApplied(nowMs())
        // Backend'in en güncel timestamp'ine eşitlen ve devam et.
        if (policy.shouldSeek(player.currentTimeSeconds, positionSeconds)) {
            player.seekTo(positionSeconds)
        }
        player.play()
    }

    override fun onMemberJoined(username: String) {
        onMemberEvent?.invoke(username, true)
    }

    override fun onMemberLeft(username: String) {
        onMemberEvent?.invoke(username, false)
    }

    override fun onChat(message: ChatMessage) {
        onChatMessage?.invoke(message.copy(isOwn = message.username == username))
    }

    override fun onQueueUpdated(queue: List<QueueItem>) {
        onQueueChanged?.invoke(queue)
    }

    override fun onDisconnected(error: String?) {
        onConnectionState?.invoke(false, error)
    }
}

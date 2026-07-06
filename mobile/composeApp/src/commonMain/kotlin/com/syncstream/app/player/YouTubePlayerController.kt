package com.syncstream.app.player

/**
 * Ortak oynatıcı kumandası. UI ve (Adım 4'te) SignalR senkronizasyonu yalnızca
 * bu sınıfla konuşur; WebView detayları platform actual'larında gizlidir.
 *
 * Platform tarafı → controller iletişimi basit satır protokolüyle yapılır:
 *   "ready"                       → oynatıcı hazır
 *   "state:<kod>:<saniye>"        → onStateChange (IFrame API kodu + anlık zaman)
 *   "time:<saniye>"               → periyodik zaman güncellemesi (~500ms)
 */
class YouTubePlayerController {

    var onReady: (() -> Unit)? = null
    var onStateChange: ((state: PlayerState, positionSeconds: Double) -> Unit)? = null
    var onTimeUpdate: ((positionSeconds: Double) -> Unit)? = null

    var isReady: Boolean = false
        private set
    var currentState: PlayerState = PlayerState.UNSTARTED
        private set
    var currentTimeSeconds: Double = 0.0
        private set
    var currentVideoId: String? = null
        private set

    internal var driver: PlayerDriver? = null
    private var pendingLoad: Pair<String, Double>? = null

    // ---- UI / sync tarafından çağrılan komutlar ----

    fun loadVideo(videoId: String, startSeconds: Double = 0.0) {
        currentVideoId = videoId
        if (isReady) driver?.loadVideo(videoId, startSeconds)
        else pendingLoad = videoId to startSeconds
    }

    fun play() = driver?.play() ?: Unit
    fun pause() = driver?.pause() ?: Unit
    fun seekTo(seconds: Double) = driver?.seekTo(seconds) ?: Unit

    // ---- Platform actual'ları tarafından çağrılır ----

    internal fun attachDriver(driver: PlayerDriver) {
        this.driver = driver
    }

    internal fun detachDriver() {
        driver = null
        isReady = false
    }

    /** WebView'den gelen ham mesajı işler. Saf mantık — birim testi yazılabilir. */
    fun handleMessage(message: String) {
        when {
            message == "ready" -> {
                isReady = true
                pendingLoad?.let { (id, start) ->
                    driver?.loadVideo(id, start)
                    pendingLoad = null
                }
                onReady?.invoke()
            }
            message.startsWith("state:") -> {
                val parts = message.split(':')
                val code = parts.getOrNull(1)?.toIntOrNull() ?: return
                val position = parts.getOrNull(2)?.toDoubleOrNull() ?: currentTimeSeconds
                currentState = PlayerState.fromCode(code)
                currentTimeSeconds = position
                onStateChange?.invoke(currentState, position)
            }
            message.startsWith("time:") -> {
                val seconds = message.removePrefix("time:").toDoubleOrNull() ?: return
                currentTimeSeconds = seconds
                onTimeUpdate?.invoke(seconds)
            }
        }
    }
}

package com.syncstream.app.player

/** YouTube IFrame API `onStateChange` durum kodlarının karşılığı. */
enum class PlayerState(val code: Int) {
    UNSTARTED(-1),
    ENDED(0),
    PLAYING(1),
    PAUSED(2),
    BUFFERING(3),
    CUED(5);

    companion object {
        fun fromCode(code: Int): PlayerState = entries.firstOrNull { it.code == code } ?: UNSTARTED
    }
}

/** Platform (WebView) tarafının uygulaması gereken oynatıcı komutları. */
internal interface PlayerDriver {
    fun loadVideo(videoId: String, startSeconds: Double)
    fun play()
    fun pause()
    fun seekTo(seconds: Double)
}

package com.syncstream.app.player

/** Reklam tespit sinyalleri — Adım 4'te SignalR PAUSE_SYNC_AD / AdEnded'e bağlanır. */
sealed interface AdSignal {
    /** Oynatıcı reklam gösteriyor gibi görünüyor; odaya PAUSE_SYNC_AD gönderilmeli. */
    data class AdStarted(val positionSeconds: Double) : AdSignal
    /** Reklam bitti, içerik ilerliyor; en güncel timestamp ile devam bildirilmeli. */
    data class AdEnded(val positionSeconds: Double) : AdSignal
}

/**
 * YouTube IFrame API reklamları doğrudan bildirmez. Bilinen güvenilir belirti:
 * reklam oynarken `getCurrentTime()` İÇERİK zamanında DURUR (reklam süresi sayılmaz)
 * ama durum PLAYING/BUFFERING kalır. Bu dedektör, "oynuyor görünen ama zamanı
 * ilerlemeyen" oynatıcıyı reklam olarak işaretler.
 *
 * Saf mantık: her `tick` çağrısı (periyodik time güncellemesi) bir sinyal
 * üretebilir. Duvar saati dışarıdan verilir — birim testi deterministiktir.
 */
class AdDetector(
    /** Zaman bu süre boyunca ilerlemezse reklam varsayılır. */
    private val stallThresholdMs: Long = 2000,
    /** Bu eşikten küçük ilerlemeler "durma" sayılır (float gürültüsü). */
    private val minAdvanceSeconds: Double = 0.05,
) {
    var inAd: Boolean = false
        private set

    private var lastPosition: Double = -1.0
    private var lastAdvanceAtMs: Long = -1L

    /**
     * @param nowMs        duvar saati (monotonik)
     * @param state        oynatıcının son bilinen durumu
     * @param positionSeconds oynatıcının bildirdiği içerik zamanı
     */
    fun tick(nowMs: Long, state: PlayerState, positionSeconds: Double): AdSignal? {
        // Kullanıcı duraklatması / bitiş reklam değildir; sayaç sıfırlanır.
        if (state != PlayerState.PLAYING && state != PlayerState.BUFFERING) {
            lastPosition = positionSeconds
            lastAdvanceAtMs = nowMs
            return null
        }

        if (lastAdvanceAtMs < 0) {
            lastPosition = positionSeconds
            lastAdvanceAtMs = nowMs
            return null
        }

        val advanced = positionSeconds - lastPosition >= minAdvanceSeconds
                || positionSeconds < lastPosition - minAdvanceSeconds // seek geri gitmiş olabilir

        if (advanced) {
            lastPosition = positionSeconds
            lastAdvanceAtMs = nowMs
            if (inAd) {
                inAd = false
                return AdSignal.AdEnded(positionSeconds)
            }
            return null
        }

        if (!inAd && nowMs - lastAdvanceAtMs >= stallThresholdMs) {
            inAd = true
            return AdSignal.AdStarted(positionSeconds)
        }
        return null
    }

    fun reset() {
        inAd = false
        lastPosition = -1.0
        lastAdvanceAtMs = -1L
    }
}

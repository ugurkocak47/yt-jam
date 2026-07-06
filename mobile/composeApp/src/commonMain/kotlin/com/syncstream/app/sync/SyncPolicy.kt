package com.syncstream.app.sync

import kotlin.math.abs

/**
 * Senkronizasyon politikası — saf, birim test edilebilir.
 *
 * Kullanıcılar arası milisaniyelik ağ gecikmeleri kaçınılmazdır; her PLAY/SEEK
 * komutunda körlemesine `seekTo` çağırmak sürekli takılmaya yol açar. Bu yüzden
 * yerel pozisyon hedefe "yeterince yakınsa" seek atlanır.
 */
class SyncPolicy(
    /** Bu eşikten küçük sapmalar tolere edilir; seek yapılmaz. */
    val seekToleranceSeconds: Double = 1.0,
    /** Uzak komut uygulandıktan sonra bu pencere içindeki yerel olaylar yayınlanmaz (echo önleme). */
    val echoWindowMs: Long = 800,
) {
    /**
     * Hedef pozisyona seek gerekip gerekmediğine karar verir.
     * @param estimatedLatencySeconds komutun yolda geçirdiği tahmini süre;
     *        oynayan videoda hedef bu kadar ileri kaydırılarak karşılaştırılır.
     */
    fun shouldSeek(
        localPositionSeconds: Double,
        targetPositionSeconds: Double,
        estimatedLatencySeconds: Double = 0.0,
    ): Boolean {
        val effectiveTarget = targetPositionSeconds + estimatedLatencySeconds
        return abs(localPositionSeconds - effectiveTarget) > seekToleranceSeconds
    }

    private var lastRemoteApplyMs: Long = Long.MIN_VALUE / 2

    /** Uzaktan gelen bir komut yerel oynatıcıya uygulanırken çağrılır. */
    fun markRemoteApplied(nowMs: Long) {
        lastRemoteApplyMs = nowMs
    }

    /**
     * Yerel oynatıcı olayı (onStateChange) sunucuya yayınlanmalı mı?
     * Uzak komutun tetiklediği durum değişimleri echo penceresinde bastırılır;
     * aksi halde odada sonsuz play/pause yankısı oluşur.
     */
    fun shouldBroadcastLocalEvent(nowMs: Long): Boolean =
        nowMs - lastRemoteApplyMs > echoWindowMs
}

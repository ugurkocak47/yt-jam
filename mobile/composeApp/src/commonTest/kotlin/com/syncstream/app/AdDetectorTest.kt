package com.syncstream.app

import com.syncstream.app.player.AdDetector
import com.syncstream.app.player.AdSignal
import com.syncstream.app.player.PlayerState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AdDetectorTest {

    @Test
    fun normalPlaybackProducesNoSignal() {
        val detector = AdDetector(stallThresholdMs = 2000)
        var now = 0L
        var position = 10.0
        repeat(20) {
            assertNull(detector.tick(now, PlayerState.PLAYING, position))
            now += 500
            position += 0.5
        }
        assertFalse(detector.inAd)
    }

    @Test
    fun stalledTimeWhilePlayingIsDetectedAsAd() {
        val detector = AdDetector(stallThresholdMs = 2000)
        detector.tick(0, PlayerState.PLAYING, 30.0)
        assertNull(detector.tick(500, PlayerState.PLAYING, 30.0))   // henüz eşik altı
        assertNull(detector.tick(1500, PlayerState.PLAYING, 30.0))

        val signal = detector.tick(2500, PlayerState.PLAYING, 30.0)
        assertIs<AdSignal.AdStarted>(signal)
        assertEquals(30.0, signal.positionSeconds)
        assertTrue(detector.inAd)

        // Reklam sürerken tekrar sinyal üretilmez.
        assertNull(detector.tick(5000, PlayerState.PLAYING, 30.0))
    }

    @Test
    fun timeAdvancingAgainEndsAd() {
        val detector = AdDetector(stallThresholdMs = 2000)
        detector.tick(0, PlayerState.PLAYING, 30.0)
        detector.tick(2500, PlayerState.PLAYING, 30.0)              // AdStarted
        assertTrue(detector.inAd)

        val signal = detector.tick(15000, PlayerState.PLAYING, 30.6)
        assertIs<AdSignal.AdEnded>(signal)
        assertEquals(30.6, signal.positionSeconds)
        assertFalse(detector.inAd)
    }

    @Test
    fun userPauseIsNotAnAd() {
        val detector = AdDetector(stallThresholdMs = 2000)
        detector.tick(0, PlayerState.PLAYING, 30.0)
        // Kullanıcı duraklattı: zaman ilerlemiyor ama durum PAUSED.
        repeat(10) { assertNull(detector.tick(1000L * (it + 1), PlayerState.PAUSED, 30.0)) }
        assertFalse(detector.inAd)
    }

    @Test
    fun bufferingCountsTowardStall() {
        val detector = AdDetector(stallThresholdMs = 2000)
        detector.tick(0, PlayerState.PLAYING, 30.0)
        assertNull(detector.tick(1000, PlayerState.BUFFERING, 30.0))
        val signal = detector.tick(2500, PlayerState.BUFFERING, 30.0)
        assertIs<AdSignal.AdStarted>(signal)
    }

    @Test
    fun backwardSeekIsTreatedAsAdvance() {
        val detector = AdDetector(stallThresholdMs = 2000)
        detector.tick(0, PlayerState.PLAYING, 30.0)
        // Kullanıcı geri sardı: zaman "ilerlemedi" ama reklam değil.
        assertNull(detector.tick(1000, PlayerState.PLAYING, 10.0))
        assertNull(detector.tick(2500, PlayerState.PLAYING, 10.5))
        assertFalse(detector.inAd)
    }
}

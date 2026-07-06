package com.syncstream.app

import com.syncstream.app.sync.SyncPolicy
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SyncPolicyTest {

    @Test
    fun smallDriftIsToleratedNoSeek() {
        val policy = SyncPolicy(seekToleranceSeconds = 1.0)
        assertFalse(policy.shouldSeek(localPositionSeconds = 100.0, targetPositionSeconds = 100.4))
        assertFalse(policy.shouldSeek(localPositionSeconds = 100.0, targetPositionSeconds = 99.2))
    }

    @Test
    fun largeDriftTriggersSeek() {
        val policy = SyncPolicy(seekToleranceSeconds = 1.0)
        assertTrue(policy.shouldSeek(localPositionSeconds = 100.0, targetPositionSeconds = 103.0))
        assertTrue(policy.shouldSeek(localPositionSeconds = 100.0, targetPositionSeconds = 95.0))
    }

    @Test
    fun latencyEstimateShiftsTarget() {
        val policy = SyncPolicy(seekToleranceSeconds = 1.0)
        // Hedef 100 ama komut ~0.8 sn yolda kaldı: efektif hedef 100.8 → yerel 100.2 tolere edilir.
        assertFalse(
            policy.shouldSeek(
                localPositionSeconds = 100.2,
                targetPositionSeconds = 100.0,
                estimatedLatencySeconds = 0.8,
            )
        )
    }

    @Test
    fun localEventsAreSuppressedInsideEchoWindow() {
        val policy = SyncPolicy(echoWindowMs = 800)
        policy.markRemoteApplied(nowMs = 10_000)
        assertFalse(policy.shouldBroadcastLocalEvent(nowMs = 10_300))   // pencere içi: echo
        assertFalse(policy.shouldBroadcastLocalEvent(nowMs = 10_799))
        assertTrue(policy.shouldBroadcastLocalEvent(nowMs = 10_900))    // pencere dışı: gerçek kullanıcı eylemi
    }

    @Test
    fun broadcastAllowedBeforeAnyRemoteApply() {
        val policy = SyncPolicy()
        assertTrue(policy.shouldBroadcastLocalEvent(nowMs = 0))
    }
}

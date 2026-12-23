package com.riccardopinato.tabletopalarm

import com.riccardopinato.tabletopalarm.security.ArmAutoLockGate
import org.junit.Assert.*
import org.junit.Test

class AutoLockGateTest {
    private fun consume(gate: ArmAutoLockGate, token: String?, f: List<Boolean> = List(8) { true }) =
        gate.tryConsume(token, f[0], f[1], f[2], f[3], f[4], f[5], f[6], f[7])

    @Test fun requiresConsentGrantDisarmedVisible() {
        for (i in 0 until 4) {
            val f = MutableList(4) { true }.apply { this[i] = false }
            assertNull(ArmAutoLockGate().begin(f[0], f[1], f[2], f[3]))
        }
    }

    @Test fun rejectsEveryNegativeCompletionAndNeverRetries() {
        for (i in 0 until 8) {
            val gate = ArmAutoLockGate()
            val token = gate.begin(true, true, true, true)
            assertNotNull(token)
            val f = MutableList(8) { true }.apply { this[i] = false }
            assertFalse(consume(gate, token, f))
            assertFalse(consume(gate, token))
        }
    }

    @Test fun onlyFreshMatchingTokenOnce() {
        val gate = ArmAutoLockGate()
        val token = gate.begin(true, true, true, true)
        assertNotNull(token)
        assertNull(gate.begin(true, true, true, true))
        assertFalse(consume(gate, "stale"))
        gate.invalidate("stale")
        assertTrue(consume(gate, token))
        assertFalse(consume(gate, token))
    }

    @Test fun cancelPauseOrProcessRestartNeverReplaysRequest() {
        val gate = ArmAutoLockGate()
        val canceled = gate.begin(true, true, true, true)
        gate.invalidate(canceled)
        assertFalse(consume(gate, canceled))
        val next = gate.begin(true, true, true, true)
        assertNotEquals(canceled, next)
        assertFalse(consume(ArmAutoLockGate(), next))
        assertFalse(consume(gate, null))
        assertTrue(consume(gate, next))
    }
}

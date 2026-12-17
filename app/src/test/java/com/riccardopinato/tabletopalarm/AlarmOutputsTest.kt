package com.riccardopinato.tabletopalarm

import com.riccardopinato.tabletopalarm.hardware.AlarmOutputs
import org.junit.Assert.*
import org.junit.Test

class AlarmOutputsTest {
    @Test fun enabledAndAvailableAreBothNecessaryForEveryOutput() {
        var blocked = 0
        for (requested in 0..7) {
            for (supported in 0..7) {
                val outputs = AlarmOutputs.fromMask(requested)
                    .restrictTo(AlarmOutputs.fromMask(supported))
                assertEquals(requested and supported, outputs.mask)
                if (!outputs.any) blocked++
                var attempted = 0
                val accepted = outputs.attempt(
                    { attempted = attempted or 1; true },
                    { attempted = attempted or 2; true },
                    { attempted = attempted or 4; true }
                )
                assertEquals(outputs.mask, attempted)
                assertEquals(outputs, accepted)
            }
        }
        // Three independent pairs of selected/supported bits; no overlap in 3^3 cases.
        assertEquals(27, blocked)
    }

    @Test fun invalidSessionMaskDoesNotEnableAnyChannel() {
        for (invalid in listOf(-1, 8, 9, Int.MAX_VALUE)) {
            assertFalse(AlarmOutputs.fromMask(invalid).any)
        }
    }

    @Test fun errorDoesNotStopANeighbourOrInventAFallback() {
        val accepted = AlarmOutputs(true, true, true).attempt(
            { throw IllegalStateException("audio") }, { true }, { throw SecurityException() }
        )
        assertEquals(AlarmOutputs(false, true, false), accepted)
    }
}

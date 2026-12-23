package dev.haris.smoothzoom.hook

import org.junit.Assert.assertEquals
import org.junit.Test

class Camera17TransitionObserverContractTest {
    @Test
    fun pinnedCamera17TransitionObserverTargetCountIsStable() {
        assertEquals(16, Camera17TransitionObserver.TOTAL_TARGETS)
    }
}

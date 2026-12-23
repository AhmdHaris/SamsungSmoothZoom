package dev.haris.smoothzoom.hook

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameTimingClassifierTest {
    @Test
    fun normalThirtyFpsCadenceIsNotAnomaly() {
        val flags = FrameTimingClassifier.classify(
            sensorTimestampDeltaNs = 33_333_333L,
            frameDurationNs = 33_333_333L,
            frameNumberDelta = 1L,
            callbackArrivalDeltaNs = 33_400_000L
        )
        assertFalse(flags.hasAnomaly)
    }

    @Test
    fun physicalBoundaryCanBeExcludedByPassingNoSensorDelta() {
        val flags = FrameTimingClassifier.classify(
            sensorTimestampDeltaNs = null,
            frameDurationNs = 33_333_333L,
            frameNumberDelta = 1L,
            callbackArrivalDeltaNs = 33_300_000L
        )
        assertFalse(flags.sensorTimestampRegression)
        assertFalse(flags.sensorTimestampGapCandidate)
        assertFalse(flags.hasAnomaly)
    }

    @Test
    fun distinguishesSensorRegressionAndSensorGap() {
        val regression = FrameTimingClassifier.classify(-1L, 33_333_333L, 1L, 33_000_000L)
        val gap = FrameTimingClassifier.classify(66_666_666L, 33_333_333L, 1L, 33_000_000L)

        assertTrue(regression.sensorTimestampRegression)
        assertFalse(regression.sensorTimestampGapCandidate)
        assertTrue(gap.sensorTimestampGapCandidate)
        assertFalse(gap.sensorTimestampRegression)
    }

    @Test
    fun reportsFrameNumberDuplicateRegressionAndGapSeparately() {
        val duplicate = FrameTimingClassifier.classify(null, null, 0L, null)
        val regression = FrameTimingClassifier.classify(null, null, -1L, null)
        val gap = FrameTimingClassifier.classify(null, null, 3L, null)

        assertTrue(duplicate.frameNumberDuplicate)
        assertFalse(duplicate.frameNumberRegression)
        assertTrue(regression.frameNumberRegression)
        assertTrue(gap.frameNumberGapCandidate)
    }

    @Test
    fun reportsCallbackArrivalRegressionAndGap() {
        val regression = FrameTimingClassifier.classify(null, 33_333_333L, 1L, -10L)
        val gap = FrameTimingClassifier.classify(null, 33_333_333L, 1L, 100_000_000L)

        assertTrue(regression.callbackArrivalRegression)
        assertTrue(gap.callbackArrivalGapCandidate)
    }
}

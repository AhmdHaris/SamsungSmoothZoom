package dev.haris.smoothzoom.hook

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VsyncIntervalClassifierTest {
    @Test
    fun learnsSixtyHzCadenceAndFlagsLongIntervalCandidate() {
        val classifier = VsyncIntervalClassifier()
        classifier.observe(0L)
        assertFalse(classifier.observe(16_666_667L).gapCandidate)
        assertFalse(classifier.observe(33_333_334L).gapCandidate)
        assertFalse(classifier.observe(50_000_001L).gapCandidate)
        val gap = classifier.observe(83_333_335L)
        assertTrue(gap.gapCandidate)
        assertTrue((gap.intervalNs ?: 0L) > (gap.baselineNs ?: Long.MAX_VALUE))
    }

    @Test
    fun learnsOneHundredTwentyHzWithoutAssumingSixtyHz() {
        val classifier = VsyncIntervalClassifier()
        classifier.observe(1_000_000_000L)
        repeat(5) { index ->
            val time = 1_000_000_000L + (index + 1) * 8_333_333L
            assertFalse(classifier.observe(time).gapCandidate)
        }
        assertTrue(classifier.medianIntervalNs() in 8_333_332L..8_333_334L)
    }

    @Test
    fun reportsTimestampRegressionWithoutMovingReferenceBackward() {
        val classifier = VsyncIntervalClassifier()
        classifier.observe(100_000_000L)
        classifier.observe(116_666_667L)
        val regression = classifier.observe(110_000_000L)
        assertTrue(regression.timestampRegression)
        assertFalse(regression.gapCandidate)
        val next = classifier.observe(133_333_334L)
        assertFalse(next.timestampRegression)
        assertFalse(next.gapCandidate)
    }

    @Test
    fun adaptsToHighRefreshCadence() {
        val classifier = VsyncIntervalClassifier()
        classifier.observe(0L)
        for (i in 1L..8L) assertFalse(classifier.observe(i * 11_111_111L).gapCandidate)
        val sample = classifier.observe(9L * 11_111_111L)
        assertFalse(sample.gapCandidate)
    }
}

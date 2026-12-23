package dev.haris.smoothzoom.hook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Camera17RangeKeyTest {
    @Test fun zoomInUsesDirectionalCoveringPredicate() {
        assertTrue(Camera17RangeKey.covers("500_5000", 1000, 3000))
        assertTrue(Camera17RangeKey.covers("500_10000", 500, 10000))
        assertFalse(Camera17RangeKey.covers("1000_3000", 500, 3000))
        assertFalse(Camera17RangeKey.covers("500_2000", 1000, 3000))
    }

    @Test fun zoomOutUsesReverseDirectionalCoveringPredicate() {
        assertTrue(Camera17RangeKey.covers("30000_500", 12000, 1000))
        assertTrue(Camera17RangeKey.covers("10000_500", 10000, 500))
        assertFalse(Camera17RangeKey.covers("30000_1000", 12000, 500))
        assertFalse(Camera17RangeKey.covers("10000_500", 12000, 500))
    }

    @Test fun exactPairIsAlsoAValidCoveringKey() {
        assertTrue(Camera17RangeKey.covers("1000_3000", 1000, 3000))
        assertTrue(Camera17RangeKey.covers("3000_1000", 3000, 1000))
    }

    @Test fun malformedAndInvalidRangesFailClosed() {
        listOf("", "_1000", "1000_", "1000_2000_extra", "a_2000", "1000_a", "0_1000", "1000_0", "1000_1000")
            .forEach { assertNull(Camera17RangeKey.parse(it)) }
        assertFalse(Camera17RangeKey.covers("500_5000", 0, 2000))
        assertFalse(Camera17RangeKey.covers("500_5000", 1000, 1000))
    }

    @Test fun parserPreservesDirectionalComponentsRatherThanSortingThem() {
        assertEquals(Camera17RangeKey.Bounds(30000, 500), Camera17RangeKey.parse("30000_500"))
    }
}

package dev.haris.smoothzoom.hook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class TemporaryLinkedHashMapOverrideTest {
    @Test fun restoresExistingValueAndPreservesInsertionOrder() {
        val original = Any()
        val replacement = Any()
        val map = linkedMapOf("500_5000" to Any(), "1000_500" to original, "5000_10000" to Any())
        val originalKeys = map.keys.toList()
        val scope = TemporaryLinkedHashMapOverride(map, "1000_500", replacement)

        assertTrue(scope.install())
        assertTrue(scope.replacedExistingEntry)
        assertSame(replacement, map["1000_500"])
        assertEquals(TemporaryLinkedHashMapOverride.RestoreResult.RESTORED, scope.restore())
        assertSame(original, map["1000_500"])
        assertEquals(originalKeys, map.keys.toList())
    }

    @Test fun removesOnlyTheTemporaryExactKeyWhenNoOriginalEntryExisted() {
        val map = linkedMapOf("500_5000" to Any(), "500_10000" to Any())
        val originalKeys = map.keys.toList()
        val replacement = Any()
        val scope = TemporaryLinkedHashMapOverride(map, "1000_3000", replacement)

        assertTrue(scope.install())
        assertFalse(scope.replacedExistingEntry)
        assertSame(replacement, map["1000_3000"])
        assertEquals(TemporaryLinkedHashMapOverride.RestoreResult.RESTORED, scope.restore())
        assertFalse(map.containsKey("1000_3000"))
        assertEquals(originalKeys, map.keys.toList())
    }

    @Test fun compareAndRestoreDoesNotClobberAnUnexpectedConcurrentValue() {
        val map = linkedMapOf<String, Any?>("1000_500" to Any())
        val replacement = Any()
        val scope = TemporaryLinkedHashMapOverride(map, "1000_500", replacement)
        assertTrue(scope.install())
        val externalValue = Any()
        map["1000_500"] = externalValue

        assertEquals(TemporaryLinkedHashMapOverride.RestoreResult.CONFLICT, scope.restore())
        assertSame(externalValue, map["1000_500"])
    }
}

package dev.haris.smoothzoom.hook

import org.junit.Assert.*
import org.junit.Test

class CustomZoomEngineContextTest {
    private enum class Category { STANDARD, FOV }
    private class Checker(private val supported: Boolean) {
        fun isSmoothZoomSupported(): Boolean = supported
    }
    private class FakeZoomView(category: Category, supported: Boolean) {
        @JvmField val mCurrentZoomCategory = category
        @JvmField val mZoomConditionChecker = Checker(supported)
    }

    @Test fun capturesExactZoomRangeCategoryAndSmoothCapability() {
        val view = FakeZoomView(Category.STANDARD, true)
        val context = CustomZoomEngineContext.begin(view, arrayOf(1000, 3000))
        assertNotNull(context)
        assertEquals(1000, context!!.fromZoomLevel)
        assertEquals(3000, context.toZoomLevel)
        assertEquals("STANDARD", context.category)
        assertTrue(context.smoothSupported)
        assertEquals(context, CustomZoomEngineContext.current())
        CustomZoomEngineContext.end()
        assertNull(CustomZoomEngineContext.current())
    }

    @Test fun nestedTransitionsRestorePreviousThreadContext() {
        val outer = FakeZoomView(Category.STANDARD, true)
        val inner = FakeZoomView(Category.FOV, false)
        val outerContext = CustomZoomEngineContext.begin(outer, arrayOf(1000, 3000))
        val innerContext = CustomZoomEngineContext.begin(inner, arrayOf(3000, 1000))
        assertEquals("FOV", innerContext?.category)
        CustomZoomEngineContext.end()
        assertEquals(outerContext, CustomZoomEngineContext.current())
        CustomZoomEngineContext.end()
        assertNull(CustomZoomEngineContext.current())
    }

    @Test fun missingTransitionArgumentsDoNotCreateContext() {
        assertNull(CustomZoomEngineContext.begin(FakeZoomView(Category.STANDARD, true), arrayOf(1000)))
        assertNull(CustomZoomEngineContext.current())
    }
}

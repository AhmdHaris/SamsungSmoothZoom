package dev.haris.smoothzoom.hook

import org.junit.Assert.assertTrue
import org.junit.Test

class ChoreographerMethodResolverTest {
    private class Android17Shape {
        @Suppress("unused") private fun doFrame(frameTimeNanos: Long, frame: Int) = Unit
        @Suppress("unused") private fun doFrame(frame: Int) = Unit
        @Suppress("unused") private fun doFrame(frameTimeNanos: Long, frame: Int, wrongThird: String) = Unit
    }

    private class Android16Shape {
        class DisplayEventReceiver { class VsyncEventData }
        @Suppress("unused") private fun doFrame(
            frameTimeNanos: Long,
            frame: Int,
            vsyncData: Android16Shape.DisplayEventReceiver.VsyncEventData
        ) = Unit
    }

    private class BothShapes {
        @Suppress("unused") private fun doFrame(frameTimeNanos: Long, frame: Int) = Unit
        @Suppress("unused") private fun doFrame(
            frameTimeNanos: Long,
            frame: Int,
            vsyncData: Android16Shape.DisplayEventReceiver.VsyncEventData
        ) = Unit
    }

    @Test
    fun resolvesAndroid17TwoArgumentSignature() {
        val method = ChoreographerMethodResolver.find(Android17Shape::class.java)
        assertTrue(method != null)
        assertTrue(method!!.parameterCount == 2)
    }

    @Test
    fun resolvesAndroid16ThreeArgumentSignature() {
        val vsyncTypeName = Android16Shape.DisplayEventReceiver.VsyncEventData::class.java.name
        val method = ChoreographerMethodResolver.select(Android16Shape::class.java.declaredMethods.asList(), vsyncTypeName)
        assertTrue(method != null)
        assertTrue(method!!.parameterCount == 3)
        assertTrue(method.parameterTypes[2].name == vsyncTypeName)
    }

    @Test
    fun prefersTwoArgumentMethodWhenBothShapesExist() {
        val method = ChoreographerMethodResolver.find(BothShapes::class.java)
        assertTrue(method != null)
        assertTrue(method!!.parameterCount == 2)
    }
}

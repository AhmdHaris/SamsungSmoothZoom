package dev.haris.smoothzoom.hook

import org.junit.Assert.assertTrue
import org.junit.Test

class CameraZoomPayloadTraceTest {
    private class FakeKey(private val name: String) {
        fun getName(): String = name
    }

    private class FakeBuilder {
        private val values = HashMap<Any, Any?>()
        private val physicalValues = HashMap<Pair<Any, String>, Any?>()
        fun put(key: Any, value: Any?) { values[key] = value }
        fun putPhysical(key: Any, value: Any?, physicalId: String) { physicalValues[key to physicalId] = value }
        fun get(key: Any): Any? = values[key]
        fun getPhysicalCameraKey(key: Any, physicalCameraId: String): Any? = physicalValues[key to physicalCameraId]
    }

    private class FakeCamDevice {
        fun n(): String = "20"
    }

    private class FakeMaker {
        @JvmField val mCamDevice = FakeCamDevice()
        @JvmField val mIgnoredPublicSettingList = emptySet<Any>()
        @JvmField val mPreviewRequestBuilderMap = linkedMapOf<Any, Any>()
        @JvmField val mPictureRequestBuilderMap = linkedMapOf<Any, Any>()
        @JvmField val mRecordRequestBuilderMap = linkedMapOf<Any, Any>()
        fun getMakerType(): Int = 2
    }

    @Test
    fun builderSetReadsBackTheValueAfterApplication() {
        val key = FakeKey("samsung.android.scaler.zoomRatio")
        val builder = FakeBuilder().apply {
            put(key, 3.0f)
            putPhysical(key, 3.0f, "52")
        }
        val trace = CameraZoomPayloadTrace.describeBuilderSet(
            listOf(builder, setOf("52"), key, 3.0f)
        )
        assertTrue(trace.contains("phase=after"))
        assertTrue(trace.contains("readback=3.000000"))
        assertTrue(trace.contains("readbackMatches=true"))
        assertTrue(trace.contains("physicalKeyFanout=[52]"))
        assertTrue(trace.contains("physicalKeyReadbacks=[{id=52,readback=3.000000,matches=true}]"))
    }

    @Test
    fun detectsMismatchInPerPhysicalCameraBuilderValue() {
        val key = FakeKey("samsung.android.scaler.zoomRatio")
        val builder = FakeBuilder().apply {
            put(key, 3.0f)
            putPhysical(key, 2.0f, "52")
        }
        val trace = CameraZoomPayloadTrace.describeBuilderSet(
            listOf(builder, setOf("52"), key, 3.0f)
        )
        assertTrue(trace.contains("readbackMatches=true"))
        assertTrue(trace.contains("id=52,readback=2.000000,matches=false"))
    }

    @Test
    fun makerPostCallTraceReadsOnlyTheCurrentLogicalCameraBuilder() {
        val key = FakeKey("android.scaler.cropRegion")
        val wanted = FakeRect(100, 200, 1100, 1200)
        val matchingBuilder = FakeBuilder().apply { put(key, wanted) }
        val otherBuilder = FakeBuilder().apply { put(key, FakeRect(0, 0, 4000, 3000)) }
        val maker = FakeMaker().apply {
            mPreviewRequestBuilderMap[Pair("20", setOf("0", "52"))] = matchingBuilder
            mPreviewRequestBuilderMap[Pair("99", setOf("x"))] = otherBuilder
        }
        val trace = CameraZoomPayloadTrace.describeMakerPublicSettingAfter(maker, listOf(key, wanted))
        assertTrue(trace.contains("phase=after"))
        assertTrue(trace.contains("cameraId=20"))
        assertTrue(trace.contains("Rect(100,200-1100,1200,1000x1000)"))
        assertTrue(trace.contains("matches=true"))
        assertTrue(!trace.contains("cameraId=99"))
    }

    @Test
    fun captureOptionsExposeZoomKeysWithoutChangingTheMap() {
        val key = FakeKey("samsung.android.scaler.zoomRatio")
        val options = FakeOptions(linkedMapOf(key to 3.0f))
        val trace = CameraZoomPayloadTrace.describePictureOptions(options)
        assertTrue(trace.contains("optionMapSize=1"))
        assertTrue(trace.contains("samsung.android.scaler.zoomRatio=3.000000"))
    }

    private class FakeRect(
        @JvmField val left: Int,
        @JvmField val top: Int,
        @JvmField val right: Int,
        @JvmField val bottom: Int
    )

    private class FakeOptions(
        @JvmField val a: Map<Any, Any?>,
        @JvmField val b: Boolean = false,
        @JvmField val c: Set<String> = emptySet(),
        @JvmField val d: Boolean = false,
        @JvmField val e: Boolean = false
    )
}

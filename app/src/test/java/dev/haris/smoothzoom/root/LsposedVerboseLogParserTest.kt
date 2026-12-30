package dev.haris.smoothzoom.root

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LsposedVerboseLogParserTest {
    private val target = "com.sec.android.app.camera"

    @Test
    fun filtersByCameraUidAndPidMappingAndExcludesUnrelatedUid() {
        val log = """
            [ 2026-12-25T12:00:00.001        0:  100:  100 I/ActivityManager ] Start proc 22001:$target/u0a123 for activity
            [ 2026-12-25T12:00:00.002     10123: 22001: 22001 I/SamsungSmoothZoom ] camera hook active
            [ 2026-12-25T12:00:00.003     10124: 22002: 22002 I/OtherApp ] unrelated app
            [ 2026-12-25T12:00:00.004     10123: 22001: 22001 D/CameraZoom ] zoom transition
        """.trimIndent()
        val parsed = LsposedVerboseLogParser.filter(log, target, 10123)
        assertEquals(2, parsed.matchedRecordCount)
        assertTrue(parsed.renderedLines.any { it.contains("SamsungSmoothZoom") })
        assertTrue(parsed.renderedLines.none { it.contains("unrelated app") })
    }

    @Test
    fun systemServiceIsIncludedOnlyWhenItExplicitlyIdentifiesCameraClient() {
        val log = """
            [ 2026-12-25T12:00:00.001        0:   90:   90 I/CameraService ] Camera device status changed
            [ 2026-12-25T12:00:00.002        0:   90:   90 I/CameraService ] client package=$target opened camera
        """.trimIndent()
        val parsed = LsposedVerboseLogParser.filter(log, target, 10123)
        assertEquals(1, parsed.matchedRecordCount)
        assertTrue(parsed.renderedLines.single().contains("client package=$target"))
    }

    @Test
    fun recognizesRealLsposedClientEnvelopeButNotArbitraryPackageMention() {
        val log = """
            [ 2026-12-25T12:00:00.001        0: 29445: 29690 I/LSPosedLogcat ] (com.sec.android.app.camera)[dev.haris.smoothzoom,SamsungSmoothZoom,hash,0,1] #00001 camera module event
            [ 2026-12-25T12:00:00.002        0:   90:   90 I/CameraService ] unrelated diagnostic text mentions com.sec.android.app.camera in a help message
        """.trimIndent()
        val parsed = LsposedVerboseLogParser.filter(log, target, 10123)
        assertEquals(1, parsed.matchedRecordCount)
        assertTrue(parsed.renderedLines.single().contains("[dev.haris.smoothzoom"))
    }

    @Test
    fun stoppedCameraPidIsNotMatchedAfterPidReuse() {
        val log = """
            [ 2026-12-25T12:00:00.001        0:  100:  100 I/ActivityManager ] Start proc 22001:$target/u0a123 for activity
            [ 2026-12-25T12:00:00.002        0:  100:  100 I/ActivityManager ] Process 22001 has died
            [ 2026-12-25T12:00:00.003     10124: 22001: 22001 I/OtherApp ] PID reused by another app
        """.trimIndent()
        val parsed = LsposedVerboseLogParser.filter(log, target, 10123)
        assertTrue(parsed.renderedLines.none { it.contains("PID reused") })
    }

    @Test
    fun continuationLinesStayWithIncludedRecordOnly() {
        val log = """
            [ 2026-12-25T12:00:00.001     10123: 22001: 22001 E/CameraZoom ] failure
                java.lang.IllegalStateException: sample
            [ 2026-12-25T12:00:00.002     10124: 22002: 22002 I/OtherApp ] excluded
                unrelated continuation
        """.trimIndent()
        val parsed = LsposedVerboseLogParser.filter(log, target, 10123)
        assertTrue(parsed.renderedLines.any { it.contains("IllegalStateException") })
        assertFalse(parsed.renderedLines.any { it.contains("unrelated continuation") })
    }

    @Test
    fun recordAndRenderedOutputLimitsAreEnforced() {
        val log = (1..5).joinToString("\n") { index ->
            "[ 2026-12-25T12:00:00.00$index 10123: 22001: 22001 I/Test ] record-$index"
        }
        val parsed = LsposedVerboseLogParser.filter(log, target, 10123, maxRecords = 2, maxRenderedChars = 1_024)
        assertEquals(2, parsed.matchedRecordCount)
        assertTrue(parsed.truncatedRecords)
    }
}

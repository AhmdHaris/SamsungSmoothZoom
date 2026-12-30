package dev.haris.smoothzoom.smoke

import dev.haris.smoothzoom.config.BezierPoints
import dev.haris.smoothzoom.engine.Camera17ZoomLevelSchedule
import dev.haris.smoothzoom.engine.UniversalCubicZoomEngine
import dev.haris.smoothzoom.engine.ZoomCurveSampleGenerator
import dev.haris.smoothzoom.hook.CameraCompatibilityPolicy
import dev.haris.smoothzoom.hook.CameraVersionProfile
import dev.haris.smoothzoom.root.LsposedVerboseLogParser
import dev.haris.smoothzoom.util.UniversalCubicBezier
import java.io.File
import kotlin.math.abs
import kotlin.math.sqrt

private fun assertTrue(value: Boolean, lazyMessage: () -> String = { "assertion failed" }) {
    check(value, lazyMessage)
}
private fun assertEquals(expected: Any?, actual: Any?, label: String) {
    check(expected == actual) { "$label expected=$expected actual=$actual" }
}

private fun independentBezier(x: Double, p: BezierPoints): Double {
    if (x <= 0.0) return 0.0
    if (x >= 1.0) return 1.0
    fun b(t: Double, a: Double, c: Double): Double {
        val u = 1.0 - t
        return 3.0 * u * u * t * a + 3.0 * u * t * t * c + t * t * t
    }
    var lo = 0.0
    var hi = 1.0
    repeat(100) {
        val mid = (lo + hi) * 0.5
        if (b(mid, p.x1.toDouble(), p.x2.toDouble()) < x) lo = mid else hi = mid
    }
    return b((lo + hi) * 0.5, p.y1.toDouble(), p.y2.toDouble())
}

fun main(args: Array<String>) {
    val pkg = "com.sec.android.app.camera"

    // 1. Explicit family compatibility contract: Camera 15 locked; all Camera 16 and
    // Camera 17 except the complete 17.5 minor family attempt Universal Cubic + full observer.
    listOf("15", "15.0.00.01", "15.0.99.99", "15.9.99.99").forEach { version ->
        val d = CameraCompatibilityPolicy.classify(pkg, version)
        assertEquals(CameraCompatibilityPolicy.Mode.CAMERA15_LOCKED, d.mode, "Camera 15 $version")
        assertEquals(null, d.profile, "Camera 15 profile $version")
    }
    assertEquals(CameraVersionProfile.CAMERA_16, CameraCompatibilityPolicy.classify(pkg, "16.0.00.74").profile, "Camera16 reference profile")
    assertEquals(CameraVersionProfile.CAMERA_17, CameraCompatibilityPolicy.classify(pkg, "17.0.00.43").profile, "Camera17 reference profile")
    listOf(
        "16", "16.0.00.74", "16.5.00.55", "16.5.02.48", "16.5.03.2", "16.9.99.99"
    ).forEach { version ->
        val decision = CameraCompatibilityPolicy.classify(pkg, version)
        assertEquals(CameraCompatibilityPolicy.Mode.UNIVERSAL_CUBIC_TESTING, decision.mode, "Camera16 universal test lane $version")
        assertEquals("UNIVERSAL_CUBIC_TESTING_FULL_OBSERVER", decision.runtimeProfile, "Camera16 runtime profile $version")
    }
    listOf(
        "17", "17.0.00.43", "17.0.00.87", "17.0.00.85", "17.1.00.01", "17.4.99.99", "17.6.00.01"
    ).forEach { version ->
        val decision = CameraCompatibilityPolicy.classify(pkg, version)
        assertEquals(CameraCompatibilityPolicy.Mode.UNIVERSAL_CUBIC_TESTING, decision.mode, "Camera17 universal test lane $version")
        assertEquals("UNIVERSAL_CUBIC_TESTING_FULL_OBSERVER", decision.runtimeProfile, "Camera17 runtime profile $version")
    }
    listOf("17.5", "17.5.00.01", "17.5.00.80", "17.5.99.99").forEach { version ->
        assertEquals(CameraCompatibilityPolicy.Mode.OBSERVER_ONLY, CameraCompatibilityPolicy.classify(pkg, version).mode, "Explicit Camera17.5 exclusion $version")
    }
    listOf("18.0.00.01", "19.0.00.01", "24.0.00.01").forEach { version ->
        assertEquals(CameraCompatibilityPolicy.Mode.OBSERVER_ONLY, CameraCompatibilityPolicy.classify(pkg, version).mode, "Newer generic observer-only $version")
    }
    listOf("14.0.00.01", "unknown", "16beta", "16..5", "16.5.alpha", "").forEach { version ->
        assertEquals(CameraCompatibilityPolicy.Mode.UNSUPPORTED, CameraCompatibilityPolicy.classify(pkg, version).mode, "Unsupported $version")
    }
    assertEquals(CameraCompatibilityPolicy.Mode.UNSUPPORTED, CameraCompatibilityPolicy.classify("com.example.camera", "17.0.00.43").mode, "Wrong package")

    // Exhaust the major/minor policy grid instead of sampling only known APK release strings.
    for (major in 15..19) {
        for (minor in 0..9) {
            val version = "$major.$minor.99.99"
            val expected = when {
                major == 15 -> CameraCompatibilityPolicy.Mode.CAMERA15_LOCKED
                major == 16 -> CameraCompatibilityPolicy.Mode.UNIVERSAL_CUBIC_TESTING
                major == 17 && minor == 5 -> CameraCompatibilityPolicy.Mode.OBSERVER_ONLY
                major == 17 -> CameraCompatibilityPolicy.Mode.UNIVERSAL_CUBIC_TESTING
                else -> CameraCompatibilityPolicy.Mode.OBSERVER_ONLY
            }
            assertEquals(expected, CameraCompatibilityPolicy.classify(pkg, version).mode, "Exhaustive family grid $version")
        }
    }

    // 2. Parser: UID, PID mapping, exact LSPosed envelope, explicit client fields, and exclusions.
    val targetUid = 10123
    val synthetic = """
        [ 2026-12-25T12:00:00.001        0:   90:   90 I/ActivityManager ] Start proc 22001:$pkg/u0a123 for activity
        [ 2026-12-25T12:00:00.002     10123: 22001: 22001 I/SamsungSmoothZoom ] camera event
        [ 2026-12-25T12:00:00.003     10124: 22002: 22002 I/OtherApp ] unrelated app
        [ 2026-12-25T12:00:00.004        0:   90:   90 I/CameraService ] client package=$pkg opened
        [ 2026-12-25T12:00:00.005        0:   90:   90 I/CameraService ] random help text mentions $pkg but is not a client record
        [ 2026-12-25T12:00:00.006        0: 29445: 29690 I/LSPosedLogcat ] ($pkg)[dev.haris.smoothzoom,SamsungSmoothZoom,hash,0,1] module log envelope
        [ 2026-12-25T12:00:00.007        0: 22001: 22001 I/ActivityManager ] Process 22001 has died
        [ 2026-12-25T12:00:00.008     10124: 22001: 22001 I/OtherApp ] PID reused by unrelated app
    """.trimIndent()
    val parsed = LsposedVerboseLogParser.filter(synthetic, pkg, targetUid, maxRecords = 20)
    assertEquals(3, parsed.matchedRecordCount, "Synthetic parser matches")
    assertTrue(parsed.renderedLines.any { it.contains("camera event") })
    assertTrue(parsed.renderedLines.any { it.contains("client package=$pkg") })
    assertTrue(parsed.renderedLines.any { it.contains("module log envelope") })
    assertTrue(parsed.renderedLines.none { it.contains("random help text") || it.contains("PID reused") || it.contains("unrelated app") })

    // Parse the actual uploaded LSPosed verbose sample format when supplied to the harness.
    if (args.isNotEmpty()) {
        val actualFile = File(args[0])
        val text = actualFile.readText().take(512 * 1024)
        val actual = LsposedVerboseLogParser.filter(text, pkg, targetUid = 10119, maxRecords = 2_000)
        assertTrue(actual.matchedRecordCount > 0) { "Actual LSPosed verbose sample produced no matches" }
        assertTrue(actual.renderedLines.any { it.contains("(com.sec.android.app.camera)[") }) { "Actual LSPosed client envelope not retained" }
        println("LSPosed actual sample: ${actual.matchedRecordCount} records / ${actual.inputLineCount} lines")
    }

    // 3. Mathematical solver: inverse x(t), then evaluate y(t), versus an independent 100-step bisection.
    val profiles = listOf(
        BezierPoints(0.42f, 0f, 0.20f, 1f),
        BezierPoints(0.25f, 0.10f, 0.75f, 0.90f),
        BezierPoints(0.95f, 0.05f, 0.05f, 0.95f),
        BezierPoints(0f, 0f, 1f, 1f)
    )
    var comparisons = 0
    for (p in profiles) {
        UniversalCubicBezier.validate(p)
        for (i in 0..10_000) {
            val x = i / 10_000f
            val actual = UniversalCubicBezier.transform(x, p).toDouble()
            val expected = independentBezier(x.toDouble(), p)
            assertTrue(abs(expected - actual) <= 2.5e-6) { "Bezier parity failed p=$p x=$x expected=$expected actual=$actual" }
            comparisons++
        }
    }
    println("Bezier independent reference comparisons: $comparisons PASS")

    // 4. Keep the protected legacy Camera 16 law distinct from the universal log-ratio test engine.
    val linear = BezierPoints(0f, 0f, 1f, 1f)
    val c16 = ZoomCurveSampleGenerator.generate(1f, 4f, 100, linear, 50)
    val c17 = UniversalCubicZoomEngine.generate(1f, 4f, 100, linear, 50)
    assertTrue(abs(c16.single { it.elapsedMs == 50 }.zoomRatio - 2.5f) < 1e-6f)
    assertTrue(abs(c17.single { it.elapsedMs == 50 }.zoomRatio - 2.0f) < 1e-5f)
    assertTrue(abs(sqrt(1.0 * 4.0) - 2.0) < 1e-12)

    // 5. Verify the sample-list and ValueAnimator fallback produce the same log-ratio trajectory.
    val fallbackProfiles = listOf(
        BezierPoints(0.42f, 0f, 0.20f, 1f),
        BezierPoints(0.25f, 0.10f, 0.75f, 0.90f),
        BezierPoints(0.95f, 0.05f, 0.05f, 0.95f)
    )
    val ratioRanges = listOf(1f to 4f, 12f to 0.5f, 0.5f to 30f, 30f to 1f, 2f to 8f)
    var fallbackComparisons = 0
    for (points in fallbackProfiles) {
        for ((start, end) in ratioRanges) {
            val mapper = UniversalCubicZoomEngine.createLinearRatioMapper(start, end, points)
            val startD = start.toDouble()
            val endD = end.toDouble()
            for (index in 0..2_000) {
                val t = index / 2_000f
                val eased = UniversalCubicBezier.transform(t, points).toDouble()
                val target = kotlin.math.exp(kotlin.math.ln(startD) + (kotlin.math.ln(endD) - kotlin.math.ln(startD)) * eased)
                val linearAnimatorFraction = mapper(t).toDouble()
                val fallbackValue = startD + (endD - startD) * linearAnimatorFraction
                assertTrue(abs(target - fallbackValue) <= maxOf(2e-6, abs(target) * 2e-6)) {
                    "Fallback/sample trajectory mismatch points=$points range=$start->$end t=$t target=$target fallback=$fallbackValue"
                }
                fallbackComparisons++
            }
        }
    }
    println("Sample-list / ValueAnimator log-ratio parity comparisons: $fallbackComparisons PASS")

    // 6. Camera 17 quantization: exact Android/Samsung truncation domain, monotonicity, duration, sentinel.
    for ((start, end, startLevel, endLevel, duration) in listOf(
        listOf(1f, 12f, 1000, 12000, 650),
        listOf(12f, 0.5f, 12000, 500, 517),
        listOf(0.5f, 1f, 500, 1000, 333),
        listOf(3f, 30f, 3000, 30000, 900)
    )) {
        val generated = UniversalCubicZoomEngine.generate(start as Float, end as Float, duration as Int, BezierPoints(0.42f, 0f, 0.58f, 1f), 16)
        val quantized = Camera17ZoomLevelSchedule.quantize(generated, startLevel as Int, endLevel as Int)
        assertEquals(startLevel, quantized.first().zoomLevel, "Quantizer start")
        assertEquals(endLevel, quantized.last().zoomLevel, "Quantizer end")
        assertEquals(duration, quantized.dropLast(1).sumOf { it.delayToNextMs }, "Quantizer duration")
        assertEquals(0, quantized.last().delayToNextMs, "Quantizer terminal sentinel")
        assertTrue(quantized.all { (it.zoomRatio * 1000f).toInt() == it.zoomLevel })
        assertTrue(quantized.zipWithNext().all { (a, b) -> if (endLevel > startLevel) b.zoomLevel >= a.zoomLevel else b.zoomLevel <= a.zoomLevel })
    }
    listOf(500, 1000, 1333, 2000, 3000, 12000, 30000, 100000).forEach { level ->
        val ratio = Camera17ZoomLevelSchedule.representLevel(level) ?: error("No float representation for level=$level")
        assertEquals(level, (ratio * 1000f).toInt(), "ULP level $level")
    }

    println("Compatibility policy, parser, trajectory, fallback parity, schedule, quantization: ALL PASS")
}

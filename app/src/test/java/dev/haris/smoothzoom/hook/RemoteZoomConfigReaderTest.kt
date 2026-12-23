package dev.haris.smoothzoom.hook

import dev.haris.smoothzoom.SmoothZoomApplication
import dev.haris.smoothzoom.config.AppConfig
import dev.haris.smoothzoom.config.ZoomCurve
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RemoteZoomConfigReaderTest {
    @Test
    fun parsesConfigAndMetadataFromOnePreferenceMap() {
        val config = AppConfig(
            durationMs = 735,
            curve = ZoomCurve.CUSTOM,
            x1 = 0.18f,
            y1 = 0.07f,
            x2 = 0.81f,
            y2 = 0.94f,
            profileName = "Remote profile",
            customEngineEnabled = true,
            sampleIntervalMs = 12,
            zoomOutDurationMs = 725,
            zoomOutCurve = ZoomCurve.CUSTOM,
            zoomOutX1 = 0.25f, zoomOutY1 = 0.1f, zoomOutX2 = 0.7f, zoomOutY2 = 0.9f
        )
        val values = mapOf(
            SmoothZoomApplication.KEY_CONFIG_JSON to config.toJson().toString(),
            SmoothZoomApplication.KEY_REVISION to 42L,
            SmoothZoomApplication.KEY_PUBLISHED_AT_MS to 1_797_600_000_000L,
            SmoothZoomApplication.KEY_PUBLISHER_VERSION to "0.4.0-demo1"
        )

        val parsed = RemoteZoomConfigReader.parseSnapshot(values)

        assertEquals(config, parsed?.config)
        assertEquals(42L, parsed?.revision)
        assertEquals(1_797_600_000_000L, parsed?.publishedAtMs)
        assertEquals("0.4.0-demo1", parsed?.publisherVersion)
    }

    @Test
    fun missingConfigSnapshotReturnsNull() {
        assertNull(RemoteZoomConfigReader.parseSnapshot(emptyMap<String, Any?>()))
        assertNull(
            RemoteZoomConfigReader.parseSnapshot(
                mapOf(SmoothZoomApplication.KEY_CONFIG_JSON to " ")
            )
        )
    }

    @Test
    fun malformedMetadataTypesUseSafeDefaults() {
        val values = mapOf(
            SmoothZoomApplication.KEY_CONFIG_JSON to AppConfig().toJson().toString(),
            SmoothZoomApplication.KEY_REVISION to "not-a-number",
            SmoothZoomApplication.KEY_PUBLISHED_AT_MS to false,
            SmoothZoomApplication.KEY_PUBLISHER_VERSION to 123
        )

        val parsed = RemoteZoomConfigReader.parseSnapshot(values)

        assertEquals(0L, parsed?.revision)
        assertEquals(0L, parsed?.publishedAtMs)
        assertEquals("unknown", parsed?.publisherVersion)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnsupportedConfigSchema() {
        RemoteZoomConfigReader.parseSnapshot(
            mapOf(
                SmoothZoomApplication.KEY_CONFIG_JSON to JSONObject()
                    .put("schemaVersion", 999)
                    .toString()
            )
        )
    }
}

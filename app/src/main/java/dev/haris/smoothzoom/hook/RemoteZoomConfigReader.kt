package dev.haris.smoothzoom.hook

import android.content.SharedPreferences
import dev.haris.smoothzoom.SmoothZoomApplication
import dev.haris.smoothzoom.config.AppConfig
import dev.haris.smoothzoom.log.TraceLog
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicReference

/**
 * Hook-process read-only configuration bridge. v0.4.0 consumes immutable snapshots only at
 * the synchronous ZoomCurveData lookup boundary; no background thread mutates camera state.
 */
internal object RemoteZoomConfigReader {
    data class Snapshot(
        val config: AppConfig,
        val revision: Long,
        val publishedAtMs: Long,
        val publisherVersion: String
    )

    private val snapshot = AtomicReference<Snapshot?>(null)
    @Volatile private var installed = false
    @Volatile private var preferences: SharedPreferences? = null
    @Volatile private var listener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    @Synchronized
    fun install(module: XposedModule): Boolean {
        if (installed) return preferences != null

        try {
            val properties = module.getFrameworkProperties()
            if ((properties and XposedInterface.PROP_CAP_REMOTE) == 0L) {
                TraceLog.w("CONFIG_BRIDGE", "state=unavailable reason=framework_remote_capability_missing properties=$properties")
                return false
            }
            val prefs = module.getRemotePreferences(SmoothZoomApplication.REMOTE_GROUP)
            preferences = prefs
            val changeListener = SharedPreferences.OnSharedPreferenceChangeListener { changed, key ->
                // Ignore a late callback from a preferences instance replaced after service recovery.
                if (preferences === changed && (
                    key == null || key == SmoothZoomApplication.KEY_CONFIG_JSON ||
                        key == SmoothZoomApplication.KEY_REVISION || key == SmoothZoomApplication.KEY_PUBLISHED_AT_MS ||
                        key == SmoothZoomApplication.KEY_PUBLISHER_VERSION
                    )
                ) {
                    readSnapshot(changed, "change:$key")
                }
            }
            listener = changeListener
            prefs.registerOnSharedPreferenceChangeListener(changeListener)
            // Mark installed only after listener registration succeeds, so a transient API
            // failure does not permanently suppress a later installation attempt.
            installed = true
            // Read after listener registration to close the publish-between-read-and-register race.
            readSnapshot(prefs, "initial")
            TraceLog.i("CONFIG_BRIDGE", "listener registered group=${SmoothZoomApplication.REMOTE_GROUP} properties=$properties")
            return true
        } catch (t: Throwable) {
            listener = null
            preferences = null
            installed = false
            TraceLog.e("CONFIG_BRIDGE", "state=unavailable reason=${t.javaClass.simpleName}:${t.message}", t)
            return false
        }
    }

    fun currentSnapshot(): Snapshot? = snapshot.get()

    fun currentConfig(): AppConfig? = snapshot.get()?.config

    /** Pure snapshot decoder, kept separate so schema/type handling can be unit-tested. */
    internal fun parseSnapshot(values: Map<String, *>): Snapshot? {
        val raw = values[SmoothZoomApplication.KEY_CONFIG_JSON] as? String
            ?: return null
        if (raw.isBlank()) return null
        val config = AppConfig.fromJson(JSONObject(raw))
        val revision = (values[SmoothZoomApplication.KEY_REVISION] as? Number)?.toLong() ?: 0L
        val publishedAtMs = (values[SmoothZoomApplication.KEY_PUBLISHED_AT_MS] as? Number)?.toLong() ?: 0L
        val publisherVersion = values[SmoothZoomApplication.KEY_PUBLISHER_VERSION] as? String ?: "unknown"
        return Snapshot(config, revision, publishedAtMs, publisherVersion)
    }

    @Synchronized
    private fun readSnapshot(prefs: SharedPreferences, source: String) {
        try {
            // Read all values through one SharedPreferences.getAll() call. This avoids making
            // separate Binder-backed getter calls that could straddle an update. The public
            // libxposed API does not document a cross-key transaction guarantee, so the device
            // test must still verify revision/payload consistency under live updates.
            val values = prefs.all
            val next = parseSnapshot(values)
            if (next == null) {
                TraceLog.i("CONFIG_BRIDGE", "state=waiting_for_config source=$source")
                return
            }
            val previous = snapshot.get()
            if (previous != null && next.revision < previous.revision) {
                TraceLog.w("CONFIG_BRIDGE", "state=stale_snapshot_ignored source=$source incomingRevision=${next.revision} currentRevision=${previous.revision}")
                return
            }
            if (previous == next) return
            snapshot.set(next)
            val config = next.config
            TraceLog.i(
                "CONFIG_BRIDGE",
                "state=loaded source=$source revision=${next.revision} publishedAtMs=${next.publishedAtMs} " +
                    "publisherVersion=${next.publisherVersion} profile=${config.profileName} " +
                    "durationMs=${config.durationMs} curve=${config.curve.name} " +
                    "bezier=${fmt(config.x1)},${fmt(config.y1)},${fmt(config.x2)},${fmt(config.y2)} " +
                    "zoomOutDurationMs=${config.zoomOutDurationMs} zoomOutCurve=${config.zoomOutCurve.name} " +
                    "zoomOutBezier=${fmt(config.zoomOutX1)},${fmt(config.zoomOutY1)},${fmt(config.zoomOutX2)},${fmt(config.zoomOutY2)} " +
                    "sampleIntervalMs=${config.sampleIntervalMs} customEngineEnabled=${config.customEngineEnabled} " +
                    "lensDurationMs=${config.lensSwitchDurationMs} lensCurve=${config.lensSwitchCurve.name} " +
                    "camera17LensTransitionCurveEnabled=${config.camera17.lensTransitionCurveEnabled}"
            )
        } catch (t: Throwable) {
            TraceLog.e("CONFIG_BRIDGE", "state=invalid_config source=$source error=${t.javaClass.simpleName}:${t.message}", t)
        }
    }

    private fun fmt(value: Float): String = String.format(java.util.Locale.US, "%.4f", value)
}

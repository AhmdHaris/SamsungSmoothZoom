package dev.haris.smoothzoom

import android.app.Application
import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

/**
 * Module-app side writer for libxposed remote preferences.
 *
 * XposedServiceHelper callbacks can arrive on Binder threads and may arrive more than once.
 * Remote commits are serialized off the main thread. Only the most recent UI config snapshot
 * is published, so Bézier slider drags do not flood the framework service.
 */
class SmoothZoomApplication : Application(), XposedServiceHelper.OnServiceListener {
    private data class PendingConfig(
        val json: String,
        val profileName: String,
        val publishedAtMs: Long,
        val revision: Long
    )

    private val serviceRef = AtomicReference<XposedService?>(null)
    private val remotePrefsRef = AtomicReference<android.content.SharedPreferences?>(null)
    private val latestConfigRef = AtomicReference<PendingConfig?>(null)
    private val pendingRef = AtomicReference<PendingConfig?>(null)
    private val revisionCounter = java.util.concurrent.atomic.AtomicLong(0L)
    // Keep latest/pending/revision reconciliation atomic across Binder service callbacks and UI writes.
    private val configLock = Any()
    private val publishExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "SSZ-RemoteConfigPublisher").apply { isDaemon = true }
    }
    private val mainHandler = Handler(Looper.getMainLooper())
    private val debouncedPublish = Runnable { flushPendingConfig() }

    override fun onCreate() {
        super.onCreate()
        // The service library is Direct-Boot aware. Do not read credential-protected app prefs
        // from this callback; MainActivity publishes its already-loaded config after user unlock.
        XposedServiceHelper.registerListener(this)
        Log.i(TAG, "service listener registered; remote preferences will publish after app config is available")
    }

    override fun onServiceBind(service: XposedService) {
        serviceRef.set(service)
        try {
            val properties = service.getFrameworkProperties()
            if ((properties and XposedService.PROP_CAP_REMOTE) == 0L) {
                remotePrefsRef.set(null)
                Log.w(TAG, "framework remote-preferences capability is absent; config bridge unavailable properties=$properties")
                return
            }
            val prefs = service.getRemotePreferences(REMOTE_GROUP)
            // Read the pre-existing revision and payload from one getAll() result rather than
            // separate remote getters that could observe different commits during service bind.
            val existingValues = runCatching { prefs.all }.getOrDefault(emptyMap())
            val existingRevision = (existingValues[KEY_REVISION] as? Number)?.toLong() ?: 0L
            val existingJson = existingValues[KEY_CONFIG_JSON] as? String
            remotePrefsRef.set(prefs)

            // MainActivity may publish before the service binds. Reconcile the remote revision
            // and latest UI snapshot under one lock so a concurrent UI update cannot be replaced
            // by an older snapshot read just before this Binder callback acquired the lock.
            synchronized(configLock) {
                revisionCounter.accumulateAndGet(existingRevision) { current, remote -> maxOf(current, remote) }
                latestConfigRef.get()?.let { latest ->
                    when {
                        existingRevision == latest.revision && existingJson == latest.json -> {
                            pendingRef.compareAndSet(latest, null)
                        }
                        existingRevision >= latest.revision -> {
                            val rebased = latest.copy(
                                publishedAtMs = System.currentTimeMillis(),
                                revision = revisionCounter.incrementAndGet()
                            )
                            latestConfigRef.set(rebased)
                            pendingRef.set(rebased)
                        }
                        else -> {
                            // Do not overwrite a newer pending snapshot that was published
                            // before this lock was acquired.
                            if (latestConfigRef.get() === latest) pendingRef.set(latest)
                        }
                    }
                }
            }
            Log.i(TAG, "remote-preferences service connected; group=$REMOTE_GROUP api=${service.getApiVersion()} properties=$properties existingRevision=$existingRevision")
            mainHandler.post { flushPendingConfig() }
        } catch (t: Throwable) {
            remotePrefsRef.set(null)
            Log.e(TAG, "remote-preferences service initialization failed", t)
        }
    }

    override fun onServiceDied(service: XposedService) {
        if (serviceRef.compareAndSet(service, null)) {
            remotePrefsRef.set(null)
            Log.w(TAG, "remote-preferences service died; pending config retained")
        }
    }

    /** Called whenever the UI persists a new AppConfig. */
    fun publishConfig(config: dev.haris.smoothzoom.config.AppConfig) {
        synchronized(configLock) {
            val next = PendingConfig(
                json = config.toJson().toString(),
                profileName = config.profileName.take(40),
                publishedAtMs = System.currentTimeMillis(),
                revision = revisionCounter.incrementAndGet()
            )
            latestConfigRef.set(next)
            pendingRef.set(next)
        }
        mainHandler.removeCallbacks(debouncedPublish)
        mainHandler.postDelayed(debouncedPublish, CONFIG_PUBLISH_DEBOUNCE_MS)
    }

    private fun flushPendingConfig() {
        val prefs = remotePrefsRef.get() ?: return
        publishExecutor.execute {
            while (true) {
                val snapshot = pendingRef.get() ?: return@execute
                val currentPrefs = remotePrefsRef.get() ?: return@execute
                if (currentPrefs !== prefs) return@execute
                try {
                    val committed = prefs.edit()
                        .putString(KEY_CONFIG_JSON, snapshot.json)
                        .putString(KEY_PROFILE_NAME, snapshot.profileName)
                        .putLong(KEY_PUBLISHED_AT_MS, snapshot.publishedAtMs)
                        .putLong(KEY_REVISION, snapshot.revision)
                        .putString(KEY_PUBLISHER_VERSION, SmoothZoomEntry.MODULE_VERSION)
                        .commit()
                    if (!committed) {
                        Log.e(TAG, "remote config commit returned false revision=${snapshot.revision}")
                        return@execute
                    }
                    Log.i(TAG, "remote config published revision=${snapshot.revision} profile=${snapshot.profileName} chars=${snapshot.json.length}")
                    if (pendingRef.compareAndSet(snapshot, null)) return@execute
                    // A newer UI state arrived while the Binder commit was in flight. Publish it next.
                } catch (t: Throwable) {
                    Log.e(TAG, "remote config publish failed revision=${snapshot.revision}", t)
                    return@execute
                }
            }
        }
    }

    companion object {
        const val REMOTE_GROUP = "dev.haris.smoothzoom.zoom"
        const val KEY_CONFIG_JSON = "config_json"
        const val KEY_PROFILE_NAME = "profile_name"
        const val KEY_PUBLISHED_AT_MS = "published_at_ms"
        const val KEY_REVISION = "revision"
        const val KEY_PUBLISHER_VERSION = "publisher_version"
        private const val CONFIG_PUBLISH_DEBOUNCE_MS = 180L
        private const val TAG = "SamsungSmoothZoomApp"
    }
}

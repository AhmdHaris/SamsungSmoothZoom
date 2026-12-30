package dev.haris.smoothzoom.ui

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInfo
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import ui.feice.mochi.theme.MochiGraphics
import ui.feice.mochi.theme.MochiGraphicsLevel
import ui.feice.mochi.utils.mochiEnableEdgeToEdge
import dev.haris.smoothzoom.SmoothZoomApplication
import dev.haris.smoothzoom.config.AppConfig
import dev.haris.smoothzoom.diagnostics.CameraPackageFingerprintReader
import dev.haris.smoothzoom.hook.CameraCompatibilityPolicy
import dev.haris.smoothzoom.data.AppEventLog
import dev.haris.smoothzoom.data.ConfigRepository
import dev.haris.smoothzoom.root.RootCommandRunner
import dev.haris.smoothzoom.root.LsposedVerboseLogReader
import dev.haris.smoothzoom.status.CameraProcessStatusContract
import dev.haris.smoothzoom.status.CameraProcessStatusReader
import dev.haris.smoothzoom.status.CameraProcessStatusSnapshot
import dev.haris.smoothzoom.status.CameraStatusReceiver
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Native UI host. All camera-process hooks remain in the existing hook package;
 * this Activity owns only presentation, configuration and explicit diagnostics actions.
 */
class MainActivity : ComponentActivity() {
    private lateinit var repository: ConfigRepository
    private lateinit var eventLog: AppEventLog
    private lateinit var exportConfigLauncher: ActivityResultLauncher<String>
    private lateinit var importConfigLauncher: ActivityResultLauncher<Array<String>>
    private lateinit var exportLogsLauncher: ActivityResultLauncher<String>
    private lateinit var exportLsposedLogsLauncher: ActivityResultLauncher<String>

    private var config = AppConfig()
    private var configRevision = 0L
    private var cameraStatus = CameraProcessStatusSnapshot(
        heartbeatSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
    )
    private var cameraPackageInstalled = false
    private var cameraVersionName = ""
    private var cameraVersionCode = 0L
    private var cameraPackageFingerprint: CameraPackageFingerprintReader.Snapshot? = null
    private var cameraPackageFingerprintError: String? = null
    private var lsposedLogSnapshot: LsposedVerboseLogReader.Snapshot? = null
    private var lsposedLogReadInProgress = false
    private var restartBusy = false
    private var restartMessage: String? = null
    private var pendingExportConfigContent: String? = null
    private var pendingExportLsposedLogsContent: String? = null
    private var cameraStatusReceiverRegistered = false
    private var lastPublishedCameraConnected: Boolean? = null

    private val restartInFlight = AtomicBoolean(false)
    private val cameraStatusReadInFlight = AtomicBoolean(false)
    private val lsposedReadInFlight = AtomicBoolean(false)
    private val fingerprintExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "SSZ-CameraFingerprint").apply { isDaemon = true }
    }
    private val lsposedReadExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "SSZ-LsposedVerboseReader").apply { isDaemon = true }
    }
    private val restartExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "SSZ-CameraRestart").apply { isDaemon = true }
    }
    private val statusExecutor = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "SSZ-CameraStatusPoll").apply { isDaemon = true }
    }
    private var statusFuture: ScheduledFuture<*>? = null

    var uiState by mutableStateOf(SszUiState())
        private set

    private val cameraStatusReceiver = CameraStatusReceiver(onHeartbeatAccepted = {
        refreshCameraStatusAsync()
    })

    override fun onCreate(savedInstanceState: Bundle?) {
        mochiEnableEdgeToEdge()
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)

        repository = ConfigRepository(this)
        eventLog = AppEventLog(this)
        config = repository.load()
        publishConfig(config)
        loadAppearancePreferences()
        readCameraPackageVersion()
        refreshCameraPackageFingerprint()
        publishUiState()
        registerDocumentLaunchers()

        setContent {
            SamsungSmoothZoomApp(
                state = uiState,
                activity = this@MainActivity
            )
        }
    }

    private fun registerDocumentLaunchers() {
        exportConfigLauncher = registerForActivityResult(
            ActivityResultContracts.CreateDocument("application/json")
        ) { uri ->
            val content = pendingExportConfigContent ?: config.toJson().toString(2)
            pendingExportConfigContent = null
            if (uri != null) writeDocument(uri, content, "Configuration exported")
        }
        importConfigLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                runCatching {
                    val raw = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        ?: error("Cannot read selected configuration file")
                    require(raw.length <= MAX_IMPORT_BYTES) { "Configuration file is too large" }
                    AppConfig.fromJson(JSONObject(raw))
                }.onSuccess { imported ->
                    persistConfig(imported)
                    eventLog.add("Configuration imported: ${imported.profileName}")
                    publishUiState()
                }.onFailure { error ->
                    eventLog.add("Configuration import rejected: ${error.message}")
                    publishUiState()
                }
            }
        }
        exportLogsLauncher = registerForActivityResult(
            ActivityResultContracts.CreateDocument("text/plain")
        ) { uri ->
            if (uri != null) writeDocument(uri, eventLog.read().joinToString("\n"), "App event log exported")
        }
        exportLsposedLogsLauncher = registerForActivityResult(
            ActivityResultContracts.CreateDocument("text/plain")
        ) { uri ->
            val content = pendingExportLsposedLogsContent.orEmpty()
            pendingExportLsposedLogsContent = null
            if (uri != null) writeDocument(uri, content, "LSPosed filtered camera log exported")
        }
    }

    override fun onStart() {
        super.onStart()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && !cameraStatusReceiverRegistered) {
            runCatching {
                registerReceiver(
                    cameraStatusReceiver,
                    IntentFilter(CameraProcessStatusContract.ACTION_HEARTBEAT),
                    Context.RECEIVER_EXPORTED
                )
                cameraStatusReceiverRegistered = true
            }.onFailure { error -> Log.e(TAG, "Camera status receiver registration failed", error) }
        }
        statusFuture?.cancel(true)
        statusFuture = statusExecutor.scheduleWithFixedDelay(
            {
                val snapshot = runCatching { CameraProcessStatusReader(applicationContext).read() }.getOrNull()
                if (snapshot != null) {
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) publishCameraStatus(snapshot)
                    }
                }
            },
            0L,
            STATUS_REFRESH_INTERVAL_MS,
            TimeUnit.MILLISECONDS
        )
    }

    override fun onStop() {
        statusFuture?.cancel(true)
        statusFuture = null
        if (cameraStatusReceiverRegistered) {
            runCatching { unregisterReceiver(cameraStatusReceiver) }
            cameraStatusReceiverRegistered = false
        }
        super.onStop()
    }

    override fun onDestroy() {
        statusFuture?.cancel(true)
        statusExecutor.shutdownNow()
        restartExecutor.shutdownNow()
        fingerprintExecutor.shutdownNow()
        lsposedReadExecutor.shutdownNow()
        super.onDestroy()
    }

    /** Fixed renderer policy: Mochi Extra is the highest public graphics level. */
    private fun loadAppearancePreferences() {
        val prefs = getSharedPreferences(APPEARANCE_PREFS, MODE_PRIVATE)
        // Migrate every previous renderer preference to the requested highest Mochi level.
        prefs.edit()
            .putString(KEY_GRAPHICS_LEVEL, MochiGraphicsLevel.Extra.name)
            .putBoolean(KEY_GLSL_ENABLED, true)
            .putBoolean(KEY_LEGACY_FULL_GLASS, true)
            .apply()

        MochiGraphics.level = MochiGraphicsLevel.Extra
        MochiGraphics.glslEnabled = true
        MochiGraphics.forceGlsl = false
        MochiGraphics.legacyFullLiquidGlass = true
        eventLog.add("Mochi renderer policy: fixed Extra (highest level); 1.5x blur scale, highest supported display refresh rate, legacy GLES refraction where supported")
    }

    private fun readCameraPackageVersion() {
        val info = try {
            if (Build.VERSION.SDK_INT >= 33) {
                packageManager.getPackageInfo(
                    RootCommandRunner.CAMERA_PACKAGE,
                    android.content.pm.PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo(RootCommandRunner.CAMERA_PACKAGE, 0)
            }
        } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
            null
        }
        cameraPackageInstalled = info != null
        cameraVersionName = info?.versionName.orEmpty()
        cameraVersionCode = info?.let(::packageVersionCode) ?: 0L
    }

    /** DEX/signer fingerprint is evidence collection only; it never authorizes or selects a hook. */
    private fun refreshCameraPackageFingerprint() {
        if (!cameraPackageInstalled) {
            cameraPackageFingerprint = null
            cameraPackageFingerprintError = null
            return
        }
        fingerprintExecutor.execute {
            val outcome = runCatching {
                CameraPackageFingerprintReader.read(this, RootCommandRunner.CAMERA_PACKAGE)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                cameraPackageFingerprint = outcome.getOrNull()
                cameraPackageFingerprintError = outcome.exceptionOrNull()?.let {
                    "Fingerprint collection failed: ${it.javaClass.simpleName}"
                }
                publishUiState()
            }
        }
    }

    /** Explicit user action only. The reader is read-only and never edits LSPosed's log file. */
    fun refreshLsposedLogs() {
        if (!lsposedReadInFlight.compareAndSet(false, true)) return
        lsposedLogReadInProgress = true
        publishUiState()
        lsposedReadExecutor.execute {
            val result = runCatching {
                LsposedVerboseLogReader(this).readLatest(
                    targetPackage = RootCommandRunner.CAMERA_PACKAGE,
                    maxBytes = LsposedVerboseLogReader.DEFAULT_MAX_BYTES,
                    maxRecords = LsposedVerboseLogReader.DEFAULT_MAX_RECORDS
                )
            }.getOrNull()
            runOnUiThread {
                if (isFinishing || isDestroyed) {
                    lsposedLogReadInProgress = false
                    lsposedReadInFlight.set(false)
                    return@runOnUiThread
                }
                lsposedLogSnapshot = result
                lsposedLogReadInProgress = false
                lsposedReadInFlight.set(false)
                if (result == null) eventLog.add("LSPosed verbose read failed unexpectedly")
                publishUiState()
            }
        }
    }

    fun exportLsposedLogs() {
        pendingExportLsposedLogsContent = lsposedLogSnapshot?.exportText()
            ?: "Samsung Smooth Zoom · LSPosed verbose filtered log\nstatus=NOT_READ\nRun Refresh before exporting.\n"
        exportLsposedLogsLauncher.launch("SamsungSmoothZoom-lsposed-camera-filtered.txt")
    }

    fun exportConfig() {
        pendingExportConfigContent = config.toJson().toString(2)
        exportConfigLauncher.launch("SamsungSmoothZoom-${config.profileName}.json")
    }

    fun importConfig() = importConfigLauncher.launch(arrayOf("application/json", "text/json", "text/plain"))

    fun exportAppLogs() = exportLogsLauncher.launch("SamsungSmoothZoom-app-log.txt")

    fun clearAppLogs() {
        eventLog.clear()
        eventLog.add("App event log cleared")
        publishUiState()
    }

    fun updateConfig(transform: (AppConfig) -> AppConfig) {
        val next = runCatching { transform(config) }.getOrElse { error ->
            eventLog.add("Configuration update rejected: ${error.message}")
            publishUiState()
            return
        }
        if (next != config) persistConfig(next)
    }

    fun saveCurrentProfile(name: String) {
        val safeName = name.trim().take(40)
        if (safeName.isBlank()) return
        runCatching {
            val named = config.copy(profileName = safeName)
            repository.saveProfile(safeName, named)
            persistConfig(named)
            eventLog.add("Profile saved: $safeName")
        }.onFailure { error -> eventLog.add("Profile save failed: ${error.message}") }
        publishUiState()
    }

    fun loadProfile(name: String) {
        val loaded = repository.loadProfile(name)
        if (loaded == null) {
            eventLog.add("Profile not found: ${name.take(40)}")
        } else {
            persistConfig(loaded)
            eventLog.add("Profile loaded: ${loaded.profileName}")
        }
        publishUiState()
    }

    fun deleteProfile(name: String) {
        runCatching {
            val removed = repository.deleteProfile(name)
            if (removed) eventLog.add("Saved profile deleted: ${name.take(40)}")
            else eventLog.add("Profile delete skipped; not found: ${name.take(40)}")
        }.onFailure { error -> eventLog.add("Profile delete failed: ${error.message}") }
        publishUiState()
    }

    fun restartCamera() {
        if (!restartInFlight.compareAndSet(false, true)) return
        restartBusy = true
        restartMessage = null
        eventLog.add("Samsung Camera restart requested")
        publishUiState()
        restartExecutor.execute {
            val result = RootCommandRunner.restartSamsungCamera()
            runOnUiThread {
                restartBusy = false
                restartInFlight.set(false)
                restartMessage = if (result.success) {
                    "SUCCESS: Samsung Camera launch requested. ${result.output.take(220)}"
                } else {
                    "FAILED: ${result.output.take(220)} (exit=${result.exitCode ?: "n/a"})"
                }
                eventLog.add(restartMessage ?: "Camera restart finished")
                publishUiState()
            }
        }
    }

    fun refreshPackageFingerprint() = refreshCameraPackageFingerprint()

    fun openExternal(rawUrl: String) {
        val uri = runCatching { android.net.Uri.parse(rawUrl.trim()) }.getOrNull() ?: return
        if (uri.scheme !in setOf("https", "http") || uri.host.isNullOrBlank()) return
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
            .onFailure { error -> eventLog.add("External link failed: ${error.message}"); publishUiState() }
    }

    /** Heartbeat callbacks only enqueue work; SharedPreferences and status parsing stay off the UI thread. */
    private fun refreshCameraStatusAsync() {
        if (!cameraStatusReadInFlight.compareAndSet(false, true)) return
        statusExecutor.execute {
            try {
                val snapshot = runCatching { CameraProcessStatusReader(applicationContext).read() }.getOrNull()
                    ?: return@execute
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) publishCameraStatus(snapshot)
                }
            } finally {
                cameraStatusReadInFlight.set(false)
            }
        }
    }

    private fun persistConfig(next: AppConfig) {
        config = next
        repository.save(next)
        publishConfig(next)
        configRevision += 1L
        eventLog.add("Configuration updated: ${next.profileName}")
        publishUiState()
    }

    private fun publishConfig(next: AppConfig) {
        (application as? SmoothZoomApplication)?.publishConfig(next)
    }

    private fun publishUiState() {
        val compatibility = CameraCompatibilityPolicy.classify(RootCommandRunner.CAMERA_PACKAGE, cameraVersionName)
        val fingerprint = cameraPackageFingerprint
        val lsposed = lsposedLogSnapshot
        uiState = SszUiState(
            config = config,
            configRevision = configRevision,
            cameraStatus = cameraStatus,
            cameraInstalled = cameraPackageInstalled,
            cameraVersionName = cameraVersionName,
            cameraVersionCode = cameraVersionCode,
            compatibilityMode = compatibility.mode.name,
            compatibilityReason = compatibility.reason,
            runtimeProfile = compatibility.runtimeProfile,
            fingerprintStatus = fingerprint?.status ?: if (cameraPackageFingerprintError == null) "PENDING" else "ERROR",
            fingerprintDetail = fingerprint?.detail ?: cameraPackageFingerprintError.orEmpty().ifBlank {
                "Package signer and DEX identity evidence is collected asynchronously."
            },
            fingerprintDexSha256 = fingerprint?.dexSha256,
            fingerprintSignerSha256 = fingerprint?.signerSha256.orEmpty(),
            lsposedLoading = lsposedLogReadInProgress,
            lsposedStatus = lsposed?.status?.name ?: if (lsposedLogReadInProgress) "LOADING" else "NOT_READ",
            lsposedSource = lsposed?.sourceFile,
            lsposedMatchedRecords = lsposed?.matchedRecords ?: 0,
            lsposedInputLines = lsposed?.inputLines ?: 0,
            lsposedTruncated = lsposed?.truncated ?: false,
            lsposedDetail = lsposed?.detail ?: "LSPosed verbose log has not been read. Refresh is manual and read-only.",
            lsposedLines = lsposed?.renderedLines.orEmpty().takeLast(MAX_LSPOSED_ROWS),
            appLogs = eventLog.read().takeLast(MAX_APP_LOG_ROWS),
            profiles = repository.profileNames(),
            restartBusy = restartBusy,
            restartMessage = restartMessage
        )
        lastPublishedCameraConnected = cameraStatus.isConnected()
    }

    /** Keep the freshest heartbeat internally, but recompose UI only for meaningful status changes. */
    private fun publishCameraStatus(snapshot: CameraProcessStatusSnapshot) {
        val previousVisible = cameraStatus.copy(lastHeartbeatAtMs = 0L)
        val nextVisible = snapshot.copy(lastHeartbeatAtMs = 0L)
        val connectedNow = snapshot.isConnected()
        val shouldPublish = previousVisible != nextVisible || lastPublishedCameraConnected != connectedNow
        cameraStatus = snapshot
        if (shouldPublish) {
            lastPublishedCameraConnected = connectedNow
            uiState = uiState.copy(cameraStatus = snapshot)
        }
    }

    private fun writeDocument(uri: android.net.Uri, content: String, successMessage: String) {
        runCatching {
            contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(content) }
                ?: error("Cannot open selected output file")
            eventLog.add(successMessage)
        }.onFailure { error -> eventLog.add("Document write failed: ${error.message}") }
        publishUiState()
    }

    @Suppress("DEPRECATION")
    private fun packageVersionCode(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()

    companion object {
        private const val TAG = "SamsungSmoothZoom"
        private const val STATUS_REFRESH_INTERVAL_MS = 1_000L
        private const val MAX_IMPORT_BYTES = 128 * 1024
        private const val MAX_APP_LOG_ROWS = 180
        private const val MAX_LSPOSED_ROWS = 180
        private const val APPEARANCE_PREFS = "smooth_zoom_appearance"
        private const val KEY_GRAPHICS_LEVEL = "graphics_level"
        private const val KEY_GLSL_ENABLED = "glsl_enabled"
        private const val KEY_LEGACY_FULL_GLASS = "legacy_full_glass"
    }
}

package dev.haris.smoothzoom.ui

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.WindowCompat
import androidx.webkit.WebViewAssetLoader
import dev.haris.smoothzoom.SmoothZoomApplication
import dev.haris.smoothzoom.config.AppConfig
import dev.haris.smoothzoom.hook.CameraVersionProfile
import dev.haris.smoothzoom.data.AppEventLog
import dev.haris.smoothzoom.data.ConfigRepository
import dev.haris.smoothzoom.root.RootCommandRunner
import dev.haris.smoothzoom.status.CameraProcessStatusContract
import dev.haris.smoothzoom.status.CameraProcessStatusReader
import dev.haris.smoothzoom.status.CameraProcessStatusSnapshot
import dev.haris.smoothzoom.status.CameraStatusReceiver
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Android host for the official Liquid Glass React UI.
 * The WebView is the only application UI. Configuration and privileged operations remain native.
 */
class MainActivity : ComponentActivity() {
    private lateinit var repository: ConfigRepository
    private lateinit var eventLog: AppEventLog
    private lateinit var exportConfigLauncher: ActivityResultLauncher<String>
    private lateinit var importConfigLauncher: ActivityResultLauncher<Array<String>>
    private lateinit var exportLogsLauncher: ActivityResultLauncher<String>

    private var config = AppConfig()
    private var configRevision = 0L
    private var cameraStatus = CameraProcessStatusSnapshot(
        heartbeatSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
    )
    private var cameraPackageInstalled = false
    private var cameraVersionName = ""
    private var cameraVersionCode = 0L
    private var restartBusy = false
    private var restartMessage: String? = null
    private var pendingExportConfigContent: String? = null

    private var webView: WebView? = null
    private var webPageReady = false
    private var cameraStatusReceiverRegistered = false
    @Volatile private var snapshotJsonCache = "{}"
    private val restartInFlight = AtomicBoolean(false)
    private val restartExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "SSZ-CameraRestart").apply { isDaemon = true }
    }
    private val statusHandler = Handler(Looper.getMainLooper())
    private val statusRunnable = object : Runnable {
        override fun run() {
            refreshCameraStatus()
            pushSnapshot()
            statusHandler.postDelayed(this, STATUS_REFRESH_INTERVAL_MS)
        }
    }

    private val cameraStatusReceiver = CameraStatusReceiver(onHeartbeatAccepted = {
        refreshCameraStatus()
        pushSnapshot()
    })

    private val assetLoader by lazy {
        WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, true)
        window.statusBarColor = android.graphics.Color.rgb(12, 16, 24)
        window.navigationBarColor = android.graphics.Color.rgb(12, 16, 24)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)

        repository = ConfigRepository(this)
        eventLog = AppEventLog(this)
        config = repository.load()
        publishConfig(config)
        readCameraPackageVersion()
        refreshCameraStatus()
        snapshotJsonCache = currentSnapshot().toString()

        registerDocumentLaunchers()
        createMainUi()
    }

    private fun registerDocumentLaunchers() {
        exportConfigLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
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
                    val imported = AppConfig.fromJson(JSONObject(raw))
                    config = imported
                    persistConfig(imported)
                    eventLog.add("Configuration imported: ${imported.profileName}")
                    pushSnapshot()
                }.onFailure { error ->
                    eventLog.add("Configuration import rejected: ${error.message}")
                    pushSnapshot()
                }
            }
        }
        exportLogsLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
            if (uri != null) writeDocument(uri, eventLog.read().joinToString("\n"), "App event log exported")
        }
    }

    private fun createMainUi() {
        if (!hasPackagedLiquidGlassAssets()) {
            showPackagingError()
            return
        }

        val view = WebView(this).apply {
            setBackgroundColor(android.graphics.Color.rgb(12, 16, 24))
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.allowFileAccessFromFileURLs = false
            settings.allowUniversalAccessFromFileURLs = false
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.setSupportMultipleWindows(false)
            settings.loadsImagesAutomatically = true
            settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = false
            addJavascriptInterface(NativeBridge(), JS_BRIDGE_NAME)
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) =
                    assetLoader.shouldInterceptRequest(request.url)

                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val uri = request.url
                    // Navigation stays on the packaged local UI origin. External URLs go through
                    // the explicit native openExternal bridge rather than arbitrary WebView loads.
                    return !(uri.scheme == "https" && uri.host == ASSET_HOST &&
                        uri.path.orEmpty().startsWith("/assets/liquidglass/"))
                }

                override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                    webPageReady = false
                }

                override fun onPageFinished(view: WebView, url: String?) {
                    if (url?.startsWith(LOCAL_UI_URL) == true) {
                        webPageReady = true
                        pushSnapshot()
                    }
                }
            }
        }
        webView = view
        setContentView(view)
        view.loadUrl(LOCAL_UI_URL)
    }

    private fun hasPackagedLiquidGlassAssets(): Boolean = runCatching {
        assets.open("liquidglass/index.html").use { input -> input.read() >= 0 }
        val bundledFiles = assets.list("liquidglass/assets").orEmpty()
        bundledFiles.any { it.endsWith(".js", ignoreCase = true) } &&
            bundledFiles.any { it.endsWith(".css", ignoreCase = true) }
    }.getOrDefault(false)

    private fun showPackagingError() {
        val error = TextView(this).apply {
            setTextColor(android.graphics.Color.WHITE)
            textSize = 15f
            setPadding(32, 32, 32, 32)
            text = "Liquid Glass UI assets are missing from this APK.\n\nThe Android package build must complete the web-ui bundle task before packaging. This is a packaging error, not a camera-hook error."
            setBackgroundColor(android.graphics.Color.rgb(12, 16, 24))
        }
        setContentView(error)
        Log.e(TAG, "Liquid Glass UI assets are missing; refusing to show a setup-instruction placeholder")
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
        statusHandler.removeCallbacks(statusRunnable)
        statusHandler.post(statusRunnable)
    }

    override fun onStop() {
        statusHandler.removeCallbacks(statusRunnable)
        if (cameraStatusReceiverRegistered) {
            runCatching { unregisterReceiver(cameraStatusReceiver) }
            cameraStatusReceiverRegistered = false
        }
        super.onStop()
    }

    override fun onDestroy() {
        webPageReady = false
        statusHandler.removeCallbacksAndMessages(null)
        restartExecutor.shutdownNow()
        webView?.apply {
            stopLoading()
            removeJavascriptInterface(JS_BRIDGE_NAME)
            webChromeClient = null
            destroy()
        }
        webView = null
        super.onDestroy()
    }

    private fun refreshCameraStatus() {
        cameraStatus = CameraProcessStatusReader(this).read()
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

    @Suppress("DEPRECATION")
    private fun packageVersionCode(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()

    private fun persistConfig(next: AppConfig) {
        config = next
        repository.save(next)
        publishConfig(next)
        configRevision += 1L
        pushSnapshot()
    }

    private fun publishConfig(next: AppConfig) {
        (application as? SmoothZoomApplication)?.publishConfig(next)
    }

    private fun currentSnapshot(): JSONObject {
        val camera = JSONObject().apply {
            put("heartbeatSupported", cameraStatus.heartbeatSupported)
            put("connected", cameraStatus.isConnected())
            put("healthy", cameraStatus.isHealthy())
            put("lastHeartbeatAgeMs", cameraStatus.ageMs()?.let { it } ?: JSONObject.NULL)
            put("moduleVersion", cameraStatus.moduleVersion)
            put("configBridgeReady", cameraStatus.configBridgeReady)
            put("hookInstallationCompleted", cameraStatus.hookInstallationCompleted)
            put("hooksInstalled", cameraStatus.hooksInstalled)
            put("hooksSkipped", cameraStatus.hooksSkipped)
            put("hooksTotal", cameraStatus.hooksTotal)
            put("observerSetupFailures", cameraStatus.observerSetupFailures)
            put("runtimeMode", cameraStatus.runtimeMode)
        }
        val cameraFamily = when {
            !cameraPackageInstalled -> "NOT_INSTALLED"
            cameraVersionName.startsWith("16.") -> "CAMERA_16"
            cameraVersionName.startsWith("17.") -> "CAMERA_17"
            else -> "OTHER"
        }
        return JSONObject().apply {
            put("config", config.toJson())
            put("configRevision", configRevision)
            put("camera", camera)
            put("cameraPackageInstalled", cameraPackageInstalled)
            put("cameraVersionName", cameraVersionName)
            put("cameraVersionCode", cameraVersionCode)
            put("cameraVersionFamily", cameraFamily)
            put("cameraVersionVerified", CameraVersionProfile.fromVersionName(cameraVersionName) != null)
            put("cameraRuntimeProfile", CameraVersionProfile.fromVersionName(cameraVersionName)?.runtimeMode ?: "UNSUPPORTED")
            put("profiles", JSONArray(repository.profileNames()))
            put("logs", JSONArray(eventLog.read()))
            put("restartBusy", restartBusy)
            put("restartMessage", restartMessage ?: JSONObject.NULL)
        }
    }

    private fun pushSnapshot() {
        // All snapshot construction stays on the Activity/main thread. JavaScript-interface
        // calls read only this immutable String, avoiding cross-thread access to repositories.
        val json = currentSnapshot().toString()
        snapshotJsonCache = json
        if (!webPageReady) return
        val script = "window.__smoothZoomReceiveState && window.__smoothZoomReceiveState($json);"
        webView?.post { webView?.evaluateJavascript(script, null) }
    }

    private fun writeDocument(uri: Uri, content: String, successMessage: String) {
        runCatching {
            contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(content) }
                ?: error("Cannot open selected output file")
            eventLog.add(successMessage)
        }.onFailure { error -> eventLog.add("Document write failed: ${error.message}") }
        pushSnapshot()
    }

    private fun saveProfile(name: String, sourceConfig: AppConfig) {
        val safeName = name.trim().take(40)
        if (safeName.isBlank()) return
        runCatching {
            val named = sourceConfig.copy(profileName = safeName)
            repository.saveProfile(safeName, named)
            persistConfig(named)
            eventLog.add("Profile saved: $safeName")
        }.onFailure { error -> eventLog.add("Profile save failed: ${error.message}") }
        pushSnapshot()
    }

    private fun loadProfile(name: String) {
        val loaded = repository.loadProfile(name)
        if (loaded == null) {
            eventLog.add("Profile not found: ${name.take(40)}")
        } else {
            persistConfig(loaded)
            eventLog.add("Profile loaded: ${loaded.profileName}")
        }
        pushSnapshot()
    }

    private fun restartCamera(requestId: String) {
        if (requestId.isBlank() || requestId.length > 100 || !restartInFlight.compareAndSet(false, true)) {
            resolveJsAction(requestId, false, "A camera restart is already running or the request ID is invalid.")
            return
        }
        restartBusy = true
        restartMessage = null
        eventLog.add("Samsung Camera restart requested")
        pushSnapshot()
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
                pushSnapshot()
                resolveJsAction(requestId, result.success, restartMessage.orEmpty())
            }
        }
    }

    private fun resolveJsAction(requestId: String, success: Boolean, message: String) {
        val script = "window.__smoothZoomResolveAction && window.__smoothZoomResolveAction(" +
            "${JSONObject.quote(requestId)}, $success, ${JSONObject.quote(message)});"
        webView?.post { webView?.evaluateJavascript(script, null) }
    }

    private fun openExternal(rawUrl: String) {
        val uri = runCatching { Uri.parse(rawUrl.trim()) }.getOrNull() ?: return
        if (uri.scheme !in setOf("https", "http") || uri.host.isNullOrBlank()) return
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
            .onFailure { error -> eventLog.add("External link failed: ${error.message}"); pushSnapshot() }
    }

    private inner class NativeBridge {
        @JavascriptInterface
        fun getSnapshot(): String = snapshotJsonCache

        @JavascriptInterface
        fun saveConfig(rawJson: String) {
            if (rawJson.length > MAX_CONFIG_BYTES) return
            runOnUiThread {
                runCatching { AppConfig.fromJson(JSONObject(rawJson)) }
                    .onSuccess { next -> if (next != config) persistConfig(next) }
                    .onFailure { error ->
                        eventLog.add("Configuration update rejected: ${error.message}")
                        pushSnapshot()
                    }
            }
        }

        @JavascriptInterface
        fun saveProfile(name: String, rawJson: String) {
            if (rawJson.length > MAX_CONFIG_BYTES) return
            runOnUiThread {
                runCatching { AppConfig.fromJson(JSONObject(rawJson)) }
                    .onSuccess { sourceConfig -> this@MainActivity.saveProfile(name, sourceConfig) }
                    .onFailure { error ->
                        eventLog.add("Profile save rejected: ${error.message}")
                        pushSnapshot()
                    }
            }
        }

        @JavascriptInterface
        fun loadProfile(name: String) = runOnUiThread { this@MainActivity.loadProfile(name.take(40)) }

        @JavascriptInterface
        fun refreshLogs() = runOnUiThread { pushSnapshot() }

        @JavascriptInterface
        fun clearLogs() = runOnUiThread {
            eventLog.clear()
            eventLog.add("App event log cleared")
            pushSnapshot()
        }

        @JavascriptInterface
        fun exportConfig(rawJson: String) {
            if (rawJson.length > MAX_CONFIG_BYTES) return
            runOnUiThread {
                runCatching { AppConfig.fromJson(JSONObject(rawJson)).toJson().toString(2) }
                    .onSuccess { content ->
                        pendingExportConfigContent = content
                        exportConfigLauncher.launch("SamsungSmoothZoom-${config.profileName}.json")
                    }
                    .onFailure { error ->
                        eventLog.add("Configuration export rejected: ${error.message}")
                        pushSnapshot()
                    }
            }
        }

        @JavascriptInterface
        fun importConfig() = runOnUiThread {
            importConfigLauncher.launch(arrayOf("application/json", "text/json", "text/plain"))
        }

        @JavascriptInterface
        fun exportLogs() = runOnUiThread {
            exportLogsLauncher.launch("SamsungSmoothZoom-app-log.txt")
        }

        @JavascriptInterface
        fun restartCamera(requestId: String) = runOnUiThread { this@MainActivity.restartCamera(requestId) }

        @JavascriptInterface
        fun openExternal(url: String) = runOnUiThread { this@MainActivity.openExternal(url) }
    }

    companion object {
        private const val TAG = "SamsungSmoothZoom"
        private const val JS_BRIDGE_NAME = "SmoothZoomNative"
        private const val ASSET_HOST = "appassets.androidplatform.net"
        private const val LOCAL_UI_URL = "https://$ASSET_HOST/assets/liquidglass/index.html"
        private const val STATUS_REFRESH_INTERVAL_MS = 1_000L
        private const val MAX_CONFIG_BYTES = 64 * 1024
        private const val MAX_IMPORT_BYTES = 128 * 1024
    }
}

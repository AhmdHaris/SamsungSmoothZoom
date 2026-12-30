package dev.haris.smoothzoom.hook

import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.os.Looper
import dev.haris.smoothzoom.config.AppConfig
import dev.haris.smoothzoom.config.Camera17ZoomProfile
import dev.haris.smoothzoom.engine.Camera17ZoomLevelSchedule
import dev.haris.smoothzoom.engine.UniversalCubicZoomEngine
import dev.haris.smoothzoom.log.TraceLog
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Method
import java.util.ArrayDeque
import java.util.ArrayList
import java.util.IdentityHashMap
import java.util.LinkedHashMap
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * Universal Cubic Bézier engine using the Camera 17.0.00.43 zoom path as its Samsung reference.
 * Camera 16.x and Camera 17.x (except 17.5.x) all attempt this guarded reference adapter in the
 * shared TESTING lane. Family classification never bypasses the runtime DEX contract.
 *
 * V5 corrects the V4 lookup assumption. ZoomView.H2 first builds a range-derived fallback list by
 * calling w9.c.a(...), then performs LinkedHashMap.getOrDefault(exactFromToKey, rangeList). A
 * replacement made only to w9.c.a's output is therefore not guaranteed to be consumed. V5
 * temporarily overrides the exact map key instead:
 *
 *  - If exactFromToKey already exists, replace its value before H2 proceeds (the key-set is not
 *    changed, so Samsung's range-selection iteration is preserved).
 *  - If it does not exist, wait until the nested w9.c.a call returns. At that point H2 has already
 *    completed range-key selection, so install the exact key before H2 executes getOrDefault.
 *  - H2 retains the selected ArrayList in v9.m; restore the LinkedHashMap entry as soon as H2
 *    returns. The Runnable keeps the ArrayList reference, so the temporary map mutation ends
 *    before asynchronous sample execution.
 *
 * The original Samsung method always executes exactly once. If any runtime contract, thread,
 * config, or math check fails, the adapter leaves Samsung's original route untouched.
 */
internal object Camera17CubicCurveHook {
    private const val ZOOM_VIEW = "com.sec.android.app.camera.layer.keyscreen.zoom.ZoomView"
    private const val CURVE_DATA = "w9.c"
    private const val SAMPLE = "l8.w"
    private const val ANIMATION_HELPER = "da.a"
    private const val SAMPLE_RUNNER = "v9.m"
    private const val TAG = "CAMERA17_CUBIC"
    private const val MAX_TRACKED_RUNNERS = 24

    private val transitionIds = AtomicLong(0)

    private data class Context(
        val transitionId: Long,
        val zoomView: Any,
        val curveData: Any,
        val curveMap: LinkedHashMap<String, Any?>,
        val fromLevel: Int,
        val toLevel: Int,
        val category: String,
        val lensSelectionCommand: String?,
        val lensSelectionAgeMs: Long?,
        val config: AppConfig?,
        val exactKey: String,
        val mainThread: Boolean,
        val forceEnabledForTesting: Boolean,
        var replacementList: ArrayList<Any>? = null,
        var quantizedSamples: List<Camera17ZoomLevelSchedule.QuantizedSample>? = null,
        var mapOverride: TemporaryLinkedHashMapOverride<String, Any?>? = null,
        var mapOverridePrepared: Boolean = false,
        var mapOverrideDeferred: Boolean = false,
        var mapRestoreResult: String = "not_installed",
        var selectedRangeKey: String? = null,
        var fallbackAnimatorApplied: Boolean = false,
        var fallbackAnimatorStarted: Boolean = false,
        var gateReason: String? = null
    )

    private data class RunnerSchedule(
        val transitionId: Long,
        val zoomView: Any,
        val expectedGeneration: Long?,
        val fromLevel: Int,
        val toLevel: Int,
        val samples: List<Camera17ZoomLevelSchedule.QuantizedSample>
    )

    private data class RunnerObservation(
        val schedule: RunnerSchedule,
        val index: Int,
        val zoomLevel: Int,
        val ratio: Float,
        val delayMs: Int,
        val eligible: Boolean,
        val reason: String?
    )

    private val contextStack = ThreadLocal.withInitial { ArrayDeque<Context>() }
    private val runnerRegistryLock = Any()
    private val runnerRegistry = IdentityHashMap<ArrayList<Any>, RunnerSchedule>()
    private val runnerRegistryOrder = ArrayDeque<ArrayList<Any>>()

    fun install(
        module: XposedModule,
        classLoader: ClassLoader,
        targetVersionName: String = CameraVersionProfile.CAMERA_17.versionName,
        adapterMode: String = "VERIFIED_CAMERA17"
    ): HookInstallationSummary {
        val viewClass: Class<*>
        val curveClass: Class<*>
        val sampleClass: Class<*>
        val runnerClass: Class<*>
        val transitionMethod: Method
        val buildMethod: Method
        val fallbackInterpolatorMethod: Method
        val runnerMethod: Method
        val x2Method: Method
        var runtimeContractValidated = false
        // The Camera 16/17 family test lane is explicitly user-authorized to attempt Cubic.
        // Activation is independent from the saved opt-in, which remains untouched.
        val forceEnabledForTesting = adapterMode == "UNIVERSAL_CUBIC_TESTING"
        try {
            viewClass = Class.forName(ZOOM_VIEW, false, classLoader)
            curveClass = Class.forName(CURVE_DATA, false, classLoader)
            sampleClass = Class.forName(SAMPLE, false, classLoader)
            runnerClass = Class.forName(SAMPLE_RUNNER, false, classLoader)
            verifyRuntimeContract(viewClass, curveClass, sampleClass, runnerClass, classLoader)
            runtimeContractValidated = true

            transitionMethod = viewClass.getDeclaredMethod(
                "H2", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType
            ).apply { isAccessible = true }
            x2Method = viewClass.getDeclaredMethod("x2").apply { isAccessible = true }
            buildMethod = curveClass.getDeclaredMethod(
                "a", ArrayList::class.java, String::class.java,
                Int::class.javaPrimitiveType, Int::class.javaPrimitiveType
            ).apply { isAccessible = true }
            val animationHelper = Class.forName(ANIMATION_HELPER, false, classLoader)
            fallbackInterpolatorMethod = animationHelper.getDeclaredMethod(
                "g", Float::class.javaPrimitiveType, Float::class.javaPrimitiveType,
                Float::class.javaPrimitiveType, Float::class.javaPrimitiveType, ValueAnimator::class.java
            ).apply { isAccessible = true }
            runnerMethod = runnerClass.getDeclaredMethod("run").apply { isAccessible = true }
            require(runnerMethod.returnType == Void.TYPE)
            require(Runnable::class.java.isAssignableFrom(runnerClass))
        } catch (error: Throwable) {
            TraceLog.e(
                TAG,
                "contract_rejected targetVersion=$targetVersionName referenceMapping=${CameraVersionProfile.CAMERA_17.versionName} " +
                    "adapterMode=$adapterMode autoEnabledForTesting=$forceEnabledForTesting " +
                    "reason=${error.javaClass.simpleName}:${error.message} fail_open=true native_curve_untouched=true",
                error
            )
            return HookInstallationSummary(0, 4, 4, 4)
        }

        var installed = 0
        var skipped = 0
        var failures = 0

        // H2 establishes the transition context. Existing exact keys can be overridden here
        // without changing LinkedHashMap.keySet() iteration order.
        try {
            module.hook(transitionMethod)
                .setPriority(XposedInterface.PRIORITY_LOWEST)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val args = chain.args
                    val from = (args.getOrNull(0) as? Number)?.toInt()
                    val to = (args.getOrNull(1) as? Number)?.toInt()
                    val context = if (from != null && to != null) {
                        buildContext(chain.thisObject, from, to, forceEnabledForTesting)
                    } else null
                    if (context != null) contextStack.get().addLast(context)

                    var completed = false
                    try {
                        if (context != null) prepareSchedule(context, x2Method, sampleClass)
                        val result = chain.proceed()
                        completed = true
                        result
                    } finally {
                        if (context != null) {
                            restoreMapOverride(context)
                            if (completed && context.fallbackAnimatorApplied) {
                                val animator = readField(context.zoomView, "w") as? ValueAnimator
                                context.fallbackAnimatorStarted = animator?.isStarted == true
                                TraceLog.i(TAG, "fallback_animator_start_observed id=${context.transitionId} " +
                                    "started=${context.fallbackAnimatorStarted} sameZoomViewField=${animator != null}")
                            }
                            if (!completed || context.fallbackAnimatorApplied || !context.mapOverridePrepared) {
                                context.replacementList?.let(::removeRunnerSchedule)
                            }
                            if (completed && isEngineEnabled(context) &&
                                context.replacementList != null && !context.mapOverridePrepared &&
                                !context.fallbackAnimatorApplied && context.gateReason == null) {
                                context.gateReason = "sample_path_not_intercepted_and_fallback_not_applied"
                            }
                            TraceLog.i(TAG, "transition_summary id=${context.transitionId} " +
                                "from=${context.fromLevel} to=${context.toLevel} category=${context.category} " +
                                "lensSelectCommand=${context.lensSelectionCommand ?: "none"} " +
                                "lensSelectAgeMs=${context.lensSelectionAgeMs ?: -1L} " +
                                "profileKind=${profileKind(context)} " +
                                "enabled=${isEngineEnabled(context)} savedEnabled=${context.config?.camera17?.enabled ?: false} " +
                                "forcedTestEnable=${context.forceEnabledForTesting} " +
                                "mapOverride=${context.mapOverridePrepared} " +
                                "deferred=${context.mapOverrideDeferred} " +
                                "selectedRangeKey=${context.selectedRangeKey ?: "none"} " +
                                "mapRestore=${context.mapRestoreResult} " +
                                "fallbackAnimatorApplied=${context.fallbackAnimatorApplied} " +
                                "fallbackAnimatorStarted=${context.fallbackAnimatorStarted} " +
                                "runnerConfirmation=${if (context.mapOverridePrepared && !context.fallbackAnimatorApplied && completed) "pending" else if (context.fallbackAnimatorApplied) "fallback" else "not_selected"} " +
                                "gate=${context.gateReason ?: "none"}")
                            val stack = contextStack.get()
                            if (stack.isNotEmpty()) stack.removeLast()
                            if (stack.isEmpty()) contextStack.remove()
                        }
                    }
                }
            installed++
            TraceLog.i(TAG, "target_registered id=zoom_view_transition_exact_key method=${transitionMethod.declaringClass.name}#${transitionMethod.name}")
        } catch (error: Throwable) {
            skipped++
            failures++
            TraceLog.e(TAG, "target_failed id=zoom_view_transition_exact_key reason=${error.javaClass.simpleName}:${error.message}", error)
        }

        // This method is called after Samsung has selected a covering range profile and built its
        // auxiliary list, but before H2 executes map.getOrDefault(exactKey, rangeList).
        try {
            module.hook(buildMethod)
                .setPriority(XposedInterface.PRIORITY_LOWEST)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val result = chain.proceed()
                    runCatching {
                        val context = contextStack.get().lastOrNull() ?: return@runCatching
                        if (chain.thisObject !== context.curveData) return@runCatching
                        val args = chain.args
                        val key = args.getOrNull(1) as? String ?: return@runCatching
                        val from = (args.getOrNull(2) as? Number)?.toInt() ?: return@runCatching
                        val to = (args.getOrNull(3) as? Number)?.toInt() ?: return@runCatching
                        if (from != context.fromLevel || to != context.toLevel) {
                            TraceLog.w(TAG, "range_builder_ignored id=${context.transitionId} reason=transition_argument_mismatch key=$key from=$from to=$to")
                            return@runCatching
                        }
                        if (!Camera17RangeKey.covers(key, from, to)) {
                            TraceLog.w(TAG, "range_builder_ignored id=${context.transitionId} reason=selected_key_not_covering_transition key=$key from=$from to=$to")
                            return@runCatching
                        }
                        context.selectedRangeKey = key
                        if (context.replacementList == null || context.mapOverridePrepared) return@runCatching
                        installExactOverride(context, "after_range_selection")
                    }.onFailure {
                        TraceLog.w(TAG, "range_builder_post_process_failed reason=${it.javaClass.simpleName}:${it.message} fail_open=true")
                    }
                    result
                }
            installed++
            TraceLog.i(TAG, "target_registered id=zoom_curve_range_resolution method=${buildMethod.declaringClass.name}#${buildMethod.name}")
        } catch (error: Throwable) {
            skipped++
            failures++
            TraceLog.e(TAG, "target_failed id=zoom_curve_range_resolution reason=${error.javaClass.simpleName}:${error.message}", error)
        }

        // ValueAnimator fallback. Samsung's native helper runs first; only H2's exact ZoomView.w
        // animator is modified, keeping duration and all unrelated UI animators unchanged.
        try {
            module.hook(fallbackInterpolatorMethod)
                .setPriority(XposedInterface.PRIORITY_LOWEST)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val result = chain.proceed()
                    runCatching {
                        val context = contextStack.get().lastOrNull() ?: return@runCatching
                        val config = context.config ?: return@runCatching
                        val lensSwitchProfile = isLensSwitchProfile(context, config)
                        if ((context.category == "FOV" && !lensSwitchProfile) || context.category == "unknown") return@runCatching
                        if (!context.mainThread) {
                            TraceLog.i(TAG, "fallback_skipped id=${context.transitionId} reason=not_main_thread")
                            return@runCatching
                        }
                        if (context.fromLevel <= 0 || context.toLevel <= 0 || context.fromLevel == context.toLevel) return@runCatching
                        if (!isEngineEnabled(context)) return@runCatching
                        val animator = chain.args.getOrNull(4) as? ValueAnimator ?: return@runCatching
                        if (readField(context.zoomView, "w") !== animator) {
                            TraceLog.i(TAG, "fallback_skipped id=${context.transitionId} reason=animator_identity_mismatch")
                            return@runCatching
                        }
                        val profile = selectProfile(context, config)
                        val points = profile.bezier
                        val start = context.fromLevel / 1000f
                        val end = context.toLevel / 1000f
                        val mapper = UniversalCubicZoomEngine.createLinearRatioMapper(start, end, points)
                        animator.interpolator = TimeInterpolator { input -> mapper(input) }
                        context.fallbackAnimatorApplied = true
                        context.replacementList?.let(::removeRunnerSchedule)
                        TraceLog.i(TAG, "fallback_interpolator=applied id=${context.transitionId} from=${context.fromLevel} to=${context.toLevel} " +
                            "profileKind=${profileKind(context)} space=log_ratio durationMutation=false samsungSetsDurationAfterInterpolator=true " +
                            "bezier=${fmt(points.x1)},${fmt(points.y1)},${fmt(points.x2)},${fmt(points.y2)}")
                    }.onFailure {
                        TraceLog.w(TAG, "fallback_interpolator_failed reason=${it.javaClass.simpleName}:${it.message} fail_open=true")
                    }
                    result
                }
            installed++
            TraceLog.i(TAG, "target_registered id=zoom_fallback_interpolator method=${fallbackInterpolatorMethod.declaringClass.name}#${fallbackInterpolatorMethod.name}")
        } catch (error: Throwable) {
            skipped++
            failures++
            TraceLog.e(TAG, "target_failed id=zoom_fallback_interpolator reason=${error.javaClass.simpleName}:${error.message}", error)
        }

        // Read-only proof that the exact injected ArrayList reaches Camera 17's asynchronous runner.
        try {
            module.hook(runnerMethod)
                .setPriority(XposedInterface.PRIORITY_LOWEST)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val observation = runCatching { observeRunner(chain.thisObject, sampleClass) }.getOrNull()
                    val result = chain.proceed()
                    if (observation != null) finishRunnerObservation(observation)
                    result
                }
            installed++
            TraceLog.i(TAG, "target_registered id=zoom_sample_runner_observer method=${runnerMethod.declaringClass.name}#${runnerMethod.name}")
        } catch (error: Throwable) {
            skipped++
            failures++
            TraceLog.e(TAG, "target_failed id=zoom_sample_runner_observer reason=${error.javaClass.simpleName}:${error.message}", error)
        }

        TraceLog.i(TAG, "install_complete installed=$installed skipped=$skipped total=4 failures=$failures " +
            "targetVersion=$targetVersionName referenceMapping=${CameraVersionProfile.CAMERA_17.versionName} " +
            "adapterMode=$adapterMode autoEnabledForTesting=$forceEnabledForTesting " +
            "universalMath=true runnerObserver=true contractValidated=$runtimeContractValidated " +
            "hooksInstalled=$installed failOpen=true")
        return HookInstallationSummary(installed, skipped, 4, failures)
    }

    private fun verifyRuntimeContract(
        view: Class<*>,
        curve: Class<*>,
        sample: Class<*>,
        runner: Class<*>,
        loader: ClassLoader
    ) {
        require(view.getDeclaredMethod("H2", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType).returnType == Void.TYPE)
        require(curve.getField("a").type == LinkedHashMap::class.java)
        require(curve.getDeclaredMethod("a", ArrayList::class.java, String::class.java,
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType).returnType == Void.TYPE)
        require(sample.getConstructor(Float::class.javaPrimitiveType, Int::class.javaPrimitiveType) != null)
        require(sample.getField("a").type == Float::class.javaPrimitiveType)
        require(sample.getField("b").type == Int::class.javaPrimitiveType)
        require(view.getDeclaredMethod("x2").returnType == Boolean::class.javaPrimitiveType)
        require(view.getDeclaredField("f").type.isEnum)
        require(view.getDeclaredField("k").type == curve)
        require(view.getDeclaredField("w").type == ValueAnimator::class.java)
        require(view.getDeclaredField("l").type == Int::class.javaPrimitiveType)
        require(view.getDeclaredField("p").type == Boolean::class.javaPrimitiveType)

        require(runner.getDeclaredConstructor(
            view, Long::class.javaPrimitiveType, ArrayList::class.java, Int::class.javaPrimitiveType
        ) != null)
        require(runner.getDeclaredField("a").type == view)
        require(runner.getDeclaredField("b").type == Long::class.javaPrimitiveType)
        require(runner.getDeclaredField("c").type == ArrayList::class.java)
        require(runner.getDeclaredField("d").type == Int::class.javaPrimitiveType)
        require(runner.getDeclaredMethod("run").returnType == Void.TYPE)

        val makerCapability = Class.forName("u8.e", false, loader)
        require(makerCapability.getDeclaredMethod("z").returnType == Boolean::class.javaPrimitiveType)
    }

    private fun isEngineEnabled(context: Context): Boolean =
        context.forceEnabledForTesting || context.config?.camera17?.enabled == true

    private fun selectedProfile(context: Context, config: AppConfig): Camera17CurveProfileSelector.Selection =
        Camera17CurveProfileSelector.select(
            fromLevel = context.fromLevel,
            toLevel = context.toLevel,
            lensSelectionCommand = context.lensSelectionCommand,
            config = config
        )

    private fun isLensSwitchProfile(context: Context, config: AppConfig): Boolean =
        selectedProfile(context, config).kind == Camera17CurveProfileSelector.KIND_LENS_SWITCH

    private fun selectProfile(context: Context, config: AppConfig): Camera17ZoomProfile =
        selectedProfile(context, config).profile

    private fun profileKind(context: Context): String =
        context.config?.let { selectedProfile(context, it).kind } ?: "config_unavailable"

    private fun buildContext(
        view: Any?,
        from: Int,
        to: Int,
        forceEnabledForTesting: Boolean
    ): Context? {
        if (view == null) return null
        return runCatching {
            val category = (readField(view, "f") as? Enum<*>)?.name ?: "unknown"
            val curveData = readField(view, "k") ?: error("ZoomView.k unavailable")
            val rawMap = readField(curveData, "a") as? LinkedHashMap<*, *> ?: error("w9.c.a is not LinkedHashMap")
            @Suppress("UNCHECKED_CAST")
            val curveMap = rawMap as LinkedHashMap<String, Any?>
            Context(
                transitionId = transitionIds.incrementAndGet(),
                zoomView = view,
                curveData = curveData,
                curveMap = curveMap,
                fromLevel = from,
                toLevel = to,
                category = category,
                lensSelectionCommand = Camera17LensSelectionObserver.currentCommandId(),
                lensSelectionAgeMs = Camera17LensSelectionObserver.currentAgeMs(),
                config = RemoteZoomConfigReader.currentSnapshot()?.config,
                exactKey = "${from}_${to}",
                mainThread = Looper.myLooper() === Looper.getMainLooper(),
                forceEnabledForTesting = forceEnabledForTesting
            )
        }.getOrElse {
            TraceLog.w(TAG, "context_unavailable reason=${it.javaClass.simpleName}:${it.message} fail_open=true")
            null
        }
    }

    private fun prepareSchedule(context: Context, x2Method: Method, sampleClass: Class<*>) {
        val activeConfig = context.config
        if (activeConfig != null) {
            TraceLog.i(TAG, "config_snapshot id=${context.transitionId} enabled=${isEngineEnabled(context)} " +
                "savedEnabled=${activeConfig.camera17.enabled} forcedTestEnable=${context.forceEnabledForTesting} " +
                "sampleIntervalMs=${activeConfig.camera17.sampleIntervalMs} " +
                "zoomInDurationMs=${activeConfig.camera17.zoomIn.durationMs} zoomInCurve=${activeConfig.camera17.zoomIn.curve.name} " +
                "zoomInBezier=${fmt(activeConfig.camera17.zoomIn.bezier.x1)},${fmt(activeConfig.camera17.zoomIn.bezier.y1)},${fmt(activeConfig.camera17.zoomIn.bezier.x2)},${fmt(activeConfig.camera17.zoomIn.bezier.y2)} " +
                "zoomOutDurationMs=${activeConfig.camera17.zoomOut.durationMs} zoomOutCurve=${activeConfig.camera17.zoomOut.curve.name} " +
                "zoomOutBezier=${fmt(activeConfig.camera17.zoomOut.bezier.x1)},${fmt(activeConfig.camera17.zoomOut.bezier.y1)},${fmt(activeConfig.camera17.zoomOut.bezier.x2)},${fmt(activeConfig.camera17.zoomOut.bezier.y2)} " +
                "lensTransitionCurveEnabled=${activeConfig.camera17.lensTransitionCurveEnabled} " +
                "lensSwitchDurationMs=${activeConfig.lensSwitchDurationMs} lensSwitchCurve=${activeConfig.lensSwitchCurve.name} " +
                "lensSwitchBezier=${fmt(activeConfig.lensX1)},${fmt(activeConfig.lensY1)},${fmt(activeConfig.lensX2)},${fmt(activeConfig.lensY2)}")
        }
        if (activeConfig == null) {
            context.gateReason = "config_unavailable"
        } else if (!isEngineEnabled(context)) {
            context.gateReason = "camera17_engine_disabled"
        } else if (context.category == "FOV") {
            context.gateReason = "fov_category"
        } else if (context.category == "unknown") {
            context.gateReason = "category_unavailable"
        } else if (context.fromLevel <= 0 || context.toLevel <= 0 || context.fromLevel == context.toLevel) {
            context.gateReason = "invalid_zoom_range"
        } else if (!context.mainThread) {
            context.gateReason = "not_main_thread"
        }
        if (context.gateReason != null) {
            TraceLog.i(TAG, "transition_gate id=${context.transitionId} reason=${context.gateReason} from=${context.fromLevel} to=${context.toLevel} mainThread=${context.mainThread}")
            return
        }

        val samplePathEligible = runCatching { x2Method.invoke(context.zoomView) as? Boolean }.getOrNull()
        if (samplePathEligible != true) {
            context.gateReason = "zoomview_sample_gate_false_or_unknown"
            TraceLog.i(TAG, "transition_gate id=${context.transitionId} reason=${context.gateReason} from=${context.fromLevel} to=${context.toLevel}")
            return
        }

        val profile = selectProfile(context, activeConfig!!)
        val generated = runCatching {
            UniversalCubicZoomEngine.generate(
                context.fromLevel / 1000f,
                context.toLevel / 1000f,
                profile.durationMs,
                profile.bezier,
                activeConfig.camera17.sampleIntervalMs
            )
        }.getOrElse {
            context.gateReason = "math_rejected:${it.message}"
            TraceLog.w(TAG, "schedule_generation_failed id=${context.transitionId} reason=${it.javaClass.simpleName}:${it.message} fail_open=true")
            return
        }
        val quantized = runCatching {
            Camera17ZoomLevelSchedule.quantize(generated, context.fromLevel, context.toLevel)
        }.getOrElse {
            context.gateReason = "zoom_level_quantization_rejected:${it.message}"
            TraceLog.w(TAG, "schedule_quantization_failed id=${context.transitionId} reason=${it.javaClass.simpleName}:${it.message} fail_open=true")
            return
        }
        val replacement = buildSampleObjects(sampleClass, quantized)
        if (replacement == null) {
            context.gateReason = "sample_object_construction_failed"
            return
        }
        context.replacementList = replacement
        context.quantizedSamples = quantized
        TraceLog.i(TAG, "schedule_generated id=${context.transitionId} from=${context.fromLevel} to=${context.toLevel} " +
            "samples=${quantized.size} durationMs=${profile.durationMs} intervalMs=${activeConfig.camera17.sampleIntervalMs} " +
            "profile=${profile.curve} profileKind=${profileKind(context)} lensSelectCommand=${context.lensSelectionCommand ?: "none"} " +
            "lensSelectAgeMs=${context.lensSelectionAgeMs ?: -1L} " +
            "space=log_ratio exactKey=${context.exactKey} " +
            "bezier=${fmt(profile.bezier.x1)},${fmt(profile.bezier.y1)},${fmt(profile.bezier.x2)},${fmt(profile.bezier.y2)}")

        val exactKeyExists = synchronized(context.curveMap) { context.curveMap.containsKey(context.exactKey) }
        if (exactKeyExists) {
            installExactOverride(context, "before_h2_exact_lookup")
        } else {
            context.mapOverrideDeferred = true
            TraceLog.i(TAG, "exact_key_absent id=${context.transitionId} key=${context.exactKey} action=defer_until_range_selection_completes")
        }
    }

    private fun installExactOverride(context: Context, phase: String) {
        val replacement = context.replacementList ?: return
        if (context.mapOverridePrepared) return
        val override = TemporaryLinkedHashMapOverride(context.curveMap, context.exactKey, replacement)
        val installed = runCatching { override.install() }.getOrElse {
            TraceLog.w(TAG, "map_override_failed id=${context.transitionId} phase=$phase reason=${it.javaClass.simpleName}:${it.message} fail_open=true")
            false
        }
        if (!installed) return
        context.mapOverride = override
        context.mapOverridePrepared = true
        registerRunnerSchedule(context, replacement)
        TraceLog.i(TAG, "sample_map_override=installed id=${context.transitionId} key=${context.exactKey} " +
            "phase=$phase replacedExisting=${override.replacedExistingEntry} samples=${replacement.size} " +
            "runnerExpected=true restoreAfterH2=true")
    }

    private fun restoreMapOverride(context: Context) {
        val override = context.mapOverride ?: return
        val restore = runCatching { override.restore() }.getOrElse {
            TraceLog.e(TAG, "map_override_restore_failed id=${context.transitionId} reason=${it.javaClass.simpleName}:${it.message}", it)
            TemporaryLinkedHashMapOverride.RestoreResult.CONFLICT
        }
        context.mapRestoreResult = restore.name.lowercase(Locale.US)
        context.mapOverride = null
        if (restore != TemporaryLinkedHashMapOverride.RestoreResult.RESTORED) {
            TraceLog.w(TAG, "map_override_restore_status id=${context.transitionId} status=$restore key=${context.exactKey}")
        } else {
            TraceLog.i(TAG, "sample_map_override=restored id=${context.transitionId} key=${context.exactKey} before_async_runner=true")
        }
    }

    private fun buildSampleObjects(
        sampleClass: Class<*>,
        samples: List<Camera17ZoomLevelSchedule.QuantizedSample>
    ): ArrayList<Any>? {
        val constructor = runCatching {
            sampleClass.getConstructor(Float::class.javaPrimitiveType, Int::class.javaPrimitiveType)
        }.getOrNull() ?: return null
        val ratioField = runCatching { sampleClass.getField("a") }.getOrNull() ?: return null
        val delayField = runCatching { sampleClass.getField("b") }.getOrNull() ?: return null
        val result = ArrayList<Any>(samples.size)
        return runCatching {
            samples.forEach { sample ->
                val instance = constructor.newInstance(sample.zoomRatio, sample.delayToNextMs)
                require(ratioField.getFloat(instance) == sample.zoomRatio)
                require(delayField.getInt(instance) == sample.delayToNextMs)
                require((ratioField.getFloat(instance) * 1000f).toInt() == sample.zoomLevel)
                result += instance
            }
            require(result.size == samples.size && result.size >= 2)
            result
        }.getOrNull()
    }



    private fun registerRunnerSchedule(context: Context, samples: ArrayList<Any>) {
        val generation = (readField(context.zoomView, "l") as? Number)?.toLong()?.plus(1L)
        val trace = RunnerSchedule(
            transitionId = context.transitionId,
            zoomView = context.zoomView,
            expectedGeneration = generation,
            fromLevel = context.fromLevel,
            toLevel = context.toLevel,
            samples = context.quantizedSamples.orEmpty()
        )
        synchronized(runnerRegistryLock) {
            runnerRegistry[samples] = trace
            runnerRegistryOrder.removeIf { it === samples }
            runnerRegistryOrder.addLast(samples)
            while (runnerRegistryOrder.size > MAX_TRACKED_RUNNERS) {
                val oldest = runnerRegistryOrder.removeFirst()
                runnerRegistry.remove(oldest)
            }
        }
    }

    private fun removeRunnerSchedule(samples: ArrayList<Any>) {
        synchronized(runnerRegistryLock) {
            runnerRegistry.remove(samples)
            runnerRegistryOrder.removeIf { it === samples }
        }
    }

    private fun findRunnerSchedule(samples: ArrayList<Any>): RunnerSchedule? =
        synchronized(runnerRegistryLock) { runnerRegistry[samples] }

    private fun observeRunner(runner: Any?, sampleClass: Class<*>): RunnerObservation? {
        if (runner == null) return null
        val samples = readField(runner, "c") as? ArrayList<Any> ?: return null
        val schedule = findRunnerSchedule(samples) ?: return null
        val index = (readField(runner, "d") as? Number)?.toInt() ?: return null
        val owner = readField(runner, "a") ?: return null
        if (owner !== schedule.zoomView) return RunnerObservation(schedule, index, 0, 0f, 0, false, "zoom_view_identity_mismatch")
        val generation = (readField(runner, "b") as? Number)?.toLong()
        val currentGeneration = (readField(owner, "l") as? Number)?.toLong()
        if (generation == null || currentGeneration == null || generation != currentGeneration ||
            (schedule.expectedGeneration != null && generation != schedule.expectedGeneration)) {
            return RunnerObservation(schedule, index, 0, 0f, 0, false, "stale_transition_generation")
        }
        val active = readField(owner, "p") as? Boolean ?: false
        if (!active) return RunnerObservation(schedule, index, 0, 0f, 0, false, "zoom_transition_inactive")
        val sample = samples.getOrNull(index) ?: return RunnerObservation(schedule, index, 0, 0f, 0, false, "sample_index_out_of_range")
        if (sample.javaClass != sampleClass) return RunnerObservation(schedule, index, 0, 0f, 0, false, "sample_class_mismatch")
        val ratio = (readField(sample, "a") as? Number)?.toFloat() ?: return null
        val delay = (readField(sample, "b") as? Number)?.toInt() ?: return null
        val level = (ratio * 1000f).toInt()
        return RunnerObservation(schedule, index, level, ratio, delay, true, null)
    }

    private fun finishRunnerObservation(observation: RunnerObservation) {
        val trace = observation.schedule
        if (!observation.eligible) {
            TraceLog.w(TAG, "runner_sample_suppressed id=${trace.transitionId} index=${observation.index} " +
                "reason=${observation.reason} expectedGeneration=${trace.expectedGeneration}")
            runnerRegistryKeyFor(trace)?.let(::removeRunnerSchedule)
            return
        }
        TraceLog.i(TAG, "runner_sample_dispatched id=${trace.transitionId} index=${observation.index}/${trace.samples.lastIndex} " +
            "zoomLevel=${observation.zoomLevel} ratio=${fmt(observation.ratio)} delayMs=${observation.delayMs} " +
            "from=${trace.fromLevel} to=${trace.toLevel} source=custom_exact_key_list")
        if (observation.delayMs == 0 || observation.index >= trace.samples.lastIndex) {
            TraceLog.i(TAG, "runner_sequence_completed id=${trace.transitionId} totalSamples=${trace.samples.size} " +
                "from=${trace.fromLevel} to=${trace.toLevel} terminalZoomLevel=${observation.zoomLevel}")
            runnerRegistryKeyFor(trace)?.let(::removeRunnerSchedule)
        }
    }

    private fun runnerRegistryKeyFor(schedule: RunnerSchedule): ArrayList<Any>? = synchronized(runnerRegistryLock) {
        runnerRegistry.entries.firstOrNull { it.value === schedule }?.key
    }



    private fun readField(receiver: Any?, name: String): Any? {
        if (receiver == null) return null
        var type: Class<*>? = receiver.javaClass
        while (type != null) {
            val current = type
            val field = runCatching { current.getDeclaredField(name) }.getOrNull()
            if (field != null) return runCatching { field.isAccessible = true; field.get(receiver) }.getOrNull()
            type = current.superclass
        }
        return null
    }

    private fun fmt(value: Float) = String.format(Locale.US, "%.4f", value)
}

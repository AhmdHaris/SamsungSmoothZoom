package dev.haris.smoothzoom.hook

import android.graphics.Rect
import android.hardware.camera2.CaptureRequest
import dev.haris.smoothzoom.log.TraceLog
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicLong

/**
 * Read-only observer for the exact Samsung Camera 17.0.00.43 DEX supplied for this task.
 *
 * No arguments or return values are changed. Every interceptor calls chain.proceed() exactly
 * once and returns the original result. These obfuscated class/method names must not be reused
 * for another Camera 17 build without re-checking its DEX.
 */
internal object Camera17ZoomObserver {
    private const val ZOOM_CONTROLLER = "p8.n1"
    private const val ZOOM_APPLY_CALLBACK = "p8.l1"
    private const val MAKER_SETTINGS = "u8.p"
    private const val COMMON_ENGINE = "p8.e0"
    private const val SETTING_ENUM = "l9.f0"
    private const val CAMERA_TARGET_ENUM = "l9.x"

    private const val KEY_ZOOM_RATIO = "samsung.android.scaler.zoomRatio"
    private const val KEY_ZOOM_JUMP_TARGET = "samsung.android.control.zoomJumpTargetRatio"
    private const val KEY_CROP_REGION = "android.scaler.cropRegion"

    private val eventSequence = AtomicLong(0L)

    private data class Target(
        val id: String,
        val owner: String,
        val methodName: String,
        val parameterTypeNames: List<String>
    )

    fun install(
        module: XposedModule,
        classLoader: ClassLoader,
        targetVersionName: String = CameraVersionProfile.CAMERA_17.versionName
    ): HookInstallationSummary {
        val targets = buildTargets()
        var installed = 0
        var skipped = 0
        var failures = 0

        TraceLog.i(
            "CAMERA17_OBSERVER",
            "install_begin targetVersion=$targetVersionName referenceMapping=${CameraVersionProfile.CAMERA_17.versionName} " +
                "targets=${targets.size} mode=READ_ONLY classLoader=${classLoader.javaClass.name}"
        )

        targets.forEach { target ->
            try {
                val owner = Class.forName(target.owner, false, classLoader)
                val parameterTypes = target.parameterTypeNames.map { resolveType(it, classLoader) }.toTypedArray()
                val method = owner.getDeclaredMethod(target.methodName, *parameterTypes)
                register(module, target, method)
                installed++
            } catch (missing: ClassNotFoundException) {
                skipped++
                failures++
                TraceLog.w("CAMERA17_OBSERVER", "target_missing id=${target.id} class=${target.owner}")
            } catch (missing: NoSuchMethodException) {
                skipped++
                failures++
                TraceLog.w("CAMERA17_OBSERVER", "method_missing id=${target.id} signature=${target.owner}#${target.methodName}")
            } catch (error: Throwable) {
                skipped++
                failures++
                TraceLog.e(
                    "CAMERA17_OBSERVER",
                    "target_failed id=${target.id} error=${error.javaClass.simpleName}:${error.message}",
                    error
                )
            }
        }

        TraceLog.i(
            "CAMERA17_OBSERVER",
            "install_complete targetVersion=$targetVersionName referenceMapping=${CameraVersionProfile.CAMERA_17.versionName} " +
                "installed=$installed skipped=$skipped total=${targets.size} failures=$failures mode=READ_ONLY"
        )
        return HookInstallationSummary(
            installed = installed,
            skipped = skipped,
            total = targets.size,
            observerSetupFailures = failures
        )
    }

    private fun buildTargets(): List<Target> = listOf(
            Target(
                id = "camera17.zoom.setting.callback",
                owner = ZOOM_CONTROLLER,
                methodName = "v",
                parameterTypeNames = listOf(SETTING_ENUM, "int", "int")
            ),
            Target(
                id = "camera17.zoom.jump.target",
                owner = ZOOM_CONTROLLER,
                methodName = "e",
                parameterTypeNames = listOf("float")
            ),
            Target(
                id = "camera17.zoom.apply.callback",
                owner = ZOOM_APPLY_CALLBACK,
                methodName = "a",
                parameterTypeNames = listOf(MAKER_SETTINGS)
            ),
            Target(
                id = "camera17.engine.queue.public.setting",
                owner = COMMON_ENGINE,
                methodName = "c",
                parameterTypeNames = listOf("android.hardware.camera2.CaptureRequest\$Key", "java.lang.Object")
            ),
            Target(
                id = "camera17.maker.public.setting",
                owner = MAKER_SETTINGS,
                methodName = "c",
                parameterTypeNames = listOf("android.hardware.camera2.CaptureRequest\$Key", "java.lang.Object")
            ),
            Target(
                id = "camera17.maker.connect.begin",
                owner = COMMON_ENGINE,
                methodName = "i",
                parameterTypeNames = listOf(CAMERA_TARGET_ENUM)
            )
        )

    private fun resolveType(name: String, classLoader: ClassLoader): Class<*> = when (name) {
        "int" -> Int::class.javaPrimitiveType!!
        "float" -> Float::class.javaPrimitiveType!!
        "boolean" -> Boolean::class.javaPrimitiveType!!
        else -> Class.forName(name, false, classLoader)
    }

    private fun register(module: XposedModule, target: Target, method: Method) {
        method.isAccessible = true
        module.hook(method)
            .setPriority(XposedInterface.PRIORITY_LOWEST)
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept { chain ->
                val startedNs = System.nanoTime()
                val receiver = chain.thisObject
                val args = chain.args
                val eventId = eventSequence.incrementAndGet()
                val before = safeDescribeBefore(target.id, receiver, args)

                // Arm before the original callback: nested Maker setting calls may occur inside it.
                // The marker uses the observer-entry monotonic clock, not a post-call timestamp.
                if (target.id == "camera17.zoom.jump.target") {
                    val jumpTargetRatio = args.getOrNull(0)?.let(::formatNumber) ?: "null"
                    runCatching {
                        Camera17TransitionObserver.onZoomJumpTargetObserved(
                            jumpTargetRatio = jumpTargetRatio,
                            zoomEventId = eventId,
                            markerMonotonicNs = startedNs
                        )
                    }.onFailure {
                        TraceLog.w(
                            "CAMERA17_OBSERVER",
                            "zoom_transition_arm_failed event=$eventId reason=${it.javaClass.simpleName}"
                        )
                    }
                }

                // Preserve Samsung execution. This observer never short-circuits or edits data.
                val result = chain.proceed()
                val elapsedUs = (System.nanoTime() - startedNs) / 1_000L

                safeLogAfter(target.id, eventId, args, result, before, elapsedUs)
                result
            }

        TraceLog.i(
            "CAMERA17_OBSERVER",
            "target_registered id=${target.id} method=${method.declaringClass.name}#${method.name} " +
                "params=${method.parameterTypes.joinToString { it.name }}"
        )
    }

    private fun safeDescribeBefore(id: String, receiver: Any?, args: List<Any?>): String =
        runCatching {
            when (id) {
                "camera17.zoom.setting.callback" -> {
                    val setting = enumName(args.getOrNull(0))
                    if (setting != "ZOOM_VALUE") return "ignored_setting=$setting"
                    "setting=$setting arg1=${safeValue(args.getOrNull(1))} arg2=${safeValue(args.getOrNull(2))}"
                }
                "camera17.zoom.jump.target" ->
                    "jumpTargetRatio=${formatNumber(args.getOrNull(0))}"
                "camera17.zoom.apply.callback" -> {
                    val variant = readField(receiver, "a")
                    val zoomInteger = readField(receiver, "c")
                    val target = readField(receiver, "d")
                    "callbackVariant=${safeValue(variant)} zoomInteger=${safeValue(zoomInteger)} " +
                        "targetMaker=${safeValue(target)}"
                }
                "camera17.engine.queue.public.setting", "camera17.maker.public.setting" -> {
                    val keyName = keyName(args.getOrNull(0))
                    if (keyName !in observedKeys) return "ignored_key=$keyName"
                    "key=$keyName value=${describeSetting(args.getOrNull(1))}"
                }
                "camera17.maker.connect.begin" ->
                    "targetMaker=${safeValue(args.getOrNull(0))}"
                else -> ""
            }
        }.getOrElse { "observer_pre_error=${it.javaClass.simpleName}" }

    private fun safeLogAfter(
        id: String,
        eventId: Long,
        args: List<Any?>,
        result: Any?,
        before: String,
        elapsedUs: Long
    ) {
        runCatching {
            when (id) {
                "camera17.zoom.setting.callback" -> {
                    if (before.startsWith("ignored_setting=")) return
                    TraceLog.i(
                        "CAMERA17_ZOOM",
                        "event=$eventId phase=setting_callback $before elapsedUs=$elapsedUs"
                    )
                }
                "camera17.zoom.jump.target" -> {
                    TraceLog.i(
                        "CAMERA17_ZOOM",
                        "event=$eventId phase=jump_target $before elapsedUs=$elapsedUs"
                    )
                }
                "camera17.zoom.apply.callback" -> TraceLog.i(
                    "CAMERA17_ZOOM",
                    "event=$eventId phase=maker_apply_callback $before changed=${safeValue(result)} " +
                        "elapsedUs=$elapsedUs"
                )
                "camera17.engine.queue.public.setting" -> {
                    if (before.startsWith("ignored_key=")) return
                    TraceLog.i(
                        "CAMERA17_ZOOM",
                        "event=$eventId phase=engine_setting_queued $before elapsedUs=$elapsedUs"
                    )
                }
                "camera17.maker.public.setting" -> {
                    if (before.startsWith("ignored_key=")) return
                    TraceLog.i(
                        "CAMERA17_ZOOM",
                        "event=$eventId phase=maker_setting_return $before elapsedUs=$elapsedUs"
                    )
                    val key = keyName(args.getOrNull(0))
                    if (key == KEY_ZOOM_RATIO) {
                        Camera17TransitionObserver.onMakerZoomRatioStaged(
                            describeSetting(args.getOrNull(1)), eventId
                        )
                    }
                }
                "camera17.maker.connect.begin" -> TraceLog.i(
                    "CAMERA17_LENS",
                    "event=$eventId phase=connect_maker_invocation_returned $before " +
                        "note=method_return_is_not_connection_completion elapsedUs=$elapsedUs"
                )
            }
        }.onFailure {
            TraceLog.w("CAMERA17_OBSERVER", "post_log_failed id=$id reason=${it.javaClass.simpleName}")
        }
    }

    private val observedKeys = setOf(KEY_ZOOM_RATIO, KEY_ZOOM_JUMP_TARGET, KEY_CROP_REGION)

    private fun keyName(value: Any?): String = runCatching {
        (value as? CaptureRequest.Key<*>)?.name ?: "<not-capture-request-key>"
    }.getOrDefault("<key-name-error>")

    private fun enumName(value: Any?): String = when (value) {
        is Enum<*> -> value.name
        null -> "null"
        else -> value.toString().take(96)
    }

    private fun readField(receiver: Any?, name: String): Any? {
        if (receiver == null) return null
        var type: Class<*>? = receiver.javaClass
        while (type != null) {
            val currentType = type
            val field: Field? = runCatching { currentType.getDeclaredField(name) }.getOrNull()
            if (field != null) {
                return runCatching {
                    field.isAccessible = true
                    field.get(receiver)
                }.getOrNull()
            }
            type = type.superclass
        }
        return null
    }

    private fun describeSetting(value: Any?): String = when (value) {
        null -> "null"
        is Float -> formatNumber(value)
        is Double -> formatNumber(value)
        is Number, is Boolean, is String -> safeValue(value)
        is Rect -> value.toShortString()
        else -> "${value.javaClass.name}:${safeValue(value).take(120)}"
    }

    private fun formatNumber(value: Any?): String = when (value) {
        is Float -> String.format(java.util.Locale.US, "%.4f", value)
        is Double -> String.format(java.util.Locale.US, "%.4f", value)
        else -> safeValue(value)
    }

    private fun safeValue(value: Any?): String = runCatching {
        when (value) {
            null -> "null"
            is Float -> String.format(java.util.Locale.US, "%.4f", value)
            is Double -> String.format(java.util.Locale.US, "%.4f", value)
            else -> value.toString().take(180)
        }
    }.getOrDefault("<value-error>")
}

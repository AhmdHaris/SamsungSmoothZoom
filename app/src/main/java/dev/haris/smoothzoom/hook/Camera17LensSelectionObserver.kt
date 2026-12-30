package dev.haris.smoothzoom.hook

import dev.haris.smoothzoom.log.TraceLog
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicLong

/**
 * Read-only observer for Samsung Camera 17.0.00.43's lens-selection command.
 *
 * The supplied DEX confirms d8.a.a() uses switch branch 6 for onLensSelect. Field c is declared
 * as java.lang.Enum in DEX, while the value handled by branch 6 is an instance of l9.j0. The
 * marker is ThreadLocal and only applies if ZoomView.H2 is reached synchronously inside this
 * command callback. Runtime logs must confirm that correlation before the profile is enabled.
 *
 * This class never edits command arguments, return values, settings, sensor selection, or requests.
 */
internal object Camera17LensSelectionObserver {
    private const val TAG = "CAMERA17_LENS_SELECT"
    private const val OWNER = "d8.a"
    private const val METHOD = "a"
    private const val BRANCH_ON_LENS_SELECT = 6
    private const val COMMAND_ENUM = "l9.j0"

    private data class Marker(
        val commandId: String,
        val startedMonotonicNs: Long
    )

    private val marker = ThreadLocal<Marker?>()
    private val eventSequence = AtomicLong(0L)

    /** Read by Camera17CubicCurveHook while it is entering ZoomView.H2. */
    fun currentCommandId(): String? = marker.get()?.commandId

    fun currentAgeMs(): Long? = marker.get()?.let {
        ((System.nanoTime() - it.startedMonotonicNs).coerceAtLeast(0L) / 1_000_000L)
    }

    fun install(
        module: XposedModule,
        classLoader: ClassLoader,
        targetVersionName: String = CameraVersionProfile.CAMERA_17.versionName
    ): HookInstallationSummary {
        return try {
            val owner = Class.forName(OWNER, false, classLoader)
            val branchField = owner.getDeclaredField("a").apply { isAccessible = true }
            val commandField = owner.getDeclaredField("c").apply { isAccessible = true }
            require(branchField.type == Int::class.javaPrimitiveType) {
                "unexpected_branch_field_type:${branchField.type.name}"
            }
            // DEX declares field c as java.lang.Enum; the concrete stored instance is l9.j0.
            require(commandField.type == Enum::class.java) {
                "unexpected_command_field_type:${commandField.type.name}"
            }
            val method: Method = owner.getDeclaredMethod(METHOD).apply { isAccessible = true }
            require(method.returnType == Boolean::class.javaPrimitiveType) {
                "unexpected_return_type:${method.returnType.name}"
            }

            module.hook(method)
                .setPriority(XposedInterface.PRIORITY_LOWEST)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val receiver = chain.thisObject
                    if (receiver == null) {
                        chain.proceed()
                    } else if (branchField.getInt(receiver) != BRANCH_ON_LENS_SELECT) {
                        chain.proceed()
                    } else {
                        val commandValue = commandField.get(receiver) as? Enum<*>
                        if (commandValue == null || commandValue.javaClass.name != COMMAND_ENUM) {
                            TraceLog.w(
                                TAG,
                                "lens_select_ignored reason=unexpected_command_value " +
                                    "runtimeType=${commandValue?.javaClass?.name ?: "null"} expected=$COMMAND_ENUM"
                            )
                            chain.proceed()
                        } else {
                            val command = commandValue.name
                            val eventId = eventSequence.incrementAndGet()
                            val previous = marker.get()
                            val current = Marker(command, System.nanoTime())
                            marker.set(current)
                            TraceLog.i(
                                TAG,
                                "lens_select_begin event=$eventId branch=$BRANCH_ON_LENS_SELECT " +
                                    "commandId=$command mode=READ_ONLY"
                            )
                            try {
                                val result = chain.proceed()
                                TraceLog.i(
                                    TAG,
                                    "lens_select_end event=$eventId commandId=$command result=$result " +
                                        "elapsedUs=${(System.nanoTime() - current.startedMonotonicNs) / 1_000L}"
                                )
                                result
                            } finally {
                                if (previous == null) marker.remove() else marker.set(previous)
                            }
                        }
                    }
                }

            TraceLog.i(
                TAG,
                "target_registered method=${method.declaringClass.name}#${method.name} " +
                    "targetVersion=$targetVersionName referenceMapping=${CameraVersionProfile.CAMERA_17.versionName} " +
                    "branch=$BRANCH_ON_LENS_SELECT commandField=c storageType=java.lang.Enum valueType=$COMMAND_ENUM mode=READ_ONLY"
            )
            HookInstallationSummary(installed = 1, skipped = 0, total = 1)
        } catch (error: Throwable) {
            TraceLog.w(
                TAG,
                "target_skipped target=$OWNER#$METHOD branch=$BRANCH_ON_LENS_SELECT " +
                    "reason=${error.javaClass.simpleName}:${error.message} fail_open=true"
            )
            HookInstallationSummary(installed = 0, skipped = 1, total = 1, observerSetupFailures = 1)
        }
    }
}

package dev.haris.smoothzoom.hook

import java.lang.reflect.Method

/** Selects only known framework Choreographer#doFrame implementation signatures. */
internal object ChoreographerMethodResolver {
    private const val PLATFORM_VSYNC_DATA = "android.view.DisplayEventReceiver\$VsyncEventData"

    fun find(choreographerClass: Class<*>): Method? = select(choreographerClass.declaredMethods.asList())

    fun select(methods: Collection<Method>, vsyncDataClassName: String = PLATFORM_VSYNC_DATA): Method? {
        val supported = methods.filter { method ->
            if (method.name != "doFrame") return@filter false
            val types = method.parameterTypes
            types.size >= 2 && types[0] == java.lang.Long.TYPE && types[1] == java.lang.Integer.TYPE &&
                (types.size == 2 || (types.size == 3 && types[2].name == vsyncDataClassName))
        }
        return supported.firstOrNull { it.parameterCount == 2 }
            ?: supported.firstOrNull { it.parameterCount == 3 }
    }

    fun signature(method: Method): String = method.parameterTypes.joinToString(",") { it.simpleName }
}

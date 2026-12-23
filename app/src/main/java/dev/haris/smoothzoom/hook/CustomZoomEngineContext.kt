package dev.haris.smoothzoom.hook

/**
 * Correlates the synchronous ZoomView.startZoomTransition() call with its nested
 * ZoomCurveData.getZoomCurveDataList() call. No state escapes the calling thread.
 */
internal object CustomZoomEngineContext {
    data class Context(val fromZoomLevel: Int, val toZoomLevel: Int, val category: String, val smoothSupported: Boolean)
    private val local = ThreadLocal.withInitial { ArrayDeque<Context>() }

    fun begin(view: Any?, args: Array<Any?>): Context? {
        val from = (args.getOrNull(0) as? Number)?.toInt() ?: return null
        val to = (args.getOrNull(1) as? Number)?.toInt() ?: return null
        val category = readField(view, "mCurrentZoomCategory")?.toString() ?: "unknown"
        val checker = readField(view, "mZoomConditionChecker")
        val smooth = runCatching {
            val method = findMethod(checker?.javaClass, "isSmoothZoomSupported") ?: return@runCatching false
            method.isAccessible = true
            method.invoke(checker) as? Boolean ?: false
        }.getOrDefault(false)
        val next = Context(from, to, category, smooth)
        local.get().add(next)
        return next
    }

    fun current(): Context? = local.get().lastOrNull()
    fun end() {
        val stack = local.get()
        if (stack.isNotEmpty()) stack.removeLast()
        if (stack.isEmpty()) local.remove()
    }

    private fun readField(receiver: Any?, name: String): Any? {
        var type = receiver?.javaClass
        while (type != null) {
            val current = type
            val field = runCatching { current.getDeclaredField(name) }.getOrNull()
            if (field != null) return runCatching { field.isAccessible = true; field.get(receiver) }.getOrNull()
            type = current.superclass
        }
        return null
    }

    private fun findMethod(type: Class<*>?, name: String): java.lang.reflect.Method? {
        var current = type
        while (current != null) {
            val owner = current
            val method = runCatching { owner.getDeclaredMethod(name) }.getOrNull()
            if (method != null) return method
            current = owner.superclass
        }
        return null
    }
}

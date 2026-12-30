package dev.haris.smoothzoom.log

import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import io.github.libxposed.api.XposedModule
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicLong

/**
 * Observer-only camera-process logger.
 * Hook threads only format and enqueue bounded events. Logcat/LSPosed output is drained
 * in batches by one dedicated thread; the pending queue cannot grow without limit.
 */
object TraceLog {
    private const val TAG = "SamsungSmoothZoom"
    // A zoom/lens-switch test can emit several hundred correlated events in a short burst.
    // Keep it bounded, but large enough that one diagnostic run does not evict its own evidence.
    private const val MAX_EVENTS = 8192
    private const val MAX_PENDING = 8192
    private const val DRAIN_BATCH_SIZE = 128

    private data class PendingEvent(
        val priority: Int,
        val line: String,
        val error: Throwable?
    )

    private val lock = Any()
    private val sequence = AtomicLong(0)
    private val events = ArrayDeque<String>(MAX_EVENTS)
    private val pending = ArrayDeque<PendingEvent>(MAX_PENDING)
    private val loggerThread = HandlerThread("SSZ-TraceLogger").apply { start() }
    private val logger = Handler(loggerThread.looper)

    @Volatile private var module: XposedModule? = null
    @Volatile private var diagnosticSessionId: String = "none"
    private var drainScheduled = false
    private val droppedPendingEvents = AtomicLong(0L)

    fun attach(owner: XposedModule) {
        module = owner
        i("TRACE", "async bounded logger attached")
    }

    fun beginDiagnosticSession(sessionId: String) {
        synchronized(lock) {
            diagnosticSessionId = sessionId.take(96).ifBlank { "unknown" }
            // Report overflow for this diagnostic run, not cumulative drops from process startup.
            droppedPendingEvents.set(0L)
        }
        i("TRACE_SESSION", "diagnostic_session_begin sessionId=$diagnosticSessionId queueCapacity=$MAX_PENDING drainBatch=$DRAIN_BATCH_SIZE")
    }

    fun i(area: String, message: String) = write(Log.INFO, area, message, null)
    fun w(area: String, message: String) = write(Log.WARN, area, message, null)
    fun e(area: String, message: String, error: Throwable? = null) = write(Log.ERROR, area, message, error)

    private fun write(priority: Int, area: String, message: String, error: Throwable?) {
        val id = sequence.incrementAndGet()
        val monoNs = System.nanoTime()
        val wallMs = System.currentTimeMillis()
        val thread = Thread.currentThread()
        val line = "#${id.toString().padStart(5, '0')} wallMs=$wallMs monoNs=$monoNs tid=${thread.id} thread=${thread.name} runId=$diagnosticSessionId [$area] $message"
        var shouldScheduleDrain = false

        synchronized(lock) {
            if (events.size >= MAX_EVENTS) events.removeFirst()
            events.addLast(line)

            if (pending.size >= MAX_PENDING) {
                pending.removeFirst()
                droppedPendingEvents.incrementAndGet()
            }
            pending.addLast(PendingEvent(priority, line, error))

            if (!drainScheduled) {
                drainScheduled = true
                shouldScheduleDrain = true
            }
        }

        if (shouldScheduleDrain) logger.post { drainBatch() }
    }

    private fun drainBatch() {
        val batch = ArrayList<PendingEvent>(DRAIN_BATCH_SIZE)
        var scheduleAgain = false
        synchronized(lock) {
            repeat(minOf(DRAIN_BATCH_SIZE, pending.size)) {
                batch.add(pending.removeFirst())
            }
            if (pending.isEmpty()) {
                drainScheduled = false
            } else {
                scheduleAgain = true
            }
        }

        batch.forEach { event ->
            when (event.priority) {
                Log.ERROR -> Log.e(TAG, event.line, event.error)
                Log.WARN -> Log.w(TAG, event.line)
                else -> Log.i(TAG, event.line)
            }
            try {
                val owner = module
                if (owner != null) {
                    if (event.error != null) owner.log(event.priority, TAG, event.line, event.error)
                    else owner.log(event.priority, TAG, event.line)
                }
            } catch (_: Throwable) {
                // Framework logger failures must never alter camera execution.
            }
        }

        if (scheduleAgain) logger.post { drainBatch() }
    }

    fun snapshot(): List<String> = synchronized(lock) { events.toList() }

    fun droppedEventCount(): Long = droppedPendingEvents.get()
}

package dev.haris.smoothzoom.root

import java.util.concurrent.TimeUnit

data class RootCommandResult(
    val success: Boolean,
    val exitCode: Int?,
    val output: String,
    val timedOut: Boolean = false
)

object RootCommandRunner {
    const val CAMERA_PACKAGE = "com.sec.android.app.camera"
    private const val TIMEOUT_SECONDS = 20L
    private const val MAX_OUTPUT_CHARS = 8_192

    /**
     * Uses Activity Manager's `am start -S -W`: stop the target package, then resolve
     * and launch its MAIN/LAUNCHER activity. No Samsung Activity class is hard-coded.
     */
    fun restartSamsungCamera(): RootCommandResult {
        val command = """
            if [ "$(id -u)" != "0" ]; then
                echo ROOT_NOT_GRANTED
                exit 77
            fi
            am start --user current -S -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -p $CAMERA_PACKAGE
        """.trimIndent()

        val process = try {
            ProcessBuilder("su", "-c", command)
                .redirectErrorStream(true)
                .start()
        } catch (error: Throwable) {
            return RootCommandResult(
                success = false,
                exitCode = null,
                output = "Unable to start 'su': ${error.javaClass.simpleName}: ${error.message}"
            )
        }

        val output = StringBuilder()
        val outputLock = Any()
        // Drain stdout/stderr concurrently: waiting before reading can deadlock if the
        // child fills the pipe while the caller is blocked in waitFor().
        val reader = Thread({
            runCatching {
                process.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        synchronized(outputLock) {
                            if (output.length < MAX_OUTPUT_CHARS) {
                                if (output.isNotEmpty()) output.append('\n')
                                val remaining = MAX_OUTPUT_CHARS - output.length
                                output.append(line.take(remaining.coerceAtLeast(0)))
                            }
                        }
                    }
                }
            }
        }, "SSZ-RootOutputReader").apply {
            isDaemon = true
            start()
        }

        val finished = try {
            process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
            process.destroyForcibly()
            runCatching { reader.join(500) }
            Thread.currentThread().interrupt()
            return RootCommandResult(false, null, "Restart command was interrupted.")
        }

        if (!finished) {
            process.destroyForcibly()
            runCatching { process.waitFor(1, TimeUnit.SECONDS) }
            runCatching { reader.join(1_000) }
            val captured = synchronized(outputLock) { output.toString() }
            return RootCommandResult(
                success = false,
                exitCode = null,
                output = buildString {
                    append("Root request timed out after ${TIMEOUT_SECONDS}s. Check the superuser prompt.")
                    if (captured.isNotBlank()) append("\n").append(captured)
                },
                timedOut = true
            )
        }

        runCatching { reader.join(1_000) }
        val captured = synchronized(outputLock) { output.toString().trim() }
        val exitCode = process.exitValue()
        val failedOutput = listOf(
            "ROOT_NOT_GRANTED",
            "Error:",
            "Exception",
            "No activity found",
            "Unable to resolve Intent",
            "Status: timeout"
        ).any { token -> captured.contains(token, ignoreCase = true) }

        return RootCommandResult(
            success = exitCode == 0 && !failedOutput,
            exitCode = exitCode,
            output = captured.ifBlank { "Command finished with exit code $exitCode." }
        )
    }
}

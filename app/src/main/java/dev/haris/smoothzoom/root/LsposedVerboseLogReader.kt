package dev.haris.smoothzoom.root

import android.content.Context
import android.content.pm.PackageManager
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

/**
 * Read-only reader for the newest LSPosed verbose snapshot.
 *
 * Reads only /data/adb/lspd/log/verbose_*.log, takes a bounded tail, and filters it for
 * com.sec.android.app.camera using the package UID plus explicit LSPosed client-envelope/package-field and PID correlations.
 * No file is created, deleted, truncated, or modified on the device.
 */
class LsposedVerboseLogReader(context: Context) {
    private val appContext = context.applicationContext ?: context

    data class Snapshot(
        val status: Status,
        val sourceFile: String?,
        val targetPackage: String,
        val targetUid: Int?,
        val matchedRecords: Int,
        val inputLines: Int,
        val renderedLines: List<String>,
        val truncated: Boolean,
        val detail: String
    ) {
        enum class Status {
            OK,
            NO_MATCHES,
            ROOT_UNAVAILABLE,
            PACKAGE_NOT_FOUND,
            DIRECTORY_NOT_FOUND,
            NO_VERBOSE_FILE,
            READ_FAILED,
            TIMED_OUT
        }

        fun exportText(): String = buildString {
            appendLine("Samsung Smooth Zoom · LSPosed verbose filtered log")
            appendLine("package=$targetPackage")
            appendLine("uid=${targetUid ?: "unavailable"}")
            appendLine("source=${sourceFile ?: "unavailable"}")
            appendLine("status=$status")
            appendLine("matchedRecords=$matchedRecords inputLines=$inputLines truncated=$truncated")
            appendLine("detail=$detail")
            appendLine("--- filtered records ---")
            renderedLines.forEach(::appendLine)
        }
    }

    fun readLatest(
        targetPackage: String = DEFAULT_CAMERA_PACKAGE,
        maxBytes: Int = DEFAULT_MAX_BYTES,
        maxRecords: Int = DEFAULT_MAX_RECORDS
    ): Snapshot {
        require(targetPackage == DEFAULT_CAMERA_PACKAGE) {
            "This reader is intentionally scoped to the Samsung Camera package"
        }
        require(maxBytes in 16_384..MAX_ALLOWED_BYTES)
        require(maxRecords in 1..MAX_ALLOWED_RECORDS)

        val targetUid = try {
            @Suppress("DEPRECATION")
            appContext.packageManager.getApplicationInfo(targetPackage, 0).uid
        } catch (_: PackageManager.NameNotFoundException) {
            return empty(Snapshot.Status.PACKAGE_NOT_FOUND, targetPackage, null, "Camera package is not visible or not installed")
        } catch (error: Throwable) {
            return empty(Snapshot.Status.PACKAGE_NOT_FOUND, targetPackage, null, "Unable to resolve camera UID: ${error.javaClass.simpleName}")
        }

        val command = buildReadCommand(maxBytes)
        val process = try {
            ProcessBuilder("su", "-c", command).redirectErrorStream(true).start()
        } catch (error: Throwable) {
            return empty(Snapshot.Status.ROOT_UNAVAILABLE, targetPackage, targetUid, "Unable to start su: ${error.javaClass.simpleName}")
        }

        val output = ByteArrayOutputStream(maxBytes + 256)
        val reader = Thread({
            runCatching {
                process.inputStream.use { input ->
                    val buffer = ByteArray(8_192)
                    var retained = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        val allowed = (maxBytes + MAX_HEADER_BYTES - retained).coerceAtLeast(0)
                        if (allowed > 0) {
                            val writeCount = minOf(count, allowed)
                            output.write(buffer, 0, writeCount)
                            retained += writeCount
                        }
                        // Continue draining even after the cap so the child cannot block on stdout.
                    }
                }
            }
        }, "SSZ-LsposedLogReader").apply {
            isDaemon = true
            start()
        }

        val finished = try {
            process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
            return empty(Snapshot.Status.TIMED_OUT, targetPackage, targetUid, "Read interrupted")
        }
        if (!finished) {
            process.destroyForcibly()
            runCatching { process.waitFor(500, TimeUnit.MILLISECONDS) }
            runCatching { reader.join(500) }
            return empty(Snapshot.Status.TIMED_OUT, targetPackage, targetUid, "Root log read exceeded ${TIMEOUT_SECONDS}s")
        }
        runCatching { reader.join(1_000) }
        val raw = output.toByteArray().toString(StandardCharsets.UTF_8)
        val exitCode = process.exitValue()

        if (raw.contains(ERROR_DIRECTORY_MISSING)) {
            return empty(Snapshot.Status.DIRECTORY_NOT_FOUND, targetPackage, targetUid, "LSPosed log directory does not exist")
        }
        if (raw.contains(ERROR_NO_VERBOSE_FILE)) {
            return empty(Snapshot.Status.NO_VERBOSE_FILE, targetPackage, targetUid, "No verbose_*.log file was found")
        }
        if (exitCode != 0) {
            val detail = raw.lineSequence().lastOrNull { it.isNotBlank() }?.take(240) ?: "su command failed with exit=$exitCode"
            return empty(
                if (detail.contains("denied", true) || detail.contains("permission", true)) Snapshot.Status.ROOT_UNAVAILABLE else Snapshot.Status.READ_FAILED,
                targetPackage,
                targetUid,
                detail
            )
        }

        val marker = "__SSZ_SOURCE_FILE__="
        val markerStart = raw.indexOf(marker)
        if (markerStart < 0) return empty(Snapshot.Status.READ_FAILED, targetPackage, targetUid, "Verbose file header was missing")
        val markerEnd = raw.indexOf('\n', markerStart)
        if (markerEnd < 0) return empty(Snapshot.Status.READ_FAILED, targetPackage, targetUid, "Verbose file content was missing")
        val sourceFile = raw.substring(markerStart + marker.length, markerEnd).trim()
        if (!sourceFile.startsWith(LOG_DIRECTORY + "/verbose_") || !sourceFile.endsWith(".log")) {
            return empty(Snapshot.Status.READ_FAILED, targetPackage, targetUid, "Resolved source path was outside the LSPosed verbose directory")
        }
        val rawLog = raw.substring(markerEnd + 1)
        val parsed = LsposedVerboseLogParser.filter(
            rawText = rawLog,
            targetPackage = targetPackage,
            targetUid = targetUid,
            maxRecords = maxRecords,
            maxRenderedChars = MAX_RENDERED_CHARS
        )
        val status = if (parsed.matchedRecordCount > 0) Snapshot.Status.OK else Snapshot.Status.NO_MATCHES
        val hitByteLimit = rawLog.toByteArray(StandardCharsets.UTF_8).size >= maxBytes
        return Snapshot(
            status = status,
            sourceFile = sourceFile,
            targetPackage = targetPackage,
            targetUid = targetUid,
            matchedRecords = parsed.matchedRecordCount,
            inputLines = parsed.inputLineCount,
            renderedLines = parsed.renderedLines,
            truncated = parsed.truncatedRecords || hitByteLimit,
            detail = if (hitByteLimit) "Read last $maxBytes bytes; older records may be outside this window" else "Filtered by camera UID, camera PID mapping, and explicit LSPosed client/package correlations"
        )
    }

    private fun buildReadCommand(maxBytes: Int): String = """
        DIR='$LOG_DIRECTORY'
        [ -d "${'$'}DIR" ] || { echo '$ERROR_DIRECTORY_MISSING'; exit 40; }
        FILE=${'$'}(ls -1t "${'$'}DIR"/verbose_*.log 2>/dev/null | head -n 1)
        [ -n "${'$'}FILE" ] && [ -f "${'$'}FILE" ] || { echo '$ERROR_NO_VERBOSE_FILE'; exit 41; }
        printf '__SSZ_SOURCE_FILE__=%s\n' "${'$'}FILE"
        tail -c $maxBytes "${'$'}FILE"
    """.trimIndent()

    private fun empty(
        status: Snapshot.Status,
        targetPackage: String,
        targetUid: Int?,
        detail: String
    ) = Snapshot(status, null, targetPackage, targetUid, 0, 0, emptyList(), false, detail)

    companion object {
        const val DEFAULT_CAMERA_PACKAGE = "com.sec.android.app.camera"
        const val LOG_DIRECTORY = "/data/adb/lspd/log"
        // Keep the install summary and the full zoom/lens-switch run in one export.
        const val DEFAULT_MAX_BYTES = 4_194_304
        const val DEFAULT_MAX_RECORDS = 10_000
        private const val MAX_ALLOWED_BYTES = 4_194_304
        private const val MAX_ALLOWED_RECORDS = 10_000
        private const val MAX_RENDERED_CHARS = 3_000_000
        private const val MAX_HEADER_BYTES = 256
        private const val TIMEOUT_SECONDS = 12L
        private const val ERROR_DIRECTORY_MISSING = "__SSZ_LSP_DIR_MISSING__"
        private const val ERROR_NO_VERBOSE_FILE = "__SSZ_NO_VERBOSE_FILE__"
    }
}

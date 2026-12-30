package dev.haris.smoothzoom.root

/**
 * Conservative parser/filter for LSPosed verbose logcat snapshots.
 *
 * The verbose file is a system-wide logcat snapshot. It is NOT a module-only log.
 * We include records only when one of these conditions is met:
 *  1. the log header UID equals the installed Samsung Camera package UID;
 *  2. the LSPosed record envelope names the exact client package, or a client/package field
 *     explicitly identifies it; or
 *  3. a prior ActivityManager process-start record mapped this PID to the target package.
 *
 * This intentionally prefers false negatives over showing unrelated application logs.
 * It does not infer that an event belongs to the camera merely from a generic tag such as
 * CameraService, CameraProvider, or AndroidRuntime. Arbitrary prose that merely contains the
 * package string is not enough to include a system-process record.
 */
internal object LsposedVerboseLogParser {
    data class ParsedRecord(
        val timestamp: String,
        val uid: Int,
        val pid: Int,
        val tid: Int,
        val priority: String,
        val tag: String,
        val message: String,
        val rawLines: List<String>
    )

    data class Result(
        val records: List<ParsedRecord>,
        val renderedLines: List<String>,
        val matchedRecordCount: Int,
        val inputLineCount: Int,
        val truncatedRecords: Boolean
    )

    private data class Header(
        val timestamp: String,
        val uid: Int,
        val pid: Int,
        val tid: Int,
        val priority: String,
        val tag: String,
        val message: String
    )

    private val headerRegex = Regex(
        """^\[\s*(\S+)\s+(\d+):\s*(\d+):\s*(\d+)\s+([VDIWEF])/([^\]]+?)\s*\]\s?(.*)$"""
    )
    private val processStartRegex = Regex(
        """(?i)\b(?:Start proc|starting process)\s+(\d+):([A-Za-z0-9_.:$-]+)"""
    )
    private val processStopRegex = Regex(
        """(?i)\b(?:Killing|Process)\s+(\d+)(?::|\s)"""
    )
    private fun packageReferenceRegex(targetPackage: String) = Regex(
        """(?i)\b(?:client(?:Package|\s+package)?|package(?:Name)?|process(?:Name)?)\s*[=:]\s*[\"']?${Regex.escape(targetPackage)}(?:\b|[:/])"""
    )

    fun filter(
        rawText: String,
        targetPackage: String,
        targetUid: Int?,
        maxRecords: Int = 2_000,
        maxRenderedChars: Int = 1_000_000,
        maxContinuationLinesPerRecord: Int = 24
    ): Result {
        require(targetPackage.matches(Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+"))) {
            "targetPackage must be a valid package name"
        }
        require(maxRecords in 1..20_000)
        require(maxRenderedChars in 1_024..4_000_000)
        require(maxContinuationLinesPerRecord in 0..100)

        val trackedPids = HashSet<Int>()
        val packageReferencePattern = packageReferenceRegex(targetPackage)
        val matched = ArrayList<ParsedRecord>()
        val rendered = ArrayList<String>()
        var currentHeader: Header? = null
        var currentIncluded = false
        var currentLines = ArrayList<String>()
        var inputLineCount = 0
        var truncated = false
        var renderedChars = 0

        fun flushCurrent() {
            val header = currentHeader ?: return
            if (currentIncluded) {
                val normalizedLines = currentLines.map { it.take(MAX_LINE_CHARS) }
                val message = buildString {
                    append(header.message)
                    normalizedLines.drop(1).forEach { append('\n').append(it) }
                }.take(MAX_RECORD_MESSAGE_CHARS)
                val record = ParsedRecord(
                    timestamp = header.timestamp,
                    uid = header.uid,
                    pid = header.pid,
                    tid = header.tid,
                    priority = header.priority,
                    tag = header.tag.trim(),
                    message = message,
                    rawLines = normalizedLines
                )
                if (matched.size < maxRecords) {
                    matched += record
                    normalizedLines.forEach { line ->
                        if (renderedChars + line.length + 1 <= maxRenderedChars) {
                            rendered += line
                            renderedChars += line.length + 1
                        } else {
                            truncated = true
                        }
                    }
                } else {
                    truncated = true
                }
            }
            currentHeader = null
            currentIncluded = false
            currentLines = ArrayList()
        }

        rawText.lineSequence().forEach { line ->
            inputLineCount++
            val match = headerRegex.matchEntire(line)
            if (match == null) {
                if (currentIncluded && currentLines.size <= maxContinuationLinesPerRecord) {
                    currentLines += line.take(MAX_LINE_CHARS)
                } else if (currentIncluded) {
                    truncated = true
                }
                return@forEach
            }

            flushCurrent()
            val values = match.groupValues
            val header = Header(
                timestamp = values[1],
                uid = values[2].toIntOrNull() ?: -1,
                pid = values[3].toIntOrNull() ?: -1,
                tid = values[4].toIntOrNull() ?: -1,
                priority = values[5],
                tag = values[6].trim(),
                message = values[7]
            )

            // ActivityManager can name the package in a system-process record. Remember the
            // camera PID so later records from that process can be correlated even if their
            // UID/header or tag does not repeat the package name.
            processStartRegex.find(header.message)?.let { processMatch ->
                val processPid = processMatch.groupValues[1].toIntOrNull()
                val processName = processMatch.groupValues[2]
                if (processPid != null && isTargetProcessName(processName, targetPackage)) {
                    trackedPids += processPid
                }
            }
            processStopRegex.find(header.message)?.let { stopMatch ->
                val stoppedPid = stopMatch.groupValues[1].toIntOrNull()
                // Only tracked camera PIDs are present in this set. Removing on a generic
                // process-death record prevents a later PID reuse from matching another app.
                if (stoppedPid != null) trackedPids.remove(stoppedPid)
            }

            val uidMatches = targetUid != null && header.uid == targetUid
            val pidMatches = header.pid in trackedPids
            // LSPosed verbose snapshots prefix records with `(client.package)[module,...]`.
            // Treat that exact client envelope as explicit correlation, not arbitrary text
            // which happens to contain the package string.
            val lsposedClientEnvelope = header.message.startsWith("($targetPackage)[")
            val explicitClientReference = packageReferencePattern.containsMatchIn(header.message)
            currentHeader = header
            currentIncluded = uidMatches || pidMatches || lsposedClientEnvelope || explicitClientReference
            currentLines = arrayListOf(line.take(MAX_LINE_CHARS))
        }
        flushCurrent()

        return Result(
            records = matched,
            renderedLines = rendered,
            matchedRecordCount = matched.size,
            inputLineCount = inputLineCount,
            truncatedRecords = truncated
        )
    }

    private fun isTargetProcessName(processName: String, targetPackage: String): Boolean =
        processName == targetPackage || processName.startsWith("$targetPackage:")

    private const val MAX_LINE_CHARS = 8_192
    private const val MAX_RECORD_MESSAGE_CHARS = 32_768
}

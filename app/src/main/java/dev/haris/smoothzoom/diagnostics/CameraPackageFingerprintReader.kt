package dev.haris.smoothzoom.diagnostics

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipFile

/**
 * Read-only identity evidence for the installed Samsung Camera APK.
 *
 * The DEX digest covers all classes*.dex entries in deterministic name order. It is collected
 * for diagnostics/registry construction; it is NOT silently treated as a trusted pin. An adapter
 * may only be described as fingerprint-pinned after its expected digest has been independently
 * established from a known-good APK and committed to the registry.
 */
internal object CameraPackageFingerprintReader {
    data class Snapshot(
        val packageName: String,
        val versionName: String,
        val longVersionCode: Long,
        val apkPath: String,
        val signerSha256: List<String>,
        val dexSha256: String?,
        val dexEntryCount: Int,
        val dexBytes: Long,
        val status: String,
        val detail: String
    ) {
        fun toJson(): JSONObject = JSONObject().apply {
            put("packageName", packageName)
            put("versionName", versionName)
            put("longVersionCode", longVersionCode)
            put("apkPath", apkPath)
            put("signerSha256", JSONArray(signerSha256))
            put("dexSha256", dexSha256 ?: JSONObject.NULL)
            put("dexEntryCount", dexEntryCount)
            put("dexBytes", dexBytes)
            put("status", status)
            put("detail", detail)
            put("fingerprintPinned", false)
        }
    }

    fun read(context: Context, packageName: String): Snapshot {
        val appContext = context.applicationContext ?: context
        val pm = appContext.packageManager
        val info = getPackageInfo(pm, packageName)
        val apkPaths = buildList {
            info.applicationInfo?.sourceDir?.takeIf(String::isNotBlank)?.let(::add)
            info.applicationInfo?.splitSourceDirs.orEmpty().forEach { path ->
                if (path.isNotBlank()) add(path)
            }
        }.distinct().sorted()
        val apkPath = apkPaths.joinToString(";")
        val signerDigests = readSignerDigests(info)
        val dex = runCatching { hashDexEntries(apkPaths.map(::File)) }
        return if (dex.isSuccess) {
            val result = dex.getOrThrow()
            Snapshot(
                packageName = packageName,
                versionName = info.versionName.orEmpty(),
                longVersionCode = versionCode(info),
                apkPath = apkPath,
                signerSha256 = signerDigests,
                dexSha256 = result.sha256,
                dexEntryCount = result.entryCount,
                dexBytes = result.totalBytes,
                status = "COMPLETE",
                detail = "Collected package/version/signer and deterministic classes*.dex digest. Expected trusted registry pins are not configured yet."
            )
        } else {
            Snapshot(
                packageName = packageName,
                versionName = info.versionName.orEmpty(),
                longVersionCode = versionCode(info),
                apkPath = apkPath,
                signerSha256 = signerDigests,
                dexSha256 = null,
                dexEntryCount = 0,
                dexBytes = 0L,
                status = "PARTIAL",
                detail = "Package and signer evidence collected, but DEX hashing failed: ${dex.exceptionOrNull()?.javaClass?.simpleName}"
            )
        }
    }

    private fun getPackageInfo(pm: PackageManager, packageName: String): PackageInfo {
        val flags = if (Build.VERSION.SDK_INT >= 28) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
        return if (Build.VERSION.SDK_INT >= 33) {
            pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(packageName, flags)
        }
    }

    @Suppress("DEPRECATION")
    private fun readSignerDigests(info: PackageInfo): List<String> {
        val signatures = if (Build.VERSION.SDK_INT >= 28) {
            info.signingInfo?.apkContentsSigners?.toList().orEmpty()
        } else {
            info.signatures?.toList().orEmpty()
        }
        return signatures.map { sha256(it.toByteArray()) }.sorted()
    }

    private data class DexHash(val sha256: String, val entryCount: Int, val totalBytes: Long)

    private fun hashDexEntries(apkFiles: List<File>): DexHash {
        require(apkFiles.isNotEmpty()) { "apk_path_unavailable" }
        val digest = MessageDigest.getInstance("SHA-256")
        var count = 0
        var total = 0L
        var foundDex = false
        apkFiles.sortedBy { it.name }.forEach { apk ->
            require(apk.isFile && apk.canRead()) { "apk_not_readable:${apk.name}" }
            ZipFile(apk).use { zip ->
                val entries = zip.entries().asSequence()
                    .filter { !it.isDirectory && DEX_ENTRY.matches(it.name) }
                    .sortedBy { it.name }
                    .toList()
                entries.forEach { entry ->
                    foundDex = true
                    count++
                    // Include archive basename and entry name to avoid collisions between
                    // classes.dex entries from base APK and split APK archives.
                    digest.update(apk.name.toByteArray(Charsets.UTF_8))
                    digest.update(0.toByte())
                    digest.update(entry.name.toByteArray(Charsets.UTF_8))
                    digest.update(0.toByte())
                    zip.getInputStream(entry).use { input ->
                        total += updateDigestBounded(digest, input, MAX_DEX_BYTES - total)
                    }
                }
            }
        }
        require(foundDex) { "apk_set_contains_no_classes_dex" }
        return DexHash(digest.digest().toHex(), count, total)
    }

    private fun updateDigestBounded(digest: MessageDigest, input: InputStream, remainingBytes: Long): Long {
        val buffer = ByteArray(32 * 1024)
        var readTotal = 0L
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            readTotal += count
            require(readTotal <= remainingBytes) { "dex_data_exceeds_${MAX_DEX_BYTES}_bytes" }
            digest.update(buffer, 0, count)
        }
        return readTotal
    }

    @Suppress("DEPRECATION")
    private fun versionCode(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

    private fun ByteArray.toHex(): String = joinToString("") { byte -> "%02x".format(byte) }

    private const val MAX_DEX_BYTES = 128L * 1024L * 1024L
    private val DEX_ENTRY = Regex("classes(?:[2-9]|[1-9][0-9]+)?\\.dex")
}

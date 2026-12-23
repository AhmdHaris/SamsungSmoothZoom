package dev.haris.smoothzoom.hook

import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.Locale

/**
 * Read-only inspection of Samsung Core2 zoom/crop payloads.
 *
 * Target methods and field names are bound to the supplied Camera 16.0.00.74 DEX:
 * MakerBase.setPublicSetting -> SemCaptureRequest.e(builder map) -> SemCaptureRequest.d(builder.set / setPhysicalCameraKey).
 * This helper never changes a builder, map, request, or capture option.
 */
internal object CameraZoomPayloadTrace {
    private val relevantNames = setOf(
        "android.scaler.cropRegion",
        "android.control.zoomRatio",
        "samsung.android.scaler.zoomRatio",
        "samsung.android.control.zoomJumpTargetRatio",
        "samsung.android.scaler.cropRegion",
        "samsung.android.scaler.digitalZoomRatio"
    )

    fun isRelevantKey(key: Any?): Boolean = keyName(key) in relevantNames

    fun keyName(key: Any?): String {
        if (key == null) return "null"
        return invokeNoArg(key, "getName") as? String
            ?: key.toString().take(180)
    }

    fun describeMakerPublicSetting(receiver: Any?, args: List<Any?>): String {
        val key = args.getOrNull(0)
        val value = args.getOrNull(1)
        if (!isRelevantKey(key)) return "payloadTrace=non_zoom_key key=${keyName(key)}"
        if (receiver == null) return "payloadTrace=maker_unavailable key=${keyName(key)} value=${describeValue(value)}"

        val ignored = readField(receiver, "mIgnoredPublicSettingList") as? Set<*>
        val ignoredContains = ignored?.contains(key)
        val device = readField(receiver, "mCamDevice")
        val cameraId = invokeNoArg(device, "n")?.toString()
        val makerType = invokeNoArg(receiver, "getMakerType")
        val sessionState = invokeNoArg(receiver, "getCamDeviceSessionState")
        val previewMap = readField(receiver, "mPreviewRequestBuilderMap") as? Map<*, *>
        val pictureMap = readField(receiver, "mPictureRequestBuilderMap") as? Map<*, *>
        val recordMap = readField(receiver, "mRecordRequestBuilderMap") as? Map<*, *>
        return "phase=before payloadTrace=maker_public_setting key=${keyName(key)} value=${describeValue(value)} " +
            "ignored=$ignoredContains ignoredSetSize=${ignored?.size ?: -1} cameraId=${cameraId ?: "?"} " +
            "makerType=${makerType ?: "?"} sessionState=${sessionState ?: "?"} " +
            "previewBuilderMapSize=${previewMap?.size ?: -1} pictureBuilderMapSize=${pictureMap?.size ?: -1} " +
            "recordBuilderMapSize=${recordMap?.size ?: -1}"
    }

    /** Read builder values after MakerBase.setPublicSetting() has distributed the key. */
    fun describeMakerPublicSettingAfter(receiver: Any?, args: List<Any?>): String {
        val key = args.getOrNull(0)
        val requested = args.getOrNull(1)
        if (!isRelevantKey(key)) return "phase=after payloadTrace=non_zoom_key key=${keyName(key)}"
        if (receiver == null) return "phase=after maker_unavailable key=${keyName(key)}"
        val cameraId = invokeNoArg(readField(receiver, "mCamDevice"), "n")?.toString()
        val makerType = invokeNoArg(receiver, "getMakerType")
        val groups = listOf(
            "preview" to (readField(receiver, "mPreviewRequestBuilderMap") as? Map<*, *>),
            "picture" to (readField(receiver, "mPictureRequestBuilderMap") as? Map<*, *>),
            "record" to (readField(receiver, "mRecordRequestBuilderMap") as? Map<*, *>)
        )
        val builderReadbacks = groups.mapNotNull { group ->
            val name = group.first
            val map = group.second ?: return@mapNotNull null
            val matching = ArrayList<String>()
            map.entries.forEach { entry ->
                val pair = entry.key
                val pairCameraId = readPairPart(pair, "first")?.toString()
                if (cameraId != null && pairCameraId != cameraId) return@forEach
                val builder = entry.value
                val readback = readBuilderValue(builder, key)
                matching += "{cameraId=${pairCameraId ?: "?"},physicalIds=${describeValue(readPairPart(pair, "second"))}," +
                    "builder=${identity(builder)},readback=${describeValue(readback)}," +
                    "matches=${valuesMatch(requested, readback)}}"
            }
            "$name=${matching.take(8).joinToString(prefix = "[", postfix = "]")}"
        }
        return "phase=after payloadTrace=maker_public_setting key=${keyName(key)} requested=${describeValue(requested)} " +
            "cameraId=${cameraId ?: "?"} makerType=${makerType ?: "?"} builderReadbacks=${builderReadbacks.joinToString(" ")}"
    }

    /** Must be called after SemCaptureRequest.e(Map,cameraId,key,value) returns. */
    fun describeBuilderMapApply(args: List<Any?>): String {
        val map = args.getOrNull(0) as? Map<*, *>
            ?: return "builderMap=unavailable mapType=${args.getOrNull(0)?.javaClass?.name ?: "null"}"
        val cameraId = args.getOrNull(1)?.toString()
        val key = args.getOrNull(2)
        val requested = args.getOrNull(3)
        if (!isRelevantKey(key)) return "builderMap=non_zoom_key key=${keyName(key)} entries=${map.size}"

        val matches = ArrayList<String>()
        map.entries.forEach { entry ->
            val pairKey = entry.key
            val pairCameraId = readPairPart(pairKey, "first")?.toString()
            if (cameraId == null || pairCameraId == cameraId) {
                val physicalIds = readPairPart(pairKey, "second")
                val builder = entry.value
                val readback = readBuilderValue(builder, key)
                matches += "{cameraId=${pairCameraId ?: "?"},physicalIds=${describeValue(physicalIds)}," +
                    "builder=${identity(builder)},readback=${describeValue(readback)}," +
                    "matches=${valuesMatch(requested, readback)}}"
            }
        }
        return "phase=after builderMapApply cameraId=${cameraId ?: "?"} key=${keyName(key)} " +
            "requested=${describeValue(requested)} mapEntries=${map.size} matchingBuilders=${matches.size} " +
            "builders=${matches.take(8).joinToString(prefix = "[", postfix = "]")}"
    }

    /** Must be called after SemCaptureRequest.d(Builder,physicalIdSet,key,value) returns. */
    fun describeBuilderSet(args: List<Any?>): String {
        val builder = args.getOrNull(0)
        val physicalIds = args.getOrNull(1)
        val key = args.getOrNull(2)
        val requested = args.getOrNull(3)
        if (!isRelevantKey(key)) return "builderSet=non_zoom_key key=${keyName(key)}"
        val readback = readBuilderValue(builder, key)
        val physicalReadbacks = (physicalIds as? Collection<*>)
            ?.mapNotNull { rawId -> rawId?.toString() }
            ?.distinct()
            ?.sorted()
            ?.take(8)
            ?.map { physicalId ->
                val physicalValue = readPhysicalBuilderValue(builder, key, physicalId)
                "{id=$physicalId,readback=${describeValue(physicalValue)},matches=${valuesMatch(requested, physicalValue)}}"
            }
            .orEmpty()
        return "phase=after builderSet key=${keyName(key)} requested=${describeValue(requested)} " +
            "readback=${describeValue(readback)} readbackMatches=${valuesMatch(requested, readback)} " +
            "physicalKeyFanout=${describeValue(physicalIds)} physicalKeyReadbacks=${physicalReadbacks.joinToString(prefix = "[", postfix = "]")} " +
            "builder=${identity(builder)}"
    }

    /** Capture-time final options passed to CamDeviceImpl.P(). */
    fun describePictureOptions(options: Any?): String {
        if (options == null) return "pictureOptions=null"
        val values = readField(options, "a") as? Map<*, *>
        val zoomEntries = values?.entries?.mapNotNull { entry ->
            if (isRelevantKey(entry.key)) "${keyName(entry.key)}=${describeValue(entry.value)}" else null
        }.orEmpty()
        return "phase=before pictureOptions=${identity(options)} optionMapSize=${values?.size ?: -1} " +
            "zoomCropOptions=${zoomEntries.joinToString(prefix = "[", postfix = "]")} " +
            "flagB=${readField(options, "b") ?: "?"} pictureRequestTypes=${describeValue(readField(options, "c"))} " +
            "flagD=${readField(options, "d") ?: "?"} flagE=${readField(options, "e") ?: "?"}"
    }

    fun describePictureOptionsList(value: Any?): String {
        val list = value as? List<*>
            ?: return "pictureOptionsList=unavailable type=${value?.javaClass?.name ?: "null"}"
        return "pictureOptionsListSize=${list.size} items=" +
            list.take(8).mapIndexed { index, options -> "#$index{${describePictureOptions(options)}}" }
                .joinToString(prefix = "[", postfix = "]")
    }

    fun describeValue(value: Any?): String = when (value) {
        null -> "null"
        is Float -> String.format(Locale.US, "%.6f", value)
        is Double -> String.format(Locale.US, "%.6f", value)
        is Number, is Boolean, is CharSequence -> value.toString()
        is Enum<*> -> "${value.javaClass.simpleName}.${value.name}"
        is Collection<*> -> value.take(12).joinToString(prefix = "[", postfix = "]") { describeValue(it) } +
            if (value.size > 12) "(+${value.size - 12})" else ""
        is Map<*, *> -> "${value.javaClass.simpleName}(size=${value.size})"
        else -> describeRect(value) ?: "${value.javaClass.name}@${Integer.toHexString(System.identityHashCode(value))}"
    }

    private fun readBuilderValue(builder: Any?, key: Any?): Any? {
        if (builder == null || key == null) return null
        return runCatching {
            val method = builder.javaClass.methods.firstOrNull {
                it.name == "get" && it.parameterTypes.size == 1
            } ?: return null
            method.invoke(builder, key)
        }.getOrNull()
    }

    /** API 28+: reads the per-physical-camera override stored in this Builder. */
    private fun readPhysicalBuilderValue(builder: Any?, key: Any?, physicalCameraId: String): Any? {
        if (builder == null || key == null) return null
        return runCatching {
            val method = builder.javaClass.methods.firstOrNull {
                it.name == "getPhysicalCameraKey" && it.parameterTypes.size == 2
            } ?: return null
            method.invoke(builder, key, physicalCameraId)
        }.getOrNull()
    }

    private fun readPairPart(pair: Any?, name: String): Any? {
        if (pair == null) return null
        return readField(pair, name) ?: when {
            pair is Pair<*, *> && name == "first" -> pair.first
            pair is Pair<*, *> && name == "second" -> pair.second
            else -> null
        }
    }

    private fun describeRect(value: Any): String? {
        val typeName = value.javaClass.name
        if (typeName != "android.graphics.Rect" && !typeName.endsWith("Rect")) return null
        val left = readField(value, "left") as? Number ?: return "Rect(unreadable)"
        val top = readField(value, "top") as? Number ?: return "Rect(unreadable)"
        val right = readField(value, "right") as? Number ?: return "Rect(unreadable)"
        val bottom = readField(value, "bottom") as? Number ?: return "Rect(unreadable)"
        val width = right.toInt() - left.toInt()
        val height = bottom.toInt() - top.toInt()
        return "Rect(${left.toInt()},${top.toInt()}-${right.toInt()},${bottom.toInt()},${width}x${height})"
    }

    private fun valuesMatch(expected: Any?, actual: Any?): Boolean? {
        if (expected == null || actual == null) return null
        return when {
            expected is Float && actual is Number -> kotlin.math.abs(expected - actual.toFloat()) < 0.00001f
            expected is Double && actual is Number -> kotlin.math.abs(expected - actual.toDouble()) < 0.00001
            else -> expected == actual
        }
    }

    private fun invokeNoArg(receiver: Any?, methodName: String): Any? {
        if (receiver == null) return null
        return runCatching {
            receiver.javaClass.methods.firstOrNull { it.name == methodName && it.parameterTypes.isEmpty() }
                ?.invoke(receiver)
        }.getOrNull()
    }

    private fun readField(receiver: Any?, name: String): Any? {
        if (receiver == null) return null
        var current: Class<*>? = receiver.javaClass
        while (current != null) {
            val currentClass = current
            val field: Field? = runCatching { currentClass.getDeclaredField(name) }.getOrNull()
            if (field != null) {
                return runCatching {
                    field.isAccessible = true
                    field.get(receiver)
                }.getOrNull()
            }
            current = current.superclass
        }
        return null
    }

    private fun identity(value: Any?): String =
        if (value == null) "null" else "${value.javaClass.simpleName}@${Integer.toHexString(System.identityHashCode(value))}"
}

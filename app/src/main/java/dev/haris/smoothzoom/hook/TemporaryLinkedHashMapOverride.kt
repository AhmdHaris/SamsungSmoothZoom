package dev.haris.smoothzoom.hook

/**
 * A narrowly scoped, identity-checked LinkedHashMap override.
 *
 * Camera 17's ZoomView.H2 performs its exact `from_to` lookup after it constructs a range-based
 * fallback list. Installing a temporary exact-key value before H2 proceeds lets H2 select the
 * custom sample list through its own normal lookup. The override is restored immediately after
 * H2 returns; the Runnable created by H2 retains the selected ArrayList reference.
 *
 * Restore is compare-and-restore: if another writer replaced the value while the scope was active,
 * this helper does not overwrite that unexpected value.
 */
internal class TemporaryLinkedHashMapOverride<K : Any, V>(
    private val map: LinkedHashMap<K, V>,
    private val key: K,
    private val replacement: V
) {
    enum class RestoreResult { RESTORED, NOT_INSTALLED, CONFLICT }

    private var installed = false
    private var hadPreviousValue = false
    private var previousValue: V? = null

    val replacedExistingEntry: Boolean
        get() = hadPreviousValue

    fun install(): Boolean = synchronized(map) {
        if (installed) return@synchronized false
        hadPreviousValue = map.containsKey(key)
        previousValue = map[key]
        map[key] = replacement
        installed = true
        true
    }

    fun restore(): RestoreResult = synchronized(map) {
        if (!installed) return@synchronized RestoreResult.NOT_INSTALLED
        if (map[key] !== replacement) {
            installed = false
            return@synchronized RestoreResult.CONFLICT
        }
        if (hadPreviousValue) {
            @Suppress("UNCHECKED_CAST")
            map[key] = previousValue as V
        } else {
            map.remove(key)
        }
        installed = false
        previousValue = null
        RestoreResult.RESTORED
    }
}

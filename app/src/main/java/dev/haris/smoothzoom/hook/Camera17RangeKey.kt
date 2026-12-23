package dev.haris.smoothzoom.hook

/**
 * Pure parser for Camera 17's range-profile keys (`startLevel_endLevel`).
 *
 * The first and second components are directional bounds, not min/max values. Zoom-in keys
 * normally increase (for example 500_5000); zoom-out keys normally decrease (for example
 * 30000_500). The matching rules below mirror the predicates used by Camera 17's H2 method.
 */
internal object Camera17RangeKey {
    data class Bounds(val first: Int, val second: Int)

    fun parse(key: String): Bounds? {
        val separator = key.indexOf('_')
        if (separator <= 0 || separator != key.lastIndexOf('_') || separator == key.lastIndex) return null
        val first = key.substring(0, separator).toIntOrNull() ?: return null
        val second = key.substring(separator + 1).toIntOrNull() ?: return null
        if (first <= 0 || second <= 0 || first == second) return null
        return Bounds(first, second)
    }

    /** Returns true only when this directional profile encloses the complete requested move. */
    fun covers(key: String, fromLevel: Int, toLevel: Int): Boolean {
        if (fromLevel <= 0 || toLevel <= 0 || fromLevel == toLevel) return false
        val bounds = parse(key) ?: return false
        return if (fromLevel < toLevel) {
            bounds.first <= fromLevel && bounds.second >= toLevel
        } else {
            bounds.first >= fromLevel && bounds.second <= toLevel
        }
    }
}

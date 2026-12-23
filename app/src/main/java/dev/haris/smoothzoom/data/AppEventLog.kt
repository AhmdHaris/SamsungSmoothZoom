package dev.haris.smoothzoom.data

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AppEventLog(context: Context) {
    private val prefs = context.getSharedPreferences("smooth_zoom_app_logs", Context.MODE_PRIVATE)
    @Synchronized fun add(event: String) {
        val lines = read().toMutableList()
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
        lines.add("$stamp [APP] $event")
        prefs.edit().putString(KEY, lines.takeLast(500).joinToString("\n")).apply()
    }
    fun read(): List<String> = prefs.getString(KEY, "").orEmpty().lineSequence().filter { it.isNotBlank() }.toList()
    fun clear() { prefs.edit().remove(KEY).apply() }
    companion object { private const val KEY = "events" }
}

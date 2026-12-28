package com.smartscroll.accessibility

import android.content.Context
import android.provider.Settings

/**
 * Remembers that a run is going on, so one cut short by the phone closing SmartScroll can continue.
 * A stop by the user clears it, and a restart of the phone or [MAX_GAP_MS] without a sign of life voids it.
 */
internal class RunMemory(private val context: Context) {
    private val prefs = context.getSharedPreferences("run", Context.MODE_PRIVATE)

    fun beat(mode: RunMode) = prefs.edit()
        .putString(MODE, mode.name).putLong(AT, System.currentTimeMillis()).putInt(BOOT, bootCount()).apply()

    fun clear() = prefs.edit().remove(MODE).apply()

    /** The run to continue, or null. Not twice within a minute, so a repeating crash cannot loop. */
    fun interrupted(): RunMode? {
        val mode = RunMode.entries.firstOrNull { it.name == prefs.getString(MODE, null) } ?: return null
        val now = System.currentTimeMillis()
        if (now - prefs.getLong(AT, 0) !in 0..MAX_GAP_MS || prefs.getInt(BOOT, -1) != bootCount()) return null
        if (now - prefs.getLong(RESUMED, 0) in 0..60_000L) return null
        prefs.edit().putLong(RESUMED, now).apply()
        return mode
    }

    private fun bootCount() = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)

    companion object {
        const val BEAT_MS = 15_000L
        const val MAX_GAP_MS = 120_000L
        private const val MODE = "mode"
        private const val AT = "at"
        private const val BOOT = "boot"
        private const val RESUMED = "resumed"
    }
}

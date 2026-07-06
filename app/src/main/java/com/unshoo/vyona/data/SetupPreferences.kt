package com.unshoo.vyona.data

import android.content.Context

/**
 * Lightweight SharedPreferences helper for first-launch onboarding state.
 *
 * IMPORTANT — audio quality is stored in "AppSettings" prefs under key "audio_quality"
 * because that is exactly what NewPipeStreamExtractor.getPreferencesSnapshot() reads.
 * The values must match what selectBestStream() understands:
 *   "Data Saver" → minimum bitrate (Low)
 *   "Normal"     → median bitrate  (Standard)
 *   "High"       → maximum bitrate (High — fetches the best YouTube audio stream)
 */
class SetupPreferences(context: Context) {
    // Setup completion flag — separate prefs to avoid collision with AppSettings
    private val setupPrefs = context.getSharedPreferences("vyona_setup", Context.MODE_PRIVATE)

    // Audio quality lives in AppSettings so NewPipeStreamExtractor reads it directly
    private val appSettings = context.getSharedPreferences("AppSettings", Context.MODE_PRIVATE)

    // ── Setup completion ──────────────────────────────────────────────────────
    fun isSetupComplete(): Boolean = setupPrefs.getBoolean("setup_complete", false)
    fun markSetupComplete() = setupPrefs.edit().putBoolean("setup_complete", true).apply()

    // ── Theme mode ────────────────────────────────────────────────────────────
    /** "system" | "dark" | "light" */
    fun getThemeMode(): String = setupPrefs.getString("theme_mode", "system") ?: "system"
    fun setThemeMode(mode: String) = setupPrefs.edit().putString("theme_mode", mode).apply()

    // ── Audio quality ─────────────────────────────────────────────────────────
    /**
     * Values: "Data Saver" | "Normal" | "High"
     * Default "High" = NewPipe picks maxByOrNull { bitrate } — best possible YouTube audio.
     */
    fun getAudioQuality(): String = appSettings.getString("audio_quality", "High") ?: "High"
    fun setAudioQuality(quality: String) = appSettings.edit().putString("audio_quality", quality).apply()
}

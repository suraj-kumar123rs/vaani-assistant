package com.suraj.vaani

import android.content.Context

data class NamePreset(val name: String, val female: Boolean)

/** All user settings live here (SharedPreferences). */
class Prefs(context: Context) {

    private val sp = context.applicationContext
        .getSharedPreferences("vaani_prefs", Context.MODE_PRIVATE)

    var geminiKey: String
        get() = sp.getString("gemini_key", "") ?: ""
        set(v) = sp.edit().putString("gemini_key", v.trim()).apply()

    var model: String
        get() = (sp.getString("model", DEFAULT_MODEL) ?: DEFAULT_MODEL).ifBlank { DEFAULT_MODEL }
        set(v) = sp.edit().putString("model", v.trim()).apply()

    /** Optional. With a YouTube Data API key the first video plays directly. */
    var youtubeKey: String
        get() = sp.getString("youtube_key", "") ?: ""
        set(v) = sp.edit().putString("youtube_key", v.trim()).apply()

    var assistantName: String
        get() = (sp.getString("assistant_name", "Vaani") ?: "Vaani").ifBlank { "Vaani" }
        set(v) = sp.edit().putString("assistant_name", v.trim()).apply()

    /** Decides the Hindi verb forms the assistant uses for itself. */
    var female: Boolean
        get() = sp.getBoolean("female", true)
        set(v) = sp.edit().putBoolean("female", v).apply()

    var voiceName: String
        get() = sp.getString("voice_name", "") ?: ""
        set(v) = sp.edit().putString("voice_name", v).apply()

    var speechRate: Float
        get() = sp.getFloat("speech_rate", 0.9f)
        set(v) = sp.edit().putFloat("speech_rate", v).apply()

    /** One per line:  बेटा = Rahul Kumar */
    var nicknames: String
        get() = sp.getString("nicknames", "") ?: ""
        set(v) = sp.edit().putString("nicknames", v).apply()

    companion object {
        const val DEFAULT_MODEL = "gemini-3.5-flash-lite"

        val NAME_PRESETS = listOf(
            NamePreset("Vaani", true),
            NamePreset("Jarvis", false),
            NamePreset("Suraj", false),
            NamePreset("Laxmi", true),
            NamePreset("Mitra", false),
            NamePreset("Sakhi", true),
        )
    }
}

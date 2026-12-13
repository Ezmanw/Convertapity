package com.convertapity.app

import android.content.Context

/** Small persisted settings: how to save, and the formats you last used. */
class Settings(private val context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var askEveryTime: Boolean
        get() = prefs.getBoolean("ask_every_time", false)
        set(v) { prefs.edit().putBoolean("ask_every_time", v).apply() }

    var lastFormat: OutputFormat
        get() = prefs.getString("format", null)?.let { runCatching { OutputFormat.valueOf(it) }.getOrNull() } ?: OutputFormat.MP3
        set(v) { prefs.edit().putString("format", v.name).apply() }

    fun loadFrames(): FrameOptions = FrameOptions(
        format = prefs.getString("frame_format", null)?.let { runCatching { OutputFormat.valueOf(it) }.getOrNull() } ?: OutputFormat.PNG,
        fps = prefs.getFloat("frame_fps", 1f),
        halfSize = prefs.getBoolean("frame_half", false),
    )

    fun saveFrames(f: FrameOptions) {
        prefs.edit().putString("frame_format", f.format.name).putFloat("frame_fps", f.fps).putBoolean("frame_half", f.halfSize).apply()
    }
}

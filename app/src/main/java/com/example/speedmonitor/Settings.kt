package com.example.speedmonitor

import android.content.Context
import android.graphics.Color

/** A full color set used across the app. */
data class Palette(
    val name: String,
    val bg: Int,
    val card: Int,
    val primary: Int,
    val text: Int,
    val muted: Int,
    val ok: Int,
    val warn: Int,
    val warnBg: Int
)

object Themes {
    private fun c(hex: String) = Color.parseColor(hex)

    val all = listOf(
        Palette("Ocean", c("#EAF4FB"), c("#FFFFFF"), c("#0D6EFD"), c("#0B2540"), c("#5B6B7F"),
            c("#1B873F"), c("#B3261E"), c("#FDECEA")),
        Palette("Sunset", c("#FFF4EC"), c("#FFFFFF"), c("#E8590C"), c("#3A1C0D"), c("#8A5A44"),
            c("#2B8A3E"), c("#C92A2A"), c("#FFE3E3")),
        Palette("Forest", c("#EEF6EE"), c("#FFFFFF"), c("#2F9E44"), c("#13301A"), c("#5C7A63"),
            c("#2F9E44"), c("#B3261E"), c("#FDECEA")),
        Palette("Night", c("#0F1420"), c("#1B2233"), c("#4C9EFF"), c("#E8EDF7"), c("#8D9AB3"),
            c("#4ADE80"), c("#FF6B6B"), c("#3A1F24"))
    )
}

/** One-tap setups for common situations. */
enum class Preset(
    val label: String,
    val autoCheck: Boolean,
    val intervalSec: Int,
    val thresholdMbps: Float
) {
    TRAVEL("Train / travel", true, 30, 3f),
    BALANCED("Balanced", true, 60, 5f),
    SAVER("Data saver", false, 300, 5f)
}

/** Saved user settings. */
class Settings(context: Context) {

    companion object {
        val INTERVALS = listOf(30, 60, 120, 300)
    }

    private val prefs = context.getSharedPreferences("speed_prefs", Context.MODE_PRIVATE)

    var autoCheck: Boolean
        get() = prefs.getBoolean("autoCheck", false)
        set(value) {
            prefs.edit().putBoolean("autoCheck", value).apply()
        }

    var intervalSec: Int
        get() = prefs.getInt("intervalSec", 60)
        set(value) {
            prefs.edit().putInt("intervalSec", value).apply()
        }

    var thresholdMbps: Float
        get() = prefs.getFloat("thresholdMbps", 5f)
        set(value) {
            prefs.edit().putFloat("thresholdMbps", value).apply()
        }

    var themeIndex: Int
        get() = prefs.getInt("themeIndex", 0).coerceIn(0, Themes.all.lastIndex)
        set(value) {
            prefs.edit().putInt("themeIndex", value).apply()
        }

    fun palette(): Palette = Themes.all[themeIndex]

    fun applyPreset(p: Preset) {
        autoCheck = p.autoCheck
        intervalSec = p.intervalSec
        thresholdMbps = p.thresholdMbps
    }

    /** Changes when any setting changes, so screens know to rebuild. */
    fun snapshot(): String = "$autoCheck|$intervalSec|$thresholdMbps|$themeIndex"
}

package com.example.speedmonitor

import android.content.Context
import android.graphics.Color

/** A full color set used across the app. [neon] switches on the sci-fi look. */
data class Palette(
    val name: String,
    val bg: Int,
    val card: Int,
    val primary: Int,
    val text: Int,
    val muted: Int,
    val ok: Int,
    val warn: Int,
    val warnBg: Int,
    val stroke: Int = Color.TRANSPARENT,
    val neon: Boolean = false
)

object Themes {
    private fun c(hex: String) = Color.parseColor(hex)

    val all = listOf(
        Palette("Sci-Fi", c("#050A14"), c("#0B1624"), c("#00E5FF"), c("#D8F7FF"), c("#5E8CA3"),
            c("#00FF9C"), c("#FF2E63"), c("#2A0A14"), stroke = c("#1E6F80"), neon = true),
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
    val thresholdMbps: Float,
    val suggest: Boolean
) {
    TRAVEL("Train / travel", true, 30, 3f, true),
    BALANCED("Balanced", true, 60, 5f, true),
    SAVER("Data saver", false, 300, 5f, false)
}

/** Saved user settings. */
class Settings(context: Context) {

    companion object {
        val INTERVALS = listOf(30, 60, 120, 300)
        const val BG_GRID = 0
        const val BG_PLAIN = 1
        const val BG_PHOTO = 2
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

    /** Suggest a faster network when one is found. The user always switches by hand. */
    var suggestNetwork: Boolean
        get() = prefs.getBoolean("suggestNetwork", true)
        set(value) {
            prefs.edit().putBoolean("suggestNetwork", value).apply()
        }

    var backgroundMode: Int
        get() = prefs.getInt("backgroundMode", BG_GRID)
        set(value) {
            prefs.edit().putInt("backgroundMode", value).apply()
        }

    var backgroundUri: String?
        get() = prefs.getString("backgroundUri", null)
        set(value) {
            prefs.edit().putString("backgroundUri", value).apply()
        }

    /** Pop the speed window out when the user leaves the app. */
    var popOnHome: Boolean
        get() = prefs.getBoolean("popOnHome", false)
        set(value) {
            prefs.edit().putBoolean("popOnHome", value).apply()
        }

    /** Travel mode: a movable circular speed meter over other apps, shown while the screen is on. */
    var travelMode: Boolean
        get() = prefs.getBoolean("travelMode", false)
        set(value) {
            prefs.edit().putBoolean("travelMode", value).apply()
        }

    /** Show the live speed label over other apps (needs "Display over other apps"). */
    var liveOverlay: Boolean
        get() = prefs.getBoolean("liveOverlay", false)
        set(value) {
            prefs.edit().putBoolean("liveOverlay", value).apply()
        }

    fun palette(): Palette = Themes.all[themeIndex]

    fun applyPreset(p: Preset) {
        autoCheck = p.autoCheck
        intervalSec = p.intervalSec
        thresholdMbps = p.thresholdMbps
        suggestNetwork = p.suggest
        travelMode = p == Preset.TRAVEL
    }

    /** Only the values that change how the main page looks. Toggles do not rebuild the page. */
    fun uiSnapshot(): String = listOf(themeIndex, backgroundMode, backgroundUri, thresholdMbps).joinToString("|")

    /** Changes when any setting changes. */
    fun snapshot(): String = listOf(
        autoCheck, intervalSec, thresholdMbps, themeIndex,
        suggestNetwork, backgroundMode, backgroundUri, popOnHome, liveOverlay, travelMode
    ).joinToString("|")
}

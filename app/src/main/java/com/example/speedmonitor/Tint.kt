package com.example.speedmonitor

import android.content.res.ColorStateList
import android.graphics.Color
import android.view.ViewGroup
import android.widget.Switch

/** Gives every switch in the tree a visible thumb and track on the dark themes. */
fun tintSwitches(group: ViewGroup, pal: Palette) {
    for (i in 0 until group.childCount) {
        val child = group.getChildAt(i)
        when (child) {
            is Switch -> styleSwitch(child, pal)
            is ViewGroup -> tintSwitches(child, pal)
        }
    }
}

private fun styleSwitch(s: Switch, pal: Palette) {
    val states = arrayOf(
        intArrayOf(android.R.attr.state_checked),
        intArrayOf(-android.R.attr.state_checked)
    )
    // On: bright accent thumb on a glowing track. Off: light thumb on a muted track.
    s.thumbTintList = ColorStateList(states, intArrayOf(pal.primary, pal.text))
    s.trackTintList = ColorStateList(
        states,
        intArrayOf(withAlpha(pal.primary, 120), withAlpha(pal.muted, 110))
    )
}

private fun withAlpha(color: Int, alpha: Int): Int =
    Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))

package com.example.speedmonitor

/** Values shared between the app and the floating live-speed label. */
object LiveState {
    @Volatile var currentLabel: String = "Current"
    @Volatile var currentMbps: Double? = null
    @Volatile var bestLabel: String? = null
    @Volatile var bestMbps: Double? = null
}

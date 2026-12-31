package com.example.speedmonitor

/** Values shared between the app and the floating live-speed label and meter. */
object LiveState {
    /** Download speed being used right now, in bits per second (the same reading as the status bar). */
    @Volatile var liveDownBps: Double = 0.0
    @Volatile var currentLabel: String = "Current"
    @Volatile var currentMbps: Double? = null
    @Volatile var bestLabel: String? = null
    @Volatile var bestMbps: Double? = null
}

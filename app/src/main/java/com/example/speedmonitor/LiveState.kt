package com.example.speedmonitor

/** Values shared between the app and the floating live-speed label and meter. */
object LiveState {
    /**
     * How many of this app's own screens (main page, settings) are resumed right now.
     * The floating views hide while this is above zero, because those screens already
     * show the same numbers and the floats would cover their buttons and text.
     */
    @Volatile var appResumed: Int = 0

    @Volatile var currentLabel: String = "Current"
    @Volatile var currentMbps: Double? = null
    @Volatile var bestLabel: String? = null
    @Volatile var bestMbps: Double? = null
}

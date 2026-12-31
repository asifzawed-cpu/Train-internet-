package com.example.speedmonitor

import android.net.TrafficStats

/**
 * Reads the phone's total traffic and turns it into a rate in bytes per second,
 * the same unit the status bar uses (KB/S). Shared by the app and the floating views.
 */
object TrafficMeter {
    private const val MIN_GAP_MS = 500L

    private var lastRx = -1L
    private var lastTx = -1L
    private var lastTime = 0L
    private var lastDown = 0.0
    private var lastUp = 0.0

    /** Returns (download, upload) in bytes per second. Calls closer than 0.5 s reuse the last value. */
    @Synchronized
    fun sample(): Pair<Double, Double> {
        val now = System.currentTimeMillis()
        if (lastTime != 0L && now - lastTime < MIN_GAP_MS) return lastDown to lastUp
        val rx = TrafficStats.getTotalRxBytes()
        val tx = TrafficStats.getTotalTxBytes()
        if (lastRx >= 0 && rx >= 0 && now > lastTime) {
            val secs = (now - lastTime) / 1000.0
            lastDown = maxOf(0L, rx - lastRx) / secs
            lastUp = maxOf(0L, tx - lastTx) / secs
        }
        lastRx = rx
        lastTx = tx
        lastTime = now
        return lastDown to lastUp
    }

    /** Formats bytes per second like the status bar: "388 KB/s", or "1.2 MB/s" when large. */
    fun format(bytesPerSec: Double): String {
        val kb = bytesPerSec / 1024
        return if (kb >= 1024) "%.1f MB/s".format(kb / 1024) else "%.0f KB/s".format(kb)
    }
}

package com.example.speedmonitor

import java.net.HttpURLConnection
import java.net.URL

data class SpeedResult(
    val downMbps: Double,
    val upMbps: Double,
    val pingMs: Long,
    val error: String? = null
)

/**
 * Simple speed test using Cloudflare's public speed endpoints.
 * Call run() from a background thread only.
 */
object SpeedTest {
    private const val BASE = "https://speed.cloudflare.com"
    private const val DOWN_BYTES = 5_000_000
    private const val UP_BYTES = 2_000_000

    fun run(): SpeedResult = try {
        val ping = measurePing()
        val down = measureDownload()
        val up = measureUpload()
        SpeedResult(down, up, ping)
    } catch (e: Exception) {
        SpeedResult(0.0, 0.0, 0, e.message ?: e.javaClass.simpleName)
    }

    private fun measurePing(): Long {
        val start = System.nanoTime()
        val conn = (URL("$BASE/__down?bytes=0").openConnection() as HttpURLConnection).apply {
            connectTimeout = 5000
            readTimeout = 5000
        }
        conn.inputStream.use { it.readBytes() }
        conn.disconnect()
        return (System.nanoTime() - start) / 1_000_000
    }

    private fun measureDownload(): Double {
        val conn = (URL("$BASE/__down?bytes=$DOWN_BYTES").openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 15000
        }
        val start = System.nanoTime()
        var total = 0L
        conn.inputStream.use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                total += n
            }
        }
        conn.disconnect()
        return mbps(total, System.nanoTime() - start)
    }

    private fun measureUpload(): Double {
        val payload = ByteArray(UP_BYTES) { 1 }
        val conn = (URL("$BASE/__up").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 8000
            readTimeout = 15000
            setFixedLengthStreamingMode(payload.size)
            setRequestProperty("Content-Type", "application/octet-stream")
        }
        val start = System.nanoTime()
        conn.outputStream.use { it.write(payload) }
        conn.responseCode
        conn.disconnect()
        return mbps(payload.size.toLong(), System.nanoTime() - start)
    }

    private fun mbps(bytes: Long, nanos: Long): Double {
        val seconds = nanos / 1e9
        return if (seconds <= 0) 0.0 else bytes * 8 / seconds / 1_000_000
    }
}

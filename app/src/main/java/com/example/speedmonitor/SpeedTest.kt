package com.example.speedmonitor

import android.net.Network
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Each value is null when that check failed. [error] lists the failed checks. */
data class SpeedResult(
    val downMbps: Double?,
    val upMbps: Double?,
    val pingMs: Long?,
    val error: String? = null
)

/**
 * Speed test using Cloudflare's public endpoints.
 * Pass a [Network] to test that connection (for example Wi-Fi vs mobile data).
 * Each check runs on its own, so one failure does not hide the others.
 * Call run() from a background thread only.
 */
object SpeedTest {
    private const val BASE = "https://speed.cloudflare.com"
    private const val DOWN_BYTES = 8_000_000
    private const val UP_BYTES = 1_000_000
    private const val CHUNK = 16 * 1024
    private const val TIMEOUT_MS = 15_000

    fun run(network: Network? = null): SpeedResult {
        val errors = mutableListOf<String>()
        val ping = attempt("ping", errors) { measurePing(network) }
        val down = attempt("download", errors) { measureDownload(network) }
        val up = attempt("upload", errors) { measureUpload(network) }
        return SpeedResult(
            downMbps = down,
            upMbps = up,
            pingMs = ping,
            error = if (errors.isEmpty()) null else errors.joinToString(", ")
        )
    }

    /** Runs a check, retrying once on failure. Records a short message if it still fails. */
    private fun <T> attempt(name: String, errors: MutableList<String>, block: () -> T): T? {
        repeat(2) { tryNo ->
            try {
                return block()
            } catch (e: Exception) {
                if (tryNo == 1) {
                    errors += "$name failed (${e.message ?: "network error"})"
                } else {
                    Thread.sleep(500)
                }
            }
        }
        return null
    }

    private fun open(url: String, network: Network?): HttpURLConnection {
        val raw = if (network != null) network.openConnection(URL(url)) else URL(url).openConnection()
        return (raw as HttpURLConnection).apply {
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            useCaches = false
            setRequestProperty("Cache-Control", "no-cache")
        }
    }

    private fun measurePing(network: Network?): Long {
        val conn = open("$BASE/__down?bytes=0", network)
        try {
            val start = System.nanoTime()
            conn.inputStream.use { it.readBytes() }
            return (System.nanoTime() - start) / 1_000_000
        } finally {
            conn.disconnect()
        }
    }

    private fun measureDownload(network: Network?): Double {
        val conn = open("$BASE/__down?bytes=$DOWN_BYTES", network)
        try {
            val start = System.nanoTime()
            var total = 0L
            conn.inputStream.use { input ->
                val buffer = ByteArray(CHUNK)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    total += n
                }
            }
            return mbps(total, System.nanoTime() - start)
        } finally {
            conn.disconnect()
        }
    }

    private fun measureUpload(network: Network?): Double {
        val payload = ByteArray(UP_BYTES) { (it % 251).toByte() }
        val conn = open("$BASE/__up", network).apply {
            requestMethod = "POST"
            doOutput = true
            // Chunked streaming avoids the "connection abort" seen with a fixed length body.
            setChunkedStreamingMode(CHUNK)
            setRequestProperty("Content-Type", "application/octet-stream")
        }
        try {
            val start = System.nanoTime()
            conn.outputStream.use { out ->
                var offset = 0
                while (offset < payload.size) {
                    val len = minOf(CHUNK, payload.size - offset)
                    out.write(payload, offset, len)
                    offset += len
                }
                out.flush()
            }
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            return mbps(payload.size.toLong(), System.nanoTime() - start)
        } finally {
            conn.disconnect()
        }
    }

    private fun mbps(bytes: Long, nanos: Long): Double {
        val seconds = nanos / 1e9
        return if (seconds <= 0) 0.0 else bytes * 8 / seconds / 1_000_000
    }
}

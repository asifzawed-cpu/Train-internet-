package com.example.speedmonitor

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Bundle
import android.telephony.TelephonyManager
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    companion object {
        const val THRESHOLD_MBPS = 5.0
        const val AUTO_INTERVAL_MS = 60_000L
        const val HISTORY_SIZE = 5

        private val COLOR_BG = Color.parseColor("#F3F5F9")
        private val COLOR_PRIMARY = Color.parseColor("#1565C0")
        private val COLOR_TEXT = Color.parseColor("#1A1F2B")
        private val COLOR_MUTED = Color.parseColor("#6B7280")
        private val COLOR_OK = Color.parseColor("#2E7D32")
        private val COLOR_WARN = Color.parseColor("#B3261E")
        private val COLOR_WARN_BG = Color.parseColor("#FDECEA")
    }

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var autoJob: Job? = null
    private var testing = false
    private val history = mutableListOf<String>()
    private var currentCaps: NetworkCapabilities? = null

    private val density by lazy { resources.displayMetrics.density }
    private val connectivity by lazy {
        getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    }

    private lateinit var networkValue: TextView
    private lateinit var linkValue: TextView
    private lateinit var downValue: TextView
    private lateinit var upValue: TextView
    private lateinit var pingValue: TextView
    private lateinit var statusText: TextView
    private lateinit var progress: ProgressBar
    private lateinit var testButton: Button
    private lateinit var warningCard: TextView
    private lateinit var historyText: TextView

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            currentCaps = caps
            runOnUiThread { refreshNetworkText() }
        }

        override fun onLost(network: Network) {
            currentCaps = null
            runOnUiThread { refreshNetworkText() }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(20), dp(16), dp(24))
        }
        val scroll = ScrollView(this).apply {
            setBackgroundColor(COLOR_BG)
            addView(content)
        }

        content.addView(text("Speed Monitor", 26f, COLOR_TEXT, bold = true))
        content.addView(text("Live network status and speed checks", 14f, COLOR_MUTED), lp(16))

        // Network card
        val netCard = card()
        netCard.addView(label("NETWORK"))
        networkValue = text("Checking...", 18f, COLOR_TEXT, bold = true)
        linkValue = text("", 14f, COLOR_MUTED)
        netCard.addView(networkValue)
        netCard.addView(linkValue)
        content.addView(netCard, lp(12))

        // Metric tiles
        val metrics = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        downValue = text("--", 18f, COLOR_TEXT, bold = true)
        upValue = text("--", 18f, COLOR_TEXT, bold = true)
        pingValue = text("--", 18f, COLOR_TEXT, bold = true)
        metrics.addView(card().apply {
            addView(label("DOWNLOAD")); addView(downValue)
        }, weightLp(8))
        metrics.addView(card().apply {
            addView(label("UPLOAD")); addView(upValue)
        }, weightLp(8))
        metrics.addView(card().apply {
            addView(label("PING")); addView(pingValue)
        }, weightLp(0))
        content.addView(metrics, lp(12))

        // Warning card (hidden until needed)
        warningCard = text("", 15f, COLOR_WARN).apply {
            background = rounded(COLOR_WARN_BG, 14)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            visibility = View.GONE
        }
        content.addView(warningCard, lp(12))

        // Test controls
        val controls = card()
        progress = ProgressBar(this).apply { visibility = View.GONE }
        statusText = text("Ready", 15f, COLOR_MUTED, bold = true)
        controls.addView(statusText)
        controls.addView(progress, lp(8))
        testButton = Button(this).apply {
            text = "Test speed now"
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = rounded(COLOR_PRIMARY, 12)
            setOnClickListener { scope.launch { testAndShow() } }
        }
        controls.addView(testButton, lp(12))
        val autoSwitch = Switch(this).apply {
            text = "Auto-check every 60 seconds"
            setTextColor(COLOR_TEXT)
            setOnCheckedChangeListener { _, on -> if (on) startAuto() else stopAuto() }
        }
        controls.addView(autoSwitch, lp(0))
        content.addView(controls, lp(12))

        // History
        val historyCard = card()
        historyCard.addView(label("RECENT TESTS"))
        historyText = text("No tests yet", 14f, COLOR_MUTED)
        historyCard.addView(historyText)
        content.addView(historyCard, lp(12))

        content.addView(
            text("Warning appears when download is below $THRESHOLD_MBPS Mbps. Tests use a small amount of data.",
                12f, COLOR_MUTED)
        )

        setContentView(scroll)
        requestPermissions(arrayOf(Manifest.permission.READ_PHONE_STATE), 1)
        connectivity.registerDefaultNetworkCallback(networkCallback)
        refreshNetworkText()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshNetworkText()
    }

    override fun onDestroy() {
        connectivity.unregisterNetworkCallback(networkCallback)
        stopAuto()
        scope.cancel()
        super.onDestroy()
    }

    private fun refreshNetworkText() {
        val caps = currentCaps
        if (caps == null) {
            networkValue.text = "Offline"
            networkValue.setTextColor(COLOR_WARN)
            linkValue.text = "No internet connection"
            return
        }
        networkValue.setTextColor(COLOR_TEXT)
        networkValue.text = when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile data - ${cellularGeneration()}"
            else -> "Other network"
        }
        val linkMbps = caps.linkDownstreamBandwidthKbps / 1000
        linkValue.text = "Link estimate: $linkMbps Mbps"
    }

    @Suppress("MissingPermission")
    private fun cellularGeneration(): String {
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) ==
                PackageManager.PERMISSION_GRANTED
        if (!granted) return "allow phone permission to see 5G/4G"
        val tm = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        return when (tm.dataNetworkType) {
            TelephonyManager.NETWORK_TYPE_NR -> "5G"
            TelephonyManager.NETWORK_TYPE_LTE -> "4G (LTE)"
            TelephonyManager.NETWORK_TYPE_UNKNOWN -> "signal unknown"
            else -> "3G or older"
        }
    }

    private suspend fun testAndShow() {
        if (testing) return
        setTesting(true)
        try {
            val result = withContext(Dispatchers.IO) { SpeedTest.run() }
            showResult(result)
        } finally {
            setTesting(false)
        }
    }

    private fun setTesting(on: Boolean) {
        testing = on
        testButton.isEnabled = !on
        testButton.text = if (on) "Testing..." else "Test speed now"
        progress.visibility = if (on) View.VISIBLE else View.GONE
        if (on) {
            statusText.setTextColor(COLOR_MUTED)
            statusText.text = "Running download, upload and ping..."
        }
    }

    private fun showResult(r: SpeedResult) {
        downValue.text = mbpsText(r.downMbps)
        upValue.text = mbpsText(r.upMbps)
        pingValue.text = r.pingMs?.let { "$it ms" } ?: "--"

        val slow = r.downMbps != null && r.downMbps < THRESHOLD_MBPS
        val failed = r.error != null
        statusText.text = when {
            r.downMbps == null && r.upMbps == null -> "Test failed"
            failed -> "Partial result"
            slow -> "Slow connection"
            else -> "Connection looks good"
        }
        statusText.setTextColor(if (slow || failed) COLOR_WARN else COLOR_OK)

        val warnings = mutableListOf<String>()
        if (slow) warnings += "Download is below $THRESHOLD_MBPS Mbps. Wait for a stronger signal or move to a better spot."
        if (failed) warnings += "Some checks failed: ${r.error}. Check your signal and try again."
        warningCard.text = warnings.joinToString("\n\n")
        warningCard.visibility = if (warnings.isEmpty()) View.GONE else View.VISIBLE

        val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        history.add(0, "$time   Down ${mbpsText(r.downMbps)}   Up ${mbpsText(r.upMbps)}")
        while (history.size > HISTORY_SIZE) history.removeAt(history.size - 1)
        historyText.text = history.joinToString("\n")
    }

    private fun mbpsText(value: Double?): String =
        value?.let { "%.1f Mbps".format(it) } ?: "--"

    private fun startAuto() {
        autoJob?.cancel()
        autoJob = scope.launch {
            while (isActive) {
                testAndShow()
                delay(AUTO_INTERVAL_MS)
            }
        }
    }

    private fun stopAuto() {
        autoJob?.cancel()
        autoJob = null
    }

    // ---- UI helpers ----

    private fun dp(v: Int): Int = (v * density).toInt()

    private fun rounded(color: Int, radiusDp: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(14), dp(16), dp(14))
        background = rounded(Color.WHITE, 14)
    }

    private fun text(value: String, size: Float, color: Int, bold: Boolean = false): TextView =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

    private fun label(value: String): TextView =
        text(value, 11f, COLOR_MUTED, bold = true).apply { setPadding(0, 0, 0, dp(4)) }

    private fun lp(bottomDp: Int): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { setMargins(0, 0, 0, dp(bottomDp)) }

    private fun weightLp(endDp: Int): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            .apply { setMargins(0, 0, dp(endDp), dp(12)) }
}

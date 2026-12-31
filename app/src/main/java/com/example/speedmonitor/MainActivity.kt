package com.example.speedmonitor

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Bundle
import android.telephony.TelephonyManager
import android.view.Menu
import android.view.MenuItem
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
        const val SETTINGS_MENU_ID = 1
        const val HISTORY_SIZE = 5
        const val RETEST_AFTER_CHANGE_MS = 15_000L
    }

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private lateinit var settings: Settings
    private lateinit var pal: Palette
    private lateinit var ui: Ui

    private var autoJob: Job? = null
    private var testing = false
    private var builtWith: String? = null
    private var lastTransport: String? = null
    private var lastTestAt = 0L
    private var currentCaps: NetworkCapabilities? = null
    private val history = mutableListOf<String>()

    private val connectivity by lazy {
        getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    }

    private lateinit var networkValue: TextView
    private lateinit var linkValue: TextView
    private lateinit var statusText: TextView
    private lateinit var downValue: TextView
    private lateinit var upValue: TextView
    private lateinit var pingValue: TextView
    private lateinit var warningCard: TextView
    private lateinit var progress: ProgressBar
    private lateinit var testButton: Button
    private lateinit var historyText: TextView

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            currentCaps = caps
            runOnUiThread { onNetworkUpdate() }
        }

        override fun onLost(network: Network) {
            currentCaps = null
            runOnUiThread { onNetworkUpdate() }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = Settings(this)
        pal = settings.palette()
        ui = Ui(this, pal)
        builtWith = settings.snapshot()

        actionBar?.setBackgroundDrawable(ColorDrawable(pal.primary))
        title = "Speed Monitor"

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24))
        }

        // Hero card: network and status
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(18), ui.dp(18), ui.dp(18), ui.dp(18))
            background = ui.rounded(pal.primary, 18)
        }
        networkValue = ui.text("Checking...", 22f, Color.WHITE, bold = true)
        linkValue = ui.text("", 14f, Color.WHITE)
        statusText = ui.text("Ready", 14f, pal.text, bold = true).apply {
            background = ui.rounded(Color.WHITE, 20)
            setPadding(ui.dp(12), ui.dp(6), ui.dp(12), ui.dp(6))
        }
        hero.addView(networkValue)
        hero.addView(linkValue, ui.lp(12))
        hero.addView(statusText, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        content.addView(hero, ui.lp(12))

        // Metric tiles
        downValue = ui.text("--", 18f, pal.text, bold = true)
        upValue = ui.text("--", 18f, pal.text, bold = true)
        pingValue = ui.text("--", 18f, pal.text, bold = true)
        val metrics = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        metrics.addView(ui.card().apply { addView(ui.label("Download")); addView(downValue) }, ui.weightLp(8))
        metrics.addView(ui.card().apply { addView(ui.label("Upload")); addView(upValue) }, ui.weightLp(8))
        metrics.addView(ui.card().apply { addView(ui.label("Ping")); addView(pingValue) }, ui.weightLp(0))
        content.addView(metrics, ui.lp(12))

        // Warning card (hidden until needed)
        warningCard = ui.text("", 15f, pal.warn).apply {
            background = ui.rounded(pal.warnBg, 14)
            setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12))
            visibility = View.GONE
        }
        content.addView(warningCard, ui.lp(12))

        // Controls
        content.addView(ui.card().apply {
            progress = ProgressBar(this@MainActivity).apply { visibility = View.GONE }
            testButton = Button(this@MainActivity).apply {
                text = "Test speed now"
                isAllCaps = false
                setTextColor(Color.WHITE)
                background = ui.rounded(pal.primary, 12)
                setOnClickListener { scope.launch { testAndShow() } }
            }
            addView(progress, ui.lp(8))
            addView(testButton, ui.lp(12))
            addView(Switch(this@MainActivity).apply {
                text = "Check automatically while open"
                setTextColor(pal.text)
                isChecked = settings.autoCheck
                setOnCheckedChangeListener { _, on ->
                    settings.autoCheck = on
                    builtWith = settings.snapshot()
                    if (on) startAuto() else stopAuto()
                }
            })
        }, ui.lp(12))

        // History
        content.addView(ui.card().apply {
            addView(ui.label("Recent tests"))
            historyText = ui.text("No tests yet", 14f, pal.muted)
            addView(historyText)
        }, ui.lp(12))

        content.addView(ui.text(
            "Warning when download is below ${settings.thresholdMbps.toInt()} Mbps. " +
                    "Change this in Settings.",
            12f, pal.muted
        ))

        val scroll = ScrollView(this).apply {
            setBackgroundColor(pal.bg)
            addView(content)
        }
        setContentView(scroll)

        requestPermissions(arrayOf(Manifest.permission.READ_PHONE_STATE), 1)
        connectivity.registerDefaultNetworkCallback(networkCallback)
        onNetworkUpdate()
    }

    override fun onResume() {
        super.onResume()
        // Settings may have changed on the settings screen; rebuild with the new values.
        if (builtWith != settings.snapshot()) {
            recreate()
            return
        }
        if (settings.autoCheck) startAuto()
    }

    override fun onPause() {
        stopAuto()
        super.onPause()
    }

    override fun onDestroy() {
        connectivity.unregisterNetworkCallback(networkCallback)
        scope.cancel()
        super.onDestroy()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(0, SETTINGS_MENU_ID, 0, "Settings")
            .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == SETTINGS_MENU_ID) {
            startActivity(Intent(this, SettingsActivity::class.java))
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        onNetworkUpdate()
    }

    // ---- Network ----

    private fun onNetworkUpdate() {
        val caps = currentCaps
        if (caps == null) {
            networkValue.text = "Offline"
            linkValue.text = "No connection right now"
            setStatus("Offline. Will test when connected.", pal.warn)
            lastTransport = null
            return
        }
        val key = transportKey(caps)
        networkValue.text = if (key == "Mobile data") "Mobile data - ${cellularGeneration()}" else key
        linkValue.text = "Link estimate: ${caps.linkDownstreamBandwidthKbps / 1000} Mbps"

        // Re-test when the network changes, e.g. from Wi-Fi to mobile data on a train.
        val previous = lastTransport
        lastTransport = key
        val recentlyTested = System.currentTimeMillis() - lastTestAt < RETEST_AFTER_CHANGE_MS
        if (previous != key && settings.autoCheck && !recentlyTested) {
            setStatus("Network changed to $key. Re-testing...", pal.muted)
            scope.launch { testAndShow() }
        }
    }

    private fun transportKey(caps: NetworkCapabilities): String = when {
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile data"
        else -> "Other network"
    }

    @Suppress("MissingPermission")
    private fun cellularGeneration(): String {
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) ==
                PackageManager.PERMISSION_GRANTED
        if (!granted) return "allow phone permission to see 5G/4G"
        val tm = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        return when (tm.dataNetworkType) {
            TelephonyManager.NETWORK_TYPE_NR -> "5G"
            TelephonyManager.NETWORK_TYPE_LTE -> "4G"
            TelephonyManager.NETWORK_TYPE_UNKNOWN -> "signal unknown"
            else -> "3G or older"
        }
    }

    // ---- Speed test ----

    private suspend fun testAndShow() {
        if (testing) return
        lastTestAt = System.currentTimeMillis()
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
        if (on) setStatus("Testing download, upload and ping...", pal.muted)
    }

    private fun showResult(r: SpeedResult) {
        downValue.text = mbpsText(r.downMbps)
        upValue.text = mbpsText(r.upMbps)
        pingValue.text = r.pingMs?.let { "$it ms" } ?: "--"

        val threshold = settings.thresholdMbps.toDouble()
        val slow = r.downMbps != null && r.downMbps < threshold
        val failed = r.error != null
        when {
            r.downMbps == null && r.upMbps == null -> setStatus("Test failed", pal.warn)
            failed -> setStatus("Partial result", pal.warn)
            slow -> setStatus("Slow connection", pal.warn)
            else -> setStatus("Connection looks good", pal.ok)
        }

        val warnings = mutableListOf<String>()
        if (slow) warnings += "Download is below ${threshold.toInt()} Mbps. Wait for a stronger signal or move to a better spot."
        if (failed) warnings += "Some checks failed (${r.error}). Check your signal and try again."
        warningCard.text = warnings.joinToString("\n\n")
        warningCard.visibility = if (warnings.isEmpty()) View.GONE else View.VISIBLE

        val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        history.add(0, "$time   Down ${mbpsText(r.downMbps)}   Up ${mbpsText(r.upMbps)}")
        while (history.size > HISTORY_SIZE) history.removeAt(history.size - 1)
        historyText.text = history.joinToString("\n")
    }

    private fun setStatus(message: String, color: Int) {
        statusText.text = message
        statusText.setTextColor(color)
    }

    private fun mbpsText(value: Double?): String =
        value?.let { "%.1f Mbps".format(it) } ?: "--"

    // ---- Auto-check ----

    private fun startAuto() {
        autoJob?.cancel()
        autoJob = scope.launch {
            while (isActive) {
                testAndShow()
                delay(settings.intervalSec * 1000L)
            }
        }
    }

    private fun stopAuto() {
        autoJob?.cancel()
        autoJob = null
    }
}

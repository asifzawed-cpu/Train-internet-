package com.example.speedmonitor

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Bundle
import android.telephony.TelephonyManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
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

class MainActivity : Activity() {

    companion object {
        const val THRESHOLD_MBPS = 5.0
        const val AUTO_INTERVAL_MS = 60_000L
    }

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var autoJob: Job? = null

    private lateinit var networkText: TextView
    private lateinit var speedText: TextView
    private lateinit var warningText: TextView

    private val connectivity by lazy {
        getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    }

    private var currentCaps: NetworkCapabilities? = null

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

        val pad = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        networkText = TextView(this).apply { textSize = 18f }
        speedText = TextView(this).apply {
            textSize = 20f
            setPadding(0, pad, 0, pad)
            text = "Tap 'Test speed now' to check."
        }
        warningText = TextView(this).apply {
            textSize = 16f
            setTextColor(Color.RED)
        }
        val testButton = Button(this).apply {
            text = "Test speed now"
            setOnClickListener { scope.launch { testAndShow() } }
        }
        val autoCheck = CheckBox(this).apply {
            text = "Auto-check every 60 seconds (uses some data)"
            setOnCheckedChangeListener { _, checked ->
                if (checked) startAuto() else stopAuto()
            }
        }
        val hint = TextView(this).apply {
            textSize = 14f
            text = "A warning appears when download is below $THRESHOLD_MBPS Mbps."
        }

        listOf(networkText, speedText, warningText, testButton, autoCheck, hint)
            .forEach { root.addView(it) }
        setContentView(root)

        requestPermissions(arrayOf(Manifest.permission.READ_PHONE_STATE), 1)
        connectivity.registerDefaultNetworkCallback(networkCallback)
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
            networkText.text = "No internet connection"
            return
        }
        val transport = when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile data: ${cellularGeneration()}"
            else -> "Other"
        }
        val linkMbps = caps.linkDownstreamBandwidthKbps / 1000
        networkText.text = "Network: $transport\nLink estimate: $linkMbps Mbps"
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
            TelephonyManager.NETWORK_TYPE_UNKNOWN -> "unknown"
            else -> "3G or older"
        }
    }

    private suspend fun testAndShow() {
        speedText.text = "Testing..."
        val result = withContext(Dispatchers.IO) { SpeedTest.run() }
        if (result.error != null) {
            speedText.text = "Test failed"
            warningText.text = "Error: ${result.error}"
            return
        }
        speedText.text = "Download: %.1f Mbps\nUpload: %.1f Mbps\nPing: %d ms"
            .format(result.downMbps, result.upMbps, result.pingMs)
        warningText.text = if (result.downMbps < THRESHOLD_MBPS) {
            "Slow connection: download is below $THRESHOLD_MBPS Mbps. Consider waiting for a stronger signal."
        } else {
            ""
        }
    }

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
}

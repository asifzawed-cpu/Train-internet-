package com.example.speedmonitor

import android.Manifest
import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.telephony.TelephonyManager
import android.util.Rational
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    companion object {
        const val SETTINGS_MENU_ID = 1
        const val HISTORY_SIZE = 5
        const val RETEST_AFTER_CHANGE_MS = 15_000L
    }

    /** One network's result. [network] is null when the phone's default route is used. */
    private data class NetResult(
        val key: String,
        val network: Network?,
        val down: Double?,
        val up: Double?,
        val ping: Long?,
        val error: String?
    )

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private lateinit var settings: Settings
    private lateinit var pal: Palette
    private lateinit var ui: Ui

    private val nets = mutableMapOf<Network, NetworkCapabilities>()
    private var lastResults: List<NetResult> = emptyList()
    private var lastTransport: String? = null
    private var lastTestAt = 0L
    private var autoJob: Job? = null
    private var testing = false
    private var builtWith: String? = null
    private var inPip = false
    private var pipRequested = false
    private val liveHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val liveTick = object : Runnable {
        override fun run() {
            renderNetworks(connectivity.activeNetwork)
            liveHandler.postDelayed(this, 1000L)
        }
    }
    private var warningShown = false
    private var suggestShown = false
    private val history = mutableListOf<String>()

    private val connectivity by lazy {
        getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    }

    // Views
    private lateinit var networkValue: TextView
    private lateinit var linkValue: TextView
    private lateinit var statusText: TextView
    private lateinit var networksText: TextView
    private lateinit var suggestLabel: TextView
    private lateinit var downValue: TextView
    private lateinit var upValue: TextView
    private lateinit var pingValue: TextView
    private lateinit var warningCard: TextView
    private lateinit var progress: ProgressBar
    private lateinit var testButton: Button
    private lateinit var historyText: TextView
    private lateinit var networksCard: LinearLayout
    private lateinit var suggestCard: LinearLayout
    private lateinit var controlsCard: LinearLayout
    private lateinit var historyCard: LinearLayout
    private lateinit var footer: TextView
    private lateinit var root: ScrollView
    private lateinit var overlaySwitch: Switch
    private lateinit var travelSwitch: Switch

    private val netCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            runOnUiThread {
                nets[network] = caps
                onNetworkUpdate()
            }
        }

        override fun onLost(network: Network) {
            runOnUiThread {
                nets.remove(network)
                onNetworkUpdate()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = Settings(this)
        pal = settings.palette()
        ui = Ui(this, pal, translucent = settings.backgroundMode == Settings.BG_PHOTO)
        builtWith = settings.uiSnapshot()

        actionBar?.apply {
            setBackgroundDrawable(ColorDrawable(if (pal.neon) pal.card else pal.primary))
            title = "Speed Monitor"
        }

        buildUi()
        setContentView(root)

        requestPermissions(arrayOf(Manifest.permission.READ_PHONE_STATE), 1)
        connectivity.registerNetworkCallback(
            NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build(),
            netCallback
        )
        onNetworkUpdate()
    }

    private fun buildUi() {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24))
        }

        // Hero: current network and status
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(18), ui.dp(18), ui.dp(18), ui.dp(18))
            background = ui.rounded(if (pal.neon) pal.card else pal.primary, 18, pal.stroke)
        }
        val heroFg = if (pal.neon) pal.primary else Color.WHITE
        networkValue = ui.text("Checking...", 22f, heroFg, bold = true)
        linkValue = ui.text("", 14f, if (pal.neon) pal.muted else Color.WHITE)
        statusText = ui.text("Ready", 14f, pal.text, bold = true).apply {
            background = ui.rounded(if (pal.neon) pal.bg else Color.WHITE, 20)
            setPadding(ui.dp(12), ui.dp(6), ui.dp(12), ui.dp(6))
        }
        hero.addView(networkValue)
        hero.addView(linkValue, ui.lp(12))
        hero.addView(statusText)
        content.addView(hero, ui.lp(12))

        // Networks: live reading plus every connected network's test result
        networksText = ui.text("", 14f, pal.text)
        networksCard = ui.card().apply {
            addView(ui.label("Networks"))
            addView(networksText)
        }
        content.addView(networksCard, ui.lp(12))

        // Suggestion: a faster network is available. The user switches by tapping.
        suggestLabel = ui.text("", 15f, pal.text, bold = true)
        suggestCard = ui.card().apply {
            background = ui.rounded(pal.card, 16, pal.primary)
            addView(suggestLabel)
            val row = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, ui.dp(10), 0, 0)
            }
            row.addView(makeButton("Switch network", pal.primary) { openNetworkPanel() }, ui.weightLp(8))
            row.addView(makeButton("Dismiss", pal.muted) {
                suggestShown = false
                refreshVisibility()
            }, ui.weightLp(0))
            addView(row)
        }
        content.addView(suggestCard, ui.lp(12))

        // Metric tiles
        downValue = ui.text("--", 18f, pal.text, bold = true)
        upValue = ui.text("--", 18f, pal.text, bold = true)
        pingValue = ui.text("--", 18f, pal.text, bold = true)
        val metrics = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        metrics.addView(ui.card().apply { addView(ui.label("Download")); addView(downValue) }, ui.weightLp(8))
        metrics.addView(ui.card().apply { addView(ui.label("Upload")); addView(upValue) }, ui.weightLp(8))
        metrics.addView(ui.card().apply { addView(ui.label("Ping")); addView(pingValue) }, ui.weightLp(0))
        content.addView(metrics, ui.lp(12))

        // Warning
        warningCard = ui.text("", 15f, pal.warn).apply {
            background = ui.rounded(pal.warnBg, 14)
            setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12))
        }
        content.addView(warningCard, ui.lp(12))

        // Controls
        progress = ProgressBar(this).apply { visibility = View.GONE }
        testButton = makeButton("Test speed now", pal.primary) { scope.launch { testAndShow() } }
        controlsCard = ui.card().apply {
            addView(progress, ui.lp(8))
            addView(testButton, ui.lp(10))
            addView(makeButton("Pop out window", pal.muted) { popOut() }, ui.lp(10))
            addView(Switch(this@MainActivity).apply {
                text = "Check automatically while open"
                setTextColor(pal.text)
                isChecked = settings.autoCheck
                setOnCheckedChangeListener { _, on ->
                    settings.autoCheck = on
                    builtWith = settings.uiSnapshot()
                    if (on) startAuto() else stopAuto()
                }
            })
            overlaySwitch = Switch(this@MainActivity).apply {
                text = "Show live speed over other apps"
                setTextColor(pal.text)
                isChecked = settings.liveOverlay
                setOnCheckedChangeListener { _, on -> setLiveOverlay(on) }
            }
            addView(overlaySwitch)
            travelSwitch = Switch(this@MainActivity).apply {
                text = "Travel mode: floating speed meter"
                setTextColor(pal.text)
                isChecked = settings.travelMode
                setOnCheckedChangeListener { _, on -> setTravelMode(on) }
            }
            addView(travelSwitch)
        }
        content.addView(controlsCard, ui.lp(12))

        // History
        historyText = ui.text("No tests yet", 14f, pal.muted)
        historyCard = ui.card().apply {
            addView(ui.label("Recent tests"))
            addView(historyText)
        }
        content.addView(historyCard, ui.lp(12))

        footer = ui.text(
            "Warning below ${settings.thresholdMbps.toInt()} Mbps. Change settings from the menu.",
            12f, pal.muted
        )
        content.addView(footer)

        tintSwitches(content, pal)
        root = ScrollView(this).apply {
            background = ui.background(settings)
            addView(content)
        }
        refreshVisibility()
    }

    override fun onResume() {
        super.onResume()
        LiveState.appResumed++
        // Settings may have changed on the settings screen; rebuild with the new values.
        if (builtWith != settings.uiSnapshot()) {
            recreate()
            return
        }
        // Pick up toggle changes made on the Settings screen without rebuilding the page.
        overlaySwitch.isChecked = settings.liveOverlay
        travelSwitch.isChecked = settings.travelMode
        if (settings.autoCheck) startAuto()
        syncOverlayService()
        liveHandler.removeCallbacks(liveTick)
        liveHandler.post(liveTick)
    }

    override fun onPause() {
        LiveState.appResumed = (LiveState.appResumed - 1).coerceAtLeast(0)
        // Keep checking while in the pop-out window.
        if (!pipRequested && !isInPictureInPictureMode) {
            stopAuto()
            liveHandler.removeCallbacks(liveTick)
        }
        super.onPause()
    }

    override fun onDestroy() {
        connectivity.unregisterNetworkCallback(netCallback)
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

    // ---- Pop-out window (picture-in-picture) ----

    private fun popOut() {
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            setStatus("Pop-out window is not supported on this phone.", pal.warn)
            return
        }
        pipRequested = true
        enterPictureInPictureMode(
            PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build()
        )
    }

    override fun onUserLeaveHint() {
        if (settings.popOnHome) popOut()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
        if (!inPip) pipRequested = false
        refreshVisibility()
    }

    /** In the pop-out window only the speed and status stay on screen. */
    private fun refreshVisibility() {
        val full = !inPip
        networksCard.visibility = vis(full)
        controlsCard.visibility = vis(full)
        historyCard.visibility = vis(full)
        footer.visibility = vis(full)
        warningCard.visibility = vis(full && warningShown)
        suggestCard.visibility = vis(full && suggestShown)
    }

    private fun vis(show: Boolean) = if (show) View.VISIBLE else View.GONE

    // ---- Networks ----

    private fun onNetworkUpdate() {
        val active = connectivity.activeNetwork
        val caps = active?.let { connectivity.getNetworkCapabilities(it) }
        if (caps == null) {
            networkValue.text = "Offline"
            linkValue.text = "No connection right now"
            if (!testing) setStatus("Offline. Will test when connected.", pal.warn)
            lastTransport = null
        } else {
            val key = transportKey(caps)
            networkValue.text = if (key == "Mobile data") "Mobile data - ${cellularGeneration()}" else key
            linkValue.text = "Link estimate: ${caps.linkDownstreamBandwidthKbps / 1000} Mbps"

            // Re-test when the network changes, e.g. Wi-Fi to mobile data on a train.
            val previous = lastTransport
            lastTransport = key
            val recentlyTested = System.currentTimeMillis() - lastTestAt < RETEST_AFTER_CHANGE_MS
            if (previous != key && settings.autoCheck && !recentlyTested) {
                scope.launch { testAndShow() }
            }
        }
        renderNetworks(active)
    }

    private fun renderNetworks(active: Network?) {
        val lines = mutableListOf("Live now: ${TrafficMeter.format(TrafficMeter.sample().first)}")
        if (lastResults.isEmpty()) {
            lines += "Tap Test speed now to compare networks."
        } else {
            lastResults.forEach { r ->
                val mark = if (r.network == active) "  (current)" else "  (tested in parallel, not switched)"
                lines += "${r.key}: ${mbpsText(r.down)} down$mark"
            }
        }
        if (nets.values.none { transportKey(it) == "Wi-Fi" }) {
            lines += "Wi-Fi: not connected. Only connected networks can be compared."
        }
        networksText.text = lines.joinToString("\n")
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

    /** Opens the phone's network panel, where the user taps the network they want. */
    private fun openNetworkPanel() {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Intent(android.provider.Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
        } else {
            Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)
        }
        startActivity(intent)
    }

    // ---- Speed test ----

    private suspend fun testAndShow() {
        if (testing) return
        lastTestAt = System.currentTimeMillis()
        setTesting(true)
        try {
            val active = connectivity.activeNetwork
            val activeCaps = active?.let { connectivity.getNetworkCapabilities(it) }
            val primaryKey = activeCaps?.let { transportKey(it) } ?: "Other network"

            // The current network first, then every other connected network.
            // Only networks that are already connected are tested. Nothing switches.
            val targets = mutableListOf<Pair<Network?, String>>(active to primaryKey)
            nets.filter { it.key != active && transportKey(it.value) != "Other network" }
                .forEach { (net, caps) -> targets += net to transportKey(caps) }

            // All tests run at the same time.
            val runs = withContext(Dispatchers.IO) {
                coroutineScope {
                    targets.map { (net, key) ->
                        async {
                            val r = SpeedTest.run(net)
                            NetResult(key, net, r.downMbps, r.upMbps, r.pingMs, r.error)
                        }
                    }.awaitAll()
                }
            }

            val primary = runs.first()
            val alternates = runs.drop(1)
            lastResults = runs

            // Share the latest results with the floating label and meter.
            val bestAlt = alternates.filter { it.down != null }.maxByOrNull { it.down!! }
            LiveState.currentLabel = primary.key
            LiveState.currentMbps = primary.down
            LiveState.bestLabel = bestAlt?.key
            LiveState.bestMbps = bestAlt?.down

            showResult(primary)
            showSuggestion(primary, alternates)
            renderNetworks(active)
        } finally {
            setTesting(false)
        }
    }

    private fun setTesting(on: Boolean) {
        testing = on
        testButton.isEnabled = !on
        testButton.text = if (on) "Testing..." else "Test speed now"
        progress.visibility = if (on) View.VISIBLE else View.GONE
        if (on) setStatus("Testing networks at the same time...", pal.muted)
    }

    private fun showResult(r: NetResult) {
        downValue.text = mbpsText(r.down)
        upValue.text = mbpsText(r.up)
        pingValue.text = r.ping?.let { "$it ms" } ?: "--"

        val threshold = settings.thresholdMbps.toDouble()
        val slow = r.down != null && r.down < threshold
        val failed = r.error != null
        when {
            r.down == null && r.up == null -> setStatus("Test failed", pal.warn)
            failed -> setStatus("Partial result", pal.warn)
            slow -> setStatus("Slow connection", pal.warn)
            else -> setStatus("Connection looks good", pal.ok)
        }

        val warnings = mutableListOf<String>()
        if (slow) {
            warnings += "Download is below ${threshold.toInt()} Mbps. Wait for a stronger signal or try another network."
        }
        if (failed) warnings += "Some checks failed (${r.error}). Check your signal and try again."
        warningShown = warnings.isNotEmpty()
        warningCard.text = warnings.joinToString("\n\n")

        val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        history.add(0, "$time   Down ${mbpsText(r.down)}   Up ${mbpsText(r.up)}")
        while (history.size > HISTORY_SIZE) history.removeAt(history.size - 1)
        historyText.text = history.joinToString("\n")

        refreshVisibility()
    }

    /** Suggests a faster network when one is clearly better (at least 1.5x). The user taps to switch. */
    private fun showSuggestion(primary: NetResult, alternates: List<NetResult>) {
        val best = alternates.filter { it.down != null }.maxByOrNull { it.down!! }
        val currentDown = primary.down
        val better = best != null && best.down != null &&
                (currentDown == null || best.down >= currentDown * 1.5)
        suggestShown = settings.suggestNetwork && better && best != null
        if (suggestShown && best != null) {
            suggestLabel.text = "${best.key} is faster: ${mbpsText(best.down)} vs " +
                    "${mbpsText(currentDown)}. Tap Switch network to change."
        }
        refreshVisibility()
    }

    private fun setStatus(message: String, color: Int) {
        statusText.text = message
        statusText.setTextColor(color)
    }

    private fun mbpsText(value: Double?): String =
        value?.let { "%.1f Mbps".format(it) } ?: "--"

    private fun rate(bps: Double): String =
        if (bps >= 1_000_000) "%.1f Mb/s".format(bps / 1_000_000) else "%.0f kb/s".format(bps / 1_000)

    // ---- Auto-check ----

    private fun startAuto() {
        if (autoJob?.isActive == true) return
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

    // ---- Floating views (label and travel meter) ----

    private fun setLiveOverlay(on: Boolean) {
        if (on && !hasOverlayPermission()) {
            overlaySwitch.isChecked = false
            return
        }
        settings.liveOverlay = on
        builtWith = settings.uiSnapshot()
        syncOverlayService()
    }

    private fun setTravelMode(on: Boolean) {
        if (on && !hasOverlayPermission()) {
            travelSwitch.isChecked = false
            return
        }
        settings.travelMode = on
        builtWith = settings.uiSnapshot()
        syncOverlayService()
    }

    /** Asks for "Display over other apps" once. Returns true when it is already allowed. */
    private fun hasOverlayPermission(): Boolean {
        if (android.provider.Settings.canDrawOverlays(this)) return true
        setStatus("Allow 'Display over other apps' for Speed Monitor, then turn this on again.", pal.warn)
        startActivity(
            Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
        )
        return false
    }

    /** Starts the floating service when a float is on, and stops it when none is. */
    private fun syncOverlayService() {
        val intent = Intent(this, LiveSpeedService::class.java)
        if (settings.liveOverlay || settings.travelMode) {
            startForegroundService(intent)
        } else {
            stopService(intent)
        }
    }

    // ---- UI helpers ----

    private fun makeButton(label: String, color: Int, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = ui.rounded(color, 12)
            setOnClickListener { onClick() }
        }
}

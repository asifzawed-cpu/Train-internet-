package com.example.speedmonitor

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.TrafficStats
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView

/**
 * Shows a small live-speed label in the top-right corner, over other apps.
 * LIVE is the real traffic right now. TEST and NEXT come from the last speed test.
 */
class LiveSpeedService : Service() {

    companion object {
        private const val CHANNEL_ID = "live_speed"
        private const val NOTIFICATION_ID = 1
        private const val TICK_MS = 1000L
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var windowManager: WindowManager
    private var overlay: TextView? = null
    private var lastRx = -1L
    private var lastTx = -1L
    private var lastTime = 0L

    private val tick = object : Runnable {
        override fun run() {
            updateOverlay()
            handler.postDelayed(this, TICK_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startInForeground()
        if (overlay == null) addOverlay()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        overlay?.let { runCatching { windowManager.removeView(it) } }
        overlay = null
        super.onDestroy()
    }

    private fun startInForeground() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "Live speed", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val notification: Notification = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("Live speed is showing")
            .setContentText("Tap to open Speed Monitor")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentIntent(openApp)
            .setOngoing(true)
            .build()
        startForeground(NOTIFICATION_ID, notification)
    }

    private fun addOverlay() {
        if (!android.provider.Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        val dp = resources.displayMetrics.density
        val view = TextView(this).apply {
            setTextColor(Color.parseColor("#D8F7FF"))
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setPadding((10 * dp).toInt(), (6 * dp).toInt(), (10 * dp).toInt(), (6 * dp).toInt())
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E6050A14"))
                cornerRadius = 12 * dp
                setStroke((1 * dp).toInt(), Color.parseColor("#00E5FF"))
            }
            text = "LIVE --"
            setOnClickListener {
                this@LiveSpeedService.startActivity(
                    Intent(this@LiveSpeedService, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = (8 * dp).toInt()
            y = (36 * dp).toInt()
        }
        windowManager.addView(view, params)
        overlay = view
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    private fun updateOverlay() {
        val view = overlay ?: return
        val now = System.currentTimeMillis()
        val rx = TrafficStats.getTotalRxBytes()
        val tx = TrafficStats.getTotalTxBytes()
        var down = 0.0
        var up = 0.0
        if (lastRx >= 0 && rx >= 0 && now > lastTime) {
            val secs = (now - lastTime) / 1000.0
            down = maxOf(0L, rx - lastRx) * 8 / secs
            up = maxOf(0L, tx - lastTx) * 8 / secs
        }
        lastRx = rx
        lastTx = tx
        lastTime = now

        val sb = StringBuilder("LIVE ↓ ${rate(down)}  ↑ ${rate(up)}")
        val current = LiveState.currentMbps
        val best = LiveState.bestMbps
        val bestLabel = LiveState.bestLabel
        if (current != null) {
            sb.append("\nTEST ${LiveState.currentLabel} ${"%.1f".format(current)} Mbps")
        }
        if (best != null && bestLabel != null && (current == null || best >= current * 1.5)) {
            sb.append("\nNEXT $bestLabel ${"%.1f".format(best)} Mbps")
        }
        view.text = sb.toString()
    }

    private fun rate(bps: Double): String =
        if (bps >= 1_000_000) "%.1f Mb/s".format(bps / 1_000_000) else "%.0f kb/s".format(bps / 1_000)
}

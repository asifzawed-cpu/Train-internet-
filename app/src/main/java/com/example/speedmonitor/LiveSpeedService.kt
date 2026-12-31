package com.example.speedmonitor

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import androidx.core.content.ContextCompat
import kotlin.math.abs

/**
 * Floating views over other apps:
 * - a label in the top-right corner (LIVE speed, last TEST, NEXT network), and
 * - a movable circular meter at the bottom (travel mode), shown only while the screen is on.
 * LIVE is the real traffic right now, the same reading as the status bar.
 */
class LiveSpeedService : Service() {

    companion object {
        private const val CHANNEL_ID = "live_speed"
        private const val NOTIFICATION_ID = 1
        private const val TICK_MS = 1000L
        private const val METER_DP = 96
        private const val METER_BOTTOM_DP = 140
        private const val DRAG_SLOP_PX = 12
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var windowManager: WindowManager
    private lateinit var settings: Settings
    private val density by lazy { resources.displayMetrics.density }

    private var labelView: TextView? = null
    private var meterView: SpeedMeterView? = null
    private var screenOn = true
    private var lastRx = -1L
    private var lastTx = -1L
    private var lastTime = 0L

    private val tick = object : Runnable {
        override fun run() {
            updateViews()
            handler.postDelayed(this, TICK_MS)
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            screenOn = intent.action == Intent.ACTION_SCREEN_ON
            applyScreenState()
        }
    }

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        settings = Settings(this)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        ContextCompat.registerReceiver(this, screenReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startInForeground()
        if (!android.provider.Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        // Bring the views in line with the saved settings.
        if (settings.liveOverlay) addLabel() else removeLabel()
        if (settings.travelMode) addMeter() else removeMeter()
        if (labelView == null && meterView == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        applyScreenState()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        runCatching { unregisterReceiver(screenReceiver) }
        removeLabel()
        removeMeter()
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

    // ---- Top-right label ----

    private fun addLabel() {
        if (labelView != null) return
        val dp = density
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
            setOnClickListener { openApp() }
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
        labelView = view
    }

    private fun removeLabel() {
        labelView?.let { runCatching { windowManager.removeView(it) } }
        labelView = null
    }

    // ---- Bottom movable meter (travel mode) ----

    private fun addMeter() {
        if (meterView != null) return
        val size = (METER_DP * density).toInt()
        val meter = SpeedMeterView(this, density)
        val params = WindowManager.LayoutParams(
            size,
            size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (resources.displayMetrics.widthPixels - size) / 2
            y = resources.displayMetrics.heightPixels - size - (METER_BOTTOM_DP * density).toInt()
        }
        makeDraggable(meter, params)
        windowManager.addView(meter, params)
        meterView = meter
    }

    private fun removeMeter() {
        meterView?.let { runCatching { windowManager.removeView(it) } }
        meterView = null
    }

    /** Drag to move; a tap (without moving) opens the app. */
    private fun makeDraggable(view: View, params: WindowManager.LayoutParams) {
        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false
        view.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    touchX = e.rawX
                    touchY = e.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - touchX).toInt()
                    val dy = (e.rawY - touchY).toInt()
                    if (abs(dx) > DRAG_SLOP_PX || abs(dy) > DRAG_SLOP_PX) moved = true
                    params.x = startX + dx
                    params.y = startY + dy
                    windowManager.updateViewLayout(view, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) openApp()
                    true
                }
                else -> false
            }
        }
    }

    // ---- Shared ----

    /** Hide both views when the screen is off, and pause the updates to save battery. */
    private fun applyScreenState() {
        val visibility = if (screenOn) View.VISIBLE else View.GONE
        labelView?.visibility = visibility
        meterView?.visibility = visibility
        handler.removeCallbacks(tick)
        if (screenOn && (labelView != null || meterView != null)) handler.post(tick)
    }

    private fun updateViews() {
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

        LiveState.liveDownBps = down
        meterView?.mbps = down / 1_000_000
        labelView?.text = labelText(down, up)
    }

    private fun labelText(down: Double, up: Double): String {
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
        return sb.toString()
    }

    private fun rate(bps: Double): String =
        if (bps >= 1_000_000) "%.1f Mb/s".format(bps / 1_000_000) else "%.0f kb/s".format(bps / 1_000)

    private fun openApp() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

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
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import kotlin.math.abs

/**
 * Floating views over other apps, kept in ONE window so they move together:
 * - travel mode: a circular meter at the bottom, with the live label attached under it;
 * - otherwise: the live label alone in the top-right corner.
 * Drag to move; a tap opens the app. Hidden while the screen is off.
 */
class LiveSpeedService : Service() {

    companion object {
        private const val CHANNEL_ID = "live_speed"
        private const val NOTIFICATION_ID = 1
        private const val TICK_MS = 1000L
        private const val METER_DP = 96
        private const val METER_BOTTOM_DP = 140
        private const val LABEL_TOP_DP = 36
        private const val EDGE_DP = 8
        private const val DRAG_SLOP_PX = 12
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var windowManager: WindowManager
    private lateinit var settings: Settings
    private val density by lazy { resources.displayMetrics.density }

    private var group: LinearLayout? = null
    private var labelView: TextView? = null
    private var meterView: SpeedMeterView? = null
    private var shownKey = ""
    private var screenOn = true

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
        showWindow()
        if (group == null) {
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
        removeWindow()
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

    /**
     * Builds the window only when the set of pieces changes (meter and/or label).
     * Repeated start calls with the same settings do nothing, so nothing flickers.
     */
    private fun showWindow() {
        val wantMeter = settings.travelMode
        val wantLabel = settings.liveOverlay
        val key = "$wantMeter/$wantLabel"
        if (!wantMeter && !wantLabel) {
            removeWindow()
            return
        }
        if (group != null && key == shownKey) return
        removeWindow()

        val dp = density
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        if (wantMeter) {
            val size = (METER_DP * dp).toInt()
            meterView = SpeedMeterView(this, dp)
            column.addView(meterView, LinearLayout.LayoutParams(size, size))
        }
        if (wantLabel) {
            labelView = TextView(this).apply {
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
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (4 * dp).toInt() }
            column.addView(labelView, lp)
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            if (wantMeter) {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                y = (METER_BOTTOM_DP * dp).toInt()
            } else {
                gravity = Gravity.TOP or Gravity.END
                x = (EDGE_DP * dp).toInt()
                y = (LABEL_TOP_DP * dp).toInt()
            }
        }
        makeDraggable(column, params)
        windowManager.addView(column, params)
        group = column
        shownKey = key
    }

    private fun removeWindow() {
        group?.let { runCatching { windowManager.removeView(it) } }
        group = null
        labelView = null
        meterView = null
        shownKey = ""
    }

    /**
     * Drag the whole group. On the first touch the window is switched to top-left
     * coordinates so the drag maths is simple; a tap without movement opens the app.
     */
    private fun makeDraggable(view: View, params: WindowManager.LayoutParams) {
        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false
        view.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    val loc = IntArray(2)
                    view.getLocationOnScreen(loc)
                    params.gravity = Gravity.TOP or Gravity.START
                    params.x = loc[0]
                    params.y = loc[1]
                    windowManager.updateViewLayout(view, params)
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

    /** Hide the window when the screen is off, and pause the updates to save battery. */
    private fun applyScreenState() {
        updateVisibility()
        handler.removeCallbacks(tick)
        if (screenOn && group != null) handler.post(tick)
    }

    /**
     * Shown over other apps only. Hidden while the screen is off and while
     * Speed Monitor's own screens are open, so they never cover its controls.
     */
    private fun updateVisibility() {
        val showOverOtherApps = screenOn && LiveState.appResumed == 0
        group?.visibility = if (showOverOtherApps) View.VISIBLE else View.GONE
    }

    private fun updateViews() {
        updateVisibility()
        val (down, up) = TrafficMeter.sample()
        meterView?.mbps = down * 8 / 1_000_000   // bytes/s to Mbps for the dial
        labelView?.text = labelText(down, up)
    }

    private fun labelText(down: Double, up: Double): String {
        val sb = StringBuilder("LIVE ↓ ${TrafficMeter.format(down)}  ↑ ${TrafficMeter.format(up)}")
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

    private fun openApp() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

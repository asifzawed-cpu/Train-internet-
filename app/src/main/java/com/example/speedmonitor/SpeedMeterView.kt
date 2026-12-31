package com.example.speedmonitor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View

/** Circular speed gauge: a colored arc from 0 to [MAX_MBPS] with the live Mbps in the middle. */
class SpeedMeterView(context: Context, private val density: Float) : View(context) {

    companion object {
        private const val MAX_MBPS = 100.0
        private val CYAN = Color.parseColor("#00E5FF")
        private val GREEN = Color.parseColor("#00FF9C")
        private val RED = Color.parseColor("#FF2E63")
        private val TRACK = Color.parseColor("#1E3A4A")
        private val TEXT = Color.parseColor("#D8F7FF")
        private val MUTED = Color.parseColor("#5E8CA3")
    }

    var mbps: Double = 0.0
        set(value) {
            field = value
            invalidate()
        }

    private val rect = RectF()

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 7 * density
        strokeCap = Paint.Cap.ROUND
        color = TRACK
    }

    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 7 * density
        strokeCap = Paint.Cap.ROUND
    }

    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = TEXT
        textSize = 18 * density
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }

    private val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = MUTED
        textSize = 9 * density
        textAlign = Paint.Align.CENTER
        typeface = Typeface.MONOSPACE
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val pad = 6 * density
        rect.set(pad, pad, width - pad, height - pad)

        // Full gauge track: 270 degrees, starting bottom-left
        canvas.drawArc(rect, 135f, 270f, false, trackPaint)

        val fraction = (mbps / MAX_MBPS).coerceIn(0.0, 1.0)
        arcPaint.color = when {
            mbps >= 20 -> GREEN
            mbps >= 5 -> CYAN
            else -> RED
        }
        canvas.drawArc(rect, 135f, (270 * fraction).toFloat(), false, arcPaint)

        val cx = width / 2f
        val cy = height / 2f
        canvas.drawText("%.1f".format(mbps), cx, cy + valuePaint.textSize / 3, valuePaint)
        canvas.drawText("Mbps", cx, cy + valuePaint.textSize / 3 + 12 * density, unitPaint)
    }
}

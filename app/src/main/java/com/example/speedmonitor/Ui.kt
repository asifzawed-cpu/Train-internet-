package com.example.speedmonitor

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/** Helpers for building views with the chosen palette. */
class Ui(private val ctx: Context, val pal: Palette, private val translucent: Boolean = false) {

    private val density = ctx.resources.displayMetrics.density

    fun dp(v: Int): Int = (v * density).toInt()

    fun rounded(color: Int, radiusDp: Int, stroke: Int = Color.TRANSPARENT) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
        if (stroke != Color.TRANSPARENT) setStroke(dp(1), stroke)
    }

    fun card(): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(14), dp(16), dp(14))
        val fill = if (translucent) (pal.card and 0x00FFFFFF) or (0xCC shl 24) else pal.card
        background = rounded(fill, 16, pal.stroke)
    }

    fun text(value: String, size: Float, color: Int, bold: Boolean = false): TextView =
        TextView(ctx).apply {
            text = value
            textSize = size
            setTextColor(color)
            val base = if (pal.neon) Typeface.MONOSPACE else Typeface.DEFAULT
            typeface = if (bold) Typeface.create(base, Typeface.BOLD) else base
        }

    fun label(value: String): TextView =
        text(value.uppercase(), 11f, pal.muted, bold = true).apply {
            setPadding(0, 0, 0, dp(4))
        }

    fun lp(bottomDp: Int): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { setMargins(0, 0, 0, dp(bottomDp)) }

    fun weightLp(endDp: Int): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            .apply { setMargins(0, 0, dp(endDp), dp(12)) }

    /** Full-screen background chosen in Settings. */
    fun background(settings: Settings): Drawable = when (settings.backgroundMode) {
        Settings.BG_GRID -> GridDrawable(pal.bg, pal.primary, dp(36).toFloat())
        Settings.BG_PHOTO -> photo(settings.backgroundUri) ?: ColorDrawable(pal.bg)
        else -> ColorDrawable(pal.bg)
    }

    private fun photo(uriString: String?): Drawable? {
        if (uriString == null) return null
        return try {
            val uri = Uri.parse(uriString)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            val opts = BitmapFactory.Options().apply { inSampleSize = maxOf(1, bounds.outWidth / 1080) }
            val bmp = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            bmp?.let { BitmapDrawable(ctx.resources, it) }
        } catch (e: Exception) {
            null
        }
    }
}

/** A dark sci-fi grid: fine lines over a solid color. */
class GridDrawable(private val bgColor: Int, lineColor: Int, private val spacingPx: Float) : Drawable() {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = lineColor
        alpha = 45
        strokeWidth = 1f
    }

    override fun draw(canvas: Canvas) {
        canvas.drawColor(bgColor)
        val b = bounds
        var x = b.left.toFloat()
        while (x < b.right) {
            canvas.drawLine(x, b.top.toFloat(), x, b.bottom.toFloat(), paint)
            x += spacingPx
        }
        var y = b.top.toFloat()
        while (y < b.bottom) {
            canvas.drawLine(b.left.toFloat(), y, b.right.toFloat(), y, paint)
            y += spacingPx
        }
    }

    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    override fun getOpacity(): Int = PixelFormat.OPAQUE
}

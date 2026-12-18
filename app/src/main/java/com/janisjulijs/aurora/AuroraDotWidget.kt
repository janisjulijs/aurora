package com.janisjulijs.aurora

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Bundle
import android.widget.RemoteViews
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** A 1x1 tile: tonight's chance in Outfit Light, on a background that turns from white to aurora as it rises. */
class AuroraDotWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        RefreshWorker.schedule(context)
        ids.forEach { render(context, manager, it) }
        val f = AuroraRepo.saved(context)
        if (f == null || System.currentTimeMillis() - f.fetchedAt > 70 * 60_000L) RefreshWorker.refreshNow(context)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        render(context, manager, id)
    }

    companion object {
        private val WHITE = intArrayOf(255, 255, 255)
        private val GREEN = intArrayOf(46, 242, 166)
        private val CYAN = intArrayOf(52, 198, 224)
        private val VIOLET = intArrayOf(138, 108, 255)
        private val INK = 0xFF0B1A24.toInt()

        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            manager.getAppWidgetIds(ComponentName(context, AuroraDotWidget::class.java)).forEach { render(context, manager, it) }
        }

        private fun lerp(a: IntArray, b: IntArray, t: Double) = IntArray(3) { (a[it] + (b[it] - a[it]) * t).roundToInt() }
        private fun color(c: IntArray) = (0xFF shl 24) or (c[0] shl 16) or (c[1] shl 8) or c[2]

        /** The tile for a chance of [pct] (null: no forecast yet), [side] dp square. */
        fun draw(context: Context, pct: Int?, side: Float): Bitmap {
            val density = context.resources.displayMetrics.density
            val px = max(1, (side * density).roundToInt())
            val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val p = pct ?: 0
            // How far the tile has turned from white to aurora: full at 75%.
            val k = min(1.0, (p / 75.0).pow(0.85))
            val green = lerp(WHITE, GREEN, k)
            val cyan = lerp(WHITE, CYAN, k * 0.92)
            val violet = lerp(WHITE, VIOLET, k * 0.85)

            val s = px.toFloat()
            val r = s * 0.23f
            // One soft fade from the bottom-left (green) to the top-right (violet), at 35° like the design.
            val dx = sin(Math.toRadians(35.0)).toFloat()
            val dy = -cos(Math.toRadians(35.0)).toFloat()
            val half = s * (abs(dx) + abs(dy)) / 2
            val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(s / 2 - dx * half, s / 2 - dy * half, s / 2 + dx * half, s / 2 + dy * half,
                    intArrayOf(color(green), color(cyan), color(violet)), floatArrayOf(0f, 0.52f, 1f), Shader.TileMode.CLAMP)
            }
            c.drawRoundRect(RectF(0f, 0f, s, s), r, r, bg)
            if (p < 9) {   // a faint hairline, so the white tile shows on a white wallpaper
                val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = density; color = (26 shl 24) or (INK and 0xFFFFFF) }
                c.drawRoundRect(RectF(density / 2, density / 2, s - density / 2, s - density / 2), r, r, edge)
            }

            // Manrope ExtraBold, tightly tracked, centred; a small bold % raised to the top of the digits.
            fun font(id: Int) = try { context.resources.getFont(id) } catch (e: Exception) { Typeface.create("sans-serif", Typeface.BOLD) }
            val num = pct?.toString() ?: "–"
            val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = font(R.font.manrope_extrabold); color = INK; textSize = s * 0.404f; letterSpacing = -0.05f }
            val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = font(R.font.manrope_bold); color = INK; alpha = 179; textSize = big.textSize * 0.405f }
            val showPct = pct != null
            fun gap() = big.textSize * 0.05f
            fun width() = big.measureText(num) + if (showPct) gap() + small.measureText("%") else 0f
            while (width() > s * 0.8f && big.textSize > s * 0.2f) {
                big.textSize -= s * 0.01f
                small.textSize = big.textSize * 0.405f
            }
            val digits = Rect().also { big.getTextBounds("0123456789", 0, 10, it) }
            val baseline = s / 2f + digits.height() / 2f
            val x = (s - width()) / 2f
            c.drawText(num, x, baseline, big)
            if (showPct) {
                val sign = Rect().also { small.getTextBounds("%", 0, 1, it) }
                c.drawText("%", x + big.measureText(num) + gap(), baseline - digits.height() + sign.height(), small)
            }
            return bmp
        }

        private fun render(context: Context, manager: AppWidgetManager, id: Int) {
            val o = manager.getAppWidgetOptions(id)
            val w = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0).takeIf { it > 0 } ?: 70
            val h = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0).takeIf { it > 0 } ?: 70
            val f = AuroraRepo.saved(context)
            val t = f?.let { Aurora.tonight(it, System.currentTimeMillis()) }
            val pct = t?.chance
            val views = RemoteViews(context.packageName, R.layout.widget_dot)
            views.setImageViewBitmap(R.id.tile, draw(context, pct, min(w, h).toFloat()))
            views.setContentDescription(R.id.tile, if (t == null) "Aurora tonight: no forecast yet" else "Aurora tonight: ${t.chance}%, ${t.verdict}")
            val open = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            views.setOnClickPendingIntent(R.id.tile, PendingIntent.getActivity(context, 4, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            manager.updateAppWidget(id, views)
        }
    }
}

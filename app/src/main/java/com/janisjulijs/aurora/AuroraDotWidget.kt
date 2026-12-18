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
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Bundle
import android.widget.RemoteViews
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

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
        private val PALE = intArrayOf(246, 250, 252)
        private val TOP = intArrayOf(20, 14, 60)      // night sky
        private val MID = intArrayOf(120, 70, 220)    // violet
        private val BOT = intArrayOf(40, 240, 160)    // aurora green

        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            manager.getAppWidgetIds(ComponentName(context, AuroraDotWidget::class.java)).forEach { render(context, manager, it) }
        }

        private fun lerp(a: IntArray, b: IntArray, t: Double) = IntArray(3) { (a[it] + (b[it] - a[it]) * t).roundToInt() }
        private fun color(c: IntArray) = (0xFF shl 24) or (c[0] shl 16) or (c[1] shl 8) or c[2]
        private fun luminance(c: IntArray): Double {
            fun f(v: Int): Double { val x = v / 255.0; return if (x <= 0.03928) x / 12.92 else ((x + 0.055) / 1.055).pow(2.4) }
            return 0.2126 * f(c[0]) + 0.7152 * f(c[1]) + 0.0722 * f(c[2])
        }

        /** The tile for a chance of [pct] (null: no forecast yet), [side] dp square. */
        fun draw(context: Context, pct: Int?, side: Float): Bitmap {
            val density = context.resources.displayMetrics.density
            val px = max(1, (side * density).roundToInt())
            val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val p = pct ?: 0
            val t = min(1.0, p / 80.0)
            val top = lerp(WHITE, TOP, t.pow(1.5))
            val mid = lerp(WHITE, MID, t.pow(1.15))
            val bot = lerp(PALE, BOT, t.pow(0.75))
            val centre = lerp(lerp(top, mid, 0.5), lerp(mid, bot, 0.5), 0.5)
            val ink = if (luminance(centre) > 0.32) 0xFF0E1A2B.toInt() else 0xFFFFFFFF.toInt()

            val r = px * 0.26f
            val rect = RectF(0f, 0f, px.toFloat(), px.toFloat())
            val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(px * 0.42f, 0f, px * 0.58f, px.toFloat(),
                    intArrayOf(color(top), color(mid), color(bot)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            }
            c.drawRoundRect(rect, r, r, bg)
            if (p < 8) {   // a hairline so the white tile shows on a white wallpaper
                val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = density; color = 0x26000000 }
                c.drawRoundRect(RectF(density / 2, density / 2, px - density / 2, px - density / 2), r, r, edge)
            }

            val font = try { context.resources.getFont(R.font.outfit_light) } catch (e: Exception) { Typeface.create("sans-serif-light", Typeface.NORMAL) }
            val num = pct?.toString() ?: "–"
            val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = font; color = ink; textSize = px * 0.44f; letterSpacing = -0.02f }
            val small = Paint(big).apply { textSize = big.textSize * 0.5f; letterSpacing = 0f }
            val showPct = pct != null
            fun width() = big.measureText(num) + if (showPct) small.measureText("%") + px * 0.015f else 0f
            while (width() > px * 0.78f && big.textSize > px * 0.2f) {
                big.textSize -= px * 0.01f
                small.textSize = big.textSize * 0.5f
            }
            val fm = big.fontMetrics
            val baseline = px / 2f - (fm.ascent + fm.descent) / 2f
            var x = (px - width()) / 2f
            c.drawText(num, x, baseline, big)
            if (showPct) {
                x += big.measureText(num) + px * 0.015f
                // the % sits high, its top level with the digits' top
                c.drawText("%", x, baseline + fm.ascent * 0.42f, small)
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

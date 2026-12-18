package com.janisjulijs.aurora

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Colors: a light sky by day, a deep sky in dark mode, and the night band that rises with the chance. */
class Palette(dark: Boolean) {
    val ground = if (dark) 0xFF012A3E.toInt() else 0xFFA5DDFE.toInt()
    val ink = if (dark) 0xFFE5F4FE.toInt() else 0xFF012333.toInt()
    val soft = if (dark) 0xFFA5C0CF.toInt() else 0xFF204E66.toInt()
    val accent = if (dark) 0xFF85D2FE.toInt() else 0xFF024E6E.toInt()
    val track = if (dark) 0xFF3A5D6E.toInt() else 0xFF83B6D3.toInt()
    val band = if (dark) 0xFF035A80.toInt() else 0xFF024E6E.toInt()
    val onBand = if (dark) 0xFFF2FAFF.toInt() else 0xFFFFFFFF.toInt()
    val softOnBand = if (dark) 0xFFB6D6E6.toInt() else 0xFFB8CDD6.toInt()
    val markOnBand = if (dark) 0xFF85D2FE.toInt() else 0xFFA5DDFE.toInt()
}

/**
 * Draws the whole widget as one picture, in dp, for a cell of [w] x [h] dp.
 * The refresh button is a separate view in the top end corner (44 dp), so nothing important is drawn there.
 */
class WidgetRenderer(
    private val w: Float,
    private val h: Float,
    density: Float,
    dark: Boolean,
    private val is24h: Boolean,
) {
    private val p = Palette(dark)
    private val scale = min(density, sqrt(1_400_000f / (w * h)))   // keeps the bitmap under ~5.6 MB
    val bitmap: Bitmap = Bitmap.createBitmap(max(1, (w * scale).roundToInt()), max(1, (h * scale).roundToInt()), Bitmap.Config.ARGB_8888)
    private val c = Canvas(bitmap).apply { scale(scale, scale) }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val e = if (w < 150 || h < 130) 16f else 20f

    var description = ""
        private set

    fun draw(place: String, f: Forecast?, t: Tonight?, now: Long, error: Boolean): Bitmap {
        val clip = Path().apply { addRoundRect(RectF(0f, 0f, w, h), 20f, 20f, Path.Direction.CW) }
        c.clipPath(clip)
        c.drawColor(p.ground)

        val zone = try { ZoneId.of(f?.zone ?: "UTC") } catch (ex: Exception) { ZoneId.systemDefault() }
        val ageH = if (f != null) ((now - f.fetchedAt) / Aurora.HOUR).toInt() else 0
        val waiting = if (error || f != null) "No data yet" else "One moment"
        val verdict = when {
            t == null -> if (f == null) waiting else "No forecast"
            ageH >= 3 -> "${ageH}h old"
            else -> t.verdict
        }
        val pct = t?.let { "${it.chance}%" }
        val kp = t?.let { String.format(Locale.US, "%.1f", it.kpMax) } ?: "–"
        val clouds = t?.let { "${it.cloud}%" } ?: "–"
        val best = t?.let { clock(it.best, zone, false) } ?: "–"
        val level = t?.chance ?: 0
        description = if (t == null) "Aurora tonight in $place: $verdict"
        else "Aurora tonight in $place: ${t.chance}%, ${t.verdict}. Highest Kp $kp, clouds $clouds, best around $best."

        val label = when {
            w >= 250 -> "Aurora tonight · $place"
            w >= 170 -> "Aurora, $place"
            else -> "Aurora"
        }
        val small = w < 250 && h < 280
        val wide = w >= 250 && h < 280
        val tall = w < 250 && h >= 280

        when {
            small -> {
                var y = text(label, e, e, 15f, p.soft, maxW = w - e - 44f)
                y = hero(pct, waiting, e, y + 2, w - 2 * e, if (h >= 190) 48f else 34f)
                val baseH = 19f + 4f + e
                wave(0f, y + 6, w, h - baseH, level, 0.14f)
                base(h - baseH)
                text(verdict, e, h - baseH + 4, 15f, p.onBand, bold = true, maxW = w - 2 * e)
            }
            wide && h < 160 -> {
                val y = text(label, e, 12f, 15f, p.soft, maxW = w * 0.4f)
                hero(pct, waiting, e, y + 2, w * 0.4f, 34f)
                val right = w - 52f
                text(verdict, right, h / 2 - 22, 15f, p.ink, bold = true, align = Paint.Align.RIGHT, maxW = w * 0.45f)
                text("Kp $kp · Clouds $clouds", right, h / 2 + 2, 13f, p.soft, align = Paint.Align.RIGHT, maxW = w * 0.45f)
            }
            wide -> {
                val bw = (w * 0.34f).roundToInt().toFloat()
                wave(w - bw, 0f, w, h, level, 0.38f)
                val left = w - bw - e - 8
                var y = text(label, e, e, 15f, p.soft, maxW = left)
                hero(pct, waiting, e, y + 2, left, if (h >= 200) 48f else 34f)
                val z = if (w >= 300) 15f else 13f
                y = h - e - z * 1.25f
                text("Kp $kp · Clouds $clouds", e, y, z, p.soft, maxW = left)
                text(verdict, e, y - 4 - 19f, 15f, p.ink, bold = true, maxW = left)
            }
            tall -> {
                var y = text(label, e, e, 15f, p.soft, maxW = w - e - 44f)
                y = hero(pct, waiting, e, y + 2, w - 2 * e, 48f)
                y = text(verdict, e, y + 2, 15f, p.soft, bold = true, maxW = w - 2 * e)
                val rows = listOf("Kp max" to kp, "Clouds" to clouds, "Best" to best)
                val baseH = 4f + rows.size * 28f + e
                wave(0f, y + 8, w, h - baseH, level, 0.14f)
                base(h - baseH)
                rows.forEachIndexed { i, (k, v) -> row(k, v, h - baseH + 4 + i * 28f, p.softOnBand, p.onBand) }
            }
            else -> {   // large
                var y = text(label, e, e, 15f, p.soft, maxW = w - e - 44f)
                val headTop = y + 4
                val half = (w - 2 * e - 16) / 2
                var left = hero(pct, waiting, e, headTop, half, 48f)
                left = text(verdict, e, left + 2, 15f, p.soft, bold = true, maxW = half)
                val rows = mutableListOf("Kp max" to kp, "Clouds" to clouds, "Best" to best)
                if (h >= 330 && t != null) rows.add("Dark" to clock(t.from, zone, true) + "–" + clock(t.to, zone, true))
                rows.forEachIndexed { i, (k, v) -> row(k, v, headTop + i * 28f, p.soft, p.ink, x0 = e + half + 16) }
                y = max(left, headTop + rows.size * 28f) + 8
                val fixed = 4f + 16f + 8f + 16f + 4f + 4f + 16f + e
                val hB = max(24f, min(h * 0.3f, min(110f, (h - y - fixed - 24f))))
                val baseH = fixed + hB
                wave(0f, y, w, h - baseH, level, 0.14f)
                base(h - baseH)
                bars(t, zone, h - baseH + 4, hB)
            }
        }
        return bitmap
    }

    private fun clock(ms: Long, zone: ZoneId, short: Boolean): String {
        val pattern = if (is24h) (if (short) "HH" else "HH:mm") else (if (short) "ha" else "h a")
        val s = DateTimeFormatter.ofPattern(pattern, Locale.US).withZone(zone).format(Instant.ofEpochMilli(ms))
        return if (!is24h && short) s.replace("AM", "a").replace("PM", "p") else s
    }

    private fun fill(color: Int) {
        paint.reset()
        paint.isAntiAlias = true
        paint.style = Paint.Style.FILL
        paint.color = color
    }

    /** Draws one line of text with its top at [top]; shrinks it to [minSize], then ends it in "…". Returns its bottom. */
    private fun text(
        s: String, x: Float, top: Float, size: Float, color: Int,
        bold: Boolean = false, maxW: Float = Float.MAX_VALUE, align: Paint.Align = Paint.Align.LEFT, minSize: Float = size,
    ): Float {
        fill(color)
        paint.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        paint.textAlign = align
        var sz = size
        paint.textSize = sz
        while (paint.measureText(s) > maxW && sz > minSize) {
            sz -= 1f
            paint.textSize = sz
        }
        var str = s
        if (paint.measureText(str) > maxW) {
            while (str.length > 1 && paint.measureText("$str…") > maxW) str = str.dropLast(1)
            str = "$str…"
        }
        val fm = paint.fontMetrics
        c.drawText(str, x, top - fm.ascent, paint)
        return top + (fm.descent - fm.ascent)
    }

    private fun hero(value: String?, waiting: String, x: Float, top: Float, maxW: Float, most: Float): Float =
        if (value == null) text(waiting, x, top, 20f, p.ink, bold = true, maxW = maxW)
        else text(value, x, top, most, p.ink, bold = true, maxW = maxW, minSize = 28f)

    private fun row(name: String, value: String, top: Float, nameColor: Int, valueColor: Int, x0: Float = e) {
        val textTop = top + 14 - 9
        text(value, w - e, textTop, 15f, valueColor, bold = true, align = Paint.Align.RIGHT)
        text(name, x0, textTop, 15f, nameColor, maxW = (w - e - x0) * 0.55f)
    }

    /** The night band: its wavy top rises with [level] (0..100); [cap] is how near the top it may reach. */
    private fun wave(left: Float, top: Float, right: Float, bottom: Float, level: Int, cap: Float) {
        val hh = bottom - top
        if (hh <= 0) return
        val ww = right - left
        val y = top + hh * (0.92f - level * (0.92f - cap) / 100f)
        val a = hh * 0.05f
        val b = y - hh * 0.05f
        fun curve(y0: Float, upFirst: Boolean) = Path().apply {
            val d = if (upFirst) -a else a
            moveTo(left, y0)
            quadTo(left + ww * 0.25f, y0 + d, left + ww * 0.5f, y0)
            quadTo(left + ww * 0.75f, y0 - d, right, y0)
            lineTo(right, bottom + 1)
            lineTo(left, bottom + 1)
            close()
        }
        fill(p.track)
        c.drawPath(curve(b, false), paint)
        fill(p.band)
        c.drawPath(curve(y, true), paint)
    }

    private fun base(top: Float) {
        fill(p.band)
        c.drawRect(0f, top, w, h, paint)
    }

    /** Kp of each 3-hour block tonight, the highest lit. */
    private fun bars(t: Tonight?, zone: ZoneId, top: Float, hB: Float) {
        var y = text("Kp by 3 hours", e, top, 13f, p.softOnBand)
        y += 8
        val blocks = t?.blocks?.take(((w - 2 * e) / 30f).toInt().coerceAtLeast(1)) ?: emptyList()
        if (blocks.isEmpty()) {
            text("No Kp forecast for tonight", e, y, 15f, p.softOnBand, maxW = w - 2 * e)
            return
        }
        val peak = blocks.maxOf { it.kp }
        val colW = 28f
        val gap = if (blocks.size > 1) (w - 2 * e - blocks.size * colW) / (blocks.size - 1) else 0f
        val barsBottom = y + 16f + 4f + hB
        blocks.forEachIndexed { i, b ->
            val cx = if (blocks.size == 1) w / 2 else e + i * (colW + gap) + colW / 2
            val lit = b.kp == peak
            val bh = 12f + max(0f, hB - 12f) * min(1.0, b.kp / max(5.0, peak + 0.5)).toFloat()
            text(String.format(Locale.US, "%.1f", b.kp), cx, barsBottom - bh - 4 - 16f, 13f,
                if (lit) p.onBand else p.softOnBand, bold = lit, align = Paint.Align.CENTER)
            fill(if (lit) p.onBand else p.markOnBand)
            c.drawRoundRect(RectF(cx - 6, barsBottom - bh, cx + 6, barsBottom), 6f, 6f, paint)
            text(clock(b.at, zone, true), cx, barsBottom + 4, 13f, p.softOnBand, align = Paint.Align.CENTER)
        }
    }
}

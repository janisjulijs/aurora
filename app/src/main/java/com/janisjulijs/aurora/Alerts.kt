package com.janisjulijs.aurora

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.app.Notification
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One notification a night when tonight's chance first reaches the threshold. */
object Alerts {
    private const val CHANNEL = "aurora-alerts"
    private const val PREFS = "alerts"
    const val DEFAULT_THRESHOLD = 30

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 0 means alerts are off. */
    fun threshold(ctx: Context): Int = prefs(ctx).getInt("threshold", DEFAULT_THRESHOLD)

    fun setThreshold(ctx: Context, value: Int) {
        prefs(ctx).edit().putInt("threshold", value.coerceIn(0, 100)).apply()
    }

    fun canNotify(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 33 || ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            val ch = NotificationChannel(CHANNEL, "Aurora alerts", NotificationManager.IMPORTANCE_HIGH)
            ch.description = "When tonight's chance of aurora reaches your threshold"
            nm.createNotificationChannel(ch)
        }
    }

    /** Call after each refresh. Notifies at most once per night, and only while the best hour is still ahead. */
    fun check(ctx: Context, f: Forecast?, now: Long = System.currentTimeMillis()) {
        val limit = threshold(ctx)
        if (limit <= 0 || f == null || !canNotify(ctx)) return
        val t = Aurora.tonight(f, now) ?: return
        if (t.chance < limit || t.best + Aurora.HOUR < now) return
        val zone = try { ZoneId.of(f.zone) } catch (e: Exception) { ZoneId.systemDefault() }
        val night = Instant.ofEpochMilli(t.from).atZone(zone).toLocalDate().toString()
        if (prefs(ctx).getString("notified", null) == night) return
        post(ctx, t, zone)
        prefs(ctx).edit().putString("notified", night).apply()
    }

    fun test(ctx: Context) {
        val now = System.currentTimeMillis()
        val t = Tonight(42, now + 2 * Aurora.HOUR, 5.3, 48, 15, emptyList(), now, now + 8 * Aurora.HOUR)
        post(ctx, t, ZoneId.systemDefault(), test = true)
    }

    private fun post(ctx: Context, t: Tonight, zone: ZoneId, test: Boolean = false) {
        if (!canNotify(ctx)) return
        ensureChannel(ctx)
        val is24 = android.text.format.DateFormat.is24HourFormat(ctx)
        val best = DateTimeFormatter.ofPattern(if (is24) "HH:mm" else "h:mm a", Locale.US).withZone(zone).format(Instant.ofEpochMilli(t.best))
        val place = AuroraRepo.place(ctx).name
        val title = (if (test) "Test: " else "") + "Aurora ${t.chance}% tonight in $place"
        val text = "${t.verdict}. Best around $best · Kp ${String.format(Locale.US, "%.1f", t.kpMax)} · clouds ${t.cloud}%"
        val open = PendingIntent.getActivity(
            ctx, 3, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_RECOMMENDATION)
            .build()
        try {
            ctx.getSystemService(NotificationManager::class.java).notify(if (test) 2 else 1, n)
        } catch (e: SecurityException) {
            // Notification permission was turned off.
        }
    }
}

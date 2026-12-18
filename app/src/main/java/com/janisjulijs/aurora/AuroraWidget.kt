package com.janisjulijs.aurora

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.text.format.DateFormat
import android.widget.RemoteViews

class AuroraWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        RefreshWorker.schedule(context)
        ids.forEach { render(context, manager, it) }
        val f = AuroraRepo.saved(context)
        if (f == null || System.currentTimeMillis() - f.fetchedAt > 70 * 60_000L) RefreshWorker.refreshNow(context)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        render(context, manager, id)
    }

    override fun onEnabled(context: Context) {
        RefreshWorker.schedule(context)
        RefreshWorker.refreshNow(context)
    }

    override fun onDisabled(context: Context) {
        RefreshWorker.cancel(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH) RefreshWorker.refreshNow(context)
    }

    companion object {
        const val ACTION_REFRESH = "com.janisjulijs.aurora.REFRESH"

        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            manager.getAppWidgetIds(ComponentName(context, AuroraWidget::class.java)).forEach { render(context, manager, it) }
        }

        fun isDark(context: Context) =
            (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

        /** Draws the picture for one widget, at the size the launcher gives it. */
        fun picture(context: Context, wDp: Float, hDp: Float): Pair<android.graphics.Bitmap, String> {
            val place = AuroraRepo.place(context)
            val f = AuroraRepo.saved(context)
            val now = System.currentTimeMillis()
            val t = f?.let { Aurora.tonight(it, now) }
            val r = WidgetRenderer(wDp, hDp, context.resources.displayMetrics.density, isDark(context), DateFormat.is24HourFormat(context))
            val bmp = r.draw(place.name, f, t, now, AuroraRepo.lastError(context))
            return bmp to r.description
        }

        private fun render(context: Context, manager: AppWidgetManager, id: Int) {
            val o = manager.getAppWidgetOptions(id)
            // Portrait: the cell is about minWidth wide and maxHeight high.
            val wDp = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0).takeIf { it > 0 } ?: 180
            val hDp = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0).takeIf { it > 0 } ?: 180
            val (bmp, description) = picture(context, wDp.toFloat(), hDp.toFloat())

            val views = RemoteViews(context.packageName, R.layout.widget)
            views.setImageViewBitmap(R.id.canvas, bmp)
            views.setContentDescription(R.id.canvas, description)
            views.setInt(R.id.refresh, "setColorFilter", Palette(isDark(context)).accent)

            val refresh = Intent(context, AuroraWidget::class.java).setAction(ACTION_REFRESH)
            views.setOnClickPendingIntent(
                R.id.refresh,
                PendingIntent.getBroadcast(context, 1, refresh, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE),
            )
            val open = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            views.setOnClickPendingIntent(
                R.id.canvas,
                PendingIntent.getActivity(context, 2, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE),
            )
            manager.updateAppWidget(id, views)
        }
    }
}

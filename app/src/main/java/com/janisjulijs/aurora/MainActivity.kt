package com.janisjulijs.aurora

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale
import kotlin.concurrent.thread

/** Shows tonight's forecast as the widget draws it, and lets you set the place. */
class MainActivity : Activity() {

    private lateinit var preview: ImageView
    private lateinit var status: TextView
    private lateinit var placeField: EditText
    private lateinit var latField: EditText
    private lateinit var lonField: EditText
    private lateinit var thresholdField: EditText

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pal = Palette(AuroraWidget.isDark(this))

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(28))
        }
        fun label(text: String, size: Float, bold: Boolean = false, color: Int = pal.ink) = TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(6), 0, dp(6))
        }
        fun field(hint: String, numeric: Boolean) = EditText(this).apply {
            this.hint = hint
            setTextColor(pal.ink)
            setHintTextColor(pal.soft)
            inputType = if (numeric) InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
            else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            setSingleLine()
        }

        col.addView(label(getString(R.string.app_name), 26f, bold = true))
        preview = ImageView(this).apply { adjustViewBounds = true }
        col.addView(preview, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })
        status = label("", 14f, color = pal.soft)
        col.addView(status)

        col.addView(label("Place", 18f, bold = true).apply { setPadding(0, dp(16), 0, dp(4)) })
        placeField = field("Name", false)
        latField = field("Latitude, e.g. 56.95", true)
        lonField = field("Longitude, e.g. 24.11", true)
        listOf(placeField, latField, lonField).forEach { col.addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) }

        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.START }
        buttons.addView(Button(this).apply { text = "Use my location"; setOnClickListener { useLocation() } })
        buttons.addView(Button(this).apply { text = "Save and refresh"; setOnClickListener { save() } })
        col.addView(buttons)

        col.addView(label("Alert", 18f, bold = true).apply { setPadding(0, dp(16), 0, dp(4)) })
        col.addView(label("Notify me once a night when the chance reaches this % (0 turns alerts off).", 14f, color = pal.soft))
        thresholdField = field("Alert at %, e.g. 30", true).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(Alerts.threshold(this@MainActivity).toString())
        }
        col.addView(thresholdField, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        val alertButtons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.START }
        alertButtons.addView(Button(this).apply { text = "Save alert"; setOnClickListener { saveThreshold() } })
        alertButtons.addView(Button(this).apply { text = "Send a test alert"; setOnClickListener { testAlert() } })
        col.addView(alertButtons)

        col.addView(label("How it works", 18f, bold = true).apply { setPadding(0, dp(16), 0, dp(4)) })
        col.addView(label(
            "Kp forecast from NOAA's Space Weather Prediction Center and cloud cover from Open-Meteo, refreshed about once an hour. " +
                "For each dark hour tonight the app turns Kp into a chance for your geomagnetic latitude, lowers it for clouds and twilight, " +
                "and shows the best hour. It's an estimate, not an official forecast.\n\n" +
                "Add the widget: long-press your Home screen → Widgets → Aurora Tonight. " +
                "If your phone supports lock-screen widgets, you can add it there too.",
            14f, color = pal.soft,
        ))

        val scroll = ScrollView(this).apply {
            fitsSystemWindows = true
            setBackgroundColor(pal.ground)
            addView(col)
        }
        setContentView(scroll)
        fillFields()
        show()
        RefreshWorker.schedule(this)   // alerts need the hourly check even with no widget placed
        if (AuroraRepo.saved(this) == null) refresh()
        if (Alerts.threshold(this) > 0 && !Alerts.canNotify(this)) askNotifications()
    }

    private fun askNotifications() {
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
    }

    private fun saveThreshold() {
        val v = thresholdField.text.toString().toIntOrNull()
        if (v == null || v !in 0..100) {
            status.text = "The alert must be a number from 0 to 100."
            return
        }
        Alerts.setThreshold(this, v)
        status.text = if (v == 0) "Alerts are off." else "You'll get an alert when tonight's chance reaches $v%."
        if (v > 0 && !Alerts.canNotify(this)) askNotifications() else Alerts.check(this, AuroraRepo.saved(this))
    }

    private fun testAlert() {
        if (!Alerts.canNotify(this)) {
            askNotifications()
            status.text = "Allow notifications first, then try again."
            return
        }
        Alerts.test(this)
    }

    private fun fillFields() {
        val p = AuroraRepo.place(this)
        placeField.setText(p.name)
        latField.setText(String.format(Locale.US, "%.2f", p.lat))
        lonField.setText(String.format(Locale.US, "%.2f", p.lon))
    }

    private fun show() {
        val width = (resources.displayMetrics.widthPixels / resources.displayMetrics.density - 40).coerceAtMost(420f)
        val (bmp, description) = AuroraWidget.picture(this, width, 300f)
        preview.setImageBitmap(bmp)
        preview.contentDescription = description
        val f = AuroraRepo.saved(this)
        status.text = when {
            f == null && AuroraRepo.lastError(this) -> "Couldn't load the forecast. Check your connection and tap Save and refresh."
            f == null -> "Loading…"
            else -> "Updated " + android.text.format.DateUtils.getRelativeTimeSpanString(f.fetchedAt) +
                if (AuroraRepo.lastError(this)) " · last try failed" else ""
        }
    }

    private fun save() {
        val lat = latField.text.toString().replace(',', '.').toDoubleOrNull()
        val lon = lonField.text.toString().replace(',', '.').toDoubleOrNull()
        if (lat == null || lon == null || lat !in -90.0..90.0 || lon !in -180.0..180.0) {
            status.text = "Latitude must be −90 to 90 and longitude −180 to 180."
            return
        }
        AuroraRepo.savePlace(this, AuroraRepo.Place(placeField.text.toString().trim(), lat, lon))
        refresh()
    }

    private fun refresh() {
        status.text = "Loading…"
        thread {
            try { AuroraRepo.refresh(applicationContext) } catch (e: Exception) { /* shown below */ }
            AuroraWidget.updateAll(applicationContext)
            Alerts.check(applicationContext, AuroraRepo.saved(applicationContext))
            runOnUiThread { show() }
        }
    }

    private fun useLocation() {
        if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), 1)
            return
        }
        val lm = getSystemService(LOCATION_SERVICE) as LocationManager
        val provider = when {
            lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
            else -> null
        }
        if (provider == null) {
            status.text = "Turn on location in your phone's settings, or type the coordinates."
            return
        }
        status.text = "Finding your location…"
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                lm.getCurrentLocation(provider, null, mainExecutor) { loc -> gotLocation(loc ?: lastKnown(lm)) }
            } else {
                @Suppress("DEPRECATION")
                lm.requestSingleUpdate(provider, object : LocationListener {
                    override fun onLocationChanged(location: Location) = gotLocation(location)
                    @Deprecated("Deprecated in Java")
                    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                    override fun onProviderEnabled(provider: String) {}
                    override fun onProviderDisabled(provider: String) {}
                }, Looper.getMainLooper())
            }
        } catch (e: SecurityException) {
            status.text = "Location permission is off."
        }
    }

    private fun lastKnown(lm: LocationManager): Location? = try {
        listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .mapNotNull { lm.getLastKnownLocation(it) }
            .maxByOrNull { it.time }
    } catch (e: SecurityException) {
        null
    }

    private fun gotLocation(loc: Location?) {
        if (loc == null) {
            status.text = "Couldn't get your location. Type the coordinates instead."
            return
        }
        latField.setText(String.format(Locale.US, "%.2f", loc.latitude))
        lonField.setText(String.format(Locale.US, "%.2f", loc.longitude))
        if (placeField.text.isBlank() || placeField.text.toString() == AuroraRepo.DEFAULT_PLACE) placeField.setText("Here")
        save()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val granted = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
        when (requestCode) {
            1 -> if (granted) useLocation() else status.text = "No location permission. Type the coordinates instead."
            2 -> if (granted) Alerts.check(this, AuroraRepo.saved(this))
                 else status.text = "Notifications are off, so alerts can't reach you. Turn them on in Settings → Apps → Aurora Tonight."
        }
    }
}

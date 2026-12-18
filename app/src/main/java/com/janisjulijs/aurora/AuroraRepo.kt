package com.janisjulijs.aurora

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.Locale

/** Fetches and stores the forecast. Kp: NOAA SWPC. Clouds and darkness: Open-Meteo. Neither needs a key. */
object AuroraRepo {
    private const val KP_URL = "https://services.swpc.noaa.gov/products/noaa-planetary-k-index-forecast.json"
    private const val PREFS = "aurora"

    const val DEFAULT_PLACE = "Riga"
    private const val DEFAULT_LAT = 56.95
    private const val DEFAULT_LON = 24.11

    data class Place(val name: String, val lat: Double, val lon: Double)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun place(ctx: Context): Place {
        val p = prefs(ctx)
        return Place(
            p.getString("place", DEFAULT_PLACE) ?: DEFAULT_PLACE,
            p.getString("lat", null)?.toDoubleOrNull() ?: DEFAULT_LAT,
            p.getString("lon", null)?.toDoubleOrNull() ?: DEFAULT_LON,
        )
    }

    fun savePlace(ctx: Context, place: Place) {
        prefs(ctx).edit()
            .putString("place", place.name.ifBlank { "Here" })
            .putString("lat", String.format(Locale.US, "%.2f", place.lat))
            .putString("lon", String.format(Locale.US, "%.2f", place.lon))
            .apply()
    }

    fun lastError(ctx: Context): Boolean = prefs(ctx).getBoolean("error", false)

    /** Downloads both feeds and saves them. Throws on any failure; the last good forecast stays. */
    fun refresh(ctx: Context): Forecast {
        val place = place(ctx)
        try {
            val kp = parseKp(get(KP_URL))
            val skyUrl = String.format(
                Locale.US,
                "https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f&hourly=cloud_cover,is_day&forecast_days=3&timezone=auto&timeformat=unixtime",
                place.lat, place.lon,
            )
            val sky = JSONObject(get(skyUrl))
            val now = System.currentTimeMillis()
            val hourly = sky.getJSONObject("hourly")
            val times = hourly.getJSONArray("time")
            val cloud = hourly.getJSONArray("cloud_cover")
            val isDay = hourly.getJSONArray("is_day")
            val hours = (0 until times.length()).map {
                SkyHour(times.getLong(it) * 1000, if (cloud.isNull(it)) 100 else cloud.getInt(it), isDay.optInt(it) == 1)
            }.filter { it.at > now - 2 * Aurora.HOUR }
            val f = Forecast(
                kp = kp.filter { it.at > now - 2 * Aurora.BLOCK && it.at < now + 4 * 86_400_000L },
                hours = hours,
                zone = sky.optString("timezone", "UTC"),
                fetchedAt = now,
                lat = place.lat,
                lon = place.lon,
            )
            if (f.kp.isEmpty() || f.hours.isEmpty()) throw IllegalStateException("empty forecast")
            prefs(ctx).edit().putString("forecast", toJson(f)).putBoolean("error", false).apply()
            return f
        } catch (e: Exception) {
            prefs(ctx).edit().putBoolean("error", true).apply()
            throw e
        }
    }

    /** The saved forecast, if it is for the current place. */
    fun saved(ctx: Context): Forecast? {
        val text = prefs(ctx).getString("forecast", null) ?: return null
        val f = try { fromJson(text) } catch (e: Exception) { return null }
        val place = place(ctx)
        return if (Math.abs(f.lat - place.lat) < 0.01 && Math.abs(f.lon - place.lon) < 0.01) f else null
    }

    private fun get(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 15_000
        conn.setRequestProperty("User-Agent", "AuroraTonight/1.0 (Android widget)")
        conn.setRequestProperty("Accept", "application/json")
        try {
            val code = conn.responseCode
            if (code != 200) throw IllegalStateException("HTTP $code for $url")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    /** NOAA sends a list of objects ({time_tag, kp, ...}); older versions sent rows of strings with a header row. */
    fun parseKp(text: String): List<KpBlock> {
        val root = JSONArray(text)
        val out = ArrayList<KpBlock>()
        for (i in 0 until root.length()) {
            val item = root.get(i)
            val (tag, kpValue) = when (item) {
                is JSONObject -> item.optString("time_tag") to item.opt("kp")
                is JSONArray -> item.optString(0) to item.opt(1)
                else -> continue
            }
            val kp = when (kpValue) {
                is Number -> kpValue.toDouble()
                is String -> kpValue.toDoubleOrNull()
                else -> null
            } ?: continue
            val at = parseTime(tag) ?: continue
            out.add(KpBlock(at, Math.round(kp * 100) / 100.0))
        }
        return out.sortedBy { it.at }
    }

    private fun parseTime(tag: String): Long? = try {
        val t = tag.trim().replace(' ', 'T')
        if (t.endsWith("Z") || Regex("[+-]\\d\\d:?\\d\\d$").containsMatchIn(t.substring(minOf(t.length, 11)))) {
            OffsetDateTime.parse(t).toInstant().toEpochMilli()
        } else {
            LocalDateTime.parse(t.take(19)).toInstant(ZoneOffset.UTC).toEpochMilli()
        }
    } catch (e: Exception) {
        null
    }

    private fun toJson(f: Forecast): String = JSONObject()
        .put("kp", JSONArray().apply { f.kp.forEach { put(JSONArray().put(it.at).put(it.kp)) } })
        .put("hours", JSONArray().apply { f.hours.forEach { put(JSONArray().put(it.at).put(it.cloud).put(if (it.day) 1 else 0)) } })
        .put("zone", f.zone)
        .put("fetchedAt", f.fetchedAt)
        .put("lat", f.lat)
        .put("lon", f.lon)
        .toString()

    private fun fromJson(text: String): Forecast {
        val o = JSONObject(text)
        val kp = o.getJSONArray("kp")
        val hours = o.getJSONArray("hours")
        return Forecast(
            kp = (0 until kp.length()).map { val r = kp.getJSONArray(it); KpBlock(r.getLong(0), r.getDouble(1)) },
            hours = (0 until hours.length()).map { val r = hours.getJSONArray(it); SkyHour(r.getLong(0), r.getInt(1), r.getInt(2) == 1) },
            zone = o.getString("zone"),
            fetchedAt = o.getLong("fetchedAt"),
            lat = o.getDouble("lat"),
            lon = o.getDouble("lon"),
        )
    }
}

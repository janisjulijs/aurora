package com.janisjulijs.aurora

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/** One 3-hour block of NOAA's planetary Kp forecast. [at] is its start, ms UTC. */
data class KpBlock(val at: Long, val kp: Double)

/** One hour of Open-Meteo: total cloud cover in % and whether the sun is up. */
data class SkyHour(val at: Long, val cloud: Int, val day: Boolean)

data class Forecast(
    val kp: List<KpBlock>,
    val hours: List<SkyHour>,
    val zone: String,
    val fetchedAt: Long,
    val lat: Double,
    val lon: Double,
)

data class Tonight(
    /** Best-hour chance, 0..100, after clouds and twilight. */
    val chance: Int,
    /** Start of that best hour. */
    val best: Long,
    val kpMax: Double,
    /** Chance the highest Kp tonight would give under a clear, dark sky. */
    val potential: Int,
    /** Mean cloud cover over tonight's dark hours. */
    val cloud: Int,
    val blocks: List<KpBlock>,
    val from: Long,
    val to: Long,
) {
    val verdict: String
        get() = when {
            potential >= 30 && chance < potential * 0.4 -> "Too cloudy"
            chance < 5 -> "Unlikely"
            chance < 20 -> "Low chance"
            chance < 50 -> "Possible"
            else -> "Likely"
        }
}

object Aurora {
    const val HOUR = 3_600_000L
    const val BLOCK = 3 * HOUR

    // Geomagnetic north pole of the IGRF dipole, about 2025.
    private const val POLE_LAT = 80.8
    private const val POLE_LON = -72.6

    /** Geomagnetic latitude in degrees (absolute, so it works south too). */
    fun magLat(lat: Double, lon: Double): Double {
        val r = Math.PI / 180
        val s = sin(lat * r) * sin(POLE_LAT * r) + cos(lat * r) * cos(POLE_LAT * r) * cos((lon - POLE_LON) * r)
        return abs(asin(s.coerceIn(-1.0, 1.0)) / r)
    }

    /** Geomagnetic latitude where the aurora oval's edge sits overhead, by Kp (NOAA's rule of thumb). */
    fun ovalEdge(kp: Double): Double = 66.5 - 2.05 * kp

    /**
     * Chance (0..100) of seeing aurora at this geomagnetic latitude under a clear, dark sky.
     * Aurora is often seen low on the poleward horizon a few degrees beyond the oval's edge,
     * so the curve is soft rather than a hard cut-off.
     */
    fun kpChance(kp: Double, mlat: Double): Double =
        100.0 / (1 + exp(-(mlat - ovalEdge(kp) + 1) / 1.2))

    /** Tonight: the dark hours from now until dawn. The night's chance is its best hour. */
    fun tonight(f: Forecast, now: Long): Tonight? {
        val all = f.hours
        val start = now / HOUR * HOUR
        val first = all.indexOfFirst { it.at >= start && !it.day }
        if (first < 0) return null
        val mlat = magLat(f.lat, f.lon)
        val window = ArrayList<Pair<SkyHour, Boolean>>()
        var j = first
        while (j < all.size && !all[j].day && window.size < 18) {
            val dusk = (j > 0 && all[j - 1].day) || (j + 1 < all.size && all[j + 1].day)
            window.add(all[j] to dusk)
            j++
        }
        var bestChance = -1.0
        var bestAt = 0L
        var kpMax = 0.0
        var clouds = 0
        var n = 0
        for ((h, dusk) in window) {
            val kp = f.kp.firstOrNull { h.at >= it.at && h.at < it.at + BLOCK }?.kp ?: continue
            kpMax = maxOf(kpMax, kp)
            clouds += h.cloud
            n++
            val c = kpChance(kp, mlat) * (1 - h.cloud / 100.0) * (if (dusk) 0.5 else 1.0)
            if (c > bestChance) {
                bestChance = c
                bestAt = h.at
            }
        }
        if (n == 0) return null
        val from = window.first().first.at
        val to = window.last().first.at + HOUR
        return Tonight(
            chance = bestChance.roundToInt().coerceIn(0, 100),
            best = bestAt,
            kpMax = kpMax,
            potential = kpChance(kpMax, mlat).roundToInt(),
            cloud = (clouds.toDouble() / n).roundToInt(),
            blocks = f.kp.filter { it.at + BLOCK > from && it.at < to },
            from = from,
            to = to,
        )
    }
}

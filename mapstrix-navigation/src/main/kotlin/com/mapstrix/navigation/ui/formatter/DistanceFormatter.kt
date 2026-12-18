package com.mapstrix.navigation.ui.formatter

import java.util.Locale
import kotlin.math.roundToInt

/** A formatted distance split into number and unit, so UIs can style them separately. */
data class FormattedDistance(val value: String, val unit: String) {
    override fun toString() = "$value $unit"
}

/**
 * Distance and time text for navigation UIs. Imperial follows UK road practice: yards up to
 * a quarter mile, then miles. Metric: metres up to 1 km, then kilometres.
 */
object DistanceFormatter {
    const val IMPERIAL = "imperial"
    const val METRIC = "metric"

    private const val METERS_PER_MILE = 1609.344
    private const val METERS_PER_YARD = 0.9144

    @JvmStatic
    fun format(meters: Double, units: String): FormattedDistance {
        val m = meters.coerceAtLeast(0.0)
        return if (units == IMPERIAL) {
            if (m < METERS_PER_MILE / 4) FormattedDistance(roundShort(m / METERS_PER_YARD).toString(), "yd")
            else FormattedDistance(decimal(m / METERS_PER_MILE), "mi")
        } else {
            if (m < 1000) FormattedDistance(roundShort(m).toString(), "m")
            else FormattedDistance(decimal(m / 1000), "km")
        }
    }

    /** `45 min`, `1 hr 5 min`, `< 1 min`. */
    @JvmStatic
    fun formatDuration(seconds: Double): String {
        val minutes = (seconds / 60).roundToInt()
        if (minutes < 1) return "< 1 min"
        val h = minutes / 60
        val min = minutes % 60
        return when {
            h == 0 -> "$min min"
            min == 0 -> "$h hr"
            else -> "$h hr $min min"
        }
    }

    /** Small distances to 10, larger to 50: what a driver can use at a glance. */
    private fun roundShort(v: Double): Int = if (v < 100) ((v / 10).roundToInt() * 10).coerceAtLeast(10) else (v / 50).roundToInt() * 50

    private fun decimal(v: Double): String =
        if (v < 10) String.format(Locale.UK, "%.1f", v).removeSuffix(".0") else v.roundToInt().toString()
}

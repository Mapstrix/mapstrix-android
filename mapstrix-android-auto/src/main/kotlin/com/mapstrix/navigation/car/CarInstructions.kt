package com.mapstrix.navigation.car

import android.content.Context
import androidx.car.app.model.CarIcon
import androidx.car.app.model.DateTimeWithZone
import androidx.car.app.model.Distance
import androidx.car.app.navigation.model.Maneuver
import androidx.car.app.navigation.model.Step
import androidx.car.app.navigation.model.TravelEstimate
import androidx.core.graphics.drawable.IconCompat
import com.mapstrix.api.directions.v5.models.BannerText
import com.mapstrix.navigation.base.trip.model.RouteProgress
import com.mapstrix.navigation.ui.formatter.DistanceFormatter
import com.mapstrix.navigation.ui.maneuver.ManeuverIconView
import java.util.Locale
import java.util.TimeZone

/** Turns guidance into the car library's own types: the car draws the words and arrows itself. */
internal object CarInstructions {
    private const val ICON_PIXELS = 128

    fun step(context: Context, banner: BannerText, exitNumber: Int?): Step =
        Step.Builder(banner.text()).setManeuver(maneuver(context, banner, exitNumber)).build()

    private fun maneuver(context: Context, banner: BannerText, exitNumber: Int?): Maneuver {
        val type = maneuverType(banner.type(), banner.modifier(), banner.drivingSide() ?: "left", exitNumber)
        val icon = ManeuverIconView(context).apply { setManeuver(banner) }.toBitmap(ICON_PIXELS)
        val builder = Maneuver.Builder(type).setIcon(CarIcon.Builder(IconCompat.createWithBitmap(icon)).build())
        if (type == Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CW || type == Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CCW) builder.setRoundaboutExitNumber(exitNumber!!)
        return builder.build()
    }

    /** For dashboards that draw their own arrows. */
    fun maneuverType(type: String?, modifier: String?, drivingSide: String, exitNumber: Int?): Int {
        val side = when { modifier?.endsWith("left") == true -> -1; modifier?.endsWith("right") == true -> 1; else -> 0 }
        fun pick(left: Int, right: Int, neither: Int) = when (side) { -1 -> left; 1 -> right; else -> neither }
        return when (type) {
            "depart" -> Maneuver.TYPE_DEPART
            "arrive" -> pick(Maneuver.TYPE_DESTINATION_LEFT, Maneuver.TYPE_DESTINATION_RIGHT, Maneuver.TYPE_DESTINATION)
            "roundabout", "rotary", "roundabout turn", "exit roundabout", "exit rotary" -> {
                val clockwise = drivingSide == "left"
                if (exitNumber != null && exitNumber > 0) if (clockwise) Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CW else Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CCW
                else if (clockwise) Maneuver.TYPE_ROUNDABOUT_ENTER_CW else Maneuver.TYPE_ROUNDABOUT_ENTER_CCW
            }
            "merge" -> pick(Maneuver.TYPE_MERGE_LEFT, Maneuver.TYPE_MERGE_RIGHT, Maneuver.TYPE_MERGE_SIDE_UNSPECIFIED)
            "fork" -> pick(Maneuver.TYPE_FORK_LEFT, Maneuver.TYPE_FORK_RIGHT, Maneuver.TYPE_STRAIGHT)
            "on ramp" -> pick(Maneuver.TYPE_ON_RAMP_NORMAL_LEFT, Maneuver.TYPE_ON_RAMP_NORMAL_RIGHT, Maneuver.TYPE_STRAIGHT)
            "off ramp" -> pick(Maneuver.TYPE_OFF_RAMP_NORMAL_LEFT, Maneuver.TYPE_OFF_RAMP_NORMAL_RIGHT, Maneuver.TYPE_STRAIGHT)
            else -> when (modifier) {
                "left" -> Maneuver.TYPE_TURN_NORMAL_LEFT
                "right" -> Maneuver.TYPE_TURN_NORMAL_RIGHT
                "slight left" -> Maneuver.TYPE_TURN_SLIGHT_LEFT
                "slight right" -> Maneuver.TYPE_TURN_SLIGHT_RIGHT
                "sharp left" -> Maneuver.TYPE_TURN_SHARP_LEFT
                "sharp right" -> Maneuver.TYPE_TURN_SHARP_RIGHT
                // Across the oncoming lane: right in the UK.
                "uturn" -> if (drivingSide == "left") Maneuver.TYPE_U_TURN_RIGHT else Maneuver.TYPE_U_TURN_LEFT
                else -> Maneuver.TYPE_STRAIGHT
            }
        }
    }

    /** The same rounding as the phone, so both screens agree. */
    fun distance(meters: Double, units: String): Distance {
        val f = DistanceFormatter.format(meters, units)
        val unit = when (f.unit) {
            "yd" -> Distance.UNIT_YARDS
            "mi" -> if (f.value.contains('.')) Distance.UNIT_MILES_P1 else Distance.UNIT_MILES
            "km" -> if (f.value.contains('.')) Distance.UNIT_KILOMETERS_P1 else Distance.UNIT_KILOMETERS
            else -> Distance.UNIT_METERS
        }
        return Distance.create(String.format(Locale.ROOT, "%s", f.value).toDouble(), unit)
    }

    fun estimate(meters: Double, seconds: Double, units: String, now: Long = System.currentTimeMillis()): TravelEstimate {
        val s = seconds.coerceAtLeast(0.0).toLong()
        return TravelEstimate.Builder(distance(meters, units), DateTimeWithZone.create(now + s * 1000, TimeZone.getDefault())).setRemainingTimeSeconds(s).build()
    }

    /** The turn after the next one, when it follows soon enough to matter. */
    fun thenBanner(progress: RouteProgress): BannerText? {
        val next = progress.currentLegProgress.upcomingStep ?: return null
        if (next.distance() >= THEN_METERS) return null
        return next.bannerInstructions()?.firstOrNull()?.primary()?.takeIf { it.text() != progress.bannerInstructions?.primary()?.text() }
    }

    private const val THEN_METERS = 400
}

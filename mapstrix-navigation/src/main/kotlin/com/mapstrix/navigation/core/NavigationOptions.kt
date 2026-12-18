package com.mapstrix.navigation.core

import android.content.Context
import com.mapstrix.navigation.core.trip.RouteTrackerOptions
import com.mapstrix.navigation.ui.formatter.DistanceFormatter

/** Settings for [MapstrixNavigation], like Mapbox's `NavigationOptions`. */
class NavigationOptions private constructor(
    val applicationContext: Context,
    /** Defaults to `MapstrixOptions.accessToken`. */
    val accessToken: String?,
    val trackerOptions: RouteTrackerOptions,
    /** GPS fix interval for the device trip session. */
    val locationIntervalMillis: Long,
    /** Request a new route automatically when off-route. */
    val rerouteEnabled: Boolean,
    /** Units for the trip notification: `DistanceFormatter.IMPERIAL` (default, UK roads) or `METRIC`. */
    val distanceUnit: String,
) {
    class Builder(context: Context) {
        private val applicationContext = context.applicationContext
        private var accessToken: String? = null
        private var trackerOptions = RouteTrackerOptions()
        private var locationIntervalMillis = 1_000L
        private var rerouteEnabled = true
        private var distanceUnit = DistanceFormatter.IMPERIAL
        fun accessToken(value: String?) = apply { accessToken = value }
        fun trackerOptions(value: RouteTrackerOptions) = apply { trackerOptions = value }
        fun locationIntervalMillis(value: Long) = apply { locationIntervalMillis = value }
        fun rerouteEnabled(value: Boolean) = apply { rerouteEnabled = value }
        fun distanceUnit(value: String) = apply { distanceUnit = value }
        fun build() = NavigationOptions(applicationContext, accessToken, trackerOptions, locationIntervalMillis, rerouteEnabled, distanceUnit)
    }
}

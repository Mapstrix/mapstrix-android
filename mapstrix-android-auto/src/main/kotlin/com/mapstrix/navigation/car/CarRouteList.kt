package com.mapstrix.navigation.car

import com.mapstrix.geojson.Point
import com.mapstrix.navigation.core.CarRoute
import com.mapstrix.turf.TurfConstants
import com.mapstrix.turf.TurfMeasurement

/** What the car lists: the app's own trips in its order, then the built-in ones, nearest first once the position is known. */
internal object CarRouteList {
    fun of(own: List<CarRoute>, suggested: List<CarRoute>, here: Point?): List<CarRoute> {
        val known = own.mapTo(HashSet()) { it.id }
        val rest = suggested.filter { it.id !in known }
        return own + if (here == null) rest else rest.sortedBy { metres(here, it.startPoint) }
    }

    /** Where a preview starts for a driver too far away to be routed to the trip. Null close by, or with nothing to follow. */
    fun previewStart(route: CarRoute, here: Point): Point? =
        route.waypoints.firstOrNull()?.point?.takeIf { metres(here, it) > PREVIEW_BEYOND_METRES }

    private val CarRoute.startPoint: Point get() = waypoints.firstOrNull()?.point ?: destination.point

    private fun metres(a: Point, b: Point) = TurfMeasurement.distance(a, b, TurfConstants.UNIT_METERS)

    private const val PREVIEW_BEYOND_METRES = 50_000.0
}

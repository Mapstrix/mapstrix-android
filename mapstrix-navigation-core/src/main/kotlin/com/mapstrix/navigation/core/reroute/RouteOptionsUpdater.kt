package com.mapstrix.navigation.core.reroute

import com.mapstrix.api.directions.v5.models.RouteOptions
import com.mapstrix.common.location.Location
import com.mapstrix.geojson.Point
import com.mapstrix.navigation.base.trip.model.RouteProgress

/**
 * Builds the request for a reroute, like the Mapbox Navigation SDK's `RouteOptionsUpdater`:
 * start from the user's position and heading, keep the pass-through points of the current leg the user
 * has not reached yet, then every later coordinate. Stops keep their names and per-coordinate settings.
 */
object RouteOptionsUpdater {
    /** A pass-through point counts as reached this many metres before its position on the leg. */
    private const val PASSED_MARGIN_METERS = 15.0
    /** Heading tolerance sent with the user's bearing. */
    private const val BEARING_TOLERANCE_DEGREES = 45.0

    @JvmStatic
    fun update(routeOptions: RouteOptions, routeProgress: RouteProgress, location: Location): RouteOptions {
        val coords = routeOptions.coordinatesList()
        val stops = routeOptions.waypointIndicesList() ?: coords.indices.toList()
        val legIndex = routeProgress.currentLegProgress.legIndex
        require(legIndex + 1 < stops.size) { "route options do not match the route's legs" }
        val legEnd = stops[legIndex + 1]

        // Coordinates (by original index) still ahead: unreached pass-throughs of this leg, then the rest.
        val leg = routeProgress.currentLegProgress
        val via = leg.routeLeg.viaWaypoints()
        val inLeg = (stops[legIndex] + 1 until legEnd).filter { idx ->
            val silent = via?.firstOrNull { it.waypointIndex() == idx } ?: return@filter true
            silent.distanceFromStart() > leg.distanceTraveled + PASSED_MARGIN_METERS
        }
        val kept = inLeg + (legEnd until coords.size)

        val origin = Point.fromLngLat(location.longitude, location.latitude)
        val builder = routeOptions.toBuilder().coordinatesList(listOf(origin) + kept.map { coords[it] })

        routeOptions.waypointIndicesList()?.let { _ ->
            builder.waypointIndicesList(listOf(0) + kept.withIndex().filter { it.value in stops }.map { it.index + 1 })
        }
        routeOptions.waypointNamesList()?.let { names ->
            builder.waypointNamesList(listOf<String?>("") + names.drop(legIndex + 1))
        }
        routeOptions.radiusesList()?.let { r -> builder.radiusesList(listOf<Double?>(null) + kept.map { r.getOrNull(it) }) }
        routeOptions.approachesList()?.let { a -> builder.approachesList(listOf<String?>(null) + kept.map { a.getOrNull(it) }) }
        val heading = location.bearing?.let { RouteOptions.Bearing(it, BEARING_TOLERANCE_DEGREES) }
        val laterBearings = routeOptions.bearingsList()?.let { b -> kept.map { b.getOrNull(it) } } ?: kept.map { null }
        if (heading != null || routeOptions.bearingsList() != null) builder.bearingsList(listOf(heading) + laterBearings)
        return builder.build()
    }
}

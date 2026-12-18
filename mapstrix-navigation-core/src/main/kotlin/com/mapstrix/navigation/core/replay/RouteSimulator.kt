package com.mapstrix.navigation.core.replay

import com.mapstrix.api.directions.v5.DirectionsCriteria
import com.mapstrix.api.directions.v5.models.DirectionsRoute
import com.mapstrix.common.location.Location
import com.mapstrix.geojson.LineString
import com.mapstrix.geojson.Point
import com.mapstrix.turf.TurfConstants.UNIT_METERS
import com.mapstrix.turf.TurfMeasurement

/**
 * Drives along a route and produces location fixes, for the simulator, demos and tests
 * (the role of Mapbox's `ReplayRouteMapper` + `MapboxReplayer`). Each step is driven at its own
 * average speed from the route's durations, times [speedFactor].
 */
class RouteSimulator @JvmOverloads constructor(
    private val route: DirectionsRoute,
    private val speedFactor: Double = 1.0,
    private val intervalMillis: Long = 1_000,
    private val startTimeMillis: Long = 0,
) {
    private class Segment(val from: Point, val to: Point, val length: Double, val speed: Double)

    private val segments: List<Segment> = buildList {
        val precision = DirectionsCriteria.precision(route.routeOptions()?.geometries() ?: DirectionsCriteria.GEOMETRY_POLYLINE6)
        for (leg in route.legs()) for (step in leg.steps()) {
            val pts = step.geometry()?.let { LineString.fromPolyline(it, precision).coordinates() } ?: continue
            val speed = if (step.duration() > 0) step.distance() / step.duration() else DEFAULT_SPEED
            for (i in 0 until pts.size - 1) {
                val len = TurfMeasurement.distance(pts[i], pts[i + 1], UNIT_METERS)
                if (len > 0) add(Segment(pts[i], pts[i + 1], len, speed.coerceIn(MIN_SPEED, MAX_SPEED) * speedFactor))
            }
        }
    }

    /** Every fix from start to destination, one per interval, plus the exact end point. */
    fun locations(): List<Location> {
        val out = ArrayList<Location>()
        if (segments.isEmpty()) return out
        var time = startTimeMillis
        var segIndex = 0
        var offset = 0.0
        val dt = intervalMillis / 1000.0
        while (segIndex < segments.size) {
            val seg = segments[segIndex]
            val bearing = (TurfMeasurement.bearing(seg.from, seg.to) + 360) % 360
            val p = TurfMeasurement.destination(seg.from, offset, bearing, UNIT_METERS)
            out += Location(p.latitude(), p.longitude(), time, bearing, seg.speed, horizontalAccuracy = 5.0)
            time += intervalMillis
            var travel = seg.speed * dt
            while (segIndex < segments.size && offset + travel >= segments[segIndex].length) {
                travel -= segments[segIndex].length - offset
                offset = 0.0
                segIndex++
                if (segIndex < segments.size) travel = travel / segments[segIndex - 1].speed * segments[segIndex].speed
            }
            offset += travel
        }
        val last = segments.last()
        out += Location(last.to.latitude(), last.to.longitude(), time, (TurfMeasurement.bearing(last.from, last.to) + 360) % 360, 0.0, horizontalAccuracy = 5.0)
        return out
    }

    private companion object {
        const val DEFAULT_SPEED = 10.0
        const val MIN_SPEED = 2.0
        const val MAX_SPEED = 40.0
    }
}

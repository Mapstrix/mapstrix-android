package com.mapstrix.turf

import com.mapstrix.geojson.LineString
import com.mapstrix.geojson.Point
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Unit names, as in Mapbox's `TurfConstants`. */
object TurfConstants {
    const val UNIT_METERS = "meters"
    const val UNIT_KILOMETERS = "kilometers"
    const val UNIT_MILES = "miles"
    const val UNIT_DEFAULT = UNIT_KILOMETERS

    /** Mean Earth radius used by Turf. */
    const val EARTH_RADIUS_METERS = 6_371_008.8

    internal fun metersPerUnit(units: String): Double = when (units) {
        UNIT_METERS -> 1.0
        UNIT_KILOMETERS -> 1_000.0
        UNIT_MILES -> 1_609.344
        else -> throw IllegalArgumentException("unsupported unit: $units")
    }
}

private fun Double.toRadians() = Math.toRadians(this)
private fun Double.toDegrees() = Math.toDegrees(this)

/** Spherical measurements, named after Mapbox's `TurfMeasurement`. */
object TurfMeasurement {
    /** Great-circle distance (haversine). */
    @JvmStatic
    @JvmOverloads
    fun distance(point1: Point, point2: Point, units: String = TurfConstants.UNIT_DEFAULT): Double {
        val dLat = (point2.latitude() - point1.latitude()).toRadians()
        val dLon = (point2.longitude() - point1.longitude()).toRadians()
        val a = sin(dLat / 2).let { it * it } +
            cos(point1.latitude().toRadians()) * cos(point2.latitude().toRadians()) * sin(dLon / 2).let { it * it }
        val meters = 2 * atan2(sqrt(a), sqrt(1 - a)) * TurfConstants.EARTH_RADIUS_METERS
        return meters / TurfConstants.metersPerUnit(units)
    }

    /** Initial bearing from [point1] to [point2], in degrees from -180 to 180 (0 = north). */
    @JvmStatic
    fun bearing(point1: Point, point2: Point): Double {
        val lat1 = point1.latitude().toRadians()
        val lat2 = point2.latitude().toRadians()
        val dLon = (point2.longitude() - point1.longitude()).toRadians()
        val y = sin(dLon) * cos(lat2)
        val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)
        return atan2(y, x).toDegrees()
    }

    /** The point [distance] away from [point] along [bearing]. */
    @JvmStatic
    @JvmOverloads
    fun destination(point: Point, distance: Double, bearing: Double, units: String = TurfConstants.UNIT_DEFAULT): Point {
        val lat1 = point.latitude().toRadians()
        val lon1 = point.longitude().toRadians()
        val brg = bearing.toRadians()
        val d = distance * TurfConstants.metersPerUnit(units) / TurfConstants.EARTH_RADIUS_METERS
        val lat2 = asin(sin(lat1) * cos(d) + cos(lat1) * sin(d) * cos(brg))
        val lon2 = lon1 + atan2(sin(brg) * sin(d) * cos(lat1), cos(d) - sin(lat1) * sin(lat2))
        return Point.fromLngLat(lon2.toDegrees(), lat2.toDegrees())
    }

    @JvmStatic
    @JvmOverloads
    fun length(line: LineString, units: String = TurfConstants.UNIT_DEFAULT): Double = length(line.coordinates(), units)

    @JvmStatic
    @JvmOverloads
    fun length(coords: List<Point>, units: String = TurfConstants.UNIT_DEFAULT): Double {
        var total = 0.0
        for (i in 1 until coords.size) total += distance(coords[i - 1], coords[i], units)
        return total
    }

    /** The point [distance] along [line]; clamps to the ends. */
    @JvmStatic
    @JvmOverloads
    fun along(line: LineString, distance: Double, units: String = TurfConstants.UNIT_DEFAULT): Point {
        val coords = line.coordinates()
        require(coords.isNotEmpty()) { "empty line" }
        var travelled = 0.0
        for (i in 0 until coords.size - 1) {
            val seg = distance(coords[i], coords[i + 1], units)
            if (travelled + seg >= distance && seg > 0) {
                return destination(coords[i], distance - travelled, bearing(coords[i], coords[i + 1]), units)
            }
            travelled += seg
        }
        return coords.last()
    }
}

/** Result of [TurfMisc.nearestPointOnLine]: the snapped point, its segment index and distances. */
class NearestPointOnLine(
    private val point: Point,
    private val index: Int,
    private val distance: Double,
    private val location: Double,
) {
    /** The closest point on the line. */
    fun point(): Point = point
    /** Index of the segment's first vertex. */
    fun index(): Int = index
    /** Distance from the input point to the line. */
    fun distance(): Double = distance
    /** Distance along the line from its start to [point]. */
    fun location(): Double = location
}

/** Line helpers, named after Mapbox's `TurfMisc`. */
object TurfMisc {
    /**
     * Closest point on the polyline [coords] to [pt]. Uses a local equirectangular projection per segment,
     * which is accurate to well under a metre at street scale.
     */
    @JvmStatic
    @JvmOverloads
    fun nearestPointOnLine(pt: Point, coords: List<Point>, units: String = TurfConstants.UNIT_DEFAULT): NearestPointOnLine {
        require(coords.isNotEmpty()) { "empty line" }
        if (coords.size == 1) {
            return NearestPointOnLine(coords[0], 0, TurfMeasurement.distance(pt, coords[0], units), 0.0)
        }
        var best: NearestPointOnLine? = null
        var travelled = 0.0
        for (i in 0 until coords.size - 1) {
            val a = coords[i]
            val b = coords[i + 1]
            val snapped = projectOntoSegment(pt, a, b)
            val d = TurfMeasurement.distance(pt, snapped, units)
            if (best == null || d < best.distance()) {
                best = NearestPointOnLine(snapped, i, d, travelled + TurfMeasurement.distance(a, snapped, units))
            }
            travelled += TurfMeasurement.distance(a, b, units)
        }
        return best!!
    }

    internal fun projectOntoSegment(p: Point, a: Point, b: Point): Point {
        val kx = cos(a.latitude().toRadians())
        val ax = a.longitude() * kx
        val bx = b.longitude() * kx
        val px = p.longitude() * kx
        val dx = bx - ax
        val dy = b.latitude() - a.latitude()
        val len2 = dx * dx + dy * dy
        if (len2 == 0.0) return a
        val t = (((px - ax) * dx + (p.latitude() - a.latitude()) * dy) / len2).coerceIn(0.0, 1.0)
        return Point.fromLngLat(a.longitude() + t * (b.longitude() - a.longitude()), a.latitude() + t * dy)
    }
}

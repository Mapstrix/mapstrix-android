package com.mapstrix.geojson

import com.mapstrix.geojson.utils.PolylineUtils

/** An ordered list of points, shaped like Mapbox's `com.mapbox.geojson.LineString`. */
class LineString private constructor(private val points: List<Point>) {
    fun coordinates(): List<Point> = points

    /** Encodes as a Google polyline; precision 6 matches `geometries=polyline6`. */
    fun toPolyline(precision: Int): String = PolylineUtils.encode(points, precision)

    override fun equals(other: Any?): Boolean = other is LineString && other.points == points
    override fun hashCode(): Int = points.hashCode()

    companion object {
        @JvmStatic
        fun fromLngLats(points: List<Point>): LineString = LineString(points.toList())

        @JvmStatic
        fun fromPolyline(polyline: String, precision: Int): LineString =
            LineString(PolylineUtils.decode(polyline, precision))
    }
}

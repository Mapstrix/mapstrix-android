package com.mapstrix.geojson.utils

import com.mapstrix.geojson.Point
import kotlin.math.pow
import kotlin.math.roundToLong

/**
 * Google encoded polyline algorithm, as used by Directions `geometry` fields.
 * Precision 5 is `geometries=polyline`, precision 6 is `geometries=polyline6`.
 */
object PolylineUtils {
    @JvmStatic
    fun decode(encodedPath: String, precision: Int): List<Point> {
        val factor = 10.0.pow(precision)
        val points = ArrayList<Point>(encodedPath.length / 4)
        var index = 0
        var lat = 0L
        var lng = 0L
        while (index < encodedPath.length) {
            for (axis in 0..1) {
                var result = 0L
                var shift = 0
                var b: Int
                do {
                    require(index < encodedPath.length) { "truncated polyline" }
                    b = encodedPath[index++].code - 63
                    result = result or ((b and 0x1f).toLong() shl shift)
                    shift += 5
                } while (b >= 0x20)
                val delta = if (result and 1L != 0L) (result shr 1).inv() else result shr 1
                if (axis == 0) lat += delta else lng += delta
            }
            points.add(Point.fromLngLat(lng / factor, lat / factor))
        }
        return points
    }

    @JvmStatic
    fun encode(path: List<Point>, precision: Int): String {
        val factor = 10.0.pow(precision)
        val out = StringBuilder()
        var lastLat = 0L
        var lastLng = 0L
        for (p in path) {
            val lat = (p.latitude() * factor).roundToLong()
            val lng = (p.longitude() * factor).roundToLong()
            encodeValue(lat - lastLat, out)
            encodeValue(lng - lastLng, out)
            lastLat = lat
            lastLng = lng
        }
        return out.toString()
    }

    private fun encodeValue(value: Long, out: StringBuilder) {
        var v = if (value < 0) (value shl 1).inv() else value shl 1
        while (v >= 0x20) {
            out.append(((0x20 or (v and 0x1f).toInt()) + 63).toChar())
            v = v shr 5
        }
        out.append((v + 63).toInt().toChar())
    }
}

package com.mapstrix.geojson

/** A WGS84 position, shaped like Mapbox's `com.mapbox.geojson.Point` (longitude first). */
class Point private constructor(private val lng: Double, private val lat: Double) {
    fun longitude(): Double = lng
    fun latitude(): Double = lat
    fun coordinates(): List<Double> = listOf(lng, lat)

    override fun equals(other: Any?): Boolean = other is Point && other.lng == lng && other.lat == lat
    override fun hashCode(): Int = 31 * lng.hashCode() + lat.hashCode()
    override fun toString(): String = "Point(lng=$lng, lat=$lat)"

    companion object {
        @JvmStatic
        fun fromLngLat(longitude: Double, latitude: Double): Point = Point(longitude, latitude)
    }
}

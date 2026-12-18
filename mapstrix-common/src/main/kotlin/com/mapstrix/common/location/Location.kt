package com.mapstrix.common.location

/**
 * A device location fix, like Mapbox v11's `com.mapbox.common.location.Location`.
 * Platform adapters (Android `android.location.Location`, iOS `CLLocation`) convert into this.
 */
data class Location(
    val latitude: Double,
    val longitude: Double,
    /** Milliseconds since the epoch. */
    val timestamp: Long,
    /** Degrees clockwise from north, if known. */
    val bearing: Double? = null,
    /** Metres per second, if known. */
    val speed: Double? = null,
    /** 68% confidence radius in metres, if known. */
    val horizontalAccuracy: Double? = null,
    val altitude: Double? = null,
) {
    fun toPoint(): com.mapstrix.geojson.Point = com.mapstrix.geojson.Point.fromLngLat(longitude, latitude)
}

package com.mapstrix.api.directions.v5

/** Request constants, named after Mapbox's `DirectionsCriteria`. */
object DirectionsCriteria {
    const val PROFILE_DEFAULT_USER = "mapbox"

    const val PROFILE_DRIVING_TRAFFIC = "driving-traffic"
    const val PROFILE_DRIVING = "driving"
    const val PROFILE_WALKING = "walking"
    const val PROFILE_CYCLING = "cycling"

    const val GEOMETRY_POLYLINE = "polyline"
    const val GEOMETRY_POLYLINE6 = "polyline6"
    const val GEOMETRY_GEOJSON = "geojson"

    const val OVERVIEW_FULL = "full"
    const val OVERVIEW_SIMPLIFIED = "simplified"
    const val OVERVIEW_FALSE = "false"

    /** Speed limits, in `RouteLeg.annotation()`. Driving only. */
    const val ANNOTATION_MAXSPEED = "maxspeed"

    const val IMPERIAL = "imperial"
    const val METRIC = "metric"

    const val EXCLUDE_TOLL = "toll"
    const val EXCLUDE_MOTORWAY = "motorway"
    const val EXCLUDE_FERRY = "ferry"
    const val EXCLUDE_UNPAVED = "unpaved"

    const val APPROACH_UNRESTRICTED = "unrestricted"
    const val APPROACH_CURB = "curb"

    /** Polyline precision for a `geometries` value. */
    @JvmStatic
    fun precision(geometries: String?): Int = if (geometries == GEOMETRY_POLYLINE6) 6 else 5
}

package com.mapstrix.navigation.base.trip.model

import com.mapstrix.api.directions.v5.models.BannerInstructions
import com.mapstrix.api.directions.v5.models.DirectionsRoute
import com.mapstrix.api.directions.v5.models.LegStep
import com.mapstrix.api.directions.v5.models.RouteLeg
import com.mapstrix.api.directions.v5.models.VoiceInstructions
import com.mapstrix.geojson.Point

// Progress along the active route. Names and meanings follow the Mapbox Navigation SDK v3
// (`RouteProgress`, `RouteLegProgress`, `RouteStepProgress`). Distances in metres, durations in seconds.

enum class RouteProgressState {
    /** A route is set but no location has been matched yet. */
    INITIALIZED,
    /** The user is on the route. */
    TRACKING,
    /** The user reached the final destination. */
    COMPLETE,
    /** The user left the route; a reroute is needed. */
    OFF_ROUTE,
    /** Location is too poor to be sure (for example, before the first good fix). */
    UNCERTAIN,
}

class RouteProgress internal constructor(
    val route: DirectionsRoute,
    /** The banner that should be on screen now. */
    val bannerInstructions: BannerInstructions?,
    /** The most recent voice instruction that was due. */
    val voiceInstructions: VoiceInstructions?,
    val currentState: RouteProgressState,
    val currentLegProgress: RouteLegProgress,
    val distanceRemaining: Double,
    val distanceTraveled: Double,
    val durationRemaining: Double,
    val fractionTraveled: Double,
    /** Waypoints still ahead, counting the final destination. */
    val remainingWaypoints: Int,
    /** Index into the whole route's decoded geometry of the segment the user is on. */
    val currentRouteGeometryIndex: Int,
    /** Mapbox's flag for a progress built from an old location. Always false: stale-location detection isn't implemented. */
    val stale: Boolean,
)

class RouteLegProgress internal constructor(
    val legIndex: Int,
    val routeLeg: RouteLeg,
    val distanceTraveled: Double,
    val distanceRemaining: Double,
    val durationRemaining: Double,
    val fractionTraveled: Double,
    val currentStepProgress: RouteStepProgress,
    val upcomingStep: LegStep?,
)

class RouteStepProgress internal constructor(
    val stepIndex: Int,
    val step: LegStep,
    val stepPoints: List<Point>,
    val distanceRemaining: Double,
    val distanceTraveled: Double,
    val fractionTraveled: Double,
    val durationRemaining: Double,
)

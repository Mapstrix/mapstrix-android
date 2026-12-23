package com.mapstrix.navigation.base.trip.model

import com.mapstrix.api.directions.v5.models.BannerInstructions
import com.mapstrix.api.directions.v5.models.DirectionsRoute
import com.mapstrix.api.directions.v5.models.Incident
import com.mapstrix.api.directions.v5.models.LegStep
import com.mapstrix.api.directions.v5.models.MaxSpeed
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

/** The next road closure on the route. */
class UpcomingRoadClosure internal constructor(
    val incident: Incident,
    /** Metres to where the closed stretch starts; 0 on the stretch itself. */
    val distance: Double,
)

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
    /** A road closure close ahead, from about a minute's drive away until it is passed. */
    val upcomingRoadClosure: UpcomingRoadClosure? = null,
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
    /**
     * The speed limit here. Null where it is not known and while off the route.
     * From map data, which can be out of date: signs always come first.
     */
    val currentSpeedLimit: MaxSpeed? = null,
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

package com.mapstrix.navigation.core

import com.mapstrix.api.directions.v5.models.BannerInstructions
import com.mapstrix.api.directions.v5.models.VoiceInstructions
import com.mapstrix.common.location.Location
import com.mapstrix.navigation.base.trip.model.RouteLegProgress
import com.mapstrix.navigation.base.trip.model.RouteProgress
import com.mapstrix.navigation.base.trip.model.UpcomingRoadClosure

// Observer interfaces, named after the Mapbox Navigation SDK v3. All callbacks arrive on the main thread.

fun interface RouteProgressObserver {
    fun onRouteProgressChanged(routeProgress: RouteProgress)
}

/** A location matched to the road network, like Mapbox's `LocationMatcherResult`. */
class LocationMatcherResult internal constructor(
    /** Snapped to the route while on it; otherwise the raw fix. */
    val enhancedLocation: Location,
    val keyPoints: List<Location>,
    /** True while off the active route (there is no free-drive road matching yet). */
    val isOffRoad: Boolean,
    /** Metres between the raw fix and the route; null without a route. */
    val distanceFromRoute: Double?,
)

interface LocationObserver {
    fun onNewRawLocation(rawLocation: Location)
    fun onNewLocationMatcherResult(locationMatcherResult: LocationMatcherResult)
}

fun interface OffRouteObserver {
    fun onOffRouteStateChanged(offRoute: Boolean)
}

interface ArrivalObserver {
    /** Reached an intermediate stop. */
    fun onWaypointArrival(routeProgress: RouteProgress)
    /** Started the next leg after a stop. */
    fun onNextRouteLegStart(routeLegProgress: RouteLegProgress)
    fun onFinalDestinationArrival(routeProgress: RouteProgress)
}

fun interface BannerInstructionsObserver {
    fun onNewBannerInstructions(bannerInstructions: BannerInstructions)
}

fun interface VoiceInstructionsObserver {
    fun onNewVoiceInstructions(voiceInstructions: VoiceInstructions)
}

/** A known road closure is close ahead on the route. Called once for each. */
fun interface RoadClosureObserver {
    fun onRoadClosureAhead(roadClosure: UpcomingRoadClosure)
}

/** The result of [MapstrixNavigation.requestDetour]. */
fun interface DetourCallback {
    /** False when there is no better way: the route stays as it is. */
    fun onResult(found: Boolean)
}

/** Why the routes changed, like Mapbox's `RoutesExtra`. */
object RoutesExtra {
    const val ROUTES_UPDATE_REASON_NEW = "ROUTES_UPDATE_REASON_NEW"
    const val ROUTES_UPDATE_REASON_REROUTE = "ROUTES_UPDATE_REASON_REROUTE"
    const val ROUTES_UPDATE_REASON_CLEAN_UP = "ROUTES_UPDATE_REASON_CLEAN_UP"
}

class RoutesUpdatedResult internal constructor(val navigationRoutes: List<NavigationRoute>, val reason: String)

fun interface RoutesObserver {
    fun onRoutesChanged(result: RoutesUpdatedResult)
}

enum class TripSessionState { STARTED, STOPPED }

fun interface TripSessionStateObserver {
    fun onSessionStateChanged(tripSessionState: TripSessionState)
}

/** The driver asked to end the trip somewhere other than the phone screen, for example in the car. */
fun interface EndNavigationObserver {
    /** Stop the trip and close the navigation screen. */
    fun onEndNavigationRequested()
}

fun interface VoiceMuteObserver {
    fun onVoiceMuteChanged(muted: Boolean)
}

/** Follows the one navigation instance as it comes and goes, like Mapbox's `MapboxNavigationObserver`. */
interface MapstrixNavigationObserver {
    fun onAttached(navigation: MapstrixNavigation)
    fun onDetached(navigation: MapstrixNavigation)
}

/** Reroute progress, like Mapbox's `RerouteState`. */
sealed class RerouteState {
    object Idle : RerouteState()
    object FetchingRoute : RerouteState()
    class RouteFetched(val routerOrigin: RouterOrigin) : RerouteState()
    class Failed(val message: String, val throwable: Throwable? = null) : RerouteState()
}

fun interface RerouteStateObserver {
    fun onRerouteStateChanged(rerouteState: RerouteState)
}

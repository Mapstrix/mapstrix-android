package com.mapstrix.navigation.core

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.mapstrix.api.directions.v5.DirectionsCallback
import com.mapstrix.api.directions.v5.MapstrixDirections
import com.mapstrix.api.directions.v5.models.DirectionsResponse
import com.mapstrix.api.directions.v5.models.RouteOptions
import com.mapstrix.common.MapstrixOptions
import com.mapstrix.common.location.Location
import com.mapstrix.navigation.base.trip.model.RouteProgress
import com.mapstrix.navigation.core.reroute.RouteOptionsUpdater
import com.mapstrix.navigation.core.trip.DeviceLocationSource
import com.mapstrix.navigation.core.trip.LocationSource
import com.mapstrix.navigation.core.trip.NavigationForegroundService
import com.mapstrix.navigation.core.trip.ReplayLocationSource
import com.mapstrix.navigation.core.trip.RouteTracker
import com.mapstrix.navigation.core.trip.TripMeter
import com.mapstrix.navigation.core.trip.TripNotification
import com.mapstrix.navigation.core.trip.TripReporter
import okhttp3.Call
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicLong

/**
 * The navigation session, like the Mapbox Navigation SDK's `MapboxNavigation`: fetch routes, start a trip
 * session, and observe progress, instructions, off-route and arrival. Create it with
 * [MapstrixNavigationProvider.create]. Use from the main thread; all callbacks arrive on it.
 */
class MapstrixNavigation internal constructor(val navigationOptions: NavigationOptions) {
    private val main = Handler(Looper.getMainLooper())
    private val requestIds = AtomicLong()
    private val calls = HashMap<Long, Call>()

    private var routes: List<NavigationRoute> = emptyList()
    private var tracker: RouteTracker? = null
    private var source: LocationSource? = null
    private var replay: ReplayLocationSource? = null
    private var tripState = TripSessionState.STOPPED
    private var lastProgress: RouteProgress? = null
    private var rerouteRequest: Long? = null
    private var lastRerouteAt = 0L
    private var lastLocation: Location? = null
    private var destroyed = false
    private var tripNotification: TripNotification? = null
    private val tripReporter = TripReporter { delay, action -> main.postDelayed(action, delay) }
    private val tripMeter = TripMeter(report = ::reportTrip)

    private val progressObservers = CopyOnWriteArraySet<RouteProgressObserver>()
    private val locationObservers = CopyOnWriteArraySet<LocationObserver>()
    private val offRouteObservers = CopyOnWriteArraySet<OffRouteObserver>()
    private val arrivalObservers = CopyOnWriteArraySet<ArrivalObserver>()
    private val bannerObservers = CopyOnWriteArraySet<BannerInstructionsObserver>()
    private val voiceObservers = CopyOnWriteArraySet<VoiceInstructionsObserver>()
    private val routesObservers = CopyOnWriteArraySet<RoutesObserver>()
    private val tripObservers = CopyOnWriteArraySet<TripSessionStateObserver>()
    private val rerouteObservers = CopyOnWriteArraySet<RerouteStateObserver>()
    private val endObservers = CopyOnWriteArraySet<EndNavigationObserver>()
    private val muteObservers = CopyOnWriteArraySet<VoiceMuteObserver>()
    private val closureObservers = CopyOnWriteArraySet<RoadClosureObserver>()

    /** Turn automatic rerouting on or off at runtime. */
    var isRerouteEnabled: Boolean = navigationOptions.rerouteEnabled

    /** Voice guidance is silenced. Shared by every screen showing the trip: whoever speaks observes it. */
    var isVoiceMuted: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            muteObservers.forEach { it.onVoiceMuteChanged(value) }
        }

    // Routes

    /** Fetch routes from the Mapstrix Directions API. Returns an id for [cancelRouteRequest]. */
    fun requestRoutes(routeOptions: RouteOptions, callback: NavigationRouterCallback): Long {
        val id = requestIds.incrementAndGet()
        val builder = MapstrixDirections.builder().routeOptions(routeOptions)
        navigationOptions.accessToken?.let(builder::accessToken)
        val directions = try {
            builder.build()
        } catch (e: IllegalStateException) {
            main.post { callback.onFailure(listOf(RouterFailure(e.message ?: "not configured", throwable = e)), routeOptions) }
            return id
        }
        calls[id] = directions.enqueueCall(object : DirectionsCallback {
            override fun onResponse(response: DirectionsResponse) = main.post { deliver(id, response, routeOptions, callback) }.let { }
            override fun onFailure(throwable: Throwable) = main.post {
                val canceled = calls.remove(id)?.isCanceled() == true
                if (canceled) callback.onCanceled(routeOptions, RouterOrigin.ONLINE)
                else callback.onFailure(listOf(RouterFailure(throwable.message ?: "request failed", throwable = throwable)), routeOptions)
            }.let { }
        })
        return id
    }

    private fun deliver(id: Long, response: DirectionsResponse, options: RouteOptions, callback: NavigationRouterCallback) {
        calls.remove(id)
        if (response.code() != "Ok" || response.routes().isEmpty()) {
            callback.onFailure(listOf(RouterFailure(response.message() ?: "No route found", response.code())), options)
        } else {
            callback.onRoutesReady(NavigationRoute.create(response, options, RouterOrigin.ONLINE), RouterOrigin.ONLINE)
        }
    }

    fun cancelRouteRequest(requestId: Long) {
        calls[requestId]?.cancel()
    }

    /** Make [routes] active, primary first. An empty list ends guidance (free drive). */
    @JvmOverloads
    fun setNavigationRoutes(routes: List<NavigationRoute>, initialLegIndex: Int = 0) =
        applyRoutes(routes, initialLegIndex, if (routes.isEmpty()) RoutesExtra.ROUTES_UPDATE_REASON_CLEAN_UP else RoutesExtra.ROUTES_UPDATE_REASON_NEW)

    fun getNavigationRoutes(): List<NavigationRoute> = routes

    private fun applyRoutes(newRoutes: List<NavigationRoute>, legIndex: Int, reason: String) {
        routes = newRoutes
        tracker = newRoutes.firstOrNull()?.let { RouteTracker(it.directionsRoute, navigationOptions.trackerOptions, legIndex) }
        lastProgress = tracker?.initialProgress()
        if (reason != RoutesExtra.ROUTES_UPDATE_REASON_REROUTE) tripMeter.onRoutesSet(newRoutes.firstOrNull()?.routeOptions?.coordinatesList()?.last())
        if (reason == RoutesExtra.ROUTES_UPDATE_REASON_NEW) newRoutes.firstOrNull()?.let { replay?.play(it.directionsRoute) }
        val result = RoutesUpdatedResult(newRoutes, reason)
        routesObservers.forEach { it.onRoutesChanged(result) }
        lastProgress?.let { p -> progressObservers.forEach { it.onRouteProgressChanged(p) } }
    }

    /** Skip to the next leg (for example, the user chose to skip a stop). False on the last leg. */
    fun navigateNextRouteLeg(): Boolean {
        val t = tracker ?: return false
        if (t.legIndex + 1 >= t.route.legs().size) return false
        t.navigateToLeg(t.legIndex + 1)
        return true
    }

    // Trip session

    /**
     * Follow the device's GPS. Needs ACCESS_FINE_LOCATION; throws SecurityException without it.
     * With [withForegroundService] (the default, as in Mapbox's SDK) a location foreground service with an ongoing
     * notification keeps guidance running while the app is in the background or the screen is off. Call it while
     * the app is in the foreground: Android 12+ refuses to start the service from the background.
     */
    @JvmOverloads
    fun startTripSession(withForegroundService: Boolean = true) {
        startSource(DeviceLocationSource(navigationOptions.applicationContext, navigationOptions.locationIntervalMillis), withForegroundService)
    }

    /** Drive the active route with simulated locations (like Mapbox's replay trip session). */
    @JvmOverloads
    fun startReplayTripSession(speedFactor: Double = 1.0, withForegroundService: Boolean = true) {
        val r = ReplayLocationSource(speedFactor)
        replay = r
        routes.firstOrNull()?.let { r.play(it.directionsRoute) }
        startSource(r, withForegroundService)
    }

    private fun startSource(newSource: LocationSource, withForegroundService: Boolean) {
        check(!destroyed) { "MapstrixNavigation was destroyed" }
        source?.stop()
        if (newSource !is ReplayLocationSource) replay = null
        source = newSource
        try {
            newSource.start(::onLocation)
        } catch (e: SecurityException) {
            source = null
            throw e
        }
        setTripState(TripSessionState.STARTED)
        setForegroundService(withForegroundService)
    }

    private fun reportTrip(tripId: String) {
        val token = navigationOptions.accessToken ?: MapstrixOptions.accessToken ?: return
        tripReporter.report(routes.first().routeOptions.baseUrl(), token, tripId)
    }

    fun stopTripSession() {
        tripMeter.onStopped()
        source?.stop()
        source = null
        replay = null
        setForegroundService(false)
        setTripState(TripSessionState.STOPPED)
    }

    /**
     * End the trip on every screen. A `NavigationView` showing it closes as if the driver had tapped its end button;
     * with no screen to ask, the session just stops.
     */
    fun endNavigation() {
        if (endObservers.isNotEmpty()) return endObservers.forEach { it.onEndNavigationRequested() }
        stopTripSession()
        setNavigationRoutes(emptyList())
    }

    private fun setForegroundService(on: Boolean) {
        val context = navigationOptions.applicationContext
        if (on) {
            if (tripNotification != null) return
            val n = TripNotification(context, navigationOptions.distanceUnit)
            tripNotification = n
            lastProgress?.let(n::update)
            NavigationForegroundService.start(context)
        } else if (tripNotification != null) {
            tripNotification = null
            NavigationForegroundService.stop(context)
        }
    }

    fun getTripSessionState(): TripSessionState = tripState

    private fun setTripState(state: TripSessionState) {
        if (state == tripState) return
        tripState = state
        tripObservers.forEach { it.onSessionStateChanged(state) }
    }

    /** Stop everything and drop observers. The instance can't be used afterwards. */
    fun onDestroy() {
        stopTripSession()
        calls.values.forEach(Call::cancel)
        calls.clear()
        listOf(progressObservers, locationObservers, offRouteObservers, arrivalObservers, bannerObservers,
            voiceObservers, routesObservers, tripObservers, rerouteObservers, endObservers, muteObservers, closureObservers).forEach { it.clear() }
        destroyed = true
    }

    // Location pipeline

    private fun onLocation(raw: Location) {
        lastLocation = raw
        locationObservers.forEach { it.onNewRawLocation(raw) }
        val t = tracker
        if (t == null) {
            val r = LocationMatcherResult(raw, emptyList(), false, null)
            locationObservers.forEach { it.onNewLocationMatcherResult(r) }
            return
        }
        if (replay == null) tripMeter.onGuiding()
        val legBefore = t.legIndex
        val u = t.update(raw)
        val p = u.routeProgress
        lastProgress = p
        val matched = LocationMatcherResult(u.enhancedLocation, emptyList(), u.isOffRoute, u.distanceFromRoute)
        locationObservers.forEach { it.onNewLocationMatcherResult(matched) }
        progressObservers.forEach { it.onRouteProgressChanged(p) }
        tripNotification?.update(p)
        u.newBannerInstructions?.let { b -> bannerObservers.forEach { it.onNewBannerInstructions(b) } }
        u.newVoiceInstructions?.let { v -> voiceObservers.forEach { it.onNewVoiceInstructions(v) } }
        u.newRoadClosure?.let { c -> closureObservers.forEach { it.onRoadClosureAhead(c) } }
        if (u.offRouteChanged) offRouteObservers.forEach { it.onOffRouteStateChanged(u.isOffRoute) }
        if (u.arrivedAtWaypointLegIndex != null) {
            arrivalObservers.forEach { it.onWaypointArrival(p) }
            if (t.legIndex != legBefore) arrivalObservers.forEach { it.onNextRouteLegStart(p.currentLegProgress) }
        }
        if (u.arrivedAtFinalDestination) tripMeter.onArrived()
        if (u.arrivedAtFinalDestination) arrivalObservers.forEach { it.onFinalDestinationArrival(p) }
        if (u.isOffRoute && isRerouteEnabled) reroute(p, raw)
    }

    private fun reroute(progress: RouteProgress, location: Location) {
        if (rerouteRequest != null) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastRerouteAt < REROUTE_MIN_INTERVAL_MS) return
        val primary = routes.firstOrNull() ?: return
        lastRerouteAt = now
        val options = try {
            RouteOptionsUpdater.update(primary.routeOptions, progress, location).toBuilder().tripId(tripMeter.tripId).build()
        } catch (e: IllegalArgumentException) {
            setRerouteState(RerouteState.Failed(e.message ?: "cannot build reroute", e))
            return
        }
        setRerouteState(RerouteState.FetchingRoute)
        rerouteRequest = requestRoutes(options, object : NavigationRouterCallback {
            override fun onRoutesReady(routes: List<NavigationRoute>, routerOrigin: RouterOrigin) {
                rerouteRequest = null
                setRerouteState(RerouteState.RouteFetched(routerOrigin))
                applyRoutes(routes, 0, RoutesExtra.ROUTES_UPDATE_REASON_REROUTE)
                setRerouteState(RerouteState.Idle)
            }

            override fun onFailure(reasons: List<RouterFailure>, routeOptions: RouteOptions) {
                rerouteRequest = null
                setRerouteState(RerouteState.Failed(reasons.firstOrNull()?.message ?: "reroute failed", reasons.firstOrNull()?.throwable))
            }

            override fun onCanceled(routeOptions: RouteOptions, routerOrigin: RouterOrigin) {
                rerouteRequest = null
                setRerouteState(RerouteState.Idle)
            }
        })
    }

    /**
     * Look for a way round the known road closures ahead, and take it if it meets fewer of them. Later reroutes avoid
     * closures too. Call it on the main thread, where [callback] answers.
     */
    @JvmOverloads
    fun requestDetour(callback: DetourCallback? = null) {
        val t = tracker
        val primary = routes.firstOrNull()
        val here = lastLocation
        val progress = lastProgress
        if (tripState != TripSessionState.STARTED || rerouteRequest != null || t == null || primary == null || here == null || progress == null || t.closuresLeft == 0) {
            callback?.onResult(false)
            return
        }
        val options = try {
            RouteOptionsUpdater.update(primary.routeOptions, progress, here).toBuilder().alternatives(false).avoidRoadClosures(true).tripId(tripMeter.tripId).build()
        } catch (e: IllegalArgumentException) {
            callback?.onResult(false)
            return
        }
        rerouteRequest = requestRoutes(options, object : NavigationRouterCallback {
            override fun onRoutesReady(routes: List<NavigationRoute>, routerOrigin: RouterOrigin) {
                rerouteRequest = null
                val met = routes.first().directionsRoute.legs().sumOf { leg -> leg.incidents().orEmpty().count { it.closed() == true } }
                if (tracker !== t || tripState != TripSessionState.STARTED || met >= t.closuresLeft) { callback?.onResult(false); return }
                applyRoutes(routes, 0, RoutesExtra.ROUTES_UPDATE_REASON_REROUTE)
                replay?.play(routes.first().directionsRoute)
                callback?.onResult(true)
            }

            override fun onFailure(reasons: List<RouterFailure>, routeOptions: RouteOptions) {
                rerouteRequest = null
                callback?.onResult(false)
            }

            override fun onCanceled(routeOptions: RouteOptions, routerOrigin: RouterOrigin) {
                rerouteRequest = null
                callback?.onResult(false)
            }
        })
    }

    private fun setRerouteState(state: RerouteState) = rerouteObservers.forEach { it.onRerouteStateChanged(state) }

    // Observers

    fun registerRouteProgressObserver(o: RouteProgressObserver) { progressObservers += o; lastProgress?.let(o::onRouteProgressChanged) }
    fun unregisterRouteProgressObserver(o: RouteProgressObserver) { progressObservers -= o }
    fun registerLocationObserver(o: LocationObserver) { locationObservers += o }
    fun unregisterLocationObserver(o: LocationObserver) { locationObservers -= o }
    fun registerOffRouteObserver(o: OffRouteObserver) { offRouteObservers += o }
    fun unregisterOffRouteObserver(o: OffRouteObserver) { offRouteObservers -= o }
    fun registerArrivalObserver(o: ArrivalObserver) { arrivalObservers += o }
    fun unregisterArrivalObserver(o: ArrivalObserver) { arrivalObservers -= o }
    fun registerBannerInstructionsObserver(o: BannerInstructionsObserver) { bannerObservers += o; lastProgress?.bannerInstructions?.let(o::onNewBannerInstructions) }
    fun unregisterBannerInstructionsObserver(o: BannerInstructionsObserver) { bannerObservers -= o }
    fun registerVoiceInstructionsObserver(o: VoiceInstructionsObserver) { voiceObservers += o }
    fun unregisterVoiceInstructionsObserver(o: VoiceInstructionsObserver) { voiceObservers -= o }
    fun registerRoadClosureObserver(o: RoadClosureObserver) { closureObservers += o }
    fun unregisterRoadClosureObserver(o: RoadClosureObserver) { closureObservers -= o }
    fun registerRoutesObserver(o: RoutesObserver) { routesObservers += o; if (routes.isNotEmpty()) o.onRoutesChanged(RoutesUpdatedResult(routes, RoutesExtra.ROUTES_UPDATE_REASON_NEW)) }
    fun unregisterRoutesObserver(o: RoutesObserver) { routesObservers -= o }
    fun registerTripSessionStateObserver(o: TripSessionStateObserver) { tripObservers += o; o.onSessionStateChanged(tripState) }
    fun unregisterTripSessionStateObserver(o: TripSessionStateObserver) { tripObservers -= o }
    fun registerRerouteStateObserver(o: RerouteStateObserver) { rerouteObservers += o }
    fun unregisterRerouteStateObserver(o: RerouteStateObserver) { rerouteObservers -= o }
    fun registerEndNavigationObserver(o: EndNavigationObserver) { endObservers += o }
    fun unregisterEndNavigationObserver(o: EndNavigationObserver) { endObservers -= o }
    fun registerVoiceMuteObserver(o: VoiceMuteObserver) { muteObservers += o; o.onVoiceMuteChanged(isVoiceMuted) }
    fun unregisterVoiceMuteObserver(o: VoiceMuteObserver) { muteObservers -= o }

    private companion object {
        const val REROUTE_MIN_INTERVAL_MS = 3_000L
    }
}

/** Creates the single navigation instance, like Mapbox's `MapboxNavigationProvider`. Use from the main thread. */
object MapstrixNavigationProvider {
    private var instance: MapstrixNavigation? = null
    private val observers = CopyOnWriteArraySet<MapstrixNavigationObserver>()

    @JvmStatic
    fun create(options: NavigationOptions): MapstrixNavigation {
        destroy()
        return MapstrixNavigation(options).also { n ->
            instance = n
            observers.forEach { it.onAttached(n) }
        }
    }

    @JvmStatic
    fun retrieve(): MapstrixNavigation = instance ?: error("call MapstrixNavigationProvider.create first")

    @JvmStatic
    fun isCreated(): Boolean = instance != null

    @JvmStatic
    fun destroy() {
        val old = instance ?: return
        instance = null
        observers.forEach { it.onDetached(old) }
        old.onDestroy()
    }

    /** Destroy [navigation] unless another one has replaced it: a screen that closes must not end a newer trip. */
    internal fun destroy(navigation: MapstrixNavigation) {
        if (instance === navigation) destroy() else navigation.onDestroy()
    }

    /** Called with the current instance right away, if there is one. */
    @JvmStatic
    fun registerObserver(observer: MapstrixNavigationObserver) {
        observers += observer
        instance?.let(observer::onAttached)
    }

    @JvmStatic
    fun unregisterObserver(observer: MapstrixNavigationObserver) { observers -= observer }
}

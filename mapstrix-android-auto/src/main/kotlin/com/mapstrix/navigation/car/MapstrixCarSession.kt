package com.mapstrix.navigation.car

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import androidx.car.app.AppManager
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.ScreenManager
import androidx.car.app.Session
import androidx.car.app.navigation.NavigationManager
import androidx.car.app.navigation.NavigationManagerCallback
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.mapstrix.api.directions.v5.DirectionsCriteria
import com.mapstrix.api.directions.v5.models.RouteOptions
import com.mapstrix.common.Mapstrix
import com.mapstrix.common.MapstrixOptions
import com.mapstrix.common.location.Location
import com.mapstrix.navigation.core.CarRoute
import com.mapstrix.navigation.core.CarRoutes
import com.mapstrix.navigation.core.MapstrixNavigation
import com.mapstrix.navigation.core.MapstrixNavigationObserver
import com.mapstrix.navigation.core.MapstrixNavigationProvider
import com.mapstrix.navigation.core.NavigationOptions
import com.mapstrix.navigation.core.NavigationRoute
import com.mapstrix.navigation.core.NavigationRouterCallback
import com.mapstrix.navigation.core.RouterFailure
import com.mapstrix.navigation.core.RouterOrigin
import com.mapstrix.navigation.core.TripSessionState
import com.mapstrix.navigation.core.TripSessionStateObserver
import com.mapstrix.navigation.core.VoiceInstructionsObserver
import com.mapstrix.navigation.core.VoiceMuteObserver
import com.mapstrix.navigation.core.trip.DeviceLocationSource
import com.mapstrix.navigation.ui.NavigationWaypoint
import com.mapstrix.navigation.ui.navigationRouteOptions
import com.mapstrix.navigation.ui.voice.VoiceInstructionsPlayer
import com.mapstrix.geojson.Point
import okhttp3.Call
import kotlin.concurrent.thread

/** One connection to a car. Shows whichever trip is running, and starts trips itself when the driver picks one in the car. */
open class MapstrixCarSession : Session() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var map: CarMap
    private var screen: CarNavigationScreen? = null
    private var idleLocation: DeviceLocationSource? = null
    private var lastLocation: Location? = null
    private var pending: Call? = null
    private var ownVoice: VoiceInstructionsPlayer? = null
    /** Set when Google's reviewers (or a tester) ask for simulated drives. */
    private var simulates = false

    /** Built into the app; empty until read. */
    private var suggested: List<CarRoute> = emptyList()

    internal var trip: CarTrip? = null
        private set
    internal var busy: String? = null
        private set

    private val tripObserver = TripSessionStateObserver { state -> navigation?.let { if (state == TripSessionState.STARTED) follow(it) else unfollow() } }
    private var navigation: MapstrixNavigation? = null
    private val navigationObserver = object : MapstrixNavigationObserver {
        override fun onAttached(navigation: MapstrixNavigation) {
            this@MapstrixCarSession.navigation = navigation
            navigation.registerTripSessionStateObserver(tripObserver)
        }

        override fun onDetached(navigation: MapstrixNavigation) {
            unfollow()
            this@MapstrixCarSession.navigation = null
        }
    }
    private val routesObserver = CarRoutes.Observer { screen?.invalidate() }

    override fun onCreateScreen(intent: Intent): Screen {
        configureFromResources()
        map = CarMap(carContext) { screen?.invalidate() }
        carContext.getCarService(AppManager::class.java).setSurfaceCallback(map)
        carContext.getCarService(NavigationManager::class.java).setNavigationManagerCallback(object : NavigationManagerCallback {
            // Another navigation app has started guiding.
            override fun onStopNavigation() = endNavigation()
            override fun onAutoDriveEnabled() {
                simulates = true
                navigation?.takeIf { trip != null }?.startReplayTripSession()
            }
        })
        val home = CarNavigationScreen(carContext, this, map)
        screen = home
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) = disconnect()
        })
        CarRoutes.registerObserver(routesObserver)
        MapstrixNavigationProvider.registerObserver(navigationObserver)
        locateWhileIdle()
        loadSuggested()
        handle(intent)
        return home
    }

    override fun onNewIntent(intent: Intent) = handle(intent)

    override fun onCarConfigurationChanged(newConfiguration: Configuration) = map.updateDarkMode()

    private fun loadSuggested() {
        val context = carContext.applicationContext
        thread(name = "mapstrix-car-routes") {
            val found = CarRoutes.suggested(context)
            if (found.isNotEmpty()) main.post { suggested = found; refreshTop() }
        }
    }

    internal fun routes(): List<CarRoute> = CarRouteList.of(CarRoutes.get(carContext), suggested, lastLocation?.toPoint())

    internal fun hasRoutes() = suggested.isNotEmpty() || CarRoutes.get(carContext).isNotEmpty()

    /** Open the list. Asks for the position first, which puts the routes nearby at the top; the list opens either way. */
    internal fun browseRoutes() {
        fun open() = carContext.getCarService(ScreenManager::class.java).push(CarRoutesScreen(carContext, this))
        if (hasLocation()) open() else requestLocation { granted ->
            if (granted) locateWhileIdle()
            open()
        }
    }

    /** Redraw whichever screen is showing: the map or the list. Posted, as a known position arrives before the first screen is up. */
    private fun refreshTop() {
        main.post {
            val screens = carContext.getCarService(ScreenManager::class.java)
            if (screens.stackSize > 0) screens.top.invalidate()
        }
    }

    /** The car may start the app before anything on the phone has set the token. */
    private fun configureFromResources() {
        if (!MapstrixOptions.accessToken.isNullOrBlank()) return
        fun string(name: String): String? {
            val id = carContext.resources.getIdentifier(name, "string", carContext.packageName)
            return if (id == 0) null else carContext.getString(id).takeIf { it.isNotBlank() }
        }
        val token = string("mapstrix_access_token") ?: error("No Mapstrix access token: call Mapstrix.configure in Application.onCreate or add the string resource mapstrix_access_token.")
        Mapstrix.configure(token, string("mapstrix_base_url") ?: MapstrixOptions.DEFAULT_BASE_URL)
    }

    private fun disconnect() {
        pending?.cancel()
        CarRoutes.unregisterObserver(routesObserver)
        MapstrixNavigationProvider.unregisterObserver(navigationObserver)
        idleLocation?.stop()
        idleLocation = null
        navigation?.unregisterTripSessionStateObserver(tripObserver)
        val startedHere = ownVoice != null
        val n = navigation
        trip?.close()
        trip = null
        navigation = null
        // The phone carries on with its trip. One that only the car was showing has nobody left to follow it.
        if (startedHere) { closeOwnVoice(); n?.endNavigation() }
        map.release()
        carContext.getCarService(NavigationManager::class.java).clearNavigationManagerCallback()
    }

    // Following the session

    private fun follow(n: MapstrixNavigation) {
        val profile = n.getNavigationRoutes().firstOrNull()?.routeOptions?.profile() ?: return
        if (!profile.contains("driving") || trip?.navigation === n) return
        trip?.close()
        idleLocation?.stop()
        idleLocation = null
        busy = null
        carContext.getCarService(ScreenManager::class.java).popToRoot()
        trip = CarTrip(carContext, n, map) { screen?.invalidate() }.also { it.begin() }
        screen?.invalidate()
    }

    private fun unfollow() {
        val ended = trip ?: return
        trip = null
        ended.close()
        closeOwnVoice()
        locateWhileIdle()
        screen?.invalidate()
    }

    fun endNavigation() { trip?.navigation?.endNavigation() }

    private fun closeOwnVoice() { ownVoice?.shutdown(); ownVoice = null }

    private fun hasLocation() = carContext.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun locateWhileIdle() {
        if (idleLocation != null || trip != null || !hasLocation()) return
        idleLocation = DeviceLocationSource(carContext, 1_000).also {
            it.start { location ->
                val first = lastLocation == null
                lastLocation = location
                map.onLocation(location)
                if (first) refreshTop() // The list can now go nearest first.
            }
        }
    }

    // Starting trips in the car

    private fun handle(intent: Intent) {
        if (intent.action != CarContext.ACTION_NAVIGATE) return
        val request = NavigationRequest.parse(intent.dataString) ?: return fail("Couldn't read that destination")
        withLocation { here ->
            if (request.point != null) return@withLocation start(here.toPoint(), NavigationWaypoint(request.point, request.query), emptyList())
            working("Searching")
            pending = PlaceSearch.find(request.query!!, here) { found ->
                main.post { if (found == null) fail("Couldn't find ${request.query}") else start(here.toPoint(), NavigationWaypoint(found.first, found.second), emptyList()) }
            }
        }
    }

    internal fun start(route: CarRoute) = withLocation { here ->
        val destination = route.destination.copy(name = route.destination.name ?: route.title)
        start(here.toPoint(), destination, route.waypoints) {
            val from = CarRouteList.previewStart(route, here.toPoint()) ?: return@start fail("Couldn't find a route")
            start(from, destination, route.waypoints.drop(1), preview = true)
        }
    }

    private fun requestLocation(done: (Boolean) -> Unit) =
        carContext.requestPermissions(listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) { granted, _ ->
            done(Manifest.permission.ACCESS_FINE_LOCATION in granted)
        }

    private fun withLocation(then: (Location) -> Unit) {
        if (!hasLocation()) {
            requestLocation { granted ->
                if (granted) { locateWhileIdle(); withLocation(then) } else fail("Navigation needs access to your location")
            }
            return
        }
        lastLocation?.let(then) ?: run {
            working("Finding your position")
            awaitLocation(System.currentTimeMillis() + LOCATION_TIMEOUT_MS, then)
        }
    }

    private fun awaitLocation(until: Long, then: (Location) -> Unit) {
        main.postDelayed({
            val here = lastLocation
            when {
                screen == null || busy == null -> Unit
                here != null -> then(here)
                System.currentTimeMillis() > until -> fail("Couldn't find your position")
                else -> awaitLocation(until, then)
            }
        }, 300)
    }

    private fun start(
        from: Point,
        destination: NavigationWaypoint,
        waypoints: List<NavigationWaypoint>,
        preview: Boolean = false,
        onNoRoute: () -> Unit = { fail("Couldn't find a route") },
    ) {
        working("Finding route")
        // Whatever the phone was showing closes; the trip continues in the car.
        navigation?.endNavigation()
        val options = navigationRouteOptions(from, destination, waypoints, DirectionsCriteria.PROFILE_DRIVING_TRAFFIC)
        val n = MapstrixNavigationProvider.create(NavigationOptions.Builder(carContext).build())
        n.requestRoutes(options, object : NavigationRouterCallback {
            override fun onRoutesReady(routes: List<NavigationRoute>, routerOrigin: RouterOrigin) {
                if (screen == null) return
                busy = null
                if (preview) CarToast.makeText(carContext, "You're too far away to drive this route. Showing a preview.", CarToast.LENGTH_LONG).show()
                val voice = VoiceInstructionsPlayer(carContext, routes.first().directionsRoute.voiceLanguage() ?: "en-GB")
                ownVoice = voice
                n.registerVoiceInstructionsObserver(VoiceInstructionsObserver(voice::play))
                n.registerRoadClosureObserver { voice.playRoadClosure() }
                n.registerVoiceMuteObserver(VoiceMuteObserver { voice.isMuted = it })
                n.setNavigationRoutes(routes)
                try {
                    if (simulates || preview) n.startReplayTripSession() else n.startTripSession()
                } catch (_: SecurityException) {
                    closeOwnVoice()
                    fail("Navigation needs access to your location")
                }
            }

            override fun onFailure(reasons: List<RouterFailure>, routeOptions: RouteOptions) { if (screen != null) onNoRoute() }
        })
    }

    private fun working(message: String) {
        busy = message
        carContext.getCarService(ScreenManager::class.java).popToRoot()
        screen?.invalidate()
    }

    private fun fail(message: String) {
        busy = null
        if (screen != null) CarToast.makeText(carContext, message, CarToast.LENGTH_LONG).show()
        screen?.invalidate()
    }

    private companion object {
        const val LOCATION_TIMEOUT_MS = 15_000L
    }
}

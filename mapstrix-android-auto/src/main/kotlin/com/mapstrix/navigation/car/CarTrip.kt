package com.mapstrix.navigation.car

import android.app.Notification
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import androidx.car.app.CarContext
import androidx.car.app.model.Distance
import androidx.car.app.navigation.NavigationManager
import androidx.car.app.navigation.model.Destination
import androidx.car.app.navigation.model.Step
import androidx.car.app.navigation.model.TravelEstimate
import androidx.car.app.navigation.model.Trip
import androidx.car.app.notification.CarAppExtender
import androidx.car.app.notification.CarPendingIntent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.mapstrix.common.location.Location
import com.mapstrix.navigation.base.trip.model.RouteLegProgress
import com.mapstrix.navigation.base.trip.model.RouteProgress
import com.mapstrix.navigation.core.ArrivalObserver
import com.mapstrix.navigation.core.LocationMatcherResult
import com.mapstrix.navigation.core.LocationObserver
import com.mapstrix.navigation.core.MapstrixNavigation
import com.mapstrix.navigation.core.RerouteState
import com.mapstrix.navigation.core.RerouteStateObserver
import com.mapstrix.navigation.core.RouteProgressObserver
import com.mapstrix.navigation.core.RoutesObserver
import com.mapstrix.navigation.core.VoiceMuteObserver
import com.mapstrix.navigation.core.trip.TripNotificationExtender
import com.mapstrix.navigation.ui.formatter.DistanceFormatter
import com.mapstrix.navigation.ui.maneuver.ManeuverIconView

/** One trip on the car screen, its dashboard and its notifications. Only observes the session, which the phone may share. */
internal class CarTrip(
    private val carContext: CarContext,
    val navigation: MapstrixNavigation,
    private val map: CarMap,
    private val onChange: () -> Unit,
) {
    var current: Step? = null; private set
    var next: Step? = null; private set
    var stepDistance: Distance? = null; private set
    var estimate: TravelEstimate? = null; private set
    var rerouting = false; private set
    var arrived = false; private set
    /** The destination's name, if it has one. */
    val destinationName: String? get() = navigation.getNavigationRoutes().firstOrNull()?.routeOptions?.waypointNamesList()?.lastOrNull()?.takeIf { it.isNotBlank() }

    private val units: String = navigation.navigationOptions.distanceUnit
    private val manager = carContext.getCarService(NavigationManager::class.java)
    private var open = true
    private var shownBanner: Any? = null
    private var shownText: List<Any?> = emptyList()

    private val routesObserver = RoutesObserver { result ->
        shownBanner = null
        map.setRoutes(result.navigationRoutes)
    }
    private val progressObserver = RouteProgressObserver(::show)
    private val locationObserver = object : LocationObserver {
        override fun onNewRawLocation(rawLocation: Location) {}
        override fun onNewLocationMatcherResult(locationMatcherResult: LocationMatcherResult) = map.onLocation(locationMatcherResult.enhancedLocation)
    }
    private val rerouteObserver = RerouteStateObserver { state ->
        val now = state is RerouteState.FetchingRoute
        if (now != rerouting) { rerouting = now; onChange() }
    }
    private val arrivalObserver = object : ArrivalObserver {
        override fun onWaypointArrival(routeProgress: RouteProgress) {}
        override fun onNextRouteLegStart(routeLegProgress: RouteLegProgress) {}
        override fun onFinalDestinationArrival(routeProgress: RouteProgress) {
            arrived = true
            // Nothing left to say on the dashboard; the driver closes the message.
            leaveDashboard()
            onChange()
        }
    }
    private val muteObserver = VoiceMuteObserver { onChange() }

    fun begin() {
        manager.navigationStarted()
        TripNotificationExtender.extender = TripNotificationExtender.Extender(::extendNotification)
        navigation.registerRoutesObserver(routesObserver)
        navigation.registerArrivalObserver(arrivalObserver)
        navigation.registerRouteProgressObserver(progressObserver)
        navigation.registerLocationObserver(locationObserver)
        navigation.registerRerouteStateObserver(rerouteObserver)
        navigation.registerVoiceMuteObserver(muteObserver)
        map.recenter()
    }

    fun close() {
        if (!open) return
        open = false
        navigation.unregisterRoutesObserver(routesObserver)
        navigation.unregisterArrivalObserver(arrivalObserver)
        navigation.unregisterRouteProgressObserver(progressObserver)
        navigation.unregisterLocationObserver(locationObserver)
        navigation.unregisterRerouteStateObserver(rerouteObserver)
        navigation.unregisterVoiceMuteObserver(muteObserver)
        leaveDashboard()
        map.setRoutes(emptyList())
    }

    private var onDashboard = true
    private fun leaveDashboard() {
        if (!onDashboard) return
        onDashboard = false
        TripNotificationExtender.extender = null
        manager.navigationEnded()
    }

    private fun show(p: RouteProgress) {
        map.onProgress(p)
        if (arrived) return
        val step = p.currentLegProgress.currentStepProgress
        val banner = p.bannerInstructions?.primary()
        val redraw = banner !== shownBanner
        if (redraw) {
            shownBanner = banner
            // The banner is for the manoeuvre at the end of this step, so its roundabout exit is on the next one.
            current = banner?.let { CarInstructions.step(carContext, it, p.currentLegProgress.upcomingStep?.maneuver()?.exit()) }
            next = CarInstructions.thenBanner(p)?.let { CarInstructions.step(carContext, it, null) }
        }
        stepDistance = CarInstructions.distance(step.distanceRemaining, units)
        estimate = CarInstructions.estimate(p.distanceRemaining, p.durationRemaining, units)
        // Cars limit how often a screen may change; most fixes change nothing the driver can read.
        val text = listOf(
            DistanceFormatter.format(step.distanceRemaining, units), DistanceFormatter.format(p.distanceRemaining, units),
            (p.durationRemaining / 60).toInt(), (System.currentTimeMillis() + p.durationRemaining * 1000).toLong() / 60_000,
        )
        if (!redraw && text == shownText) return
        shownText = text
        updateDashboard(p, step.distanceRemaining, step.durationRemaining)
        onChange()
    }

    private fun updateDashboard(p: RouteProgress, meters: Double, seconds: Double) {
        val estimate = estimate ?: return
        if (!onDashboard) return
        val trip = Trip.Builder()
        current?.let { trip.addStep(it, CarInstructions.estimate(meters, seconds, units)) }
        trip.addDestination(Destination.Builder().setName(destinationName ?: "Destination").build(), estimate)
        p.currentLegProgress.currentStepProgress.step.name()?.takeIf { it.isNotBlank() }?.let { trip.setCurrentRoad(it) }
        manager.updateTrip(trip.build())
    }

    /** Shows the next turn when the driver has another car app open. */
    private fun extendNotification(builder: Notification.Builder, p: RouteProgress) {
        val banner = p.bannerInstructions?.primary() ?: return
        val open = CarPendingIntent.getCarApp(carContext, 0, Intent(Intent.ACTION_VIEW).setComponent(ComponentName(carContext, MapstrixCarAppService::class.java)), PendingIntent.FLAG_UPDATE_CURRENT)
        val distance = DistanceFormatter.format(p.currentLegProgress.currentStepProgress.distanceRemaining, units)
        val car = CarAppExtender.Builder()
            .setContentTitle(distance.toString())
            .setContentText(banner.text())
            .setLargeIcon(ManeuverIconView(carContext).apply { setManeuver(banner) }.toBitmap(128))
            .setContentIntent(open)
            .setImportance(NotificationManagerCompat.IMPORTANCE_LOW)
            .build()
        // The extender only speaks NotificationCompat; what it adds is plain extras.
        builder.addExtras(NotificationCompat.Builder(carContext, "mapstrix_navigation").extend(car).extras)
    }
}

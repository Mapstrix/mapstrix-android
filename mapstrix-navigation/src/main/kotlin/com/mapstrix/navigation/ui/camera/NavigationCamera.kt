package com.mapstrix.navigation.ui.camera

import com.mapstrix.common.location.Location
import com.mapstrix.geojson.Point
import com.mapstrix.maps.CameraOptions
import com.mapstrix.maps.EdgeInsets
import com.mapstrix.maps.MapAnimationOptions
import com.mapstrix.maps.MapView
import com.mapstrix.maps.OnMoveListener
import com.mapstrix.navigation.base.trip.model.RouteProgress

/** Camera modes, like Mapbox's `NavigationCameraState`. */
enum class NavigationCameraState { IDLE, FOLLOWING, OVERVIEW }

fun interface NavigationCameraStateChangedObserver {
    fun onNavigationCameraStateChanged(state: NavigationCameraState)
}

/**
 * Moves the camera during navigation, like Mapbox's `NavigationCamera` with its viewport data source:
 * FOLLOWING keeps the puck low on screen, heading up and tilted, zooming in near turns; OVERVIEW fits
 * the rest of the route; dragging the map switches to IDLE until you recenter.
 */
class NavigationCamera(private val mapView: MapView) {
    var state: NavigationCameraState = NavigationCameraState.IDLE
        private set
    private val observers = LinkedHashSet<NavigationCameraStateChangedObserver>()
    private var lastLocation: Location? = null
    private var lastProgress: RouteProgress? = null

    /** Screen insets the camera keeps clear (for example, behind instruction banners), in pixels. */
    var viewportPadding: EdgeInsets = EdgeInsets(0.0, 0.0, 0.0, 0.0)

    init {
        mapView.gestures.addOnMoveListener(object : OnMoveListener {
            override fun onMoveBegin() = setState(NavigationCameraState.IDLE)
        })
    }

    fun registerNavigationCameraStateChangeObserver(o: NavigationCameraStateChangedObserver) { observers += o }
    fun unregisterNavigationCameraStateChangeObserver(o: NavigationCameraStateChangedObserver) { observers -= o }

    fun requestNavigationCameraToFollowing() {
        setState(NavigationCameraState.FOLLOWING)
        lastLocation?.let { follow(it, 600) }
    }

    fun requestNavigationCameraToOverview() {
        setState(NavigationCameraState.OVERVIEW)
        overview()
    }

    fun requestNavigationCameraToIdle() = setState(NavigationCameraState.IDLE)

    /** Feed the enhanced location on every update. */
    fun onLocation(location: Location) {
        lastLocation = location
        if (state == NavigationCameraState.FOLLOWING) follow(location, 900)
    }

    fun onRouteProgress(progress: RouteProgress) {
        lastProgress = progress
    }

    private fun follow(location: Location, duration: Long) {
        val h = mapView.height.toDouble()
        val step = lastProgress?.currentLegProgress?.currentStepProgress?.distanceRemaining
        val speed = location.speed ?: 0.0
        val zoom = when {
            step != null && step < 150 -> 17.5
            speed > 25 -> 15.0
            speed > 15 -> 15.8
            else -> 16.5
        }
        // Puck about two thirds down the free area.
        val pad = EdgeInsets(viewportPadding.top + h * 0.35, viewportPadding.left, viewportPadding.bottom, viewportPadding.right)
        mapView.camera.easeTo(
            CameraOptions.Builder().center(location.toPoint()).bearing(location.bearing).zoom(zoom).pitch(45.0).padding(pad).build(),
            MapAnimationOptions.mapAnimationOptions { duration(duration) },
        )
    }

    private fun overview() {
        val p = lastProgress
        val points = buildList<Point> {
            lastLocation?.let { add(it.toPoint()) }
            p?.currentLegProgress?.currentStepProgress?.stepPoints?.let(::addAll)
            p?.route?.legs()?.drop(p.currentLegProgress.legIndex)?.forEach { leg ->
                leg.steps().forEach { add(it.maneuver().location()) }
            }
        }
        if (points.isEmpty()) return
        val pad = EdgeInsets(viewportPadding.top + 80, viewportPadding.left + 80, viewportPadding.bottom + 80, viewportPadding.right + 80)
        mapView.mapstrixMap.cameraForCoordinates(points, pad) { camera ->
            mapView.camera.easeTo(camera.toBuilder().pitch(0.0).bearing(0.0).build(), MapAnimationOptions.mapAnimationOptions { duration(800) })
        }
    }

    private fun setState(newState: NavigationCameraState) {
        if (state == newState) return
        state = newState
        observers.toList().forEach { it.onNavigationCameraStateChanged(newState) }
    }
}

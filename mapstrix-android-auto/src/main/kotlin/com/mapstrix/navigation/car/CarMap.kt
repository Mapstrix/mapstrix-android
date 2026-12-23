package com.mapstrix.navigation.car

import android.app.Presentation
import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.util.TypedValue
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.TextView
import androidx.car.app.CarContext
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import com.mapstrix.common.location.Location
import com.mapstrix.geojson.Point
import com.mapstrix.maps.CameraOptions
import com.mapstrix.maps.EdgeInsets
import com.mapstrix.maps.MapInitOptions
import com.mapstrix.maps.MapView
import com.mapstrix.maps.Style
import com.mapstrix.maps.plugin.locationcomponent.LocationConsumer
import com.mapstrix.maps.plugin.locationcomponent.LocationProvider
import com.mapstrix.navigation.base.trip.model.RouteProgress
import com.mapstrix.navigation.core.NavigationRoute
import com.mapstrix.navigation.ui.camera.NavigationCamera
import com.mapstrix.navigation.ui.camera.NavigationCameraState
import com.mapstrix.navigation.ui.routeline.RouteLineView
import org.maplibre.android.camera.CameraUpdateFactory
import kotlin.math.ln

/**
 * The map behind the car's own controls. The car hands over a bare surface, so the map lives in a window on a virtual
 * display that draws to it. Outlives the surface: what to show is kept here and drawn again on the next one.
 */
internal class CarMap(private val carContext: CarContext, private val onControlsChange: () -> Unit) : SurfaceCallback {
    private var display: VirtualDisplay? = null
    private var window: Presentation? = null
    private var mapView: MapView? = null
    private var camera: NavigationCamera? = null
    private var routeLine: RouteLineView? = null
    private var credit: TextView? = null
    private val puck = Puck()

    private var size = Rect()
    private var visible: Rect? = null
    private var dark = carContext.isDarkMode
    private var routes: List<NavigationRoute> = emptyList()
    private var lastLocation: Location? = null
    private var lastProgress: RouteProgress? = null

    /** The driver has moved the map away from their position. */
    val canRecenter: Boolean get() = camera?.state == NavigationCameraState.IDLE

    // What to show

    fun setRoutes(newRoutes: List<NavigationRoute>) {
        routes = newRoutes
        if (newRoutes.isEmpty()) { lastProgress = null }
        routeLine?.setNavigationRoutes(newRoutes)
    }

    fun onLocation(location: Location) {
        val first = lastLocation == null
        lastLocation = location
        if (first) jumpTo(location)
        puck.push(location)
        camera?.onLocation(location)
        if (routes.isNotEmpty()) routeLine?.updateWithLocation(location)
    }

    fun onProgress(progress: RouteProgress) {
        lastProgress = progress
        camera?.onRouteProgress(progress)
    }

    fun recenter() { camera?.requestNavigationCameraToFollowing() }

    fun zoom(by: Double) = move { map -> map.easeCamera(CameraUpdateFactory.zoomBy(by), 250) }

    fun updateDarkMode() {
        if (dark == carContext.isDarkMode) return
        dark = carContext.isDarkMode
        colorCredit()
        // The new style comes without the route.
        mapView?.mapstrixMap?.loadStyle(styleUri()) { routeLine?.setNavigationRoutes(routes); lastLocation?.let { routeLine?.updateWithLocation(it) } }
    }

    // Surface

    override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
        release()
        val surface = surfaceContainer.surface ?: return
        if (surfaceContainer.width <= 0 || surfaceContainer.height <= 0) return
        size = Rect(0, 0, surfaceContainer.width, surfaceContainer.height)
        val manager = carContext.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val virtual = manager.createVirtualDisplay("mapstrix-car", size.width(), size.height(), surfaceContainer.dpi.coerceAtLeast(120), surface, DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY)
        display = virtual
        val presentation = Presentation(carContext, virtual.display)
        window = presentation
        build(presentation)
        presentation.show()
    }

    private fun build(presentation: Presentation) {
        val context = presentation.context
        // A texture: the window itself is already being copied to the car's surface.
        val map = MapView(context, MapInitOptions(context, HOME, styleUri(), textureView = true))
        mapView = map
        val root = FrameLayout(context)
        root.addView(map, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        // Nobody can tap an "i" button on a car screen, so the data credit is written out.
        map.mapstrixMap.getMapLibreMap {
            it.uiSettings.isAttributionEnabled = false
            it.uiSettings.isCompassEnabled = false
        }
        credit = TextView(context).apply {
            text = "© OpenStreetMap contributors"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f)
            setPadding(6, 1, 6, 1)
        }
        colorCredit()
        root.addView(credit, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END))
        presentation.setContentView(root)

        map.location.updateSettings { enabled = true; puckBearingEnabled = true }
        map.location.setLocationProvider(puck)
        routeLine = RouteLineView(map).also { if (routes.isNotEmpty()) it.setNavigationRoutes(routes) }
        val cam = NavigationCamera(map)
        camera = cam
        cam.registerNavigationCameraStateChangeObserver { onControlsChange() }
        applyVisibleArea()
        lastProgress?.let(cam::onRouteProgress)
        lastLocation?.let { jumpTo(it); puck.push(it); cam.onLocation(it) }
        cam.requestNavigationCameraToFollowing()
    }

    override fun onVisibleAreaChanged(visibleArea: Rect) {
        visible = Rect(visibleArea)
        applyVisibleArea()
    }

    private fun applyVisibleArea() {
        val v = visible?.takeIf { !it.isEmpty } ?: size
        camera?.viewportPadding = EdgeInsets(v.top.toDouble(), v.left.toDouble(), (size.bottom - v.bottom).toDouble().coerceAtLeast(0.0), (size.right - v.right).toDouble().coerceAtLeast(0.0))
        credit?.let { c ->
            (c.layoutParams as? FrameLayout.LayoutParams)?.setMargins(0, 0, (size.right - v.right).coerceAtLeast(0), (size.bottom - v.bottom).coerceAtLeast(0))
            c.requestLayout()
        }
    }

    override fun onSurfaceDestroyed(surfaceContainer: SurfaceContainer) = release()

    // Gestures

    override fun onScroll(distanceX: Float, distanceY: Float) = move { it.scrollBy(-distanceX, -distanceY) }

    override fun onScale(focusX: Float, focusY: Float, scaleFactor: Float) {
        if (scaleFactor > 0) move { it.moveCamera(CameraUpdateFactory.zoomBy(ln(scaleFactor.toDouble()) / ln(2.0))) }
    }

    private fun move(block: (org.maplibre.android.maps.MapLibreMap) -> Unit) {
        camera?.requestNavigationCameraToIdle()
        mapView?.mapstrixMap?.getMapLibreMap(block)
    }

    private fun jumpTo(location: Location) {
        mapView?.mapstrixMap?.setCamera(CameraOptions.Builder().center(location.toPoint()).zoom(15.0).build())
    }

    private fun styleUri() = if (dark) Style.DARK else Style.STANDARD

    private fun colorCredit() {
        credit?.setTextColor(if (dark) Color.WHITE else Color.BLACK)
        credit?.setBackgroundColor(if (dark) 0x99000000.toInt() else 0x99FFFFFF.toInt())
    }

    fun release() {
        mapView?.onDestroy()
        mapView = null
        camera = null
        routeLine = null
        credit = null
        window?.dismiss()
        window = null
        display?.release()
        display = null
    }

    private companion object {
        /** Until there is a position: the UK, which is all the maps cover. */
        val HOME: CameraOptions = CameraOptions.Builder().center(Point.fromLngLat(-2.5, 54.0)).zoom(4.5).build()
    }

    private class Puck : LocationProvider {
        private val consumers = LinkedHashSet<LocationConsumer>()
        override fun registerLocationConsumer(consumer: LocationConsumer) { consumers.clear(); consumers += consumer }
        override fun unRegisterLocationConsumer(consumer: LocationConsumer) { consumers -= consumer }
        fun push(location: Location) = consumers.toList().forEach { it.onLocationUpdated(location) }
    }
}

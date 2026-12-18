package com.mapstrix.maps

import com.mapstrix.geojson.Point
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap

/** Map click callback, like Mapbox's `OnMapClickListener`. Return true to consume the click. */
fun interface OnMapClickListener {
    fun onMapClick(point: Point): Boolean
}

/** Pan gesture callbacks, like Mapbox's `OnMoveListener`. */
interface OnMoveListener {
    fun onMoveBegin()
    fun onMove() {}
    fun onMoveEnd() {}
}

/** Camera movement callback. */
fun interface OnCameraChangeListener {
    fun onCameraChanged(state: CameraState)
}

/**
 * The map controller, like Mapbox v11's `MapboxMap`. Usable straight away: calls made before the
 * renderer is ready are queued and applied in order once it is.
 */
class MapstrixMap internal constructor() {
    private var map: MapLibreMap? = null
    private val pending = ArrayList<(MapLibreMap) -> Unit>()
    /** Only the last style requested before the map is ready gets loaded. */
    private var pendingStyle: Pair<String, Style.OnStyleLoaded?>? = null
    private var style: Style? = null
    private val styleWaiters = ArrayList<Style.OnStyleLoaded>()
    private val clickListeners = LinkedHashMap<OnMapClickListener, MapLibreMap.OnMapClickListener>()
    private val cameraListeners = ArrayList<OnCameraChangeListener>()

    internal fun attach(map: MapLibreMap) {
        this.map = map
        map.addOnCameraMoveListener { cameraState?.let { s -> cameraListeners.toList().forEach { it.onCameraChanged(s) } } }
        pendingStyle?.let { (uri, cb) -> applyStyle(map, uri, cb) }
        pendingStyle = null
        pending.toList().forEach { it(map) }
        pending.clear()
    }

    internal fun detach() {
        map = null
        style = null
    }

    private fun run(block: (MapLibreMap) -> Unit) {
        map?.let(block) ?: pending.add(block)
    }

    /** The underlying MapLibre map, once ready; for features this API does not wrap yet. */
    fun getMapLibreMap(callback: (MapLibreMap) -> Unit) = run(callback)

    @JvmOverloads
    fun loadStyle(styleUri: String, onStyleLoaded: Style.OnStyleLoaded? = null) {
        val m = map
        if (m == null) pendingStyle = styleUri to onStyleLoaded else applyStyle(m, styleUri, onStyleLoaded)
    }

    private fun applyStyle(m: MapLibreMap, styleUri: String, onStyleLoaded: Style.OnStyleLoaded?) {
        style = null
        m.setStyle(org.maplibre.android.maps.Style.Builder().fromUri(Style.resolve(styleUri))) { loaded ->
            val s = Style(loaded, styleUri)
            style = s
            onStyleLoaded?.onStyleLoaded(s)
            styleWaiters.toList().forEach { it.onStyleLoaded(s) }
            styleWaiters.clear()
        }
    }

    /** The current style if fully loaded, otherwise null. */
    fun getStyle(): Style? = style

    /** Calls back with the style now if loaded, otherwise when it is. */
    fun getStyle(onStyleLoaded: Style.OnStyleLoaded) {
        style?.let { onStyleLoaded.onStyleLoaded(it) } ?: styleWaiters.add(onStyleLoaded)
    }

    fun setCamera(options: CameraOptions) = run { it.moveCamera(CameraUpdateFactory.newCameraPosition(position(it, options))) }

    @JvmOverloads
    fun easeTo(options: CameraOptions, animation: MapAnimationOptions? = null) = run {
        it.easeCamera(CameraUpdateFactory.newCameraPosition(position(it, options)), (animation?.duration ?: 300L).toInt())
    }

    @JvmOverloads
    fun flyTo(options: CameraOptions, animation: MapAnimationOptions? = null) = run {
        it.animateCamera(CameraUpdateFactory.newCameraPosition(position(it, options)), (animation?.duration ?: 1_000L).toInt())
    }

    /** The camera now, or null before the map is ready. */
    val cameraState: CameraState?
        get() = map?.cameraPosition?.let { c ->
            val pad = c.padding ?: DoubleArray(4)
            CameraState(
                Point.fromLngLat(c.target?.longitude ?: 0.0, c.target?.latitude ?: 0.0),
                c.zoom, c.bearing, c.tilt,
                EdgeInsets(pad[1], pad[0], pad[3], pad[2]),
            )
        }

    /** A camera that fits [coordinates] inside the view, keeping [padding] clear. */
    @JvmOverloads
    fun cameraForCoordinates(coordinates: List<Point>, padding: EdgeInsets = EdgeInsets(0.0, 0.0, 0.0, 0.0), callback: (CameraOptions) -> Unit) = run { m ->
        require(coordinates.isNotEmpty()) { "no coordinates" }
        val pos = if (coordinates.size == 1) {
            CameraPosition.Builder().target(coordinates[0].toLatLng()).build()
        } else {
            val bounds = LatLngBounds.Builder().includes(coordinates.map { it.toLatLng() }).build()
            m.getCameraForLatLngBounds(bounds, intArrayOf(padding.left.toInt(), padding.top.toInt(), padding.right.toInt(), padding.bottom.toInt()))
        }
        pos?.let { p ->
            callback(CameraOptions.Builder().center(Point.fromLngLat(p.target!!.longitude, p.target!!.latitude)).zoom(p.zoom).bearing(p.bearing).pitch(p.tilt).build())
        }
    }

    fun setBounds(options: CameraBoundsOptions) = run { m ->
        options.bounds?.let { b ->
            m.setLatLngBoundsForCameraTarget(LatLngBounds.from(b.northeast.latitude(), b.northeast.longitude(), b.southwest.latitude(), b.southwest.longitude()))
        }
        options.minZoom?.let(m::setMinZoomPreference)
        options.maxZoom?.let(m::setMaxZoomPreference)
    }

    fun addOnMapClickListener(listener: OnMapClickListener) = run { m ->
        val wrapped = MapLibreMap.OnMapClickListener { latLng -> listener.onMapClick(Point.fromLngLat(latLng.longitude, latLng.latitude)) }
        clickListeners[listener] = wrapped
        m.addOnMapClickListener(wrapped)
    }

    fun removeOnMapClickListener(listener: OnMapClickListener) = run { m ->
        clickListeners.remove(listener)?.let(m::removeOnMapClickListener)
    }

    private val moveListeners = LinkedHashMap<OnMoveListener, MapLibreMap.OnMoveListener>()

    /** Called when the user drags the map (not for programmatic camera moves). */
    fun addOnMoveListener(listener: OnMoveListener) = run { m ->
        val wrapped = object : MapLibreMap.OnMoveListener {
            override fun onMoveBegin(detector: org.maplibre.android.gestures.MoveGestureDetector) = listener.onMoveBegin()
            override fun onMove(detector: org.maplibre.android.gestures.MoveGestureDetector) = listener.onMove()
            override fun onMoveEnd(detector: org.maplibre.android.gestures.MoveGestureDetector) = listener.onMoveEnd()
        }
        moveListeners[listener] = wrapped
        m.addOnMoveListener(wrapped)
    }

    fun removeOnMoveListener(listener: OnMoveListener) = run { m -> moveListeners.remove(listener)?.let(m::removeOnMoveListener) }

    fun addOnCameraChangeListener(listener: OnCameraChangeListener) { cameraListeners += listener }
    fun removeOnCameraChangeListener(listener: OnCameraChangeListener) { cameraListeners -= listener }

    private fun position(m: MapLibreMap, o: CameraOptions): CameraPosition {
        val current = m.cameraPosition
        val b = CameraPosition.Builder(current)
        o.center?.let { b.target(it.toLatLng()) }
        o.zoom?.let { b.zoom(it) }
        o.bearing?.let { b.bearing(it) }
        o.pitch?.let { b.tilt(it) }
        o.padding?.let { b.padding(it.left, it.top, it.right, it.bottom) }
        return b.build()
    }
}

internal fun Point.toLatLng() = LatLng(latitude(), longitude())

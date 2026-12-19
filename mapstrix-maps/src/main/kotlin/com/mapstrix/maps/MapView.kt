package com.mapstrix.maps

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.util.AttributeSet
import android.widget.FrameLayout
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.findViewTreeLifecycleOwner
import com.mapstrix.maps.plugin.animation.CameraAnimationsPlugin
import com.mapstrix.maps.plugin.locationcomponent.LocationComponentPlugin
import org.maplibre.android.MapLibre
import org.maplibre.android.maps.MapLibreMapOptions

/**
 * A map view, like Mapbox v11's `MapView`: add it to a layout and use [mapstrixMap].
 * It follows the lifecycle of the screen it is on, so no `onStart`/`onStop` forwarding is needed.
 * OpenStreetMap attribution is shown in the corner, as the ODbL requires.
 */
class MapView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    initOptions: MapInitOptions = MapInitOptions(context),
) : FrameLayout(context, attrs) {

    constructor(context: Context, initOptions: MapInitOptions) : this(context, null, initOptions)

    private val inner: org.maplibre.android.maps.MapView
    private var lifecycle: Lifecycle? = null
    private var destroyed = false

    /** The map controller. Safe to use immediately. */
    val mapstrixMap: MapstrixMap = MapstrixMap()

    /** Camera animations, like `mapView.camera` in Mapbox. */
    val camera: CameraAnimationsPlugin = CameraAnimationsPlugin(mapstrixMap)

    /** Gesture listeners, like `mapView.gestures` in Mapbox. */
    val gestures: com.mapstrix.maps.plugin.gestures.GesturesPlugin = com.mapstrix.maps.plugin.gestures.GesturesPlugin(mapstrixMap)

    /** The user location puck, like `mapView.location` in Mapbox. */
    val location: LocationComponentPlugin = LocationComponentPlugin(context, mapstrixMap)

    private val observer = object : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) = inner.onStart()
        override fun onResume(owner: LifecycleOwner) = inner.onResume()
        override fun onPause(owner: LifecycleOwner) = inner.onPause()
        override fun onStop(owner: LifecycleOwner) = inner.onStop()
        override fun onDestroy(owner: LifecycleOwner) = onDestroy()
    }

    init {
        MapLibre.getInstance(context.applicationContext)
        val options = MapLibreMapOptions.createFromAttributes(context, attrs)
            .textureMode(initOptions.textureView)
            .attributionEnabled(true)
            .logoEnabled(false)
            .foregroundLoadColor(loadingColor(context, initOptions.styleUri))
        inner = org.maplibre.android.maps.MapView(context, options)
        addView(inner, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        inner.onCreate(null)
        inner.getMapAsync { m ->
            m.uiSettings.isAttributionEnabled = true
            mapstrixMap.attach(m)
        }
        inner.addOnDidFinishLoadingStyleListener { location.onStyleChanged() }
        initOptions.cameraOptions?.let(mapstrixMap::setCamera)
        initOptions.styleUri?.let { mapstrixMap.loadStyle(it) }
    }

    /** Shown until the style has loaded: the land colour of the style, so that dark maps don't start with a bright flash. */
    private fun loadingColor(context: Context, styleUri: String?): Int {
        val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val dark = if (styleUri == null) night else styleUri == Style.DARK
        return Color.parseColor(if (dark) "#1F1F1F" else "#E2DFDA")
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (destroyed) return
        val owner = findViewTreeLifecycleOwner()
        if (owner == null) {
            // Not inside a lifecycle owner (for example some React Native hosts): run while attached.
            inner.onStart()
            inner.onResume()
        } else if (owner.lifecycle !== lifecycle) {
            lifecycle?.removeObserver(observer)
            lifecycle = owner.lifecycle.also { it.addObserver(observer) }
        }
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus && !destroyed) location.onWindowFocused()
    }

    override fun onDetachedFromWindow() {
        if (lifecycle == null && !destroyed) {
            inner.onPause()
            inner.onStop()
        }
        super.onDetachedFromWindow()
    }

    /** Free native resources now. Called automatically when the screen is destroyed. */
    fun onDestroy() {
        if (destroyed) return
        destroyed = true
        lifecycle?.removeObserver(observer)
        lifecycle = null
        mapstrixMap.detach()
        inner.onDestroy()
    }

    /** Forward from `Activity.onLowMemory` if you want the tile cache trimmed. */
    fun onLowMemory() = inner.onLowMemory()
}

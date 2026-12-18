package com.mapstrix.maps.plugin.locationcomponent

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import com.mapstrix.common.location.Location
import com.mapstrix.maps.MapstrixMap
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.location.modes.RenderMode

/** Receives locations from a [LocationProvider], like Mapbox's `LocationConsumer`. */
fun interface LocationConsumer {
    fun onLocationUpdated(location: Location)
}

/** Supplies locations to the puck, like Mapbox's `LocationProvider`. Navigation sets its own. */
interface LocationProvider {
    fun registerLocationConsumer(consumer: LocationConsumer)
    fun unRegisterLocationConsumer(consumer: LocationConsumer)
}

/** Puck options, like Mapbox's `LocationComponentSettings`. */
data class LocationComponentSettings(
    var enabled: Boolean = false,
    /** Show heading: an arrow puck instead of a dot. */
    var puckBearingEnabled: Boolean = false,
    var pulsingEnabled: Boolean = false,
)

/**
 * `mapView.location`: the user's position puck, like Mapbox's `LocationComponentPlugin`.
 * With no provider set it uses the device's location once the app holds the location permission: you can enable it
 * before asking, and the puck appears when the user allows it;
 * navigation calls [setLocationProvider] with snapped positions instead.
 */
class LocationComponentPlugin internal constructor(private val context: Context, private val map: MapstrixMap) {
    private var settings = LocationComponentSettings()
    private var provider: LocationProvider? = null
    private val consumer = LocationConsumer { push(it) }
    private var activatedFor: org.maplibre.android.maps.Style? = null
    private var waitingForPermission = false

    var enabled: Boolean
        get() = settings.enabled
        set(value) = updateSettings { enabled = value }

    fun updateSettings(block: LocationComponentSettings.() -> Unit) {
        settings = settings.copy().apply(block)
        apply()
    }

    fun getSettings(): LocationComponentSettings = settings.copy()

    fun setLocationProvider(locationProvider: LocationProvider) {
        provider?.unRegisterLocationConsumer(consumer)
        provider = locationProvider
        activatedFor = null
        locationProvider.registerLocationConsumer(consumer)
        apply()
    }

    fun getLocationProvider(): LocationProvider? = provider

    internal fun onStyleChanged() {
        activatedFor = null
        apply()
    }

    /** The window has focus again, for example after the permission dialog or the settings screen. */
    internal fun onWindowFocused() {
        if (waitingForPermission && hasLocationPermission()) apply()
    }

    private fun hasLocationPermission(): Boolean =
        listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            .any { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    @SuppressLint("MissingPermission")
    private fun apply() {
        // MapLibre's default engine throws without the permission, which crashes the app from a style callback.
        waitingForPermission = provider == null && !hasLocationPermission()
        if (waitingForPermission) return
        map.getStyle { style ->
            map.getMapLibreMap { m ->
                val component = m.locationComponent
                if (activatedFor !== style.maplibreStyle) {
                    component.activateLocationComponent(
                        LocationComponentActivationOptions.builder(context, style.maplibreStyle)
                            .useDefaultLocationEngine(provider == null)
                            .build(),
                    )
                    activatedFor = style.maplibreStyle
                }
                try {
                    component.isLocationComponentEnabled = settings.enabled
                } catch (_: SecurityException) {
                    // No location permission: the default engine cannot start. A custom provider still works.
                }
                if (settings.enabled) {
                    component.renderMode = if (settings.puckBearingEnabled) RenderMode.GPS else RenderMode.NORMAL
                    component.cameraMode = CameraMode.NONE
                }
            }
        }
    }

    private fun push(location: Location) {
        map.getMapLibreMap { m ->
            val component = m.locationComponent
            if (!component.isLocationComponentActivated || !settings.enabled) return@getMapLibreMap
            component.forceLocationUpdate(location.toAndroid())
        }
    }
}

internal fun Location.toAndroid(): android.location.Location = android.location.Location("mapstrix").also { l ->
    l.latitude = latitude
    l.longitude = longitude
    l.time = timestamp
    bearing?.let { l.bearing = it.toFloat() }
    speed?.let { l.speed = it.toFloat() }
    horizontalAccuracy?.let { l.accuracy = it.toFloat() }
    altitude?.let { l.altitude = it }
}

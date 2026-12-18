package com.mapstrix.maps.plugin.animation

import com.mapstrix.maps.CameraOptions
import com.mapstrix.maps.MapAnimationOptions
import com.mapstrix.maps.MapstrixMap

/** `mapView.camera`, like Mapbox's `CameraAnimationsPlugin`. */
class CameraAnimationsPlugin internal constructor(private val map: MapstrixMap) {
    @JvmOverloads
    fun easeTo(options: CameraOptions, animation: MapAnimationOptions? = null) = map.easeTo(options, animation)

    @JvmOverloads
    fun flyTo(options: CameraOptions, animation: MapAnimationOptions? = null) = map.flyTo(options, animation)
}

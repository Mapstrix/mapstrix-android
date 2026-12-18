package com.mapstrix.maps.plugin.gestures

import com.mapstrix.maps.MapstrixMap
import com.mapstrix.maps.OnMapClickListener
import com.mapstrix.maps.OnMoveListener

/** `mapView.gestures`, like Mapbox's `GesturesPlugin`. */
class GesturesPlugin internal constructor(private val map: MapstrixMap) {
    fun addOnMoveListener(listener: OnMoveListener) = map.addOnMoveListener(listener)
    fun removeOnMoveListener(listener: OnMoveListener) = map.removeOnMoveListener(listener)
    fun addOnMapClickListener(listener: OnMapClickListener) = map.addOnMapClickListener(listener)
    fun removeOnMapClickListener(listener: OnMapClickListener) = map.removeOnMapClickListener(listener)
}

package com.mapstrix.maps

import com.mapstrix.geojson.Point

/** Insets in pixels, like Mapbox's `EdgeInsets` (top, left, bottom, right). */
data class EdgeInsets(val top: Double, val left: Double, val bottom: Double, val right: Double)

/**
 * A camera position to move to; unset fields stay as they are. Shaped like Mapbox v11's `CameraOptions`:
 * `CameraOptions.Builder().center(point).zoom(14.0).build()`.
 */
class CameraOptions private constructor(
    val center: Point?,
    val zoom: Double?,
    /** Degrees clockwise from north. */
    val bearing: Double?,
    /** Degrees from straight down. */
    val pitch: Double?,
    val padding: EdgeInsets?,
) {
    fun toBuilder(): Builder = Builder().center(center).zoom(zoom).bearing(bearing).pitch(pitch).padding(padding)

    class Builder {
        private var center: Point? = null
        private var zoom: Double? = null
        private var bearing: Double? = null
        private var pitch: Double? = null
        private var padding: EdgeInsets? = null
        fun center(value: Point?) = apply { center = value }
        fun zoom(value: Double?) = apply { zoom = value }
        fun bearing(value: Double?) = apply { bearing = value }
        fun pitch(value: Double?) = apply { pitch = value }
        fun padding(value: EdgeInsets?) = apply { padding = value }
        fun build() = CameraOptions(center, zoom, bearing, pitch, padding)
    }
}

/** Kotlin DSL: `cameraOptions { center(point); zoom(12.0) }`. */
inline fun cameraOptions(block: CameraOptions.Builder.() -> Unit): CameraOptions = CameraOptions.Builder().apply(block).build()

/** The camera as it is now, like Mapbox's `CameraState`. */
data class CameraState(val center: Point, val zoom: Double, val bearing: Double, val pitch: Double, val padding: EdgeInsets)

/** Limits on where the camera can go, like Mapbox's `CameraBoundsOptions`. */
class CameraBoundsOptions private constructor(
    val bounds: CoordinateBounds?,
    val minZoom: Double?,
    val maxZoom: Double?,
) {
    class Builder {
        private var bounds: CoordinateBounds? = null
        private var minZoom: Double? = null
        private var maxZoom: Double? = null
        fun bounds(value: CoordinateBounds?) = apply { bounds = value }
        fun minZoom(value: Double?) = apply { minZoom = value }
        fun maxZoom(value: Double?) = apply { maxZoom = value }
        fun build() = CameraBoundsOptions(bounds, minZoom, maxZoom)
    }
}

/** South-west and north-east corners, like Mapbox's `CoordinateBounds`. */
data class CoordinateBounds(val southwest: Point, val northeast: Point) {
    companion object {
        /** Great Britain, Northern Ireland and nearby islands: the Mapstrix stage 1 coverage. */
        @JvmField
        val UNITED_KINGDOM = CoordinateBounds(Point.fromLngLat(-8.75, 49.8), Point.fromLngLat(2.1, 60.95))
    }
}

/** Animation settings, like Mapbox's `MapAnimationOptions`. */
class MapAnimationOptions private constructor(val duration: Long?) {
    class Builder {
        private var duration: Long? = null
        fun duration(value: Long) = apply { duration = value }
        fun build() = MapAnimationOptions(duration)
    }

    companion object {
        @JvmStatic
        fun mapAnimationOptions(block: Builder.() -> Unit): MapAnimationOptions = Builder().apply(block).build()
    }
}

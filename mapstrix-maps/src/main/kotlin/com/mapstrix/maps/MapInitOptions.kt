package com.mapstrix.maps

import android.content.Context

/** Options for a [MapView] created in code, like Mapbox's `MapInitOptions`. */
class MapInitOptions @JvmOverloads constructor(
    val context: Context,
    val cameraOptions: CameraOptions? = null,
    /** Loaded as soon as the map is ready; null to load nothing. */
    val styleUri: String? = Style.STANDARD,
    /** Render into a TextureView instead of a SurfaceView (needed for some view animations and React Native). */
    val textureView: Boolean = false,
)

package com.mapstrix.maps

import com.mapstrix.common.MapstrixOptions

/**
 * A loaded map style, plus the built-in style URIs, like Mapbox's `Style`.
 * Low-level layer and source editing goes through [maplibreStyle] for now.
 */
class Style internal constructor(
    /** The underlying MapLibre style, for layers and sources this API does not wrap yet. */
    val maplibreStyle: org.maplibre.android.maps.Style,
    val styleUri: String,
) {
    fun interface OnStyleLoaded {
        fun onStyleLoaded(style: Style)
    }

    fun styleSourceExists(sourceId: String): Boolean = maplibreStyle.getSource(sourceId) != null
    fun styleLayerExists(layerId: String): Boolean = maplibreStyle.getLayer(layerId) != null

    companion object {
        /** The default Mapstrix style (light). */
        const val STANDARD = "mapstrix://styles/mapstrix/mapstrix-light"
        const val STREETS = STANDARD
        const val LIGHT = STANDARD
        const val DARK = "mapstrix://styles/mapstrix/mapstrix-dark"

        /**
         * Turns a `mapstrix://styles/{user}/{id}` URI into an HTTPS URL on the configured API, with the token.
         * `mapbox://styles/{user}/{id}` works the same (the API maps Mapbox style ids such as `streets-v12`).
         * Any other URI (https, asset, file) is returned unchanged.
         */
        @JvmStatic
        fun resolve(styleUri: String): String {
            val prefix = listOf("mapstrix://styles/", "mapbox://styles/").firstOrNull(styleUri::startsWith) ?: return styleUri
            val path = styleUri.removePrefix(prefix)
            return "${MapstrixOptions.baseUrl}/styles/v1/$path?access_token=${MapstrixOptions.requireAccessToken()}"
        }
    }
}

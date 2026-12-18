package com.mapstrix.common

/**
 * Process-wide Mapstrix settings, like Mapbox v11's `MapboxOptions.accessToken`.
 *
 * Set once at app start: `Mapstrix.configure("pk.…")`, or assign the properties directly.
 */
object MapstrixOptions {
    const val DEFAULT_BASE_URL: String = "https://api.mapstrix.com"

    @Volatile
    @JvmStatic
    var accessToken: String? = null

    /** Base URL of the Mapstrix API, without a trailing slash. */
    @Volatile
    @JvmStatic
    var baseUrl: String = DEFAULT_BASE_URL
        set(value) {
            field = value.trimEnd('/')
        }

    /** The configured token, or an error that says how to set it. */
    @JvmStatic
    fun requireAccessToken(): String =
        accessToken?.takeIf { it.isNotBlank() }
            ?: error("Mapstrix access token not set. Call Mapstrix.configure(\"pk.…\") at app start.")
}

/** Entry point shared by every Mapstrix SDK: `Mapstrix.configure(token, baseUrl)`. */
object Mapstrix {
    @JvmStatic
    @JvmOverloads
    fun configure(accessToken: String, baseUrl: String = MapstrixOptions.DEFAULT_BASE_URL) {
        MapstrixOptions.accessToken = accessToken
        MapstrixOptions.baseUrl = baseUrl
    }
}

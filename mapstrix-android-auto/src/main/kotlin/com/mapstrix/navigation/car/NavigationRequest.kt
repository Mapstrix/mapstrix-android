package com.mapstrix.navigation.car

import com.mapstrix.common.MapstrixOptions
import com.mapstrix.common.location.Location
import com.mapstrix.geojson.Point
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.URLDecoder

/** "Navigate to …" from the voice assistant or another app: `geo:51.5,-0.12?q=Westminster` or `geo:0,0?q=Westminster`. */
internal data class NavigationRequest(val point: Point?, val query: String?) {
    companion object {
        fun parse(uri: String?): NavigationRequest? {
            if (uri == null || !uri.startsWith("geo:", ignoreCase = true)) return null
            val body = uri.substring(4)
            val coords = body.substringBefore('?').substringBefore(';').split(',').mapNotNull { it.trim().toDoubleOrNull() }
            val query = body.substringAfter('?', "").split('&').firstOrNull { it.startsWith("q=") }?.substring(2)
                ?.let { try { URLDecoder.decode(it, "UTF-8") } catch (_: IllegalArgumentException) { it } }?.trim()?.takeIf { it.isNotEmpty() }
            val point = coords.takeIf { it.size >= 2 && it[0] in -90.0..90.0 && it[1] in -180.0..180.0 && (it[0] != 0.0 || it[1] != 0.0) }?.let { Point.fromLngLat(it[1], it[0]) }
            return if (point == null && query == null) null else NavigationRequest(point, query)
        }
    }
}

/** Finds a place by name, nearest first. [done] gets the point and its name, or null, on a background thread. */
internal object PlaceSearch {
    private val http = OkHttpClient()

    fun find(query: String, near: Location?, done: (Pair<Point, String>?) -> Unit): Call {
        val url = MapstrixOptions.baseUrl.toHttpUrl().newBuilder()
            .addPathSegments("geocoding/v5/mapbox.places").addPathSegment("$query.json")
            .addQueryParameter("limit", "1")
            .apply { near?.let { addQueryParameter("proximity", "${it.longitude},${it.latitude}") } }
            .addQueryParameter("access_token", MapstrixOptions.requireAccessToken())
            .build()
        return http.newCall(Request.Builder().url(url).build()).apply {
            enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) { if (!call.isCanceled()) done(null) }
                override fun onResponse(call: Call, response: Response) = done(response.use { r -> if (r.isSuccessful) parse(r.body?.string().orEmpty()) else null })
            })
        }
    }

    fun parse(json: String): Pair<Point, String>? = try {
        val f = JSONObject(json).getJSONArray("features").getJSONObject(0)
        val c = f.getJSONArray("center")
        Point.fromLngLat(c.getDouble(0), c.getDouble(1)) to f.getString("text")
    } catch (_: JSONException) {
        null
    }
}

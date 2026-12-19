package com.mapstrix.api.directions.v5

import com.mapstrix.api.directions.v5.models.DirectionsResponse
import com.mapstrix.api.directions.v5.models.RouteOptions
import com.mapstrix.common.MapstrixOptions
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Directions API client, shaped like Mapbox Java's `MapboxDirections`:
 *
 * ```
 * MapstrixDirections.builder().routeOptions(options).build().enqueueCall(callback)
 * ```
 *
 * Long coordinate lists switch to POST automatically (the API accepts up to 100 coordinates).
 */
class MapstrixDirections private constructor(
    private val routeOptions: RouteOptions,
    private val accessToken: String,
    private val client: OkHttpClient,
    private val usePost: Boolean?,
) {
    fun routeOptions(): RouteOptions = routeOptions

    /** Blocking call. Returns the parsed body for any JSON answer, including `NoRoute`; throws on transport or auth errors. */
    @Throws(IOException::class, MapstrixDirectionsException::class)
    fun executeCall(): DirectionsResponse = client.newCall(request()).execute().use(::parse)

    /** Async call on OkHttp's dispatcher. Returns a handle that can [Call.cancel]. */
    fun enqueueCall(callback: DirectionsCallback): Call {
        val call = client.newCall(request())
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = callback.onFailure(e)
            override fun onResponse(call: Call, response: Response) {
                val result = runCatching { response.use(::parse) }
                result.fold(callback::onResponse) { callback.onFailure(it) }
            }
        })
        return call
    }

    internal fun request(): Request {
        val url = routeOptions.toUrl(accessToken).toString()
        val post = usePost ?: (url.length > MAX_GET_URL_LENGTH)
        if (!post) return Request.Builder().url(url).get().header("User-Agent", USER_AGENT).build()
        val form = FormBody.Builder().add("coordinates", routeOptions.coordinates())
        routeOptions.queryParameters().forEach { (k, v) -> form.add(k, v) }
        val base = "${routeOptions.baseUrl()}/directions/v5/${routeOptions.user()}/${routeOptions.profile()}"
        return Request.Builder()
            .url("$base?access_token=$accessToken")
            .post(form.build())
            .header("User-Agent", USER_AGENT)
            .build()
    }

    private fun parse(response: Response): DirectionsResponse {
        val body = response.body?.string().orEmpty()
        val parsed = runCatching { DirectionsResponse.fromJson(body, routeOptions) }.getOrNull()
        if (parsed != null && (response.isSuccessful || response.code == 422)) return parsed
        val message = runCatching { Regex("\"message\"\\s*:\\s*\"([^\"]*)\"").find(body)?.groupValues?.get(1) }.getOrNull()
        throw MapstrixDirectionsException(response.code, message ?: "HTTP ${response.code}")
    }

    class Builder internal constructor() {
        private var routeOptions: RouteOptions? = null
        private var accessToken: String? = null
        private var client: OkHttpClient? = null
        private var usePost: Boolean? = null

        fun routeOptions(value: RouteOptions) = apply { routeOptions = value }
        /** Defaults to `MapstrixOptions.accessToken`. */
        fun accessToken(value: String) = apply { accessToken = value }
        fun client(value: OkHttpClient) = apply { client = value }
        /** Force POST (true) or GET (false); default picks POST for long URLs. */
        fun usePostMethod(value: Boolean) = apply { usePost = value }

        fun build(): MapstrixDirections = MapstrixDirections(
            routeOptions ?: error("routeOptions is required"),
            accessToken ?: MapstrixOptions.requireAccessToken(),
            client ?: defaultClient,
            usePost,
        )
    }

    companion object {
        internal const val MAX_GET_URL_LENGTH = 8_000
        private const val USER_AGENT = "MapstrixDirections/0.1 (Android)"

        private val defaultClient: OkHttpClient by lazy {
            // The connect timeout applies to each address. Some networks offer IPv6 that doesn't work, and OkHttp's default would
            // hold the first route back for 10 seconds before it tries IPv4.
            OkHttpClient.Builder().connectTimeout(3, TimeUnit.SECONDS).callTimeout(30, TimeUnit.SECONDS).build()
        }

        @JvmStatic
        fun builder(): Builder = Builder()
    }
}

interface DirectionsCallback {
    fun onResponse(response: DirectionsResponse)
    fun onFailure(throwable: Throwable)
}

/** The API refused the request: 401 bad token, 429 rate limit, 5xx routing unavailable, … */
class MapstrixDirectionsException(val code: Int, message: String) : IOException(message)

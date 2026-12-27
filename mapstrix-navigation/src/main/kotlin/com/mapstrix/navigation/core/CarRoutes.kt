package com.mapstrix.navigation.core

import android.content.Context
import com.mapstrix.geojson.Point
import com.mapstrix.navigation.ui.NavigationWaypoint
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.CopyOnWriteArraySet

/** A trip the driver can start from the car screen, from wherever they are. */
data class CarRoute @JvmOverloads constructor(
    val id: String,
    val title: String,
    val destination: NavigationWaypoint,
    val subtitle: String? = null,
    val waypoints: List<NavigationWaypoint> = emptyList(),
)

/**
 * The list of trips offered on the car screen (artifact `mapstrix-android-auto`). It is kept on the device, so the car
 * can show it before the app has been opened on the phone. Use from the main thread.
 */
object CarRoutes {
    fun interface Observer {
        fun onCarRoutesChanged(routes: List<CarRoute>)
    }

    private val observers = CopyOnWriteArraySet<Observer>()

    /** Replace the list, in the order to show it. Cars show only the first few, often six. */
    @JvmStatic
    fun set(context: Context, routes: List<CarRoute>) {
        prefs(context).edit().putString(KEY, encode(routes)).apply()
        observers.forEach { it.onCarRoutesChanged(routes) }
    }

    @JvmStatic
    fun get(context: Context): List<CarRoute> = prefs(context).getString(KEY, null)?.let(::decode).orEmpty()

    /**
     * Trips built into the app as the asset [SUGGESTED_ASSET], so the car has something to start before the app has ever
     * been opened on the phone. The car lists them after [get], nearest first. Reads the file: call it off the main thread.
     */
    @JvmStatic
    fun suggested(context: Context): List<CarRoute> = try {
        decode(context.assets.open(SUGGESTED_ASSET).bufferedReader().use { it.readText() })
    } catch (_: IOException) {
        emptyList() // The app has none.
    }

    @JvmStatic
    fun registerObserver(observer: Observer) { observers += observer }

    @JvmStatic
    fun unregisterObserver(observer: Observer) { observers -= observer }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("mapstrix_car", Context.MODE_PRIVATE)

    internal fun encode(routes: List<CarRoute>): String = JSONArray(routes.map { r ->
        JSONObject().put("id", r.id).put("title", r.title).putOpt("subtitle", r.subtitle)
            .put("destination", encode(r.destination)).put("waypoints", JSONArray(r.waypoints.map(::encode)))
    }).toString()

    private fun encode(w: NavigationWaypoint) =
        JSONObject().put("lng", w.point.longitude()).put("lat", w.point.latitude()).putOpt("name", w.name).put("stop", w.separatesLegs)

    internal fun decode(json: String): List<CarRoute> = try {
        JSONArray(json).objects().map { r ->
            CarRoute(
                r.getString("id"), r.getString("title"), waypoint(r.getJSONObject("destination")), r.text("subtitle"),
                r.getJSONArray("waypoints").objects().map(::waypoint),
            )
        }
    } catch (_: JSONException) {
        emptyList() // Written by another version.
    }

    private fun waypoint(o: JSONObject) = NavigationWaypoint(Point.fromLngLat(o.getDouble("lng"), o.getDouble("lat")), o.text("name"), o.getBoolean("stop"))
    private fun JSONObject.text(key: String): String? = if (has(key)) getString(key) else null
    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map(::getJSONObject)

    /** A JSON array: `[{"id", "title", "subtitle"?, "destination": {"lng", "lat", "name"?, "stop"}, "waypoints": [...]}]`. */
    const val SUGGESTED_ASSET = "mapstrix_car_routes.json"
    private const val KEY = "routes"
}

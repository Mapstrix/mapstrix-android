package com.mapstrix.navigation.core.trip

import android.annotation.SuppressLint
import android.content.Context
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.mapstrix.api.directions.v5.models.DirectionsRoute
import com.mapstrix.common.location.Location
import com.mapstrix.navigation.core.replay.RouteSimulator

/** Something that produces location fixes on the main thread. */
internal interface LocationSource {
    fun start(onLocation: (Location) -> Unit)
    fun stop()
}

/** The device's GPS through the platform LocationManager (no Google Play services needed). */
internal class DeviceLocationSource(context: Context, private val intervalMillis: Long) : LocationSource {
    private val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private var listener: LocationListener? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val mainExecutor = java.util.concurrent.Executor { mainHandler.post(it) }

    @SuppressLint("MissingPermission")
    override fun start(onLocation: (Location) -> Unit) {
        stop()
        val l = LocationListener { onLocation(it.toMapstrix()) }
        listener = l
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && manager.hasProvider(LocationManager.FUSED_PROVIDER)) {
                add(LocationManager.FUSED_PROVIDER)
            } else {
                add(LocationManager.GPS_PROVIDER)
                if (manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) add(LocationManager.NETWORK_PROVIDER)
            }
        }
        // Throws SecurityException without ACCESS_FINE_LOCATION; the caller reports it.
        for (p in providers) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                // The (provider, minTime, minDistance) overload asks the fused provider for BALANCED quality,
                // which never turns GPS on: Wi-Fi/cell fixes, far too coarse for turn-by-turn.
                val request = android.location.LocationRequest.Builder(intervalMillis)
                    .setQuality(android.location.LocationRequest.QUALITY_HIGH_ACCURACY)
                    .setMinUpdateIntervalMillis(intervalMillis)
                    .build()
                manager.requestLocationUpdates(p, request, mainExecutor, l)
            } else {
                manager.requestLocationUpdates(p, intervalMillis, 0f, l, Looper.getMainLooper())
            }
        }
        providers.firstNotNullOfOrNull { manager.getLastKnownLocation(it) }?.let { onLocation(it.toMapstrix()) }
    }

    override fun stop() {
        listener?.let(manager::removeUpdates)
        listener = null
    }
}

/** Drives along a route in real time (times [speedFactor]), for demos, the emulator and tests. */
internal class ReplayLocationSource(private val speedFactor: Double) : LocationSource {
    private val handler = Handler(Looper.getMainLooper())
    private var fixes: List<Location> = emptyList()
    private var index = 0
    private var callback: ((Location) -> Unit)? = null
    private val intervalMillis = 1_000L

    private val tick = object : Runnable {
        override fun run() {
            val cb = callback ?: return
            if (index >= fixes.size) return
            val now = System.currentTimeMillis()
            cb(fixes[index++].copy(timestamp = now))
            handler.postDelayed(this, intervalMillis)
        }
    }

    /** Start driving [route] from its beginning. */
    fun play(route: DirectionsRoute) {
        fixes = RouteSimulator(route, speedFactor = speedFactor, intervalMillis = intervalMillis).locations()
        index = 0
        handler.removeCallbacks(tick)
        if (callback != null) handler.post(tick)
    }

    override fun start(onLocation: (Location) -> Unit) {
        callback = onLocation
        handler.removeCallbacks(tick)
        if (fixes.isNotEmpty()) handler.post(tick)
    }

    override fun stop() {
        callback = null
        handler.removeCallbacks(tick)
    }
}

internal fun android.location.Location.toMapstrix(): Location = Location(
    latitude = latitude,
    longitude = longitude,
    timestamp = time,
    bearing = if (hasBearing()) bearing.toDouble() else null,
    speed = if (hasSpeed()) speed.toDouble() else null,
    horizontalAccuracy = if (hasAccuracy()) accuracy.toDouble() else null,
    altitude = if (hasAltitude()) altitude else null,
)

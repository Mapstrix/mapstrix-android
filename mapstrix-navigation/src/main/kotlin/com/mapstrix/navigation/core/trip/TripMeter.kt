package com.mapstrix.navigation.core.trip

import com.mapstrix.geojson.Point
import java.util.UUID

/**
 * Decides when a trip starts, for usage counting. One trip is one guided journey to a destination, with any number
 * of stops and reroutes. Stopping and starting again towards the same place within [RESUME_MILLIS] (a screen
 * rotation, for example) is the same trip. Simulated drives are not counted.
 */
internal class TripMeter(
    private val now: () -> Long = System::currentTimeMillis,
    private val report: (tripId: String) -> Unit,
) {
    private class Paused(val id: String, val destination: Point, val at: Long)

    /** The trip under way, sent with its reroutes. */
    var tripId: String? = null
        private set
    private var destination: Point? = null
    private var arrived = false

    /** The app set new routes; not called for reroutes. Null when routes are cleared. */
    fun onRoutesSet(newDestination: Point?) {
        if (newDestination == destination && !arrived) return
        tripId = null
        arrived = false
        destination = newDestination
    }

    /** A real location arrived while guiding. */
    fun onGuiding() {
        val to = destination
        if (tripId != null || arrived || to == null) return
        val resumed = paused?.takeIf { it.destination == to && now() - it.at < RESUME_MILLIS }
        paused = null
        tripId = (resumed?.id ?: UUID.randomUUID().toString()).also(report)
    }

    fun onArrived() {
        tripId = null
        arrived = true
    }

    fun onStopped() {
        val id = tripId
        val to = destination
        if (id != null && to != null) paused = Paused(id, to, now())
        tripId = null
        arrived = false
    }

    companion object {
        const val RESUME_MILLIS = 5 * 60_000L

        // Outlives the navigation instance, which is recreated with the screen. Main thread only.
        private var paused: Paused? = null

        internal fun forget() { paused = null }
    }
}

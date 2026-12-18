package com.mapstrix.navigation.core.trip

import com.mapstrix.geojson.Point
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class TripMeterTest {
    private val home = Point.fromLngLat(-0.1, 51.5)
    private val work = Point.fromLngLat(-0.2, 51.6)
    private var time = 0L
    private val reported = mutableListOf<String>()
    private fun meter() = TripMeter({ time }) { reported += it }

    @Before fun reset() = TripMeter.forget()

    @Test fun oneTripPerJourney() {
        val m = meter()
        m.onGuiding()
        assertEquals("no route yet", 0, reported.size)
        m.onRoutesSet(home)
        repeat(3) { m.onGuiding() }
        m.onRoutesSet(home) // an alternative to the same place
        m.onGuiding()
        assertEquals(1, reported.size)
        assertEquals(reported[0], m.tripId)
    }

    @Test fun aNewDestinationOrANewDriveAfterArrivalIsANewTrip() {
        val m = meter()
        m.onRoutesSet(home); m.onGuiding()
        m.onRoutesSet(work); m.onGuiding()
        assertEquals(2, reported.size)
        m.onArrived()
        m.onGuiding() // parked, GPS still running
        assertNull(m.tripId)
        assertEquals(2, reported.size)
        m.onRoutesSet(work); m.onGuiding()
        assertEquals(3, reported.toSet().size)
    }

    @Test fun aRecreatedScreenContinuesTheTrip() {
        meter().apply { onRoutesSet(home); onGuiding(); onStopped() }
        time += 60_000
        val second = meter().apply { onRoutesSet(home); onGuiding(); onStopped() }
        assertNull(second.tripId)
        assertEquals("same id, which the API counts once", 1, reported.toSet().size)
        time += TripMeter.RESUME_MILLIS
        meter().apply { onRoutesSet(home); onGuiding() }
        assertEquals(2, reported.toSet().size)
        assertNotEquals(reported.first(), reported.last())
    }

    @Test fun reportsTheIdAndRetriesServerErrors() {
        MockWebServer().use { server ->
            listOf(503, 200).forEach { server.enqueue(MockResponse().setResponseCode(it)) }
            val delays = mutableListOf<Long>()
            TripReporter { delay, action -> delays += delay; action() }.report(server.url("/").toString().trimEnd('/'), "pk.x", "id-1")
            repeat(2) {
                val r = server.takeRequest(5, TimeUnit.SECONDS)!!
                assertEquals("/navigation/v1/trips?access_token=pk.x", r.path)
                assertEquals("trip=id-1", r.body.readUtf8())
            }
            assertNull("stops after success", server.takeRequest(300, TimeUnit.MILLISECONDS))
            assertEquals(listOf(10_000L), delays)
        }
    }
}

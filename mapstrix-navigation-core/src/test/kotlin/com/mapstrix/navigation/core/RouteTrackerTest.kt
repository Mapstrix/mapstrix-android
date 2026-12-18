package com.mapstrix.navigation.core

import com.mapstrix.api.directions.v5.models.DirectionsResponse
import com.mapstrix.api.directions.v5.models.DirectionsRoute
import com.mapstrix.api.directions.v5.models.RouteOptions
import com.mapstrix.common.location.Location
import com.mapstrix.geojson.Point
import com.mapstrix.navigation.base.trip.model.RouteProgressState
import com.mapstrix.navigation.core.reroute.RouteOptionsUpdater
import com.mapstrix.navigation.core.replay.RouteSimulator
import com.mapstrix.navigation.core.trip.RouteTracker
import com.mapstrix.navigation.core.trip.RouteTrackerUpdate
import com.mapstrix.turf.TurfConstants.UNIT_METERS
import com.mapstrix.turf.TurfMeasurement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class RouteTrackerTest {
    private fun route(name: String): DirectionsRoute =
        DirectionsResponse.fromJson(javaClass.getResource("/fixtures/$name")!!.readText()).routes()[0]

    private fun drive(tracker: RouteTracker, fixes: List<Location>) = fixes.map(tracker::update)

    @Test
    fun drivesMultiLegRouteToTheEnd() {
        val route = route("london-via-stop.json")
        val tracker = RouteTracker(route)
        assertEquals(RouteProgressState.INITIALIZED, tracker.initialProgress().currentState)
        val updates = drive(tracker, RouteSimulator(route).locations())

        assertTrue("never off-route on the route itself", updates.none { it.isOffRoute })
        assertEquals(listOf(0), updates.mapNotNull { it.arrivedAtWaypointLegIndex })
        assertEquals(1, updates.count { it.arrivedAtFinalDestination })
        assertEquals(RouteProgressState.COMPLETE, updates.last().routeProgress.currentState)
        assertEquals(0.0, updates.last().routeProgress.distanceRemaining, 1.0)

        // Distance remaining only goes down (the leg change resets leg values, not route values).
        val remaining = updates.map { it.routeProgress.distanceRemaining }
        remaining.zipWithNext().forEach { (a, b) -> assertTrue("$a -> $b", b <= a + 0.5) }
        assertEquals(route.distance(), updates.first().routeProgress.distanceRemaining, 30.0)

        // Every step's instructions came out, in route order.
        val expectedVoice = route.legs().sumOf { leg -> leg.steps().sumOf { it.voiceInstructions().orEmpty().size } }
        val spoken = updates.mapNotNull { it.newVoiceInstructions }
        assertTrue("spoke ${spoken.size} of $expectedVoice", spoken.size >= expectedVoice * 0.9)
        val banners = updates.mapNotNull { it.newBannerInstructions }
        assertTrue(banners.size >= route.legs().sumOf { it.steps().count { s -> !s.bannerInstructions().isNullOrEmpty() } })
        assertNotNull(updates.first().newBannerInstructions)
    }

    @Test
    fun bannerAndVoiceFollowDistanceToTheManeuver() {
        val route = route("london-alternatives.json")
        val tracker = RouteTracker(route)
        for (u in drive(tracker, RouteSimulator(route).locations())) {
            val p = u.routeProgress
            if (p.currentState != RouteProgressState.TRACKING) continue
            val step = p.currentLegProgress.currentStepProgress
            val banner = p.bannerInstructions ?: continue
            // The banner on screen belongs to the current step, and is the closest one already due.
            val stepBanners = step.step.bannerInstructions().orEmpty()
            assertTrue(stepBanners.contains(banner))
            val due = stepBanners.filter { it.distanceAlongGeometry() >= step.distanceRemaining }
            if (due.isNotEmpty()) assertEquals(due.minOf { it.distanceAlongGeometry() }, banner.distanceAlongGeometry(), 0.001)
        }
    }

    @Test
    fun detectsOffRouteAfterTwoFixesAndRecovers() {
        val route = route("london-alternatives.json")
        val fixes = RouteSimulator(route).locations()
        val tracker = RouteTracker(route)
        val half = fixes.size / 2
        drive(tracker, fixes.subList(0, half))
        val here = fixes[half]
        val away = { m: Double, t: Long -> TurfMeasurement.destination(here.toPoint(), m, (here.bearing!! + 90) % 360, UNIT_METERS)
            .let { here.copy(latitude = it.latitude(), longitude = it.longitude(), timestamp = here.timestamp + t) } }

        val first = tracker.update(away(120.0, 1000))
        assertFalse("one fix is not enough", first.isOffRoute)
        val second = tracker.update(away(150.0, 2000))
        assertTrue(second.isOffRoute)
        assertTrue(second.offRouteChanged)
        assertEquals(RouteProgressState.OFF_ROUTE, second.routeProgress.currentState)
        assertNull("no instructions while off-route", second.newVoiceInstructions)
        assertFalse(tracker.update(away(160.0, 3000)).offRouteChanged)

        val back = tracker.update(fixes[half + 2])
        assertFalse(back.isOffRoute)
        assertTrue(back.offRouteChanged)
        assertEquals(RouteProgressState.TRACKING, back.routeProgress.currentState)
    }

    @Test
    fun gpsNoiseAndSingleJumpsDoNotTriggerOffRoute() {
        val route = route("london-via-stop.json")
        val rnd = Random(42)
        val truth = RouteSimulator(route).locations()
        val noisy = truth.mapIndexed { i, l ->
            val jitter = if (i == 40) 250.0 else rnd.nextDouble(0.0, 15.0)
            val p = TurfMeasurement.destination(l.toPoint(), jitter, rnd.nextDouble(0.0, 360.0), UNIT_METERS)
            l.copy(latitude = p.latitude(), longitude = p.longitude(), horizontalAccuracy = 12.0)
        }
        val updates = drive(RouteTracker(route), noisy)
        assertTrue(updates.none { it.isOffRoute })
        assertEquals(1, updates.count { it.arrivedAtFinalDestination })
        // Snapping pulls the noisy fixes back towards the true path.
        val tracked = updates.indices.filter { updates[it].routeProgress.currentState == RouteProgressState.TRACKING && it != 40 }
        fun err(a: Location, b: Location) = TurfMeasurement.distance(a.toPoint(), b.toPoint(), UNIT_METERS)
        val rawError = tracked.map { err(noisy[it], truth[it]) }.average()
        val snappedError = tracked.map { err(updates[it].enhancedLocation, truth[it]) }.average()
        assertTrue("snapped $snappedError vs raw $rawError", snappedError < rawError * 0.75)
    }

    @Test
    fun loopRouteDoesNotArriveWhileWaitingNearTheStart() {
        // Test routes start and end at the test centre, 5 m apart. Waiting in the car park, off the route
        // line, used to match the end of the loop and report arrival before the drive began.
        val route = route("aberystwyth-loop.json")
        val start = RouteSimulator(route).locations().first()
        val centre = Point.fromLngLat(-4.081118, 52.411708)
        val spots = listOf(centre) + listOf(40.0, 60.0, 90.0).flatMap { d ->
            (0 until 360 step 30).map { b -> TurfMeasurement.destination(start.toPoint(), d, b.toDouble(), UNIT_METERS) }
        }
        for (spot in spots) {
            val tracker = RouteTracker(route)
            val fix = start.copy(latitude = spot.latitude(), longitude = spot.longitude(), speed = 0.0, bearing = null)
            val updates = (0 until 5).map { tracker.update(fix.copy(timestamp = fix.timestamp + it * 1000L)) }
            assertFalse("arrived while waiting at $spot", updates.any { it.arrivedAtFinalDestination })
            assertTrue(updates.last().routeProgress.distanceRemaining > route.distance() - 500)
        }
        // Driving the whole loop still arrives once, at the end.
        val tracker = RouteTracker(route)
        val drive = drive(tracker, RouteSimulator(route).locations())
        assertEquals(1, drive.count { it.arrivedAtFinalDestination })
    }

    @Test
    fun startingAwayFromTheRouteIsOffRoute() {
        val route = route("london-alternatives.json")
        val start = RouteSimulator(route).locations().first()
        val far = TurfMeasurement.destination(start.toPoint(), 400.0, 180.0, UNIT_METERS)
        val tracker = RouteTracker(route)
        val fix = start.copy(latitude = far.latitude(), longitude = far.longitude())
        tracker.update(fix)
        val u = tracker.update(fix.copy(timestamp = fix.timestamp + 1000))
        assertTrue(u.isOffRoute)
        assertEquals(far, Point.fromLngLat(u.enhancedLocation.longitude, u.enhancedLocation.latitude))
    }

    @Test
    fun rerouteKeepsUnreachedPassThroughPointsAndStops() {
        val route = route("london-through-points.json")
        val coords = listOf(
            Point.fromLngLat(-0.1276, 51.5072), Point.fromLngLat(-0.1195, 51.5033),
            Point.fromLngLat(-0.1050, 51.5090), Point.fromLngLat(-0.0877, 51.5081),
        )
        val options = RouteOptions.builder().applyDefaultNavigationOptions().coordinatesList(coords)
            .waypointIndicesList(listOf(0, 3)).waypointNamesList(listOf("Home", "Office")).build()
        val vias = route.legs()[0].viaWaypoints()!!
        assertEquals(listOf(1, 2), vias.map { it.waypointIndex() })

        val fixes = RouteSimulator(route).locations()
        val tracker = RouteTracker(route)
        var last: RouteTrackerUpdate? = null
        for (f in fixes) {
            last = tracker.update(f)
            if (last.routeProgress.currentLegProgress.distanceTraveled > vias[0].distanceFromStart() + 100) break
        }
        val here = last!!.enhancedLocation
        val updated = RouteOptionsUpdater.update(options, last.routeProgress, here)
        assertEquals(listOf(Point.fromLngLat(here.longitude, here.latitude), coords[2], coords[3]), updated.coordinatesList())
        assertEquals(listOf(0, 2), updated.waypointIndicesList())
        assertEquals(listOf("", "Office"), updated.waypointNamesList())
        assertEquals(here.bearing!!, updated.bearingsList()!![0]!!.angle, 0.001)
        assertNull(updated.bearingsList()!![1])
    }

    @Test
    fun rerouteOnSecondLegDropsFinishedStops() {
        val route = route("london-via-stop.json")
        val coords = listOf(Point.fromLngLat(-0.1276, 51.5072), Point.fromLngLat(-0.1195, 51.5033), Point.fromLngLat(-0.0877, 51.5081))
        val options = RouteOptions.builder().applyDefaultNavigationOptions().coordinatesList(coords)
            .waypointNamesList(listOf("Start", "Waterloo Bridge", "Finish")).build()
        val tracker = RouteTracker(route)
        var last: RouteTrackerUpdate? = null
        for (f in RouteSimulator(route).locations()) {
            last = tracker.update(f)
            if (last.routeProgress.currentLegProgress.legIndex == 1 && last.routeProgress.currentLegProgress.distanceTraveled > 200) break
        }
        val updated = RouteOptionsUpdater.update(options, last!!.routeProgress, last.enhancedLocation)
        assertEquals(2, updated.coordinatesList().size)
        assertEquals(coords[2], updated.coordinatesList()[1])
        assertEquals(listOf("", "Finish"), updated.waypointNamesList())
    }
}

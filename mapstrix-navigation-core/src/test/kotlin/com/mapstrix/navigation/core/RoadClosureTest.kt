package com.mapstrix.navigation.core

import com.mapstrix.api.directions.v5.models.DirectionsResponse
import com.mapstrix.api.directions.v5.models.DirectionsRoute
import com.mapstrix.api.directions.v5.models.RouteOptions
import com.mapstrix.geojson.Point
import com.mapstrix.navigation.core.replay.RouteSimulator
import com.mapstrix.navigation.core.trip.RouteTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoadClosureTest {
    private fun incident(start: Int, end: Int, closed: Boolean = true) =
        """{"id":"a","type":"road_closure","closed":$closed,"description":"Closed","affected_road_names":["A1"],"geometry_index_start":$start,"geometry_index_end":$end}"""

    /** The two-leg London route with incidents on each leg. */
    private fun route(vararg incidents: String): DirectionsRoute {
        val marker = "\"via_waypoints\":[]"
        val parts = javaClass.getResource("/fixtures/london-via-stop.json")!!.readText().split(marker).toMutableList()
        incidents.forEachIndexed { i, list -> parts[i] += "\"incidents\":[$list]," }
        return DirectionsResponse.fromJson(parts.joinToString(marker)).routes()[0]
    }

    @Test
    fun warnsOnceAndCountsDownAcrossAStop() {
        // 20 points into the second leg: seen from the first leg, before the stop.
        val route = route("", incident(20, 25))
        val updates = RouteSimulator(route).locations().map(RouteTracker(route)::update)
        val new = updates.withIndex().filter { it.value.newRoadClosure != null }
        assertEquals(1, new.size)
        assertTrue(new[0].value.newRoadClosure!!.distance in 600.0..800.0)
        val shown = updates.withIndex().filter { it.value.routeProgress.upcomingRoadClosure != null }
        assertEquals("shown without gaps", (new[0].index until new[0].index + shown.size).toList(), shown.map { it.index })
        val distances = shown.map { it.value.routeProgress.upcomingRoadClosure!!.distance }
        distances.zipWithNext().forEach { (a, b) -> assertTrue("$a -> $b", b <= a + 1) }
        assertEquals(0.0, distances.last(), 0.0)
        assertNull(updates.last().routeProgress.upcomingRoadClosure)
    }

    @Test
    fun ignoresOpenRoadsAndIndicesOffTheRoute() {
        for (route in listOf(route(incident(20, 25, closed = false)), route())) {
            assertFalse(RouteSimulator(route).locations().map(RouteTracker(route)::update).any { it.routeProgress.upcomingRoadClosure != null })
        }
        val outside = route(incident(5000, 9000))
        RouteSimulator(outside).locations().forEach(RouteTracker(outside)::update)
    }

    @Test
    fun asksForADetourOnlyWhenTold() {
        val options = RouteOptions.builder().applyDefaultNavigationOptions().coordinatesList(listOf(Point.fromLngLat(-0.1, 51.5), Point.fromLngLat(-0.2, 51.5))).build()
        assertFalse(options.queryParameters().any { it.first == "closures" })
        assertTrue("closures" to "avoid" in options.toBuilder().avoidRoadClosures(true).build().queryParameters())
    }
}

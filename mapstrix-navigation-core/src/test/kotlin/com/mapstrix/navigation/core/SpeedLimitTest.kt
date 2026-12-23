package com.mapstrix.navigation.core

import com.mapstrix.api.directions.v5.models.DirectionsResponse
import com.mapstrix.api.directions.v5.models.DirectionsRoute
import com.mapstrix.api.directions.v5.models.RouteOptions
import com.mapstrix.geojson.Point
import com.mapstrix.navigation.core.replay.RouteSimulator
import com.mapstrix.navigation.core.trip.LegGeometry
import com.mapstrix.navigation.core.trip.RouteTracker
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedLimitTest {
    /** The two-leg London route with limits on its first leg: 20 mph up to [change], then unknown. */
    private fun route(change: Int, limits: String = List(2000) { if (it < change) """{"speed":20,"unit":"mph"}""" else """{"unknown":true}""" }.joinToString(",")): DirectionsRoute {
        val marker = "\"via_waypoints\":[]"
        val parts = javaClass.getResource("/fixtures/london-via-stop.json")!!.readText().split(marker).toMutableList()
        parts[0] += """"annotation":{"maxspeed":[$limits]},"""
        return DirectionsResponse.fromJson(parts.joinToString(marker)).routes()[0]
    }

    @Test
    fun followsTheRoadAndIsNullWhereUnknown() {
        val route = route(20)
        val tracker = RouteTracker(route)
        assertNull(tracker.initialProgress().currentLegProgress.currentSpeedLimit)
        val change = LegGeometry.build(route.legs()[0].steps(), 6).cumulative[20]
        var known = 0
        var unknown = 0
        for (location in RouteSimulator(route).locations()) {
            val leg = tracker.update(location).routeProgress.currentLegProgress
            // Step distances and the line differ by a few metres.
            if (leg.legIndex == 0 && abs(leg.distanceTraveled - change) < 15) continue
            if (leg.legIndex == 0 && leg.distanceTraveled < change) {
                known++
                assertEquals(20, leg.currentSpeedLimit?.speed())
                assertEquals("mph", leg.currentSpeedLimit?.unit())
            } else {
                unknown++
                assertNull(leg.currentSpeedLimit)
            }
        }
        assertTrue("$known known, $unknown unknown", known > 3 && unknown > 3)
    }

    @Test
    fun nullOffTheRoute() {
        val route = route(2000)
        val tracker = RouteTracker(route)
        val start = RouteSimulator(route).locations()[3]
        assertNotNull(tracker.update(start).routeProgress.currentLegProgress.currentSpeedLimit)
        val away = start.copy(latitude = start.latitude + 0.01)
        tracker.update(away)
        assertNull(tracker.update(away).routeProgress.currentLegProgress.currentSpeedLimit)
    }

    @Test
    fun readsNoLimit() {
        val legs = route(0, """{"none":true},{"speed":50,"unit":"km/h"},{}""").legs()
        val limits = legs[0].annotation()!!.maxspeed()!!
        assertEquals(true, limits[0].none())
        assertEquals("km/h", limits[1].unit())
        assertNull(limits[2].speed())
        assertNull(legs[1].annotation())
    }

    @Test
    fun navigationRequestsAskForLimits() {
        val points = listOf(Point.fromLngLat(-0.1, 51.5), Point.fromLngLat(-0.2, 51.5))
        val asked = "annotations" to "maxspeed"
        assertTrue(asked in RouteOptions.builder().applyDefaultNavigationOptions().coordinatesList(points).build().queryParameters())
        assertFalse(asked in RouteOptions.builder().coordinatesList(points).build().queryParameters())
    }
}

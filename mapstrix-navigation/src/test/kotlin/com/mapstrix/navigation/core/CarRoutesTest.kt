package com.mapstrix.navigation.core

import com.mapstrix.geojson.Point
import com.mapstrix.navigation.ui.NavigationWaypoint
import org.junit.Assert.assertEquals
import org.junit.Test

class CarRoutesTest {
    @Test
    fun `routes survive being stored`() {
        val routes = listOf(
            CarRoute("1", "Route 1 “A&B”", NavigationWaypoint(Point.fromLngLat(-0.1, 51.5), "Goodmayes"), "7 miles",
                listOf(NavigationWaypoint(Point.fromLngLat(0.1, 51.6), null, false), NavigationWaypoint(Point.fromLngLat(0.2, 51.7)))),
            CarRoute("2", "Plain", NavigationWaypoint(Point.fromLngLat(1.0, 52.0))),
        )
        assertEquals(routes, CarRoutes.decode(CarRoutes.encode(routes)))
    }

    @Test
    fun `unreadable storage is an empty list`() {
        for (bad in listOf("", "{}", "[{}]", "[1]")) assertEquals(bad, emptyList<CarRoute>(), CarRoutes.decode(bad))
    }
}

package com.mapstrix.navigation.car

import androidx.car.app.model.Distance
import androidx.car.app.navigation.model.Maneuver
import com.mapstrix.geojson.Point
import com.mapstrix.navigation.core.CarRoute
import com.mapstrix.navigation.ui.NavigationWaypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CarAppTest {
    @Test
    fun `reads navigation requests from other apps`() {
        assertEquals(NavigationRequest(Point.fromLngLat(-0.1276, 51.5072), null), NavigationRequest.parse("geo:51.5072,-0.1276"))
        assertEquals(NavigationRequest(null, "Big Ben, London"), NavigationRequest.parse("geo:0,0?q=Big+Ben%2C+London&mode=d&intent=navigation"))
        assertEquals(NavigationRequest(Point.fromLngLat(2.2, 1.1), "Starbucks on Main Street"), NavigationRequest.parse("geo:1.1,2.2?q=Starbucks+on+Main+Street&mode=w"))
        assertEquals(NavigationRequest(null, "100% Pizza"), NavigationRequest.parse("geo:0,0?q=100% Pizza"))
        for (bad in listOf(null, "", "geo:", "geo:0,0", "geo:95,0", "https://example.com", "geo:0,0?q=")) assertNull(bad, NavigationRequest.parse(bad))
    }

    private fun loop(id: String, lng: Double, lat: Double) = CarRoute(id, id, NavigationWaypoint(Point.fromLngLat(lng, lat)),
        waypoints = listOf(NavigationWaypoint(Point.fromLngLat(lng, lat + 0.01), separatesLegs = false)))

    @Test
    fun `built-in routes follow the app's own, nearest first`() {
        val leeds = loop("leeds", -1.55, 53.8)
        val london = loop("london", -0.12, 51.5)
        val york = loop("york", -1.08, 53.96)
        val built = listOf(london, york, leeds)
        val nearLeeds = Point.fromLngLat(-1.6, 53.8)
        assertEquals(listOf(leeds, york, london), CarRouteList.of(emptyList(), built, nearLeeds))
        assertEquals("the app's copy wins", listOf(london.copy(title = "Mine"), leeds, york), CarRouteList.of(listOf(london.copy(title = "Mine")), built, nearLeeds))
        assertEquals("position not known yet", built, CarRouteList.of(emptyList(), built, null))
    }

    @Test
    fun `previews only routes that are far away`() {
        val london = loop("london", -0.12, 51.5)
        assertEquals(Point.fromLngLat(-0.12, 51.51), CarRouteList.previewStart(london, Point.fromLngLat(-122.08, 37.42)))
        assertNull(CarRouteList.previewStart(london, Point.fromLngLat(-0.2, 51.5)))
        assertNull(CarRouteList.previewStart(london.copy(waypoints = emptyList()), Point.fromLngLat(-122.08, 37.42)))
    }

    @Test
    fun `reads the first place found`() {
        assertEquals(Point.fromLngLat(-0.12, 51.5) to "Westminster", PlaceSearch.parse("""{"features":[{"center":[-0.12,51.5],"text":"Westminster"}]}"""))
        assertNull(PlaceSearch.parse("""{"features":[]}"""))
        assertNull(PlaceSearch.parse("oops"))
    }

    @Test
    fun `dashboard turns match the banner`() {
        fun type(type: String?, modifier: String?, exit: Int? = null, side: String = "left") = CarInstructions.maneuverType(type, modifier, side, exit)
        assertEquals(Maneuver.TYPE_TURN_NORMAL_LEFT, type("turn", "left"))
        assertEquals(Maneuver.TYPE_TURN_SHARP_RIGHT, type("end of road", "sharp right"))
        assertEquals(Maneuver.TYPE_STRAIGHT, type("continue", "straight"))
        assertEquals(Maneuver.TYPE_U_TURN_RIGHT, type("turn", "uturn"))
        assertEquals(Maneuver.TYPE_U_TURN_LEFT, type("turn", "uturn", side = "right"))
        assertEquals(Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CW, type("roundabout", "right", exit = 3))
        assertEquals(Maneuver.TYPE_ROUNDABOUT_ENTER_CW, type("roundabout", "right"))
        assertEquals(Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CCW, type("rotary", "right", exit = 1, side = "right"))
        assertEquals(Maneuver.TYPE_MERGE_LEFT, type("merge", "slight left"))
        assertEquals(Maneuver.TYPE_DESTINATION_RIGHT, type("arrive", "right"))
        assertEquals(Maneuver.TYPE_DESTINATION, type("arrive", null))
    }

    @Test
    fun `distances round as they do on the phone`() {
        fun check(meters: Double, units: String, value: Double, unit: Int) = CarInstructions.distance(meters, units).let {
            assertEquals(value, it.displayDistance, 0.0)
            assertEquals(unit, it.displayUnit)
        }
        check(100.0, "imperial", 100.0, Distance.UNIT_YARDS)
        check(804.7, "imperial", 0.5, Distance.UNIT_MILES_P1)
        check(1609.344, "imperial", 1.0, Distance.UNIT_MILES)
        check(48_280.0, "imperial", 30.0, Distance.UNIT_MILES)
        check(250.0, "metric", 250.0, Distance.UNIT_METERS)
        check(2_300.0, "metric", 2.3, Distance.UNIT_KILOMETERS_P1)
    }
}

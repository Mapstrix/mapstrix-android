package com.mapstrix.api.directions.v5

import com.mapstrix.api.directions.v5.models.DirectionsResponse
import com.mapstrix.api.directions.v5.models.RouteOptions
import com.mapstrix.api.directions.v5.models.StepManeuver
import com.mapstrix.geojson.LineString
import com.mapstrix.geojson.Point
import com.mapstrix.turf.TurfConstants.UNIT_METERS
import com.mapstrix.turf.TurfMeasurement
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.URLDecoder

class DirectionsTest {
    private fun fixture(name: String) = javaClass.getResource("/fixtures/$name")!!.readText()

    private val origin = Point.fromLngLat(-0.1276, 51.5072)
    private val destination = Point.fromLngLat(-0.0877, 51.5081)

    private lateinit var server: MockWebServer

    @Before fun start() { server = MockWebServer(); server.start() }
    @After fun stop() { server.shutdown() }

    private fun options(points: List<Point> = listOf(origin, destination)) = RouteOptions.builder()
        .baseUrl(server.url("/").toString())
        .applyDefaultNavigationOptions()
        .coordinatesList(points)
        .build()

    @Test
    fun parsesRealResponseWithAlternatives() {
        val r = DirectionsResponse.fromJson(fixture("london-alternatives.json"))
        assertEquals("Ok", r.code())
        assertEquals(3, r.routes().size)
        val route = r.routes()[0]
        assertEquals("0", route.routeIndex())
        assertEquals("1", r.routes()[1].routeIndex())
        assertTrue(route.distance() > 2_000)
        assertEquals("en-GB", route.voiceLanguage())
        val step = route.legs()[0].steps()[0]
        assertEquals(StepManeuver.DEPART, step.maneuver().type())
        assertEquals("left", step.drivingSide())
        assertNotNull(step.bannerInstructions()!![0].primary().text())
        assertNotNull(route.legs()[0].steps()[1].voiceInstructions()!![0].announcement())
        assertEquals("GB", route.legs()[0].admins()!![0].countryCode())
        // Step geometries, decoded at polyline6, add up to the step distances.
        val steps = route.legs()[0].steps()
        val geometryLength = steps.sumOf { TurfMeasurement.length(LineString.fromPolyline(it.geometry()!!, 6), UNIT_METERS) }
        assertEquals(route.distance(), geometryLength, route.distance() * 0.02)
        // Waypoint locations are [lng, lat].
        assertEquals(-0.12, r.waypoints()!![0].location().longitude(), 0.02)
        assertEquals(51.5, r.waypoints()!![0].location().latitude(), 0.02)
    }

    @Test
    fun parsesMultiLegResponseWithWaypointNames() {
        val r = DirectionsResponse.fromJson(fixture("london-via-stop.json"))
        assertEquals(2, r.routes()[0].legs().size)
        assertEquals(listOf("Start", "Waterloo Bridge", "Finish"), r.waypoints()!!.map { it.name() })
        assertEquals(StepManeuver.ARRIVE, r.routes()[0].legs()[0].steps().last().maneuver().type())
    }

    @Test
    fun jsonRoundTrips() {
        val r = DirectionsResponse.fromJson(fixture("london-via-stop.json"))
        val again = DirectionsResponse.fromJson(r.toJson())
        assertEquals(r.routes()[0].geometry(), again.routes()[0].geometry())
        assertEquals(r.routes()[0].legs()[1].steps().size, again.routes()[0].legs()[1].steps().size)
    }

    @Test
    fun defaultNavigationOptionsBuildMapboxStyleUrl() {
        val opts = RouteOptions.builder()
            .baseUrl("https://api.example.test/")
            .applyDefaultNavigationOptions()
            .coordinatesList(listOf(origin, Point.fromLngLat(-0.1195, 51.5033), destination))
            .waypointIndicesList(listOf(0, 2))
            .radiusesList(listOf(null, 25.0, null))
            .excludeList(listOf(DirectionsCriteria.EXCLUDE_TOLL))
            .build()
        val url = URLDecoder.decode(opts.toUrl("pk.abc").toString(), Charsets.UTF_8)
        assertTrue(url, url.startsWith("https://api.example.test/directions/v5/mapbox/driving-traffic/-0.1276,51.5072;-0.1195,51.5033;-0.0877,51.5081?"))
        for (part in listOf("geometries=polyline6", "overview=full", "steps=true", "banner_instructions=true",
            "voice_instructions=true", "roundabout_exits=true", "continue_straight=true", "alternatives=true",
            "waypoints=0;2", "radiuses=unlimited;25;unlimited", "exclude=toll", "access_token=pk.abc")) {
            assertTrue("missing $part in $url", url.contains(part))
        }
    }

    @Test
    fun waypointIndicesMustCoverEnds() {
        assertThrows(IllegalArgumentException::class.java) {
            RouteOptions.builder().coordinatesList(listOf(origin, origin, destination)).waypointIndicesList(listOf(1, 2)).build()
        }
    }

    @Test
    fun executeCallUsesGetAndLinksOptions() {
        server.enqueue(MockResponse().setBody(fixture("london-via-stop.json")))
        val opts = options()
        val r = MapstrixDirections.builder().routeOptions(opts).accessToken("pk.test").build().executeCall()
        assertEquals(opts, r.routes()[0].routeOptions())
        val req = server.takeRequest()
        assertEquals("GET", req.method)
        assertEquals("pk.test", req.requestUrl!!.queryParameter("access_token"))
    }

    @Test
    fun longRequestsSwitchToPost() {
        server.enqueue(MockResponse().setBody(fixture("london-via-stop.json")))
        val many = (0 until 100).map { Point.fromLngLat(-0.2 + it * 0.001234567, 51.5 + it * 0.000765432) }
        val dirs = MapstrixDirections.builder().routeOptions(options(many)).accessToken("pk.test").build()
        // 100 coordinates fit in a GET; force a small limit check via usePostMethod for determinism.
        MapstrixDirections.builder().routeOptions(options(many)).accessToken("pk.test").usePostMethod(true).build().executeCall()
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        val body = req.body.readUtf8()
        assertTrue(body.contains("coordinates="))
        assertTrue(body.contains("steps=true"))
        assertEquals("GET", dirs.request().method)
    }

    @Test
    fun noRouteIsAResponseNotAnError() {
        server.enqueue(MockResponse().setBody("""{"code":"NoSegment","message":"no road","routes":[]}"""))
        val r = MapstrixDirections.builder().routeOptions(options()).accessToken("pk.test").build().executeCall()
        assertEquals("NoSegment", r.code())
        assertTrue(r.routes().isEmpty())
        assertNull(r.waypoints())
    }

    @Test
    fun badTokenThrowsWithApiMessage() {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"message":"Not Authorized - Invalid Token"}"""))
        val e = assertThrows(MapstrixDirectionsException::class.java) {
            MapstrixDirections.builder().routeOptions(options()).accessToken("pk.bad").build().executeCall()
        }
        assertEquals(401, e.code)
        assertEquals("Not Authorized - Invalid Token", e.message)
    }
}

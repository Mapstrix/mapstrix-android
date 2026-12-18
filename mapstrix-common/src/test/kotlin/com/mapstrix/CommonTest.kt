package com.mapstrix

import com.mapstrix.common.Mapstrix
import com.mapstrix.common.MapstrixOptions
import com.mapstrix.geojson.LineString
import com.mapstrix.geojson.Point
import com.mapstrix.geojson.utils.PolylineUtils
import com.mapstrix.turf.TurfConstants.UNIT_METERS
import com.mapstrix.turf.TurfMeasurement
import com.mapstrix.turf.TurfMisc
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CommonTest {
    @Test
    fun decodesGoogleReferencePolyline() {
        // The example from Google's polyline algorithm docs.
        val pts = PolylineUtils.decode("_p~iF~ps|U_ulLnnqC_mqNvxq`@", 5)
        assertEquals(3, pts.size)
        assertEquals(38.5, pts[0].latitude(), 1e-9)
        assertEquals(-120.2, pts[0].longitude(), 1e-9)
        assertEquals(43.252, pts[2].latitude(), 1e-9)
        assertEquals(-126.453, pts[2].longitude(), 1e-9)
    }

    @Test
    fun polylineRoundTripsAtPrecision6() {
        val line = listOf(Point.fromLngLat(-0.127758, 51.507351), Point.fromLngLat(-0.087700, 51.508100), Point.fromLngLat(-0.1, 51.49))
        val encoded = LineString.fromLngLats(line).toPolyline(6)
        assertEquals(line, LineString.fromPolyline(encoded, 6).coordinates())
    }

    @Test
    fun haversineMatchesKnownDistance() {
        // Big Ben to Tower Bridge is about 3.4 km as the crow flies.
        val d = TurfMeasurement.distance(Point.fromLngLat(-0.1246, 51.5007), Point.fromLngLat(-0.0754, 51.5055), UNIT_METERS)
        assertEquals(3_440.0, d, 60.0)
    }

    @Test
    fun destinationAndBearingAreInverse() {
        val start = Point.fromLngLat(-2.2426, 53.4808)
        val end = TurfMeasurement.destination(start, 500.0, 45.0, UNIT_METERS)
        assertEquals(500.0, TurfMeasurement.distance(start, end, UNIT_METERS), 0.01)
        assertEquals(45.0, TurfMeasurement.bearing(start, end), 0.01)
    }

    @Test
    fun nearestPointOnLineSnapsToSegment() {
        val a = Point.fromLngLat(-0.1, 51.5)
        val b = TurfMeasurement.destination(a, 200.0, 90.0, UNIT_METERS)
        val c = TurfMeasurement.destination(b, 200.0, 0.0, UNIT_METERS)
        val mid = TurfMeasurement.destination(a, 100.0, 90.0, UNIT_METERS)
        val off = TurfMeasurement.destination(mid, 15.0, 180.0, UNIT_METERS)
        val r = TurfMisc.nearestPointOnLine(off, listOf(a, b, c), UNIT_METERS)
        assertEquals(0, r.index())
        assertEquals(15.0, r.distance(), 0.2)
        assertEquals(100.0, r.location(), 0.2)
        // On the second segment, location counts the first segment's length too.
        val r2 = TurfMisc.nearestPointOnLine(TurfMeasurement.destination(b, 50.0, 0.0, UNIT_METERS), listOf(a, b, c), UNIT_METERS)
        assertEquals(1, r2.index())
        assertEquals(250.0, r2.location(), 0.2)
    }

    @Test
    fun configureSetsTokenAndTrimsBaseUrl() {
        MapstrixOptions.accessToken = null
        assertThrows(IllegalStateException::class.java) { MapstrixOptions.requireAccessToken() }
        Mapstrix.configure("pk.test", "https://example.test/")
        assertEquals("pk.test", MapstrixOptions.requireAccessToken())
        assertEquals("https://example.test", MapstrixOptions.baseUrl)
        Mapstrix.configure("pk.test")
        assertEquals(MapstrixOptions.DEFAULT_BASE_URL, MapstrixOptions.baseUrl)
    }
}

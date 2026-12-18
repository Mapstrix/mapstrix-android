package com.mapstrix.navigation.ui.routeline

import android.graphics.Color
import com.mapstrix.api.directions.v5.DirectionsCriteria
import com.mapstrix.common.location.Location
import com.mapstrix.geojson.LineString
import com.mapstrix.geojson.Point
import com.mapstrix.maps.MapView
import com.mapstrix.maps.Style
import com.mapstrix.navigation.core.NavigationRoute
import com.mapstrix.turf.TurfConstants.UNIT_METERS
import com.mapstrix.turf.TurfMisc
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.Layer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.layers.PropertyFactory.lineCap
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineJoin
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.expressions.Expression.interpolate
import org.maplibre.android.style.expressions.Expression.exponential
import org.maplibre.android.style.expressions.Expression.zoom
import org.maplibre.android.style.expressions.Expression.stop
import org.maplibre.android.style.expressions.Expression.literal

/** Colours for [RouteLineView]. */
data class RouteLineOptions(
    val routeColor: Int = Color.parseColor("#2A7DE1"),
    val routeCasingColor: Int = Color.parseColor("#1A4F94"),
    val alternativeColor: Int = Color.parseColor("#9BB8DA"),
    val stopColor: Int = Color.WHITE,
    val stopStrokeColor: Int = Color.parseColor("#1A4F94"),
)

/**
 * Draws routes on the map: the primary route with a casing, alternatives underneath, and stops.
 * The part already driven disappears as you go ("vanishing route line"). Plays the role of
 * Mapbox's `MapboxRouteLineApi` + `MapboxRouteLineView`. Lines sit below the map's labels.
 */
class RouteLineView @JvmOverloads constructor(private val mapView: MapView, private val options: RouteLineOptions = RouteLineOptions()) {
    private var primary: List<Point> = emptyList()
    private var alternatives: List<List<Point>> = emptyList()
    private var stops: List<Point> = emptyList()
    private var cursor = 0

    fun setNavigationRoutes(routes: List<NavigationRoute>) {
        primary = routes.firstOrNull()?.let(::points).orEmpty()
        alternatives = routes.drop(1).map(::points)
        stops = routes.firstOrNull()?.directionsRoute?.legs()?.mapNotNull { leg -> leg.steps().lastOrNull()?.maneuver()?.location() }.orEmpty()
        cursor = 0
        render(primary)
    }

    fun clear() = setNavigationRoutes(emptyList())

    /** Trim the primary line to start at [location] (call with the enhanced, snapped location). */
    fun updateWithLocation(location: Location) {
        if (primary.size < 2) return
        val from = (cursor - 2).coerceAtLeast(0)
        val to = (cursor + 200).coerceAtMost(primary.size - 1)
        val near = TurfMisc.nearestPointOnLine(location.toPoint(), primary.subList(from, to + 1), UNIT_METERS)
        if (near.distance() > 50) return
        cursor = from + near.index()
        render(listOf(near.point()) + primary.subList(cursor + 1, primary.size))
    }

    private fun points(route: NavigationRoute): List<Point> {
        val geometry = route.directionsRoute.geometry() ?: return emptyList()
        val precision = DirectionsCriteria.precision(route.routeOptions.geometries())
        return LineString.fromPolyline(geometry, precision).coordinates()
    }

    private fun render(remaining: List<Point>) {
        mapView.mapstrixMap.getStyle { style -> draw(style, remaining) }
    }

    private fun draw(style: Style, remaining: List<Point>) {
        val s = style.maplibreStyle
        ensureLayers(s)
        (s.getSource(SRC_ALT) as? GeoJsonSource)?.setGeoJson(lines(alternatives))
        (s.getSource(SRC_PRIMARY) as? GeoJsonSource)?.setGeoJson(lines(if (remaining.size >= 2) listOf(remaining) else emptyList()))
        (s.getSource(SRC_STOPS) as? GeoJsonSource)?.setGeoJson(pointsJson(stops))
    }

    private fun ensureLayers(s: org.maplibre.android.maps.Style) {
        if (s.getSource(SRC_PRIMARY) != null) return
        s.addSource(GeoJsonSource(SRC_ALT, EMPTY))
        s.addSource(GeoJsonSource(SRC_PRIMARY, EMPTY))
        s.addSource(GeoJsonSource(SRC_STOPS, EMPTY))
        val width = { base: Float -> interpolate(exponential(1.5f), zoom(), stop(10, literal(base * 0.4f)), stop(14, literal(base)), stop(18, literal(base * 2.5f))) }
        val below = s.layers.firstOrNull { it is SymbolLayer }?.id
        fun add(layer: Layer) = if (below != null) s.addLayerBelow(layer, below) else s.addLayer(layer)
        add(LineLayer(LAYER_ALT, SRC_ALT).withProperties(lineColor(options.alternativeColor), lineWidth(width(6f)), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND)))
        add(LineLayer(LAYER_CASING, SRC_PRIMARY).withProperties(lineColor(options.routeCasingColor), lineWidth(width(9f)), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND)))
        add(LineLayer(LAYER_PRIMARY, SRC_PRIMARY).withProperties(lineColor(options.routeColor), lineWidth(width(6f)), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND)))
        add(CircleLayer(LAYER_STOPS, SRC_STOPS).withProperties(circleColor(options.stopColor), circleRadius(6f), circleStrokeColor(options.stopStrokeColor), circleStrokeWidth(3f)))
    }

    private companion object {
        const val SRC_PRIMARY = "mapstrix-route-primary"
        const val SRC_ALT = "mapstrix-route-alternatives"
        const val SRC_STOPS = "mapstrix-route-stops"
        const val LAYER_PRIMARY = "mapstrix-route-primary"
        const val LAYER_CASING = "mapstrix-route-primary-casing"
        const val LAYER_ALT = "mapstrix-route-alternatives"
        const val LAYER_STOPS = "mapstrix-route-stops"
        const val EMPTY = """{"type":"FeatureCollection","features":[]}"""

        fun coords(points: List<Point>) = points.joinToString(",", "[", "]") { "[${it.longitude()},${it.latitude()}]" }

        fun lines(lines: List<List<Point>>) = lines.filter { it.size >= 2 }.joinToString(",", """{"type":"FeatureCollection","features":[""", "]}") {
            """{"type":"Feature","properties":{},"geometry":{"type":"LineString","coordinates":${coords(it)}}}"""
        }

        fun pointsJson(points: List<Point>) = points.joinToString(",", """{"type":"FeatureCollection","features":[""", "]}") {
            """{"type":"Feature","properties":{},"geometry":{"type":"Point","coordinates":[${it.longitude()},${it.latitude()}]}}"""
        }
    }
}

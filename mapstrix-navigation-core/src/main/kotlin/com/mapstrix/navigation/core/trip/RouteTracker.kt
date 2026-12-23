package com.mapstrix.navigation.core.trip

import com.mapstrix.api.directions.v5.DirectionsCriteria
import com.mapstrix.api.directions.v5.models.BannerInstructions
import com.mapstrix.api.directions.v5.models.DirectionsRoute
import com.mapstrix.api.directions.v5.models.LegStep
import com.mapstrix.api.directions.v5.models.MaxSpeed
import com.mapstrix.api.directions.v5.models.VoiceInstructions
import com.mapstrix.common.location.Location
import com.mapstrix.geojson.LineString
import com.mapstrix.geojson.Point
import com.mapstrix.navigation.base.trip.model.RouteLegProgress
import com.mapstrix.navigation.base.trip.model.RouteProgress
import com.mapstrix.navigation.base.trip.model.RouteProgressState
import com.mapstrix.navigation.base.trip.model.RouteStepProgress
import com.mapstrix.navigation.base.trip.model.UpcomingRoadClosure
import com.mapstrix.turf.TurfConstants.UNIT_METERS
import com.mapstrix.turf.TurfMeasurement
import com.mapstrix.turf.TurfMisc

/** Tuning for [RouteTracker]. Distances in metres. */
data class RouteTrackerOptions(
    /** Never call the user off-route closer than this to the route. */
    val offRouteMinimumDistance: Double = 30.0,
    /** Always call the user off-route further than this (after [offRouteConsecutiveUpdates] fixes). */
    val offRouteMaximumDistance: Double = 100.0,
    /** Off-route threshold grows with GPS inaccuracy: `accuracy × factor`, clamped to the two limits above. */
    val offRouteAccuracyFactor: Double = 1.5,
    /** Fixes in a row beyond the threshold before declaring off-route; filters single GPS jumps. */
    val offRouteConsecutiveUpdates: Int = 2,
    /** Arrive at a waypoint when this close to the end of its leg. */
    val arrivalDistance: Double = 30.0,
    /** Move on to the next leg automatically after a waypoint arrival (Mapbox's default arrival behaviour). */
    val autoAdvanceLegs: Boolean = true,
    /** Snap the reported location onto the route while on it. */
    val snapToRoute: Boolean = true,
    /** How far ahead of the last match to search, at least. Faster speeds search further. */
    val lookaheadDistance: Double = 500.0,
    /** Warn of a road closure this far ahead, at least. Faster speeds warn a minute ahead, up to 3 km. */
    val roadClosureAlertDistance: Double = 800.0,
)

/** Everything one location update produced. "New" fields are null or false when nothing changed. */
class RouteTrackerUpdate internal constructor(
    val routeProgress: RouteProgress,
    /** Snapped to the route when on it, otherwise the raw fix. */
    val enhancedLocation: Location,
    /** Metres between the raw fix and the route. */
    val distanceFromRoute: Double,
    val isOffRoute: Boolean,
    val offRouteChanged: Boolean,
    val newBannerInstructions: BannerInstructions?,
    val newVoiceInstructions: VoiceInstructions?,
    /** Index of the leg just finished at an intermediate waypoint. */
    val arrivedAtWaypointLegIndex: Int?,
    val arrivedAtFinalDestination: Boolean,
    /** A road closure to warn of now. Each comes once. */
    val newRoadClosure: UpcomingRoadClosure? = null,
)

/**
 * The navigation engine: matches location fixes to a route and works out progress, the instruction to show,
 * what to say, off-route and arrival. Pure Kotlin and single-threaded; platform SDKs feed it fixes and
 * forward the results to their observers. Written from scratch for Mapstrix.
 */
class RouteTracker @JvmOverloads constructor(
    val route: DirectionsRoute,
    val options: RouteTrackerOptions = RouteTrackerOptions(),
    initialLegIndex: Int = 0,
) {
    private val precision = DirectionsCriteria.precision(route.routeOptions()?.geometries() ?: DirectionsCriteria.GEOMETRY_POLYLINE6)
    private val legs: List<LegGeometry> = route.legs().map { LegGeometry.build(it.steps(), precision) }
    private val legPointOffsets: IntArray = IntArray(legs.size).also { o ->
        for (i in 1 until legs.size) o[i] = o[i - 1] + legs[i - 1].points.size
    }

    init {
        require(route.legs().isNotEmpty()) { "route has no legs" }
        require(route.legs().all { it.steps().isNotEmpty() }) { "route has no steps; request it with steps(true)" }
        require(initialLegIndex in route.legs().indices) { "leg index out of range" }
    }

    var legIndex: Int = initialLegIndex
        private set

    private var along = 0.0
    private var segment = 0
    private var offRouteCount = 0
    private var offRoute = false
    private var complete = false
    private var matched = false
    private var bannerKey: Triple<Int, Int, Int>? = null
    private var currentBanner: BannerInstructions? = null
    private var lastVoice: VoiceInstructions? = null
    private val announced = HashSet<Triple<Int, Int, Int>>()
    private val warnedClosures = HashSet<Pair<Int, Int>>()

    /** Progress before any fix: start of the current leg, state INITIALIZED. */
    fun initialProgress(): RouteProgress = progress(RouteProgressState.INITIALIZED)

    /** Jump to the start of [index], for example after the user taps "skip stop". */
    fun navigateToLeg(index: Int) {
        require(index in route.legs().indices) { "leg index out of range" }
        resetLeg(index)
    }

    fun update(location: Location): RouteTrackerUpdate {
        if (complete) {
            return RouteTrackerUpdate(progress(RouteProgressState.COMPLETE), location, 0.0, false, false, null, null, null, false)
        }
        var arrivedLeg: Int? = null
        var arrivedFinal = false

        var m = match(location)
        val threshold = offRouteThreshold(location)
        val wasOffRoute = offRoute
        offRouteCount = if (m.deviation > threshold) offRouteCount + 1 else 0
        offRoute = offRouteCount >= options.offRouteConsecutiveUpdates
        if (!offRoute && m.deviation <= threshold) {
            along = if (m.global) m.along else maxOf(m.along, along)
            segment = m.segment
            matched = true
        }

        if (!offRoute && matched && legs[legIndex].length - along <= options.arrivalDistance) {
            if (legIndex < legs.size - 1) {
                arrivedLeg = legIndex
                if (options.autoAdvanceLegs) {
                    resetLeg(legIndex + 1)
                    m = match(location)
                    if (m.deviation <= threshold) { along = m.along; segment = m.segment }
                }
            } else {
                arrivedFinal = true
                complete = true
            }
        }

        val state = when {
            complete -> RouteProgressState.COMPLETE
            offRoute -> RouteProgressState.OFF_ROUTE
            !matched -> RouteProgressState.UNCERTAIN
            else -> RouteProgressState.TRACKING
        }

        val (stepIndex, stepFraction) = stepAt(legIndex, along)
        val step = route.legs()[legIndex].steps()[stepIndex]
        val stepRemaining = step.distance() * (1 - stepFraction)

        val newBanner = if (state == RouteProgressState.OFF_ROUTE) null else updateBanner(stepIndex, step, stepRemaining)
        val newVoice = if (state == RouteProgressState.OFF_ROUTE) null else updateVoice(stepIndex, step, stepRemaining)

        val closure = if (state == RouteProgressState.TRACKING) closureAhead(location.speed ?: 0.0) else null
        val newClosure = closure?.takeIf { warnedClosures.add(it.first) }?.second

        val enhanced = if (options.snapToRoute && !offRoute && m.deviation <= threshold) {
            val leg = legs[legIndex]
            val seg = segment.coerceAtMost(leg.points.size - 2).coerceAtLeast(0)
            val bearing = if (leg.points.size > 1) normalise(TurfMeasurement.bearing(leg.points[seg], leg.points[seg + 1])) else location.bearing
            location.copy(latitude = m.point.latitude(), longitude = m.point.longitude(), bearing = bearing)
        } else location

        return RouteTrackerUpdate(
            routeProgress = progress(state, closure?.second),
            enhancedLocation = enhanced,
            distanceFromRoute = m.deviation,
            isOffRoute = offRoute,
            offRouteChanged = offRoute != wasOffRoute,
            newBannerInstructions = newBanner,
            newVoiceInstructions = newVoice,
            arrivedAtWaypointLegIndex = arrivedLeg,
            arrivedAtFinalDestination = arrivedFinal,
            newRoadClosure = newClosure,
        )
    }

    private fun resetLeg(index: Int) {
        legIndex = index
        along = 0.0
        segment = 0
        offRouteCount = 0
        offRoute = false
    }

    private fun offRouteThreshold(location: Location): Double {
        val byAccuracy = (location.horizontalAccuracy ?: 0.0) * options.offRouteAccuracyFactor
        return byAccuracy.coerceIn(options.offRouteMinimumDistance, options.offRouteMaximumDistance)
    }

    private class Match(val point: Point, val segment: Int, val along: Double, val deviation: Double, val global: Boolean)

    /** Nearest point ahead of the last match; falls back to the whole leg so the user can rejoin anywhere. */
    private fun match(location: Location): Match {
        val leg = legs[legIndex]
        val p = location.toPoint()
        if (leg.points.size < 2) return Match(leg.points[0], 0, 0.0, TurfMeasurement.distance(p, leg.points[0], UNIT_METERS), false)
        val lookahead = maxOf(options.lookaheadDistance, (location.speed ?: 0.0) * 30)
        val from = (segment - 2).coerceAtLeast(0)
        var to = segment
        while (to < leg.points.size - 2 && leg.cumulative[to + 1] - leg.cumulative[segment] < lookahead) to++
        val local = leg.nearest(p, from, to).let { Match(it.point, it.segment, it.along, it.deviation, false) }
        if (local.deviation <= offRouteThreshold(location)) return local
        val global = leg.nearest(p, 0, leg.points.size - 2)
        return if (global.deviation < local.deviation) Match(global.point, global.segment, global.along, global.deviation, true) else local
    }

    private fun stepAt(leg: Int, distance: Double): Pair<Int, Double> {
        val g = legs[leg]
        var i = 0
        while (i < g.stepStart.size - 1 && g.stepStart[i + 1] <= distance) i++
        val length = g.stepLength[i]
        val fraction = if (length <= 0) 1.0 else ((distance - g.stepStart[i]) / length).coerceIn(0.0, 1.0)
        return i to fraction
    }

    private fun updateBanner(stepIndex: Int, step: LegStep, stepRemaining: Double): BannerInstructions? {
        val banners = step.bannerInstructions().orEmpty()
        if (banners.isEmpty()) return null
        // Show the closest banner whose trigger distance we have passed; before any, the first one.
        var chosen = banners.indices.maxByOrNull { banners[it].distanceAlongGeometry() }!!
        for (i in banners.indices) {
            val d = banners[i].distanceAlongGeometry()
            if (d >= stepRemaining && d < banners[chosen].distanceAlongGeometry()) chosen = i
        }
        val key = Triple(legIndex, stepIndex, chosen)
        if (key == bannerKey) return null
        bannerKey = key
        currentBanner = banners[chosen]
        return currentBanner
    }

    private fun updateVoice(stepIndex: Int, step: LegStep, stepRemaining: Double): VoiceInstructions? {
        val voices = step.voiceInstructions().orEmpty()
        var due: Int? = null
        for (i in voices.indices) {
            val key = Triple(legIndex, stepIndex, i)
            val d = voices[i].distanceAlongGeometry() ?: continue
            if (d >= stepRemaining && key !in announced) {
                announced += key
                // If several became due at once (a GPS jump), say only the most specific one.
                if (due == null || d < voices[due].distanceAlongGeometry()!!) due = i
            }
        }
        return due?.let { voices[it] }?.also { lastVoice = it }
    }

    /** Closed stretches from here to the end of the route, nearest first, by (leg, index in the leg). */
    private fun closuresAhead(): List<Pair<Pair<Int, Int>, UpcomingRoadClosure>> {
        val found = ArrayList<Pair<Pair<Int, Int>, UpcomingRoadClosure>>()
        var legStart = -along
        for (l in legIndex until legs.size) {
            val cumulative = legs[l].cumulative
            route.legs()[l].incidents().orEmpty().forEachIndexed { i, incident ->
                val end = legStart + cumulative[incident.geometryIndexEnd().coerceIn(cumulative.indices)]
                if (incident.closed() == true && end > 0) {
                    val start = legStart + cumulative[incident.geometryIndexStart().coerceIn(cumulative.indices)]
                    found += (l to i) to UpcomingRoadClosure(incident, start.coerceAtLeast(0.0))
                }
            }
            legStart += legs[l].length
        }
        return found.sortedBy { it.second.distance }
    }

    /** Known closures the driver has not passed yet. */
    val closuresLeft: Int get() = closuresAhead().size

    private fun closureAhead(speed: Double): Pair<Pair<Int, Int>, UpcomingRoadClosure>? {
        val reach = maxOf(options.roadClosureAlertDistance, minOf(speed * 60, 3000.0))
        // Once warned of, it stays until passed, also when the driver slows down.
        return closuresAhead().firstOrNull { it.second.distance <= reach || it.first in warnedClosures }
    }

    /** By distance, not by the matched segment, which can step back and make the limit flicker where it changes. */
    private fun speedLimit(): MaxSpeed? {
        val limits = route.legs()[legIndex].annotation()?.maxspeed() ?: return null
        val cumulative = legs[legIndex].cumulative
        var i = segment
        while (i < cumulative.size - 2 && cumulative[i + 1] <= along) i++
        return limits.getOrNull(i)?.takeIf { it.speed() != null || it.none() == true }
    }

    private fun progress(state: RouteProgressState, closure: UpcomingRoadClosure? = null): RouteProgress {
        val routeLegs = route.legs()
        val leg = routeLegs[legIndex]
        val geometry = legs[legIndex]
        val distanceOnLeg = if (state == RouteProgressState.COMPLETE) geometry.length else along
        val (stepIndex, stepFraction) = stepAt(legIndex, distanceOnLeg)
        val steps = leg.steps()
        val step = steps[stepIndex]

        val stepRemaining = step.distance() * (1 - stepFraction)
        val stepDurationRemaining = step.duration() * (1 - stepFraction)
        val laterSteps = steps.subList(stepIndex + 1, steps.size)
        val legRemaining = stepRemaining + laterSteps.sumOf { it.distance() }
        val legDurationRemaining = stepDurationRemaining + laterSteps.sumOf { it.duration() }
        val laterLegs = routeLegs.subList(legIndex + 1, routeLegs.size)
        val routeRemaining = legRemaining + laterLegs.sumOf { it.distance() }
        val routeDurationRemaining = legDurationRemaining + laterLegs.sumOf { it.duration() }

        val stepProgress = RouteStepProgress(
            stepIndex = stepIndex,
            step = step,
            stepPoints = geometry.stepPoints(stepIndex),
            distanceRemaining = stepRemaining,
            distanceTraveled = step.distance() - stepRemaining,
            fractionTraveled = stepFraction,
            durationRemaining = stepDurationRemaining,
        )
        val legTraveled = (leg.distance() - legRemaining).coerceAtLeast(0.0)
        val legProgress = RouteLegProgress(
            legIndex = legIndex,
            routeLeg = leg,
            distanceTraveled = legTraveled,
            distanceRemaining = legRemaining,
            durationRemaining = legDurationRemaining,
            fractionTraveled = if (leg.distance() > 0) (legTraveled / leg.distance()).coerceIn(0.0, 1.0) else 1.0,
            currentStepProgress = stepProgress,
            upcomingStep = steps.getOrNull(stepIndex + 1),
            currentSpeedLimit = if (state == RouteProgressState.TRACKING) speedLimit() else null,
        )
        val routeTraveled = (route.distance() - routeRemaining).coerceAtLeast(0.0)
        return RouteProgress(
            route = route,
            bannerInstructions = currentBanner,
            voiceInstructions = lastVoice,
            currentState = state,
            currentLegProgress = legProgress,
            distanceRemaining = routeRemaining,
            distanceTraveled = routeTraveled,
            durationRemaining = routeDurationRemaining,
            fractionTraveled = if (route.distance() > 0) (routeTraveled / route.distance()).coerceIn(0.0, 1.0) else 1.0,
            remainingWaypoints = routeLegs.size - legIndex,
            currentRouteGeometryIndex = legPointOffsets[legIndex] + segment,
            stale = false,
            upcomingRoadClosure = closure,
        )
    }

    private fun normalise(bearing: Double) = (bearing + 360) % 360
}

/** A leg's step geometries joined into one polyline, with cumulative distances for fast lookups. */
internal class LegGeometry private constructor(
    val points: List<Point>,
    val cumulative: DoubleArray,
    val stepStart: DoubleArray,
    val stepLength: DoubleArray,
    private val stepFirstPoint: IntArray,
) {
    val length: Double get() = if (cumulative.isEmpty()) 0.0 else cumulative.last()

    fun stepPoints(step: Int): List<Point> {
        val start = stepFirstPoint[step]
        val end = if (step + 1 < stepFirstPoint.size) stepFirstPoint[step + 1] else points.size - 1
        return points.subList(start, (end + 1).coerceAtMost(points.size))
    }

    /** Nearest point on segments [from]..[to] (inclusive, by first vertex). */
    fun nearest(p: Point, from: Int, to: Int): Match {
        var best: Match? = null
        for (i in from..to) {
            val r = TurfMisc.nearestPointOnLine(p, listOf(points[i], points[i + 1]), UNIT_METERS)
            if (best == null || r.distance() < best.deviation) {
                best = Match(r.point(), i, cumulative[i] + r.location(), r.distance())
            }
        }
        return best!!
    }

    class Match(val point: Point, val segment: Int, val along: Double, val deviation: Double)

    companion object {
        fun build(steps: List<LegStep>, precision: Int): LegGeometry {
            val points = ArrayList<Point>()
            val stepFirst = IntArray(steps.size)
            steps.forEachIndexed { s, step ->
                val geom = step.geometry()?.let { LineString.fromPolyline(it, precision).coordinates() }
                    ?: listOf(step.maneuver().location())
                val joins = points.isNotEmpty() && TurfMeasurement.distance(points.last(), geom[0], UNIT_METERS) < 0.5
                stepFirst[s] = if (joins) points.size - 1 else points.size
                points += if (joins) geom.drop(1) else geom
            }
            if (points.size == 1) points += points[0]
            val cumulative = DoubleArray(points.size)
            for (i in 1 until points.size) cumulative[i] = cumulative[i - 1] + TurfMeasurement.distance(points[i - 1], points[i], UNIT_METERS)
            val stepStart = DoubleArray(steps.size) { cumulative[stepFirst[it].coerceAtMost(points.size - 1)] }
            val stepLength = DoubleArray(steps.size) { s ->
                (if (s + 1 < steps.size) stepStart[s + 1] else cumulative.last()) - stepStart[s]
            }
            return LegGeometry(points, cumulative, stepStart, stepLength, stepFirst)
        }
    }
}

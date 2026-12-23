package com.mapstrix.api.directions.v5.models

import com.mapstrix.api.directions.v5.DirectionsCriteria
import com.mapstrix.common.MapstrixOptions
import com.mapstrix.geojson.Point
import java.net.URLEncoder
import java.util.Locale

/**
 * Everything needed to request a route, shaped like Mapbox's `RouteOptions`:
 * `RouteOptions.builder().applyDefaultNavigationOptions().coordinatesList(points).build()`.
 */
class RouteOptions private constructor(private val b: Builder) {
    fun baseUrl(): String = b.baseUrl ?: MapstrixOptions.baseUrl
    fun user(): String = b.user
    fun profile(): String = b.profile
    fun coordinatesList(): List<Point> = b.coordinates
    fun alternatives(): Boolean? = b.alternatives
    fun language(): String? = b.language
    fun radiusesList(): List<Double?>? = b.radiuses
    fun bearingsList(): List<Bearing?>? = b.bearings
    fun continueStraight(): Boolean? = b.continueStraight
    fun roundaboutExits(): Boolean? = b.roundaboutExits
    fun geometries(): String = b.geometries
    fun overview(): String? = b.overview
    fun steps(): Boolean? = b.steps
    fun annotationsList(): List<String>? = b.annotations
    fun voiceInstructions(): Boolean? = b.voiceInstructions
    fun bannerInstructions(): Boolean? = b.bannerInstructions
    fun voiceUnits(): String? = b.voiceUnits
    fun excludeList(): List<String>? = b.exclude
    fun approachesList(): List<String?>? = b.approaches
    /** Which coordinates start a new leg; the others are pass-through. Null means all of them. */
    fun waypointIndicesList(): List<Int>? = b.waypointIndices
    fun waypointNamesList(): List<String?>? = b.waypointNames

    /** Look for a way round known road closures. By default the route stays the same and only lists them in `RouteLeg.incidents()`. */
    fun avoidRoadClosures(): Boolean? = b.avoidRoadClosures

    /** The navigation trip this request reroutes, set by the navigation SDK. */
    fun tripId(): String? = b.tripId

    fun toBuilder(): Builder = b.copy()

    /** Query parameters for a Directions request, without the access token. */
    fun queryParameters(): List<Pair<String, String>> {
        val q = mutableListOf<Pair<String, String>>()
        fun add(k: String, v: Any?) { if (v != null) q += k to v.toString() }
        add("alternatives", alternatives())
        add("geometries", geometries())
        add("overview", overview())
        add("steps", steps())
        add("continue_straight", continueStraight())
        add("roundabout_exits", roundaboutExits())
        add("banner_instructions", bannerInstructions())
        add("voice_instructions", voiceInstructions())
        add("voice_units", voiceUnits())
        add("language", language())
        annotationsList()?.takeIf { it.isNotEmpty() }?.let { add("annotations", it.joinToString(",")) }
        excludeList()?.takeIf { it.isNotEmpty() }?.let { add("exclude", it.joinToString(",")) }
        radiusesList()?.let { l -> add("radiuses", l.joinToString(";") { it?.let(::fmt) ?: "unlimited" }) }
        bearingsList()?.let { l -> add("bearings", l.joinToString(";") { it?.let { bb -> "${fmt(bb.angle)},${fmt(bb.degrees)}" } ?: "" }) }
        approachesList()?.let { l -> add("approaches", l.joinToString(";") { it ?: "" }) }
        waypointIndicesList()?.let { add("waypoints", it.joinToString(";")) }
        waypointNamesList()?.let { l -> add("waypoint_names", l.joinToString(";") { it ?: "" }) }
        if (avoidRoadClosures() == true) add("closures", "avoid")
        add("trip", tripId())
        return q
    }

    /** `lng,lat;lng,lat;…` path segment. */
    fun coordinates(): String = coordinatesList().joinToString(";") { "${fmt(it.longitude())},${fmt(it.latitude())}" }

    /** Full GET URL, as Mapbox's `RouteOptions.toUrl(accessToken)`. */
    fun toUrl(accessToken: String): java.net.URL {
        val query = (queryParameters() + ("access_token" to accessToken))
            .joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, Charsets.UTF_8)}" }
        return java.net.URI("${baseUrl()}/directions/v5/${user()}/${profile()}/${coordinates()}?$query").toURL()
    }

    override fun equals(other: Any?): Boolean = other is RouteOptions && other.b == b
    override fun hashCode(): Int = b.hashCode()

    /** A bearing constraint: heading in degrees and allowed deviation. */
    data class Bearing(val angle: Double, val degrees: Double) {
        companion object {
            @JvmStatic
            fun builder(): BearingBuilder = BearingBuilder()
        }
    }

    class BearingBuilder internal constructor() {
        private var angle = 0.0
        private var degrees = 45.0
        fun angle(value: Double) = apply { angle = value }
        fun degrees(value: Double) = apply { degrees = value }
        fun build() = Bearing(angle, degrees)
    }

    data class Builder internal constructor(
        internal var baseUrl: String? = null,
        internal var user: String = DirectionsCriteria.PROFILE_DEFAULT_USER,
        internal var profile: String = DirectionsCriteria.PROFILE_DRIVING,
        internal var coordinates: List<Point> = emptyList(),
        internal var alternatives: Boolean? = null,
        internal var language: String? = null,
        internal var radiuses: List<Double?>? = null,
        internal var bearings: List<Bearing?>? = null,
        internal var continueStraight: Boolean? = null,
        internal var roundaboutExits: Boolean? = null,
        internal var geometries: String = DirectionsCriteria.GEOMETRY_POLYLINE6,
        internal var overview: String? = null,
        internal var steps: Boolean? = null,
        internal var annotations: List<String>? = null,
        internal var voiceInstructions: Boolean? = null,
        internal var bannerInstructions: Boolean? = null,
        internal var voiceUnits: String? = null,
        internal var exclude: List<String>? = null,
        internal var approaches: List<String?>? = null,
        internal var waypointIndices: List<Int>? = null,
        internal var waypointNames: List<String?>? = null,
        internal var tripId: String? = null,
        internal var avoidRoadClosures: Boolean? = null,
    ) {
        fun baseUrl(value: String) = apply { baseUrl = value.trimEnd('/') }
        fun user(value: String) = apply { user = value }
        fun profile(value: String) = apply { profile = value }
        fun coordinatesList(value: List<Point>) = apply { coordinates = value.toList() }
        fun alternatives(value: Boolean?) = apply { alternatives = value }
        fun language(value: String?) = apply { language = value }
        fun language(locale: Locale) = apply { language = locale.toLanguageTag() }
        fun radiusesList(value: List<Double?>?) = apply { radiuses = value }
        fun bearingsList(value: List<Bearing?>?) = apply { bearings = value }
        fun continueStraight(value: Boolean?) = apply { continueStraight = value }
        fun roundaboutExits(value: Boolean?) = apply { roundaboutExits = value }
        fun geometries(value: String) = apply { geometries = value }
        fun overview(value: String?) = apply { overview = value }
        fun steps(value: Boolean?) = apply { steps = value }
        fun annotationsList(value: List<String>?) = apply { annotations = value }
        fun voiceInstructions(value: Boolean?) = apply { voiceInstructions = value }
        fun bannerInstructions(value: Boolean?) = apply { bannerInstructions = value }
        fun voiceUnits(value: String?) = apply { voiceUnits = value }
        fun excludeList(value: List<String>?) = apply { exclude = value }
        fun approachesList(value: List<String?>?) = apply { approaches = value }
        fun waypointIndicesList(value: List<Int>?) = apply { waypointIndices = value }
        fun waypointNamesList(value: List<String?>?) = apply { waypointNames = value }
        fun tripId(value: String?) = apply { tripId = value }
        fun avoidRoadClosures(value: Boolean?) = apply { avoidRoadClosures = value }

        /**
         * What turn-by-turn navigation needs, like the Mapbox Navigation SDK's `applyDefaultNavigationOptions()`:
         * driving, polyline6 full overview, steps, banner and voice instructions, roundabout exits, continue straight, speed limits.
         */
        @JvmOverloads
        fun applyDefaultNavigationOptions(profile: String = DirectionsCriteria.PROFILE_DRIVING_TRAFFIC) = apply {
            this.profile = profile
            geometries = DirectionsCriteria.GEOMETRY_POLYLINE6
            overview = DirectionsCriteria.OVERVIEW_FULL
            steps = true
            continueStraight = true
            roundaboutExits = true
            bannerInstructions = true
            voiceInstructions = true
            if (alternatives == null) alternatives = true
            if (annotations == null) annotations = listOf(DirectionsCriteria.ANNOTATION_MAXSPEED)
        }

        /** Instruction language and units from a locale, like Mapbox's `applyLanguageAndVoiceUnitOptions`. */
        fun applyLanguageAndVoiceUnitOptions(locale: Locale) = apply {
            language = locale.toLanguageTag()
            voiceUnits = if (locale.country in setOf("GB", "US", "LR", "MM")) DirectionsCriteria.IMPERIAL else DirectionsCriteria.METRIC
        }

        fun build(): RouteOptions {
            require(coordinates.size >= 2) { "RouteOptions needs at least 2 coordinates" }
            waypointIndices?.let { idx ->
                require(idx.firstOrNull() == 0 && idx.lastOrNull() == coordinates.size - 1) {
                    "waypointIndices must include the first and last coordinate"
                }
            }
            return RouteOptions(copy())
        }
    }

    companion object {
        @JvmStatic
        fun builder(): Builder = Builder()

        private fun fmt(d: Double): String {
            val s = "%.6f".format(Locale.ROOT, d).trimEnd('0').trimEnd('.')
            return if (s == "-0") "0" else s
        }
    }
}

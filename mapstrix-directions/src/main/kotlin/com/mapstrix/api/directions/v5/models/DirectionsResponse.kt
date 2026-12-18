package com.mapstrix.api.directions.v5.models

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

// Directions v5 response models. Accessors mirror Mapbox Java's `com.mapbox.api.directions.v5.models`
// (`route.distance()`, `leg.steps()`, …) so migrating code is mostly an import change.
// JSON field names follow the Directions v5 wire format the Mapstrix API returns.

@Serializable
class DirectionsResponse internal constructor(
    @SerialName("code") private val code: String,
    @SerialName("message") private val message: String? = null,
    @SerialName("waypoints") private val waypoints: List<DirectionsWaypoint>? = null,
    @SerialName("routes") private val routes: List<DirectionsRoute> = emptyList(),
    @SerialName("uuid") private val uuid: String? = null,
) {
    /** `Ok` on success; otherwise `NoRoute`, `NoSegment`, `InvalidInput`, … */
    fun code(): String = code
    fun message(): String? = message
    fun waypoints(): List<DirectionsWaypoint>? = waypoints
    fun routes(): List<DirectionsRoute> = routes
    fun uuid(): String? = uuid

    fun toJson(): String = DirectionsJson.encodeToString(serializer(), this)

    internal fun attach(options: RouteOptions?): DirectionsResponse {
        routes.forEachIndexed { i, r ->
            r.routeIndex = i.toString()
            r.routeOptions = options
            r.requestUuid = uuid
        }
        return this
    }

    companion object {
        @JvmStatic
        fun fromJson(json: String): DirectionsResponse = DirectionsJson.decodeFromString(serializer(), json).attach(null)

        /** Parses and links each route to the options that requested it (like Mapbox's `fromJson(json, routeOptions)`). */
        @JvmStatic
        fun fromJson(json: String, routeOptions: RouteOptions?): DirectionsResponse =
            DirectionsJson.decodeFromString(serializer(), json).attach(routeOptions)
    }
}

@Serializable
class DirectionsWaypoint internal constructor(
    @SerialName("name") private val name: String = "",
    @Serializable(with = PointAsLngLatArraySerializer::class)
    @SerialName("location") private val location: com.mapstrix.geojson.Point,
    @SerialName("distance") private val distance: Double? = null,
) {
    fun name(): String = name
    fun location(): com.mapstrix.geojson.Point = location
    /** Metres between the requested coordinate and where it snapped to the road. */
    fun distance(): Double? = distance
}

@Serializable
class DirectionsRoute internal constructor(
    @SerialName("distance") private val distance: Double,
    @SerialName("duration") private val duration: Double,
    @SerialName("geometry") private val geometry: String? = null,
    @SerialName("weight") private val weight: Double? = null,
    @SerialName("weight_name") private val weightName: String? = null,
    @SerialName("legs") private val legs: List<RouteLeg> = emptyList(),
    @SerialName("voiceLocale") private val voiceLanguage: String? = null,
) {
    @Transient internal var routeIndex: String? = null
    @Transient internal var routeOptions: RouteOptions? = null
    @Transient internal var requestUuid: String? = null

    /** Metres. */
    fun distance(): Double = distance
    /** Seconds. */
    fun duration(): Double = duration
    /** Encoded polyline (precision from `routeOptions().geometries()`) of the whole route. */
    fun geometry(): String? = geometry
    fun weight(): Double? = weight
    fun weightName(): String? = weightName
    fun legs(): List<RouteLeg> = legs
    fun voiceLanguage(): String? = voiceLanguage
    /** Position in `DirectionsResponse.routes()`, as a string like Mapbox. */
    fun routeIndex(): String? = routeIndex
    fun routeOptions(): RouteOptions? = routeOptions
    fun requestUuid(): String? = requestUuid

    fun toJson(): String = DirectionsJson.encodeToString(serializer(), this)

    companion object {
        @JvmStatic
        fun fromJson(json: String): DirectionsRoute = DirectionsJson.decodeFromString(serializer(), json)
    }
}

@Serializable
class RouteLeg internal constructor(
    @SerialName("distance") private val distance: Double,
    @SerialName("duration") private val duration: Double,
    @SerialName("weight") private val weight: Double? = null,
    @SerialName("summary") private val summary: String? = null,
    @SerialName("steps") private val steps: List<LegStep> = emptyList(),
    @SerialName("admins") private val admins: List<Admin>? = null,
    @SerialName("via_waypoints") private val viaWaypoints: List<SilentWaypoint>? = null,
) {
    fun distance(): Double = distance
    fun duration(): Double = duration
    fun weight(): Double? = weight
    fun summary(): String? = summary
    /** Empty unless the request set `steps(true)`. */
    fun steps(): List<LegStep> = steps
    fun admins(): List<Admin>? = admins
    /** Pass-through coordinates inside this leg (requests with `waypoints=`). */
    fun viaWaypoints(): List<SilentWaypoint>? = viaWaypoints
}

/** A pass-through coordinate on a leg, like Mapbox's `SilentWaypoint`. */
@Serializable
class SilentWaypoint internal constructor(
    @SerialName("waypoint_index") private val waypointIndex: Int,
    @SerialName("distance_from_start") private val distanceFromStart: Double,
    @SerialName("geometry_index") private val geometryIndex: Int,
) {
    /** Index into the request's coordinates. */
    fun waypointIndex(): Int = waypointIndex
    /** Metres from the start of the leg. */
    fun distanceFromStart(): Double = distanceFromStart
    fun geometryIndex(): Int = geometryIndex
}

@Serializable
class Admin internal constructor(
    @SerialName("iso_3166_1") private val countryCode: String? = null,
    @SerialName("iso_3166_1_alpha3") private val countryCodeAlpha3: String? = null,
) {
    fun countryCode(): String? = countryCode
    fun countryCodeAlpha3(): String? = countryCodeAlpha3
}

@Serializable
class LegStep internal constructor(
    @SerialName("distance") private val distance: Double,
    @SerialName("duration") private val duration: Double,
    @SerialName("weight") private val weight: Double? = null,
    @SerialName("geometry") private val geometry: String? = null,
    @SerialName("name") private val name: String? = null,
    @SerialName("ref") private val ref: String? = null,
    @SerialName("destinations") private val destinations: String? = null,
    @SerialName("mode") private val mode: String = "driving",
    @SerialName("driving_side") private val drivingSide: String? = null,
    @SerialName("rotary_name") private val rotaryName: String? = null,
    @SerialName("exits") private val exits: String? = null,
    @SerialName("maneuver") private val maneuver: StepManeuver,
    @SerialName("intersections") private val intersections: List<StepIntersection>? = null,
    @SerialName("bannerInstructions") private val bannerInstructions: List<BannerInstructions>? = null,
    @SerialName("voiceInstructions") private val voiceInstructions: List<VoiceInstructions>? = null,
) {
    fun distance(): Double = distance
    fun duration(): Double = duration
    fun weight(): Double? = weight
    fun geometry(): String? = geometry
    fun name(): String? = name
    fun ref(): String? = ref
    fun destinations(): String? = destinations
    fun mode(): String = mode
    /** `left` in the UK. */
    fun drivingSide(): String? = drivingSide
    fun rotaryName(): String? = rotaryName
    fun exits(): String? = exits
    fun maneuver(): StepManeuver = maneuver
    fun intersections(): List<StepIntersection>? = intersections
    fun bannerInstructions(): List<BannerInstructions>? = bannerInstructions
    fun voiceInstructions(): List<VoiceInstructions>? = voiceInstructions
}

@Serializable
class StepManeuver internal constructor(
    @Serializable(with = PointAsLngLatArraySerializer::class)
    @SerialName("location") private val location: com.mapstrix.geojson.Point,
    @SerialName("bearing_before") private val bearingBefore: Double? = null,
    @SerialName("bearing_after") private val bearingAfter: Double? = null,
    @SerialName("instruction") private val instruction: String? = null,
    @SerialName("type") private val type: String? = null,
    @SerialName("modifier") private val modifier: String? = null,
    @SerialName("exit") private val exit: Int? = null,
) {
    fun location(): com.mapstrix.geojson.Point = location
    fun bearingBefore(): Double? = bearingBefore
    fun bearingAfter(): Double? = bearingAfter
    fun instruction(): String? = instruction
    fun type(): String? = type
    fun modifier(): String? = modifier
    fun exit(): Int? = exit

    companion object {
        const val TURN = "turn"
        const val NEW_NAME = "new name"
        const val DEPART = "depart"
        const val ARRIVE = "arrive"
        const val MERGE = "merge"
        const val ON_RAMP = "on ramp"
        const val OFF_RAMP = "off ramp"
        const val FORK = "fork"
        const val END_OF_ROAD = "end of road"
        const val CONTINUE = "continue"
        const val ROUNDABOUT = "roundabout"
        const val ROTARY = "rotary"
        const val ROUNDABOUT_TURN = "roundabout turn"
        const val NOTIFICATION = "notification"
        const val EXIT_ROUNDABOUT = "exit roundabout"
        const val EXIT_ROTARY = "exit rotary"
    }
}

@Serializable
class StepIntersection internal constructor(
    @Serializable(with = PointAsLngLatArraySerializer::class)
    @SerialName("location") private val location: com.mapstrix.geojson.Point,
    @SerialName("bearings") private val bearings: List<Int>? = null,
    @SerialName("entry") private val entry: List<Boolean>? = null,
    @SerialName("in") private val inIndex: Int? = null,
    @SerialName("out") private val outIndex: Int? = null,
    @SerialName("geometry_index") private val geometryIndex: Int? = null,
    @SerialName("admin_index") private val adminIndex: Int? = null,
    @SerialName("duration") private val duration: Double? = null,
) {
    fun location(): com.mapstrix.geojson.Point = location
    fun bearings(): List<Int>? = bearings
    fun entry(): List<Boolean>? = entry
    /** Index into [bearings] of the approach (Mapbox's `in()`). */
    fun `in`(): Int? = inIndex
    fun out(): Int? = outIndex
    fun geometryIndex(): Int? = geometryIndex
    fun adminIndex(): Int? = adminIndex
    fun duration(): Double? = duration
}

@Serializable
class BannerInstructions internal constructor(
    @SerialName("distanceAlongGeometry") private val distanceAlongGeometry: Double,
    @SerialName("primary") private val primary: BannerText,
    @SerialName("secondary") private val secondary: BannerText? = null,
    @SerialName("sub") private val sub: BannerText? = null,
) {
    /** Show this banner once the user is this many metres or less before the end of the step. */
    fun distanceAlongGeometry(): Double = distanceAlongGeometry
    fun primary(): BannerText = primary
    fun secondary(): BannerText? = secondary
    fun sub(): BannerText? = sub
}

@Serializable
class BannerText internal constructor(
    @SerialName("text") private val text: String,
    @SerialName("type") private val type: String? = null,
    @SerialName("modifier") private val modifier: String? = null,
    @SerialName("degrees") private val degrees: Double? = null,
    @SerialName("driving_side") private val drivingSide: String? = null,
    @SerialName("components") private val components: List<BannerComponents>? = null,
) {
    fun text(): String = text
    fun type(): String? = type
    fun modifier(): String? = modifier
    /** For roundabouts: the angle travelled, in degrees. */
    fun degrees(): Double? = degrees
    fun drivingSide(): String? = drivingSide
    fun components(): List<BannerComponents>? = components
}

@Serializable
class BannerComponents internal constructor(
    @SerialName("text") private val text: String,
    @SerialName("type") private val type: String,
    @SerialName("abbr") private val abbreviation: String? = null,
    @SerialName("abbr_priority") private val abbreviationPriority: Int? = null,
    @SerialName("imageBaseURL") private val imageBaseUrl: String? = null,
    @SerialName("directions") private val directions: List<String>? = null,
    @SerialName("active") private val active: Boolean? = null,
) {
    fun text(): String = text
    /** `text`, `icon`, `delimiter`, `exit`, `exit-number`, `lane`, … */
    fun type(): String = type
    fun abbreviation(): String? = abbreviation
    fun abbreviationPriority(): Int? = abbreviationPriority
    fun imageBaseUrl(): String? = imageBaseUrl
    fun directions(): List<String>? = directions
    fun active(): Boolean? = active
}

@Serializable
class VoiceInstructions internal constructor(
    @SerialName("distanceAlongGeometry") private val distanceAlongGeometry: Double? = null,
    @SerialName("announcement") private val announcement: String? = null,
    @SerialName("ssmlAnnouncement") private val ssmlAnnouncement: String? = null,
) {
    /** Speak this once the user is this many metres or less before the end of the step. */
    fun distanceAlongGeometry(): Double? = distanceAlongGeometry
    fun announcement(): String? = announcement
    fun ssmlAnnouncement(): String? = ssmlAnnouncement
}

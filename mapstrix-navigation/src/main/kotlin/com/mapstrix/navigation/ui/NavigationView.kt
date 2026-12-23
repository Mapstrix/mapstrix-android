package com.mapstrix.navigation.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.text.format.DateFormat
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.mapstrix.api.directions.v5.DirectionsCriteria
import com.mapstrix.api.directions.v5.models.BannerInstructions
import com.mapstrix.api.directions.v5.models.MaxSpeed
import com.mapstrix.api.directions.v5.models.RouteOptions
import com.mapstrix.common.location.Location
import com.mapstrix.geojson.Point
import com.mapstrix.maps.CameraOptions
import com.mapstrix.maps.EdgeInsets
import com.mapstrix.maps.MapInitOptions
import com.mapstrix.maps.MapView
import com.mapstrix.maps.Style
import com.mapstrix.navigation.base.trip.model.RouteLegProgress
import com.mapstrix.navigation.base.trip.model.RouteProgress
import com.mapstrix.navigation.base.trip.model.UpcomingRoadClosure
import com.mapstrix.navigation.core.ArrivalObserver
import com.mapstrix.navigation.core.LocationMatcherResult
import com.mapstrix.navigation.core.LocationObserver
import com.mapstrix.navigation.core.MapstrixNavigation
import com.mapstrix.navigation.core.MapstrixNavigationProvider
import com.mapstrix.navigation.core.NavigationOptions
import com.mapstrix.navigation.core.NavigationRoute
import com.mapstrix.navigation.core.NavigationRouterCallback
import com.mapstrix.navigation.core.RerouteState
import com.mapstrix.navigation.core.RouterFailure
import com.mapstrix.navigation.core.RouterOrigin
import com.mapstrix.navigation.ui.camera.NavigationCamera
import com.mapstrix.navigation.ui.camera.NavigationCameraState
import com.mapstrix.navigation.ui.formatter.DistanceFormatter
import com.mapstrix.navigation.ui.maneuver.ManeuverIconView
import com.mapstrix.navigation.ui.routeline.RouteLineView
import com.mapstrix.navigation.ui.voice.VoiceInstructionsPlayer
import java.util.Date

/** A coordinate on the trip. `separatesLegs = false` makes it a pass-through point (no arrival). */
data class NavigationWaypoint @JvmOverloads constructor(
    val point: Point,
    val name: String? = null,
    val separatesLegs: Boolean = true,
)

/** The route request for a trip from [origin] through [waypoints] to [destination], as [NavigationView] makes it. */
@JvmOverloads
fun navigationRouteOptions(
    origin: Point,
    destination: NavigationWaypoint,
    waypoints: List<NavigationWaypoint> = emptyList(),
    profile: String = DirectionsCriteria.PROFILE_DRIVING_TRAFFIC,
    language: String = "en-GB",
    distanceUnit: String = DistanceFormatter.IMPERIAL,
): RouteOptions {
    val all = listOf(NavigationWaypoint(origin)) + waypoints + destination.copy(separatesLegs = true)
    val legIndices = all.indices.filter { all[it].separatesLegs }
    return RouteOptions.builder()
        .applyDefaultNavigationOptions(profile)
        .coordinatesList(all.map { it.point })
        .language(language)
        .voiceUnits(if (distanceUnit == DistanceFormatter.METRIC) DirectionsCriteria.METRIC else DirectionsCriteria.IMPERIAL)
        .alternatives(false)
        .apply { if (legIndices.size != all.size) waypointIndicesList(legIndices) }
        .apply { if (all.any { it.name != null }) waypointNamesList(legIndices.map { all[it].name }) }
        .build()
}

/** Events from [NavigationView]; matches what the React Native navigation component reports. */
interface NavigationViewListener {
    fun onLocationChange(location: Location) {}
    fun onRouteProgressChange(progress: RouteProgress) {}
    fun onError(message: String) {}
    fun onCancelNavigation() {}
    /** A known road closure is close ahead on the route. Called once for each. */
    fun onRoadClosureAhead(roadClosure: UpcomingRoadClosure) {}
    /** [waypointIndex] counts stops (origin = 0); [isFinalDestination] for the last one. */
    fun onArrive(waypointIndex: Int, point: Point, name: String?, isFinalDestination: Boolean) {}
}

/**
 * Drop-in turn-by-turn navigation: map, route line, follow camera, instruction banner, trip progress,
 * voice, rerouting and arrival. Plays the role of the Mapbox Navigation SDK's Drop-in `NavigationView`.
 *
 * ```
 * navigationView.startNavigation(origin, destination, waypoints)
 * ```
 * The app must hold ACCESS_FINE_LOCATION unless [simulateRoute] is on.
 */
class NavigationView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {

    var listener: NavigationViewListener? = null
    /** `imperial` (UK default) or `metric`. Also sets voice units for the next route request. */
    var distanceUnit: String = DistanceFormatter.IMPERIAL
    /** Instruction language, e.g. `en-GB`. */
    var language: String = "en-GB"
    /** Drive the route with simulated locations instead of GPS. */
    var simulateRoute: Boolean = false
    /** Routing profile for the next route request: `driving-traffic` (default), `driving`, `walking` or `cycling`. */
    var profile: String = DirectionsCriteria.PROFILE_DRIVING_TRAFFIC
    var showCancelButton: Boolean = true
        set(value) { field = value; cancelButton.visibility = if (value) VISIBLE else GONE }
    /** Offer a way round in the road closure warning. Off by default, for apps whose routes must be driven as planned. */
    var showDetourButton: Boolean = false
        set(value) { field = value; detourButton.visibility = if (value) VISIBLE else GONE }
    /** Show the speed limit, where it is known. Off by default: limits come from map data, which can be out of date. */
    var showSpeedLimit: Boolean = false
        set(value) { field = value; renderSpeedLimit() }
    var isMuted: Boolean
        get() = voice.isMuted
        set(value) {
            voice.isMuted = value
            muteButton.text = if (value) "🔇" else "🔊"
            if (::navigation.isInitialized) navigation.isVoiceMuted = value
        }

    val mapView: MapView
    val camera: NavigationCamera
    val routeLine: RouteLineView
    lateinit var navigation: MapstrixNavigation
        private set

    private val voice = VoiceInstructionsPlayer(context, language)
    private val puck = PuckLocationProvider()
    private var stops: List<NavigationWaypoint> = emptyList()
    private var started = false
    private var destroyed = false

    private val dark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    private val bannerColor = Color.parseColor("#38239C")
    private val cardColor = if (dark) Color.parseColor("#1E2326") else Color.WHITE
    private val textColor = if (dark) Color.WHITE else Color.parseColor("#1B1F23")
    private val mutedText = if (dark) Color.parseColor("#AAB2B8") else Color.parseColor("#5C6670")

    private val banner = LinearLayout(context)
    private val bottomCard = LinearLayout(context)
    private val sideButtons = LinearLayout(context)
    private val maneuverIcon = ManeuverIconView(context)
    private val distanceText = text(30f, Color.WHITE, bold = true)
    private val primaryText = text(22f, Color.WHITE, bold = true)
    private val secondaryText = text(16f, Color.parseColor("#E3DDFF"))
    private val etaText = text(22f, textColor, bold = true)
    private val tripText = text(15f, mutedText)
    private val statusText = text(14f, Color.WHITE)
    private val closureColor = Color.parseColor("#332100")
    private val closureBar = LinearLayout(context)
    private val closureText = text(16f, closureColor, bold = true)
    private val detourButton = text(15f, Color.WHITE, bold = true)
    private val notices = LinearLayout(context)
    private val speedLimitSign = text(24f, Color.BLACK, bold = true)
    private var speedLimit: MaxSpeed? = null
    private val cancelButton = roundButton("✕")
    private val recenterButton = roundButton("◎")
    private val overviewButton = roundButton("⤢")
    private val muteButton = roundButton("🔊")

    init {
        mapView = MapView(context, MapInitOptions(context, styleUri = if (dark) Style.DARK else Style.STANDARD))
        addView(mapView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        camera = NavigationCamera(mapView)
        routeLine = RouteLineView(mapView)
        mapView.location.updateSettings { enabled = true; puckBearingEnabled = true }
        buildUi()
        camera.registerNavigationCameraStateChangeObserver { state ->
            recenterButton.visibility = if (started && state != NavigationCameraState.FOLLOWING) VISIBLE else GONE
        }
    }

    // Public API

    /**
     * Request a route from [origin] through [waypoints] to [destination] and start guidance.
     * Pass-through waypoints (`separatesLegs = false`) shape the route without stopping.
     */
    @JvmOverloads
    fun startNavigation(origin: Point, destination: NavigationWaypoint, waypoints: List<NavigationWaypoint> = emptyList()) {
        ensureNavigation()
        stops = listOf(NavigationWaypoint(origin)) + waypoints.filter { it.separatesLegs } + destination.copy(separatesLegs = true)
        val options = navigationRouteOptions(origin, destination, waypoints, profile, language, distanceUnit)
        status("Finding route…")
        mapView.mapstrixMap.setCamera(CameraOptions.Builder().center(origin).zoom(15.0).build())
        navigation.requestRoutes(options, object : NavigationRouterCallback {
            override fun onRoutesReady(routes: List<NavigationRoute>, routerOrigin: RouterOrigin) = startActiveGuidance(routes)
            override fun onFailure(reasons: List<RouterFailure>, routeOptions: RouteOptions) {
                status(null)
                listener?.onError(reasons.firstOrNull()?.message ?: "Could not find a route")
            }
        })
    }

    /** Start guidance on routes you fetched yourself. */
    fun startActiveGuidance(routes: List<NavigationRoute>) {
        ensureNavigation()
        if (routes.isEmpty()) return
        if (stops.isEmpty()) {
            val legs = routes.first().directionsRoute.legs()
            stops = listOf(NavigationWaypoint(routes.first().routeOptions.coordinatesList().first())) +
                legs.map { NavigationWaypoint(it.steps().last().maneuver().location()) }
        }
        status(null)
        voice.setLanguage(routes.first().directionsRoute.voiceLanguage() ?: language)
        navigation.setNavigationRoutes(routes)
        try {
            if (simulateRoute) navigation.startReplayTripSession() else navigation.startTripSession()
        } catch (e: SecurityException) {
            listener?.onError("Location permission is required for navigation")
            return
        }
        started = true
        keepScreenOn = true
        camera.requestNavigationCameraToFollowing()
    }

    /** End guidance and stop location updates. */
    fun stopNavigation() {
        if (!::navigation.isInitialized) return
        navigation.stopTripSession()
        navigation.setNavigationRoutes(emptyList())
        started = false
        keepScreenOn = false
        speedLimit = null
        renderSpeedLimit()
    }

    private fun cancel() {
        stopNavigation()
        listener?.onCancelNavigation()
    }

    // Wiring

    private fun ensureNavigation() {
        check(!destroyed) { "NavigationView was destroyed" }
        if (::navigation.isInitialized) return
        navigation = MapstrixNavigationProvider.create(NavigationOptions.Builder(context).distanceUnit(distanceUnit).build())
        navigation.isVoiceMuted = isMuted
        navigation.registerVoiceMuteObserver { muted -> if (muted != isMuted) isMuted = muted }
        navigation.registerEndNavigationObserver(::cancel)
        navigation.registerRoutesObserver { routeLine.setNavigationRoutes(it.navigationRoutes) }
        navigation.registerLocationObserver(object : LocationObserver {
            override fun onNewRawLocation(rawLocation: Location) {}
            override fun onNewLocationMatcherResult(locationMatcherResult: LocationMatcherResult) {
                val l = locationMatcherResult.enhancedLocation
                puck.push(l)
                camera.onLocation(l)
                routeLine.updateWithLocation(l)
                listener?.onLocationChange(l)
            }
        })
        navigation.registerRouteProgressObserver { p ->
            camera.onRouteProgress(p)
            renderProgress(p)
            renderClosure(p.upcomingRoadClosure)
            speedLimit = p.currentLegProgress.currentSpeedLimit
            renderSpeedLimit()
            listener?.onRouteProgressChange(p)
        }
        navigation.registerBannerInstructionsObserver(::renderBanner)
        navigation.registerVoiceInstructionsObserver { voice.play(it) }
        navigation.registerRoadClosureObserver { closure ->
            voice.playRoadClosure()
            listener?.onRoadClosureAhead(closure)
        }
        navigation.registerOffRouteObserver { off -> if (off) status("Off route") }
        navigation.registerRerouteStateObserver { s ->
            when (s) {
                is RerouteState.FetchingRoute -> status("Rerouting…")
                is RerouteState.Failed -> status("Can't reroute: ${s.message}")
                else -> status(null)
            }
        }
        navigation.registerArrivalObserver(object : ArrivalObserver {
            override fun onWaypointArrival(routeProgress: RouteProgress) {
                val index = routeProgress.currentLegProgress.legIndex + 1
                arrive(index, false)
            }

            override fun onNextRouteLegStart(routeLegProgress: RouteLegProgress) {}

            override fun onFinalDestinationArrival(routeProgress: RouteProgress) {
                status("You have arrived")
                arrive(stops.size - 1, true)
            }
        })
        mapView.location.setLocationProvider(puck)
    }

    private fun arrive(index: Int, final: Boolean) {
        val stop = stops.getOrNull(index) ?: stops.last()
        listener?.onArrive(index, stop.point, stop.name, final)
    }

    private fun renderBanner(b: BannerInstructions) {
        banner.visibility = VISIBLE
        maneuverIcon.setManeuver(b.primary())
        primaryText.text = b.primary().text()
        val secondary = b.secondary()?.text()
        secondaryText.text = secondary
        secondaryText.visibility = if (secondary.isNullOrBlank()) GONE else VISIBLE
    }

    private fun renderProgress(p: RouteProgress) {
        val step = p.currentLegProgress.currentStepProgress
        distanceText.text = DistanceFormatter.format(step.distanceRemaining, distanceUnit).toString()
        val eta = Date(System.currentTimeMillis() + (p.durationRemaining * 1000).toLong())
        etaText.text = DateFormat.getTimeFormat(context).format(eta)
        tripText.text = "${DistanceFormatter.formatDuration(p.durationRemaining)} · ${DistanceFormatter.format(p.distanceRemaining, distanceUnit)}"
    }

    private fun renderClosure(closure: UpcomingRoadClosure?) {
        closureBar.visibility = if (closure == null) GONE else VISIBLE
        if (closure == null) return
        closureText.text = if (closure.distance > 0) "⚠ Road reported closed in ${DistanceFormatter.format(closure.distance, distanceUnit)}" else "⚠ Road reported closed here"
    }

    /** A round sign: black on white in a red ring. Hidden when the limit is not known. */
    private fun renderSpeedLimit() {
        val speed = speedLimit?.speed()?.takeIf { showSpeedLimit }
        speedLimitSign.visibility = if (speed == null) GONE else VISIBLE
        if (speed == null) return
        speedLimitSign.text = speed.toString()
        speedLimitSign.contentDescription = "Speed limit $speed ${if (speedLimit?.unit() == "mph") "miles" else "kilometres"} per hour"
    }

    private fun findDetour() {
        detourButton.isEnabled = false
        status("Finding a way round…")
        navigation.requestDetour { found ->
            detourButton.isEnabled = true
            val text = "No way round found"
            status(if (found) null else text)
            if (!found) postDelayed({ if (statusText.text == text) status(null) }, 5_000)
        }
    }

    private fun status(message: String?) {
        statusText.text = message
        statusText.visibility = if (message == null) GONE else VISIBLE
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // Hosts such as React Native attach this view after the window dispatched its insets.
        rootWindowInsets?.let(::applyInsets)
        requestApplyInsets()
    }

    private fun applyInsets(insets: android.view.WindowInsets) {
        val top: Int
        val bottomInset: Int
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
            top = bars.top
            bottomInset = bars.bottom
        } else {
            @Suppress("DEPRECATION")
            top = insets.systemWindowInsetTop
            @Suppress("DEPRECATION")
            bottomInset = insets.systemWindowInsetBottom
        }
        (banner.layoutParams as LayoutParams).topMargin = dp(12) + top
        (notices.layoutParams as LayoutParams).topMargin = dp(140) + top
        (bottomCard.layoutParams as LayoutParams).bottomMargin = dp(16) + bottomInset
        (sideButtons.layoutParams as LayoutParams).bottomMargin = dp(110) + bottomInset
        (speedLimitSign.layoutParams as LayoutParams).bottomMargin = dp(128) + bottomInset
        requestLayout()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        destroy()
    }

    /** Release navigation, voice and the map. Called automatically when the view is detached. */
    fun destroy() {
        if (destroyed) return
        destroyed = true
        if (::navigation.isInitialized) {
            navigation.stopTripSession()
            MapstrixNavigationProvider.destroy(navigation)
        }
        voice.shutdown()
        mapView.onDestroy()
    }

    // Layout

    private fun buildUi() {
        val pad = dp(16)
        banner.orientation = LinearLayout.HORIZONTAL
        banner.gravity = Gravity.CENTER_VERTICAL
        banner.background = rounded(bannerColor, dp(18).toFloat())
        banner.setPadding(pad, pad, pad, pad)
        banner.elevation = dp(6).toFloat()
        banner.visibility = GONE
        val iconColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(maneuverIcon, LinearLayout.LayoutParams(dp(56), dp(56)))
            addView(distanceText.apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
                isSingleLine = true
                gravity = Gravity.CENTER
                // Room for the longest distance, so it is never cut off when it grows ("1 mi" to "350 yd").
                minWidth = kotlin.math.ceil(paint.measureText("000 yd")).toInt() + dp(4)
                // Explicit: the default here is MATCH_PARENT, which the column ignores when it measures itself.
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        banner.addView(iconColumn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        val texts = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, 0, 0)
            addView(primaryText.apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
            addView(secondaryText.apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; visibility = GONE })
        }
        banner.addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        addView(banner, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP).apply {
            setMargins(dp(12), dp(12), dp(12), 0)
        })

        statusText.background = rounded(Color.parseColor("#CC1B1F23"), dp(14).toFloat())
        statusText.setPadding(dp(14), dp(8), dp(14), dp(8))
        statusText.visibility = GONE
        closureBar.apply {
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(Color.parseColor("#FFC233"), dp(14).toFloat())
            elevation = dp(4).toFloat()
            setPadding(dp(16), dp(8), dp(8), dp(8))
            minimumHeight = dp(48)
            visibility = GONE
            addView(closureText, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
            addView(detourButton.apply {
                text = "Detour"
                contentDescription = "Find a way round the closed road"
                gravity = Gravity.CENTER
                background = rounded(closureColor, dp(10).toFloat())
                setPadding(dp(14), 0, dp(14), 0)
                isClickable = true
                visibility = GONE
                setOnClickListener { findDetour() }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(44)))
        }
        notices.apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipToPadding = false
            addView(closureBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })
            addView(statusText, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        addView(notices, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP).apply {
            setMargins(dp(12), dp(140), dp(12), 0)
        })

        val bottom = bottomCard.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(cardColor, dp(18).toFloat())
            elevation = dp(6).toFloat()
            setPadding(dp(18), dp(12), dp(12), dp(12))
            val col = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(etaText)
                addView(tripText)
            }
            addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(cancelButton, LinearLayout.LayoutParams(dp(48), dp(48)))
        }
        addView(bottom, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
            setMargins(dp(12), 0, dp(12), dp(16))
        })

        val side = sideButtons.apply {
            orientation = LinearLayout.VERTICAL
            addView(muteButton, LinearLayout.LayoutParams(dp(48), dp(48)).apply { bottomMargin = dp(10) })
            addView(overviewButton, LinearLayout.LayoutParams(dp(48), dp(48)).apply { bottomMargin = dp(10) })
            addView(recenterButton, LinearLayout.LayoutParams(dp(48), dp(48)))
        }
        addView(side, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.END or Gravity.BOTTOM).apply {
            setMargins(0, 0, dp(16), dp(110))
        })
        recenterButton.visibility = GONE

        speedLimitSign.apply {
            // The sign keeps its size, so the number must too.
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 24f)
            gravity = Gravity.CENTER
            isSingleLine = true
            includeFontPadding = false
            background = rounded(Color.WHITE, dp(30).toFloat()).apply { setStroke(dp(6), Color.parseColor("#CC0F1A")) }
            elevation = dp(4).toFloat()
            visibility = GONE
        }
        // Above the map data credit.
        addView(speedLimitSign, LayoutParams(dp(60), dp(60), Gravity.START or Gravity.BOTTOM).apply { setMargins(dp(16), 0, 0, dp(128)) })

        cancelButton.setOnClickListener { cancel() }
        recenterButton.setOnClickListener { camera.requestNavigationCameraToFollowing() }
        overviewButton.setOnClickListener {
            if (camera.state == NavigationCameraState.OVERVIEW) camera.requestNavigationCameraToFollowing()
            else camera.requestNavigationCameraToOverview()
        }
        muteButton.setOnClickListener { isMuted = !isMuted }

        // Stay clear of the status and navigation bars (edge-to-edge is the default from Android 15).
        setOnApplyWindowInsetsListener { _, insets -> applyInsets(insets); insets }

        // Keep the follow camera clear of the banner and the bottom card.
        // Keep the map data credit visible above the card (its licence requires it).
        addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            camera.viewportPadding = EdgeInsets((banner.bottom + dp(8)).toDouble(), 0.0, (height - bottom.top + dp(8)).toDouble(), 0.0)
            val above = height - bottom.top + dp(6)
            mapView.mapstrixMap.getMapLibreMap { m ->
                m.uiSettings.setAttributionMargins(dp(16), 0, 0, above)
                m.uiSettings.setLogoMargins(dp(16), 0, 0, above)
            }
        }
        // Heading-up navigation has its own recenter control; the compass would sit under the status bar.
        mapView.mapstrixMap.getMapLibreMap { it.uiSettings.isCompassEnabled = false }
    }

    private fun text(sp: Float, color: Int, bold: Boolean = false) = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun roundButton(label: String) = TextView(context).apply {
        text = label
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        setTextColor(textColor)
        background = rounded(cardColor, dp(24).toFloat())
        elevation = dp(4).toFloat()
        isClickable = true
        contentDescription = when (label) { "✕" -> "End navigation"; "◎" -> "Recenter"; "⤢" -> "Route overview"; else -> "Mute" }
    }

    private fun rounded(color: Int, radius: Float) = GradientDrawable().apply { setColor(color); cornerRadius = radius }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    /** Feeds snapped locations to the map's puck. */
    private class PuckLocationProvider : com.mapstrix.maps.plugin.locationcomponent.LocationProvider {
        private val consumers = LinkedHashSet<com.mapstrix.maps.plugin.locationcomponent.LocationConsumer>()
        override fun registerLocationConsumer(consumer: com.mapstrix.maps.plugin.locationcomponent.LocationConsumer) { consumers += consumer }
        override fun unRegisterLocationConsumer(consumer: com.mapstrix.maps.plugin.locationcomponent.LocationConsumer) { consumers -= consumer }
        fun push(location: Location) = consumers.toList().forEach { it.onLocationUpdated(location) }
    }
}

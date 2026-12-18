package com.mapstrix.navigation.core

import com.mapstrix.api.directions.v5.models.DirectionsResponse
import com.mapstrix.api.directions.v5.models.DirectionsRoute
import com.mapstrix.api.directions.v5.models.RouteOptions

/** Where a route came from, like Mapbox's `RouterOrigin`. */
enum class RouterOrigin { ONLINE, CUSTOM }

/**
 * A route ready for navigation, like the Mapbox Navigation SDK v3's `NavigationRoute`: the Directions
 * route plus the options that produced it (needed for rerouting).
 */
class NavigationRoute internal constructor(
    val directionsRoute: DirectionsRoute,
    val routeOptions: RouteOptions,
    val origin: RouterOrigin,
    private val responseUuid: String?,
) {
    val routeIndex: Int get() = directionsRoute.routeIndex()?.toIntOrNull() ?: 0
    val id: String get() = "${responseUuid ?: "local"}#$routeIndex"

    override fun equals(other: Any?): Boolean = other is NavigationRoute && other.id == id && other.directionsRoute === directionsRoute
    override fun hashCode(): Int = id.hashCode()

    companion object {
        /** One route per alternative in [directionsResponseJson], primary first. */
        @JvmStatic
        @JvmOverloads
        fun create(directionsResponseJson: String, routeOptions: RouteOptions, origin: RouterOrigin = RouterOrigin.CUSTOM): List<NavigationRoute> =
            create(DirectionsResponse.fromJson(directionsResponseJson, routeOptions), routeOptions, origin)

        @JvmStatic
        @JvmOverloads
        fun create(response: DirectionsResponse, routeOptions: RouteOptions, origin: RouterOrigin = RouterOrigin.CUSTOM): List<NavigationRoute> =
            response.routes().map { NavigationRoute(it, routeOptions, origin, response.uuid()) }
    }
}

/** Why a route request failed, like Mapbox's `RouterFailure`. */
class RouterFailure(val message: String, val code: String? = null, val throwable: Throwable? = null)

/** Result of [MapstrixNavigation.requestRoutes], like Mapbox's `NavigationRouterCallback`. */
interface NavigationRouterCallback {
    fun onRoutesReady(routes: List<NavigationRoute>, routerOrigin: RouterOrigin)
    fun onFailure(reasons: List<RouterFailure>, routeOptions: RouteOptions)
    fun onCanceled(routeOptions: RouteOptions, routerOrigin: RouterOrigin) {}
}

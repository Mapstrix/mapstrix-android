package com.mapstrix.sample.automotive

import android.app.Application
import com.mapstrix.geojson.Point
import com.mapstrix.navigation.core.CarRoute
import com.mapstrix.navigation.core.CarRoutes
import com.mapstrix.navigation.ui.NavigationWaypoint

class SampleApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        CarRoutes.set(
            this,
            listOf(
                CarRoute("park", "Hyde Park loop", NavigationWaypoint(Point.fromLngLat(-0.1527, 51.5027), "Hyde Park Corner"), "From where you are",
                    listOf(NavigationWaypoint(Point.fromLngLat(-0.1586, 51.5131), separatesLegs = false))),
                CarRoute("bridge", "Tower Bridge", NavigationWaypoint(Point.fromLngLat(-0.0754, 51.5055), "Tower Bridge")),
            ),
        )
    }
}

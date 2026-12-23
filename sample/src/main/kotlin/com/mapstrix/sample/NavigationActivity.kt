package com.mapstrix.sample

import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import com.mapstrix.common.Mapstrix
import com.mapstrix.common.location.Location
import com.mapstrix.geojson.Point
import com.mapstrix.navigation.base.trip.model.RouteProgress
import com.mapstrix.navigation.ui.NavigationView
import com.mapstrix.navigation.ui.NavigationViewListener
import com.mapstrix.navigation.ui.NavigationWaypoint

/**
 * Simulated turn-by-turn across central London with one pass-through point, the way
 * a delivery or driving-lesson app would. `adb shell am start -n com.mapstrix.sample/.NavigationActivity`
 */
class NavigationActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Mapstrix.configure(BuildConfig.MAPSTRIX_TOKEN, BuildConfig.MAPSTRIX_BASE_URL)

        val view = NavigationView(this)
        setContentView(view)
        view.simulateRoute = !intent.getBooleanExtra("gps", false)
        view.showDetourButton = true
        view.showSpeedLimit = true
        view.listener = object : NavigationViewListener {
            override fun onRouteProgressChange(progress: RouteProgress) {
                Log.d(TAG, "progress ${progress.currentState} remaining=${progress.distanceRemaining.toInt()}m step=${progress.currentLegProgress.currentStepProgress.stepIndex}")
            }
            override fun onLocationChange(location: Location) {}
            override fun onError(message: String) { Log.e(TAG, "error: $message") }
            override fun onCancelNavigation() { finish() }
            override fun onArrive(waypointIndex: Int, point: Point, name: String?, isFinalDestination: Boolean) {
                Log.i(TAG, "arrive index=$waypointIndex final=$isFinalDestination")
            }
        }
        view.startNavigation(
            origin = Point.fromLngLat(-0.1276, 51.5072),
            destination = NavigationWaypoint(Point.fromLngLat(-0.0877, 51.5081), "Finish"),
            waypoints = listOf(NavigationWaypoint(Point.fromLngLat(-0.1195, 51.5033), separatesLegs = false)),
        )
    }

    private companion object { const val TAG = "MapstrixSample" }
}

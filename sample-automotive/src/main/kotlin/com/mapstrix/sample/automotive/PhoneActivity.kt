package com.mapstrix.sample.automotive

import android.app.Activity
import android.os.Bundle
import android.util.Log
import com.mapstrix.common.Mapstrix
import com.mapstrix.geojson.Point
import com.mapstrix.navigation.ui.NavigationView
import com.mapstrix.navigation.ui.NavigationViewListener
import com.mapstrix.navigation.ui.NavigationWaypoint

/**
 * What the phone would show, to check that both screens share a trip. Start it, then open the car app:
 * `adb shell am start --user 10 -n com.mapstrix.sample.automotive/.PhoneActivity`
 */
class PhoneActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Mapstrix.configure(getString(R.string.mapstrix_access_token), getString(R.string.mapstrix_base_url))
        val view = NavigationView(this)
        setContentView(view)
        view.simulateRoute = true
        view.listener = object : NavigationViewListener {
            override fun onCancelNavigation() { Log.i("PhoneActivity", "cancelled"); finish() }
            override fun onError(message: String) { Log.e("PhoneActivity", message) }
        }
        view.startNavigation(Point.fromLngLat(-0.1280, 51.5079), NavigationWaypoint(Point.fromLngLat(-0.1132, 51.5031), "Waterloo"))
    }
}

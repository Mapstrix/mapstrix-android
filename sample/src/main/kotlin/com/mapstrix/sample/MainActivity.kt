package com.mapstrix.sample

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.mapstrix.common.Mapstrix
import com.mapstrix.geojson.Point
import com.mapstrix.maps.CameraBoundsOptions
import com.mapstrix.maps.CoordinateBounds
import com.mapstrix.maps.MapView
import com.mapstrix.maps.Style
import com.mapstrix.maps.cameraOptions

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Mapstrix.configure(BuildConfig.MAPSTRIX_TOKEN, BuildConfig.MAPSTRIX_BASE_URL)

        val mapView = MapView(this)
        setContentView(mapView)
        val map = mapView.mapstrixMap
        val dark = intent.getBooleanExtra("dark", false)
        map.loadStyle(if (dark) Style.DARK else Style.STANDARD)
        map.setBounds(CameraBoundsOptions.Builder().bounds(CoordinateBounds.UNITED_KINGDOM).minZoom(4.0).build())
        map.setCamera(cameraOptions {
            center(Point.fromLngLat(intent.getDoubleExtra("lng", -0.1276), intent.getDoubleExtra("lat", 51.5072)))
            zoom(intent.getDoubleExtra("zoom", 13.0))
        })
    }
}

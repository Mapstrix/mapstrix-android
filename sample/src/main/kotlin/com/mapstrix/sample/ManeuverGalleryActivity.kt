package com.mapstrix.sample

import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.mapstrix.navigation.ui.maneuver.ManeuverIconView

/** Every maneuver icon on one screen, for visual checks. */
class ManeuverGalleryActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val cases = listOf(
            Triple("turn", "straight", null), Triple("turn", "slight left", null), Triple("turn", "left", null),
            Triple("turn", "sharp left", null), Triple("turn", "slight right", null), Triple("turn", "right", null),
            Triple("turn", "sharp right", null), Triple("turn", "uturn", null), Triple("roundabout", "left", 90.0),
            Triple("roundabout", "straight", 180.0), Triple("roundabout", "right", 270.0), Triple("arrive", null, null),
        )
        val d = resources.displayMetrics.density
        val grid = GridLayout(this).apply { columnCount = 3; setBackgroundColor(Color.parseColor("#14594B")); setPadding((24 * d).toInt(), (80 * d).toInt(), 0, 0) }
        for ((type, modifier, degrees) in cases) {
            grid.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, 0, (20 * d).toInt(), (20 * d).toInt())
                addView(ManeuverIconView(context).apply { setManeuver(type, modifier, degrees) }, LinearLayout.LayoutParams((80 * d).toInt(), (80 * d).toInt()))
                addView(TextView(context).apply { text = listOfNotNull(type, modifier, degrees?.toInt()?.let { "$it°" }).joinToString(" "); setTextColor(Color.WHITE); textSize = 11f })
            })
        }
        setContentView(grid)
    }
}

package com.mapstrix.navigation.car

import android.text.SpannableString
import androidx.annotation.DrawableRes
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.constraints.ConstraintManager
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarIcon
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.MessageInfo
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.navigation.model.RoutingInfo
import androidx.core.graphics.drawable.IconCompat
import com.mapstrix.navigation.core.CarRoutes

/** The main car screen: the map, with guidance while a trip is running. */
internal class CarNavigationScreen(carContext: CarContext, private val session: MapstrixCarSession, private val map: CarMap) : Screen(carContext) {
    override fun onGetTemplate(): Template {
        val trip = session.trip
        val template = NavigationTemplate.Builder().setBackgroundColor(CarColor.createCustom(BRAND, BRAND))
        val busy = session.busy
        when {
            trip == null && busy != null -> template.setNavigationInfo(RoutingInfo.Builder().setLoading(true).build())
            trip == null -> template.setNavigationInfo(MessageInfo.Builder(if (hasRoutes()) "Choose a route to begin" else "Start a route on your phone").build())
            trip.arrived -> template.setNavigationInfo(MessageInfo.Builder(trip.destinationName?.let { "Arrived at $it" } ?: "You have arrived").build())
            else -> {
                val step = trip.current
                val distance = trip.stepDistance
                template.setNavigationInfo(
                    if (trip.rerouting || step == null || distance == null) RoutingInfo.Builder().setLoading(true).build()
                    else RoutingInfo.Builder().setCurrentStep(step, distance).apply { trip.next?.let(::setNextStep) }.build(),
                )
                trip.estimate?.let(template::setDestinationTravelEstimate)
            }
        }
        template.setActionStrip(actions(trip))
        template.setMapActionStrip(mapActions())
        return template.build()
    }

    private fun hasRoutes() = CarRoutes.get(carContext).isNotEmpty()

    private fun actions(trip: CarTrip?): ActionStrip {
        val strip = ActionStrip.Builder()
        when {
            trip == null && hasRoutes() -> strip.addAction(button("Routes") { screenManager.push(CarRoutesScreen(carContext, session)) })
            // A strip can't be empty.
            trip == null -> strip.addAction(Action.APP_ICON)
            trip.arrived -> strip.addAction(button("Done") { session.endNavigation() })
            else -> {
                val muted = trip.navigation.isVoiceMuted
                strip.addAction(button(if (muted) "Unmute" else "Mute") { trip.navigation.isVoiceMuted = !muted })
                strip.addAction(button("End") { session.endNavigation() })
            }
        }
        return strip.build()
    }

    private fun mapActions() = ActionStrip.Builder().apply {
        addAction(Action.PAN)
        if (map.canRecenter) addAction(icon(R.drawable.mapstrix_car_recenter) { map.recenter() })
        addAction(icon(R.drawable.mapstrix_car_zoom_in) { map.zoom(1.0) })
        addAction(icon(R.drawable.mapstrix_car_zoom_out) { map.zoom(-1.0) })
    }.build()

    private fun button(title: String, onClick: () -> Unit) = Action.Builder().setTitle(title).setOnClickListener(onClick).build()

    private fun icon(@DrawableRes id: Int, onClick: () -> Unit) =
        Action.Builder().setIcon(CarIcon.Builder(IconCompat.createWithResource(carContext, id)).build()).setOnClickListener(onClick).build()

    private companion object {
        const val BRAND = 0xFF38239C.toInt()
    }
}

/** The app's list of trips. */
internal class CarRoutesScreen(carContext: CarContext, private val session: MapstrixCarSession) : Screen(carContext) {
    override fun onGetTemplate(): Template {
        val limit = carContext.getCarService(ConstraintManager::class.java).getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST)
        val items = ItemList.Builder().setNoItemsMessage("Open a route on your phone and it will appear here")
        for (route in CarRoutes.get(carContext).take(limit)) {
            val row = Row.Builder().setTitle(SpannableString(route.title)).setOnClickListener { session.start(route) }
            route.subtitle?.takeIf { it.isNotBlank() }?.let(row::addText)
            items.addItem(row.build())
        }
        return ListTemplate.Builder().setTitle("Routes").setHeaderAction(Action.BACK).setSingleList(items.build()).build()
    }
}

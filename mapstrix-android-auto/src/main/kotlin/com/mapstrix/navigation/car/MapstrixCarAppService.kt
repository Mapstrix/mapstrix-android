package com.mapstrix.navigation.car

import android.content.pm.ApplicationInfo
import androidx.car.app.CarAppService
import androidx.car.app.Session
import androidx.car.app.validation.HostValidator

/**
 * The car app on Android Auto: a map while idle, the app's [com.mapstrix.navigation.core.CarRoutes] to start from, and
 * guidance that shares its trip with the phone. A driving trip started on the phone appears in the car by itself, and
 * ending it on either screen ends both. Declared in this artifact's manifest, so there is nothing to register.
 */
open class MapstrixCarAppService : CarAppService() {
    override fun createHostValidator(): HostValidator =
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
        else HostValidator.Builder(applicationContext).addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample).build()

    override fun onCreateSession(): Session = MapstrixCarSession()
}

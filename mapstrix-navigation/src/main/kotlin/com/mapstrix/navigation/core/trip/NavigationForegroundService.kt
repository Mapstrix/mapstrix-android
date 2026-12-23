package com.mapstrix.navigation.core.trip

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.text.format.DateFormat
import android.util.Log
import com.mapstrix.navigation.R
import com.mapstrix.navigation.base.trip.model.RouteProgress
import com.mapstrix.navigation.ui.formatter.DistanceFormatter
import java.util.Date

/**
 * A location foreground service that keeps the trip session alive while the app is in the background, like the
 * Mapbox Navigation SDK's trip service. Started and stopped by `MapstrixNavigation.startTripSession` /
 * `stopTripSession`; apps don't use it directly. Its ongoing notification shows the next instruction and the ETA.
 */
class NavigationForegroundService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // startForegroundService() requires startForeground() even if the trip already ended meanwhile.
        try {
            val n = notification ?: TripNotification(this, DistanceFormatter.IMPERIAL).build(null)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(TripNotification.ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            } else {
                startForeground(TripNotification.ID, n)
            }
        } catch (e: RuntimeException) {
            // No location permission, or started from the background (Android 12+). Guidance carries on in the
            // foreground only.
            Log.w(TAG, "Could not start the navigation foreground service", e)
            stopSelf()
            return START_NOT_STICKY
        }
        running = true
        if (!wanted) shutdown()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        super.onDestroy()
    }

    private fun shutdown() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    internal companion object {
        private const val TAG = "MapstrixNavigation"

        @Volatile private var wanted = false
        @Volatile private var running = false
        @Volatile var notification: Notification? = null

        fun start(context: Context) {
            wanted = true
            val intent = Intent(context, NavigationForegroundService::class.java)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent) else context.startService(intent)
            } catch (e: RuntimeException) {
                wanted = false
                Log.w(TAG, "Could not start the navigation foreground service", e)
            }
        }

        fun stop(context: Context) {
            wanted = false
            notification = null
            // Not started yet: onStartCommand sees !wanted and stops itself after calling startForeground.
            if (running) context.stopService(Intent(context, NavigationForegroundService::class.java))
            // A progress update may have posted it before the service went foreground.
            (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(TripNotification.ID)
        }
    }
}

/** Adds to the trip notification, for example what a car screen shows. Set [extender] once, from the main thread. */
object TripNotificationExtender {
    fun interface Extender {
        fun extend(builder: Notification.Builder, progress: RouteProgress)
    }

    @JvmStatic
    var extender: Extender? = null
}

/** Builds and refreshes the trip notification. */
internal class TripNotification(private val context: Context, private val distanceUnit: String) {
    private val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private var lastContent: Content? = null

    data class Content(val title: String, val text: String)

    /** Post the latest progress, if the text changed. */
    fun update(progress: RouteProgress) {
        val c = content(progress)
        if (c == lastContent) return
        lastContent = c
        val n = build(c, progress)
        NavigationForegroundService.notification = n
        try {
            manager.notify(ID, n)
        } catch (e: SecurityException) {
            // POST_NOTIFICATIONS denied: the service still runs, the notification just isn't shown.
        }
    }

    fun content(progress: RouteProgress): Content {
        val step = progress.currentLegProgress.currentStepProgress
        val instruction = progress.bannerInstructions?.primary()?.text()?.takeIf { it.isNotBlank() }
        val next = DistanceFormatter.format(step.distanceRemaining, distanceUnit)
        val title = if (instruction != null) "$next · $instruction" else "Navigating"
        val eta = DateFormat.getTimeFormat(context).format(Date(System.currentTimeMillis() + (progress.durationRemaining * 1000).toLong()))
        val text = "${DistanceFormatter.formatDuration(progress.durationRemaining)} · " +
            "${DistanceFormatter.format(progress.distanceRemaining, distanceUnit)} · arrive $eta"
        return Content(title, text)
    }

    fun build(content: Content?, progress: RouteProgress? = null): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ensureChannel()
            Notification.Builder(context, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(context).setPriority(Notification.PRIORITY_LOW)
        }
        builder.setSmallIcon(R.drawable.mapstrix_ic_navigation)
            .setContentTitle(content?.title ?: "Navigating")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) Notification.CATEGORY_NAVIGATION else Notification.CATEGORY_SERVICE)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
        content?.text?.let(builder::setContentText)
        openAppIntent()?.let(builder::setContentIntent)
        if (progress != null) TripNotificationExtender.extender?.extend(builder, progress)
        return builder.build()
    }

    private fun openAppIntent(): PendingIntent? {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return null
        return PendingIntent.getActivity(context, 0, launch, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Navigation", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Turn-by-turn guidance while the app is in the background"
                setShowBadge(false)
            },
        )
    }

    companion object {
        const val ID = 0x4D4C // "ML"
        const val CHANNEL_ID = "mapstrix_navigation"
    }
}

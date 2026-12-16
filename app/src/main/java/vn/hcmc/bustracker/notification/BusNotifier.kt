package vn.hcmc.bustracker.notification

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.core.app.NotificationCompat
import androidx.core.graphics.drawable.IconCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import vn.hcmc.bustracker.MainActivity
import vn.hcmc.bustracker.R
import vn.hcmc.bustracker.tracking.TrackingService
import javax.inject.Inject
import javax.inject.Singleton

/**
 * All notifications are local (no push services, no network).
 *
 * - Ongoing "trip progress" notification: on Android 16 (API 36) it is built
 *   through NotificationCompat (core 1.17+) with the Live Update promotion
 *   pieces — setRequestPromotedOngoing, setShortCriticalText (status-bar chip)
 *   and NotificationCompat.ProgressStyle — gated by
 *   NotificationManager.canPostPromotedNotifications(). On older versions the
 *   same notification degrades to a classic progress bar.
 * - Alert notifications fire 2-3 stops before the destination and on arrival,
 *   on a HIGH-importance channel so they pop up as heads-up banners.
 * - Every notification deep-links to the app: taps carry the active lineId so
 *   they open that line's journey screen directly instead of Home. The ongoing
 *   one also carries a Stop action that works without the UI.
 * - All user-visible text comes from string resources (EN + VI).
 */
@Singleton
class BusNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val nm: NotificationManager =
        context.getSystemService(NotificationManager::class.java)

    private fun openAppIntent(lineId: String?): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            if (lineId != null) putExtra(TrackingService.EXTRA_LINE_ID, lineId)
        }
        return PendingIntent.getActivity(
            context, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private val stopServiceIntent: PendingIntent = PendingIntent.getService(
        context, 1,
        Intent(context, TrackingService::class.java).setAction(TrackingService.ACTION_STOP),
        PendingIntent.FLAG_IMMUTABLE,
    )

    private val locationSettingsIntent: PendingIntent = PendingIntent.getActivity(
        context, 2,
        Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS),
        PendingIntent.FLAG_IMMUTABLE,
    )

    fun createChannels() {
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_PROGRESS,
                context.getString(R.string.channel_progress_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = context.getString(R.string.channel_progress_description)
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ALERTS,
                context.getString(R.string.channel_alerts_name),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply { description = context.getString(R.string.channel_alerts_description) }
        )
        // Installs upgraded from the old DEFAULT-importance alerts channel would
        // keep silencing heads-up alerts; drop the legacy channel so v2 applies.
        nm.deleteNotificationChannel(LEGACY_CHANNEL_ALERTS)
    }

    fun startingNotification(lineId: String?): Notification =
        progressBuilder(context.getString(R.string.notif_starting), null, 0, chip = null, lineId = lineId).build()

    /** Called repeatedly with the same id -> notification updates in place. */
    fun showProgress(
        lineId: String,
        lineName: String,
        destName: String,
        remaining: Int,
        percent: Int,
        arrived: Boolean,
        pastDestination: Boolean = false,
    ) {
        val title = "$lineName → $destName"
        val text = when {
            arrived -> context.getString(R.string.notif_arriving_at, destName)
            // Past the destination without a confirmed arrival: say so instead of
            // claiming the destination stop is being approached.
            pastDestination -> context.getString(R.string.past_destination)
            // remaining == 0 without arrival: mid-gap, approaching the stop.
            remaining == 0 -> context.getString(R.string.approaching_stop, destName)
            remaining == 1 -> context.getString(R.string.one_stop_to_go)
            else -> context.getString(R.string.stops_to_go, remaining)
        }
        val chip = when {
            arrived -> context.getString(R.string.chip_arriving)
            pastDestination -> context.getString(R.string.chip_passed)
            remaining == 0 -> context.getString(R.string.chip_lt_one_stop)
            remaining == 1 -> context.getString(R.string.chip_one_stop)
            else -> context.getString(R.string.chip_stops, remaining)
        }
        nm.notify(PROGRESS_NOTIFICATION_ID, progressBuilder(title, text, percent, chip, lineId).build())
    }

    fun alert(lineId: String, lineName: String, destName: String, remaining: Int) {
        val title = if (remaining <= 1) {
            context.getString(R.string.one_stop_to_go)
        } else {
            context.getString(R.string.stops_to_go, remaining)
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_bus)
            .setContentTitle(title)
            .setContentText(context.getString(R.string.notif_alert_body, destName, lineName))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openAppIntent(lineId))
            .setAutoCancel(true)
            .build()
        nm.notify(ALERT_BASE + remaining.coerceIn(1, 9), notification)
    }

    fun arrived(lineId: String, destName: String) {
        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_bus)
            .setContentTitle(context.getString(R.string.notif_arrived_title))
            .setContentText(context.getString(R.string.notif_arrived_body, destName))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openAppIntent(lineId))
            .setAutoCancel(true)
            .build()
        nm.notify(ALERT_ARRIVAL, notification)
    }

    /** One-time heads-up: relative-progression analysis says the rider goes the wrong way. */
    fun wrongDirection(lineId: String, lineName: String) {
        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_bus)
            .setContentTitle(context.getString(R.string.notif_wrong_direction_title))
            .setContentText(context.getString(R.string.notif_wrong_direction_body, lineName))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openAppIntent(lineId))
            .setAutoCancel(true)
            .build()
        nm.notify(ALERT_WRONG_DIRECTION, notification)
    }

    /** Terminal failure (missing permission, bad intent, location error). */
    fun fail(@StringRes messageRes: Int, openLocationSettings: Boolean = false, vararg formatArgs: Any?) {
        val builder = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_bus)
            .setContentTitle(context.getString(R.string.notif_error_title))
            .setContentText(context.getString(messageRes, *formatArgs))
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openAppIntent(null))
            .setAutoCancel(true)
        if (openLocationSettings) {
            builder.addAction(
                R.drawable.ic_bus,
                context.getString(R.string.action_location_settings),
                locationSettingsIntent,
            )
        }
        nm.notify(ALERT_ERROR, builder.build())
    }

    fun cancelProgress() {
        nm.cancel(PROGRESS_NOTIFICATION_ID)
    }

    private fun progressBuilder(
        title: String,
        text: String?,
        percent: Int,
        chip: String?,
        lineId: String?,
    ): NotificationCompat.Builder {
        val builder = NotificationCompat.Builder(context, CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_bus)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent(lineId))
            .addAction(R.drawable.ic_bus, context.getString(R.string.action_stop), stopServiceIntent)
        if (isLiveUpdatesSupported()) {
            builder.setRequestPromotedOngoing(true)
            chip?.let { builder.setShortCriticalText(it) }
            builder.setStyle(liveUpdateStyle(percent))
        } else {
            builder.setProgress(100, percent.coerceIn(0, 100), false)
        }
        return builder
    }

    /** Live Updates need API 36+ and the promoted-notifications permission. */
    private fun isLiveUpdatesSupported(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA &&
            nm.canPostPromotedNotifications()

    private fun liveUpdateStyle(percent: Int): NotificationCompat.ProgressStyle {
        val p = percent.coerceIn(0, 100)
        val style = NotificationCompat.ProgressStyle()
        style.setStyledByProgress(false)
        style.setProgress(p)
        style.setProgressTrackerIcon(IconCompat.createWithResource(context, R.drawable.ic_bus))
        if (p > 0) style.addProgressSegment(NotificationCompat.ProgressStyle.Segment(p).setColor(TRAVELLED_COLOR))
        if (p < 100) style.addProgressSegment(NotificationCompat.ProgressStyle.Segment(100 - p).setColor(REMAINING_COLOR))
        style.addProgressPoint(NotificationCompat.ProgressStyle.Point(100).setColor(DEST_COLOR))
        return style
    }

    companion object {
        const val CHANNEL_PROGRESS = "trip_progress"

        /** v2: the legacy channel was IMPORTANCE_DEFAULT, which silences alerts. */
        const val CHANNEL_ALERTS = "stop_alerts_v2"
        private const val LEGACY_CHANNEL_ALERTS = "stop_alerts"

        /** Single source of truth — TrackingService posts through this id. */
        const val PROGRESS_NOTIFICATION_ID = 42

        private const val ALERT_BASE = 100 // id = ALERT_BASE + remainingStops
        private const val ALERT_WRONG_DIRECTION = 997
        private const val ALERT_ARRIVAL = 999
        private const val ALERT_ERROR = 998
        private const val TRAVELLED_COLOR = 0xFF2E7D32.toInt()
        private const val REMAINING_COLOR = 0xFF9E9E9E.toInt()
        private const val DEST_COLOR = 0xFFE53935.toInt()
    }
}
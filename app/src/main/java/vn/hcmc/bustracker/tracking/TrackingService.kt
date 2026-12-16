package vn.hcmc.bustracker.tracking

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.annotation.StringRes
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import vn.hcmc.bustracker.R
import vn.hcmc.bustracker.data.BusDataRepository
import vn.hcmc.bustracker.data.UserPrefsRepository
import vn.hcmc.bustracker.data.model.BusLine
import vn.hcmc.bustracker.data.model.Direction
import vn.hcmc.bustracker.data.model.opposite
import vn.hcmc.bustracker.domain.GpsPoint
import vn.hcmc.bustracker.domain.TripProgress
import vn.hcmc.bustracker.domain.WrongDirectionDetector
import vn.hcmc.bustracker.location.LocationDisabledException
import vn.hcmc.bustracker.location.LocationProvider
import vn.hcmc.bustracker.notification.BusNotifier
import vn.hcmc.bustracker.notification.HapticAlert
import vn.hcmc.bustracker.notification.VoiceAnnouncer
import javax.inject.Inject

/**
 * Foreground service that runs the live tracking while the screen is off.
 *
 * Battery notes:
 * - Location updates are throttled (3 s / 10 m) by LocationProvider.
 * - No wake locks, no network, no polling — pure GPS event stream.
 * - The service stops itself on arrival, on the Stop action, or on errors.
 *
 * Lifecycle notes:
 * - START_REDELIVER_INTENT: if the process dies mid-trip, Android redelivers
 *   the full start intent and tracking resumes from the bundled data.
 * - The service promotes itself to foreground before any early exit, so
 *   startForegroundService() never risks ForegroundServiceDidNotStartInTimeException.
 *   On API 34+ a revoked location permission makes that promotion throw
 *   SecurityException — it is caught and surfaced as a localized error
 *   instead of crashing.
 * - State is published immediately (before the first GPS fix) so the UI always
 *   shows a live card with a working Stop button.
 */
@AndroidEntryPoint
class TrackingService : Service() {

    @Inject lateinit var locationProvider: LocationProvider
    @Inject lateinit var busDataRepository: BusDataRepository
    @Inject lateinit var notifier: BusNotifier
    @Inject lateinit var stateHolder: TrackingStateHolder
    @Inject lateinit var voiceAnnouncer: VoiceAnnouncer
    @Inject lateinit var hapticAlert: HapticAlert
    @Inject lateinit var userPrefs: UserPrefsRepository

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var collectJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        notifier.createChannels()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stateHolder.update(null)
            shutdown()
            stopSelf()
            return START_NOT_STICKY
        }

        val lineId = intent?.getStringExtra(EXTRA_LINE_ID)
        val destIndex = intent?.getIntExtra(EXTRA_DEST_INDEX, -1) ?: -1
        val threshold = (intent?.getIntExtra(EXTRA_THRESHOLD, 3) ?: 3).coerceIn(1, 5)
        val direction = if (intent?.getBooleanExtra(EXTRA_REVERSE, false) == true) {
            Direction.REVERSE
        } else {
            Direction.FORWARD
        }

        // Foreground first, validate afterwards. On API 34+ a revoked location
        // permission makes the promotion throw SecurityException; fail
        // gracefully instead of crashing before the checks below can run.
        try {
            promoteToForeground(lineId)
        } catch (_: SecurityException) {
            fail(R.string.error_permission_revoked)
            return START_NOT_STICKY
        }

        if (lineId == null || destIndex < 0) {
            fail(R.string.error_missing_trip_data)
            return START_NOT_STICKY
        }
        if (!locationProvider.hasLocationPermission()) {
            fail(R.string.error_no_permission)
            return START_NOT_STICKY
        }

        // Coarse (approximate) grants get a wider accuracy tolerance.
        val maxAccuracyM = if (locationProvider.hasFineLocationPermission()) {
            FINE_FIX_ACCURACY_M
        } else {
            COARSE_FIX_ACCURACY_M
        }

        // Never let two collectors fight over the same state/notifications.
        collectJob?.cancel()
        collectJob = scope.launch {
            val lines = busDataRepository.getLines().getOrNull()
            val line = lines?.firstOrNull { it.id == lineId }
            if (line == null) {
                fail(R.string.error_line_not_found, false, lineId)
                return@launch
            }
            val stops = line.stopsIn(direction)
            if (destIndex >= stops.size) {
                fail(R.string.error_dest_out_of_range)
                return@launch
            }
            val destName = stops[destIndex].name
            val progress = TripProgress(stops, destIndex)
            // Wrong-direction analysis watches the OPPOSITE stop list — the list
            // the rider physically passes when going the wrong way.
            val wrongDetector = WrongDirectionDetector(line.stopsIn(direction.opposite()))
            var wrongNotified = false
            val voiceEnabled = userPrefs.voiceAlertsEnabled.first()
            val vibrationEnabled = userPrefs.vibrationEnabled.first()
            var alertFired = false
            var finished = false

            // Publish immediately so the UI shows a live card before the first fix.
            publish(line, direction, destIndex, destName, currentIndex = -1, remaining = destIndex.coerceAtLeast(0), percent = 0, arrived = false)

            try {
                locationProvider.updates().collect { location ->
                    // Drop coarse/wild fixes before they can mislock the trip.
                    if (location.hasAccuracy() && location.accuracy > maxAccuracyM) return@collect
                    val point = GpsPoint(location.latitude, location.longitude)
                    val snapshot = progress.update(point)
                    val wrong = if (!snapshot.arrived) {
                        wrongDetector.update(point, snapshot.currentIndex)
                    } else {
                        false
                    }
                    // One-time localized warning when wrong direction is first detected.
                    if (wrong && !wrongNotified) {
                        wrongNotified = true
                        notifier.wrongDirection(line.id, line.name)
                    }
                    publish(
                        line, direction, destIndex, destName,
                        currentIndex = snapshot.currentIndex,
                        remaining = snapshot.remainingStops,
                        percent = snapshot.percent,
                        arrived = snapshot.arrived,
                        pastDestination = snapshot.pastDestination,
                        wrongDirection = wrong,
                    )
                    // Only update the ongoing notification once the trip is locked
                    // onto the route and not yet arrived: a first off-route fix must
                    // not replace "Starting trip…" with a stop count, and the update
                    // would be cancelled a moment later by arrived() anyway.
                    if (snapshot.currentIndex >= 0 && !snapshot.arrived) {
                        notifier.showProgress(
                            line.id, line.name, destName,
                            snapshot.remainingStops, snapshot.percent, snapshot.arrived,
                            pastDestination = snapshot.pastDestination,
                        )
                    }

                    // Fire the heads-up alert once, when the threshold is first reached.
                    // The currentIndex >= 0 gate keeps a short trip (destIndex within
                    // the threshold) from consuming the alert on an off-route fix.
                    if (!alertFired && snapshot.currentIndex >= 0 && !snapshot.arrived && snapshot.remainingStops in 1..threshold) {
                        alertFired = true
                        notifier.alert(line.id, line.name, destName, snapshot.remainingStops)
                        if (vibrationEnabled) hapticAlert.pulseAlert()
                        if (voiceEnabled) voiceAnnouncer.speak(getString(R.string.tts_approaching, destName))
                    }

                    if (snapshot.arrived) {
                        finished = true
                        notifier.arrived(line.id, destName)
                        if (vibrationEnabled) hapticAlert.pulseArrived()
                        // VoiceAnnouncer is a singleton with an idle auto-shutdown,
                        // so the stopSelf() below never cuts the arrival phrase short.
                        if (voiceEnabled) voiceAnnouncer.speak(getString(R.string.tts_arrived, destName))
                        notifier.cancelProgress()
                        shutdown()
                        stopSelf()
                    }
                }
            } catch (e: CancellationException) {
                // shutdown() cancels this job on user Stop / arrival / restart —
                // a normal cancellation is NOT a location failure.
                throw e
            } catch (e: Exception) {
                if (!finished) {
                    val locationOff = e is LocationDisabledException
                    fail(
                        if (locationOff) R.string.error_location_disabled else R.string.error_location_failed,
                        openLocationSettings = locationOff,
                    )
                }
            }
        }
        return START_REDELIVER_INTENT
    }

    private fun promoteToForeground(lineId: String?) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                BusNotifier.PROGRESS_NOTIFICATION_ID,
                notifier.startingNotification(lineId),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
            )
        } else {
            startForeground(BusNotifier.PROGRESS_NOTIFICATION_ID, notifier.startingNotification(lineId))
        }
    }

    private fun publish(
        line: BusLine,
        direction: Direction,
        destIndex: Int,
        destName: String,
        currentIndex: Int,
        remaining: Int,
        percent: Int,
        arrived: Boolean,
        pastDestination: Boolean = false,
        wrongDirection: Boolean = false,
    ) {
        stateHolder.update(
            TrackingState(
                lineId = line.id,
                lineName = line.name,
                direction = direction,
                destIndex = destIndex,
                destName = destName,
                currentIndex = currentIndex,
                remainingStops = remaining,
                percent = percent,
                arrived = arrived,
                pastDestination = pastDestination,
                wrongDirection = wrongDirection,
            )
        )
    }

    /**
     * Terminal failure. [cancelCollector] stays true for external callers, but
     * fail() may run inside collectJob itself — cancelling our own coroutine
     * mid-method would abort cleanup, so internal failures pass false and let
     * the coroutine unwind normally via stopSelf().
     */
    private fun fail(
        @StringRes messageRes: Int,
        openLocationSettings: Boolean = false,
        vararg formatArgs: Any?,
    ) {
        notifier.fail(messageRes, openLocationSettings, *formatArgs)
        stateHolder.update(null)
        shutdown(cancelCollector = false)
        stopSelf()
    }

    private fun shutdown(cancelCollector: Boolean = true) {
        if (cancelCollector) collectJob?.cancel()
        collectJob = null
        notifier.cancelProgress()
        stopForeground(STOP_FOREGROUND_REMOVE)
        // Keep an "arrived" snapshot so the UI can still show it; drop everything else.
        val state = stateHolder.state.value
        if (state == null || !state.arrived) {
            stateHolder.update(null)
        }
    }

    override fun onDestroy() {
        shutdown()
        // On arrival the singleton's idle timer lets the announcement finish;
        // any other teardown (Stop / error) cuts TTS immediately.
        if (stateHolder.state.value?.arrived != true) voiceAnnouncer.shutdown()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "vn.hcmc.bustracker.ACTION_STOP"
        const val EXTRA_LINE_ID = "line_id"
        const val EXTRA_DEST_INDEX = "dest_index"
        const val EXTRA_REVERSE = "reverse"
        const val EXTRA_THRESHOLD = "threshold"

        /** Wild-fix accuracy caps (meters): fine vs approximate grant. */
        private const val FINE_FIX_ACCURACY_M = 150f
        private const val COARSE_FIX_ACCURACY_M = 500f
    }
}
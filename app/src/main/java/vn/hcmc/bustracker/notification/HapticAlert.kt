package vn.hcmc.bustracker.notification

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Distinct haptic signatures for trip alerts (opt-in via the vibration
 * preference):
 * - pulseAlert(): 2 crisp pulses — heads-up warning / approaching.
 * - pulseArrived(): 3 stronger pulses — destination reached.
 *
 * Uses VibratorManager on API 31+ and the legacy Vibrator on API 26-30;
 * everything is wrapped in runCatching so a device without a vibrator (or a
 * revoked VIBRATE state) can never crash tracking.
 */
@Singleton
class HapticAlert @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val vibrator: Vibrator? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
        } else {
            @Suppress("DEPRECATION") // VIBRATOR_SERVICE is the only path on API 26-30.
            context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
    }.getOrNull()

    fun pulseAlert() = vibrate(ALERT_PATTERN)

    fun pulseArrived() = vibrate(ARRIVED_PATTERN)

    private fun vibrate(pattern: LongArray) {
        val vibrator = vibrator ?: return
        runCatching {
            if (!vibrator.hasVibrator()) return
            // -1 = play the waveform once; repeat index 0 would loop forever.
            vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
        }
    }

    private companion object {
        val ALERT_PATTERN = longArrayOf(0, 250, 150, 250)
        val ARRIVED_PATTERN = longArrayOf(0, 400, 150, 400, 150, 500)
    }
}
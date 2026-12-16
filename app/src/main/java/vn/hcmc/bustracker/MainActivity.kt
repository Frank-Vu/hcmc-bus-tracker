package vn.hcmc.bustracker

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import dagger.hilt.android.AndroidEntryPoint
import vn.hcmc.bustracker.notification.BusNotifier
import vn.hcmc.bustracker.tracking.TrackingService
import vn.hcmc.bustracker.ui.navigation.AppNavHost
import vn.hcmc.bustracker.ui.theme.HcmcBusTheme
import javax.inject.Inject

/**
 * Single-activity host. The manifest declares launchMode="singleTop", so
 * tapping a notification that carries a lineId extra delivers onNewIntent —
 * the deep-link state below re-runs navigation to that line's journey screen.
 * The monotonically increasing seq makes repeat taps of the same notification
 * re-trigger navigation even when the lineId is unchanged.
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var notifier: BusNotifier

    private val deepLink = mutableStateOf<Pair<Int, String?>>(0 to null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // (Re-)create notification channels on every launch: a per-app language
        // switch recreates the activity, and the channels' names/descriptions
        // come from string resources that just changed language.
        notifier.createChannels()
        // Notification permission is deliberately NOT requested here — it is
        // deferred to the first trip start in JourneyScreen.
        // Only the original launch consumes the deep link: on a recreation
        // (rotation, dark-mode toggle) the saved state restores navigation, and
        // replaying the link would yank the user back into JourneyScreen after
        // they pressed Back to Home.
        if (savedInstanceState == null) {
            applyDeepLink(intent)
        }
        setContent {
            HcmcBusTheme {
                AppNavHost(deepLink = deepLink)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyDeepLink(intent)
    }

    private fun applyDeepLink(intent: Intent?) {
        val lineId = intent?.getStringExtra(TrackingService.EXTRA_LINE_ID) ?: return
        // Consume the extra so configuration changes never replay the link.
        intent?.removeExtra(TrackingService.EXTRA_LINE_ID)
        deepLink.value = (deepLink.value.first + 1) to lineId
    }
}
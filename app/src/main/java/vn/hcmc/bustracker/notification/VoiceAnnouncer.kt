package vn.hcmc.bustracker.notification

import android.content.Context
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Opt-in offline voice announcements (default OFF — enabled in Settings).
 *
 * - Lazy: TextToSpeech is only initialized on the first speak() call, so a
 *   user who never enables voice alerts never pays for an engine binding.
 * - Locale-aware: speaks only when the app locale is actually installed
 *   (setLanguage >= LANG_AVAILABLE, which also switches the engine's voice);
 *   otherwise silently skips — no
 *   garbled English voice reading Vietnamese, and vice versa.
 * - Queues the latest phrase if speak() arrives while the engine is still
 *   initializing, and speaks it once OnInitListener succeeds.
 * - Singleton with a 15 s idle auto-shutdown: TrackingService may stop itself
 *   right after the arrival announcement, and onDestroy must NOT cut the
 *   utterance mid-sentence — the idle timer shuts the engine down cleanly.
 */
@Singleton
class VoiceAnnouncer @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pendingPhrase: String? = null
    private var idleShutdown: Job? = null

    /** Bumped on every engine creation/shutdown so stale init callbacks are ignored. */
    private var engineGeneration = 0

    fun speak(text: String) {
        cancelIdleShutdown()
        idleShutdown = scope.launch {
            delay(IDLE_SHUTDOWN_MS)
            shutdown()
        }
        val engine = tts ?: ensureEngine()
        pendingPhrase = text
        if (ready) flushPending()
    }

    private fun ensureEngine(): TextToSpeech {
        val generation = ++engineGeneration
        // OnInitListener only arrives via the constructor; the generation check
        // ignores callbacks from engines that were replaced or shut down while
        // they were still initializing.
        val instance = TextToSpeech(context) { status ->
            if (generation == engineGeneration && status == TextToSpeech.SUCCESS) {
                ready = true
                flushPending()
            }
        }
        tts = instance
        ready = false
        instance.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )
        return instance
    }

    private fun flushPending() {
        val text = pendingPhrase ?: return
        pendingPhrase = null
        val engine = tts ?: return
        if (!ready) return
        val locales = context.resources.configuration.locales
        if (locales.isEmpty()) return
        val locale = locales[0]
        // Only speak when the language is really installed on the device.
        // setLanguage both validates the voice data and switches the engine
        // to this locale; isLanguageAvailable alone would read with the
        // system default voice.
        if (engine.setLanguage(locale) >= TextToSpeech.LANG_AVAILABLE) {
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "hcmc-bus-tracker")
        }
    }

    fun shutdown() {
        cancelIdleShutdown()
        engineGeneration++
        ready = false
        pendingPhrase = null
        tts?.shutdown()
        tts = null
    }

    private fun cancelIdleShutdown() {
        idleShutdown?.cancel()
        idleShutdown = null
    }

    private companion object {
        const val IDLE_SHUTDOWN_MS = 15_000L
    }
}
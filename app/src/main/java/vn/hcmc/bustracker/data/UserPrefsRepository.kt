package vn.hcmc.bustracker.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import vn.hcmc.bustracker.data.model.Direction
import vn.hcmc.bustracker.data.model.SavedTrip
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore by preferencesDataStore(name = "prefs")

/**
 * Lightweight local settings (DataStore): alert threshold, favorites, recent
 * trips, and the opt-in voice/haptic alert preferences. All persistence is
 * offline; a corrupt preference file falls back to defaults instead of crashing.
 */
@Singleton
class UserPrefsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val data = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }

    val alertThreshold: Flow<Int> = data.map { it[KEY_THRESHOLD] ?: DEFAULT_THRESHOLD }

    val favorites: Flow<List<SavedTrip>> = data.map { SavedTripCodec.decode(it[KEY_FAVORITES]) }
    val recents: Flow<List<SavedTrip>> = data.map { SavedTripCodec.decode(it[KEY_RECENTS]) }

    /** Opt-in: device TTS announcements during tracking (default off). */
    val voiceAlertsEnabled: Flow<Boolean> = data.map { it[KEY_VOICE_ALERTS] ?: false }
    /** Haptic pulse signatures for alerts/arrival (default on). */
    val vibrationEnabled: Flow<Boolean> = data.map { it[KEY_VIBRATION] ?: true }

    suspend fun setAlertThreshold(stopsBefore: Int) {
        context.dataStore.edit { it[KEY_THRESHOLD] = stopsBefore }
    }

    suspend fun setVoiceAlertsEnabled(enabled: Boolean) {
        context.dataStore.edit { it[KEY_VOICE_ALERTS] = enabled }
    }

    suspend fun setVibrationEnabled(enabled: Boolean) {
        context.dataStore.edit { it[KEY_VIBRATION] = enabled }
    }

    suspend fun toggleFavorite(trip: SavedTrip) {
        context.dataStore.edit { prefs ->
            val current = SavedTripCodec.decode(prefs[KEY_FAVORITES])
            prefs[KEY_FAVORITES] = SavedTripCodec.encode(SavedTripCodec.toggleFavorite(current, trip))
        }
    }

    suspend fun removeFavorite(lineId: String, direction: Direction, destIndex: Int) {
        context.dataStore.edit { prefs ->
            val current = SavedTripCodec.decode(prefs[KEY_FAVORITES])
                .filterNot { it.matches(lineId, direction, destIndex) }
            prefs[KEY_FAVORITES] = SavedTripCodec.encode(current)
        }
    }

    suspend fun recordRecent(trip: SavedTrip) {
        context.dataStore.edit { prefs ->
            val current = SavedTripCodec.decode(prefs[KEY_RECENTS])
            prefs[KEY_RECENTS] = SavedTripCodec.encode(SavedTripCodec.recordRecent(current, trip))
        }
    }

    private companion object {
        val KEY_THRESHOLD = intPreferencesKey("alert_threshold")
        val KEY_FAVORITES = stringPreferencesKey("favorite_trips")
        val KEY_RECENTS = stringPreferencesKey("recent_trips")
        val KEY_VOICE_ALERTS = booleanPreferencesKey("voice_alerts_enabled")
        val KEY_VIBRATION = booleanPreferencesKey("vibration_enabled")
        const val DEFAULT_THRESHOLD = 3
    }
}
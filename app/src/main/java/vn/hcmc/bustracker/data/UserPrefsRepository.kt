package vn.hcmc.bustracker.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore by preferencesDataStore(name = "prefs")

/** Lightweight local settings (DataStore). Alert threshold, etc. */
@Singleton
class UserPrefsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    val alertThreshold: Flow<Int> =
        context.dataStore.data.map { it[KEY_THRESHOLD] ?: DEFAULT_THRESHOLD }

    suspend fun setAlertThreshold(stopsBefore: Int) {
        context.dataStore.edit { it[KEY_THRESHOLD] = stopsBefore }
    }

    private companion object {
        val KEY_THRESHOLD = intPreferencesKey("alert_threshold")
        const val DEFAULT_THRESHOLD = 3
    }
}
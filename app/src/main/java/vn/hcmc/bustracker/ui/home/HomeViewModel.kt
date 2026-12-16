package vn.hcmc.bustracker.ui.home

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.hcmc.bustracker.data.BusDataRepository
import vn.hcmc.bustracker.data.BusDataset
import vn.hcmc.bustracker.data.UserPrefsRepository
import vn.hcmc.bustracker.data.model.BusLine
import vn.hcmc.bustracker.data.model.SavedTrip
import vn.hcmc.bustracker.domain.normalizeForSearch
import vn.hcmc.bustracker.tracking.TrackingState
import vn.hcmc.bustracker.tracking.TrackingStateHolder
import javax.inject.Inject

data class HomeUiState(
    val loading: Boolean = true,
    val query: String = "",
    val lines: List<BusLine> = emptyList(),
    /** True when loading failed — the UI must show an error, not an empty list. */
    val loadError: Boolean = false,
    /** Non-null while a trip is active (on any line) — shown as a resume banner. */
    val activeTrip: TrackingState? = null,
    /** Saved favorite trips (one-tap shortcuts). */
    val favorites: List<SavedTrip> = emptyList(),
    /** Recently started trips (one-tap shortcuts). */
    val recents: List<SavedTrip> = emptyList(),
    /** Loaded dataset + freshness metadata for the subtitle & settings sheet. */
    val dataset: BusDataset? = null,
    /** Opt-in TTS announcements (default off). */
    val voiceAlertsEnabled: Boolean = false,
    /** Alert/arrival haptic pulses (default on). */
    val vibrationEnabled: Boolean = true,
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val busDataRepository: BusDataRepository,
    private val userPrefs: UserPrefsRepository,
    private val trackingStateHolder: TrackingStateHolder,
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private var allLines: List<BusLine> = emptyList()
    private var query: String = ""
    private var datasetVersion = 0

    init {
        load()
        viewModelScope.launch {
            trackingStateHolder.state.collect { state ->
                _uiState.update { it.copy(activeTrip = state) }
            }
        }
        viewModelScope.launch {
            userPrefs.favorites.collect { favorites ->
                _uiState.update { it.copy(favorites = favorites) }
            }
        }
        viewModelScope.launch {
            userPrefs.recents.collect { recents ->
                _uiState.update { it.copy(recents = recents) }
            }
        }
        viewModelScope.launch {
            userPrefs.voiceAlertsEnabled.collect { enabled ->
                _uiState.update { it.copy(voiceAlertsEnabled = enabled) }
            }
        }
        viewModelScope.launch {
            userPrefs.vibrationEnabled.collect { enabled ->
                _uiState.update { it.copy(vibrationEnabled = enabled) }
            }
        }
        // Reload lines after a custom import or reset (the repository bumps the
        // version; the initial emission matches the field, so no redundant load).
        viewModelScope.launch {
            busDataRepository.datasetVersion.collect { version ->
                if (version != datasetVersion) load()
            }
        }
    }

    fun retry() {
        _uiState.update { it.copy(loading = true, loadError = false) }
        load()
    }

    /** Drop the arrived trip snapshot (Home card Dismiss button). */
    fun dismissTrip() {
        trackingStateHolder.update(null)
    }

    fun setVoiceAlerts(enabled: Boolean) {
        viewModelScope.launch { userPrefs.setVoiceAlertsEnabled(enabled) }
    }

    fun setVibration(enabled: Boolean) {
        viewModelScope.launch { userPrefs.setVibrationEnabled(enabled) }
    }

    suspend fun importData(uri: Uri): Result<BusDataset> = busDataRepository.importFromUri(uri)

    suspend fun resetData(): Result<BusDataset> = busDataRepository.resetToBundled()

    private fun load() {
        viewModelScope.launch {
            val result = busDataRepository.getDataset()
            datasetVersion = busDataRepository.datasetVersion.value
            if (result.isFailure) {
                _uiState.update { it.copy(loading = false, loadError = true) }
            } else {
                val dataset = result.getOrThrow()
                allLines = dataset.lines
                _uiState.update {
                    it.copy(loading = false, loadError = false, lines = filter(query), dataset = dataset)
                }
            }
        }
    }

    fun onQueryChange(newQuery: String) {
        query = newQuery
        _uiState.update { it.copy(query = newQuery, lines = filter(newQuery)) }
    }

    private fun filter(q: String): List<BusLine> =
        if (q.isBlank()) allLines
        else allLines.filter {
            // Shared diacritic-insensitive fold: "ben thanh" matches "Bến Thành".
            normalizeForSearch(it.name).contains(normalizeForSearch(q)) ||
                normalizeForSearch(it.id).contains(normalizeForSearch(q))
        }
}
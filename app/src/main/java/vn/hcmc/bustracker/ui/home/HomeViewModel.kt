package vn.hcmc.bustracker.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.hcmc.bustracker.data.BusDataRepository
import vn.hcmc.bustracker.data.model.BusLine
import vn.hcmc.bustracker.tracking.TrackingState
import vn.hcmc.bustracker.tracking.TrackingStateHolder
import java.text.Normalizer
import javax.inject.Inject

data class HomeUiState(
    val loading: Boolean = true,
    val query: String = "",
    val lines: List<BusLine> = emptyList(),
    /** True when loading failed — the UI must show an error, not an empty list. */
    val loadError: Boolean = false,
    /** Non-null while a trip is active (on any line) — shown as a resume banner. */
    val activeTrip: TrackingState? = null,
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val busDataRepository: BusDataRepository,
    private val trackingStateHolder: TrackingStateHolder,
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private var allLines: List<BusLine> = emptyList()
    private var query: String = ""

    init {
        load()
        viewModelScope.launch {
            trackingStateHolder.state.collect { state ->
                _uiState.update { it.copy(activeTrip = state) }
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

    private fun load() {
        viewModelScope.launch {
            val result = busDataRepository.getLines()
            if (result.isFailure) {
                _uiState.update { it.copy(loading = false, loadError = true) }
            } else {
                allLines = result.getOrThrow()
                _uiState.update { it.copy(loading = false, loadError = false, lines = filter(query)) }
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
            normalize(it.name).contains(normalize(q)) || normalize(it.id).contains(normalize(q))
        }

    private companion object {
        /** Case- and diacritic-insensitive fold: "ben thanh" matches "Bến Thành". */
        fun normalize(s: String): String =
            Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
                .replace(Regex("\\p{Mn}+"), "")
                .replace('đ', 'd')
                .replace('ơ', 'o')
                .replace('ư', 'u')
    }
}
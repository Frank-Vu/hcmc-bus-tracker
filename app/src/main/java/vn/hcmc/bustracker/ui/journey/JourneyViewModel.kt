package vn.hcmc.bustracker.ui.journey

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.hcmc.bustracker.data.BusDataRepository
import vn.hcmc.bustracker.data.UserPrefsRepository
import vn.hcmc.bustracker.data.model.BusLine
import vn.hcmc.bustracker.data.model.BusStop
import vn.hcmc.bustracker.data.model.Direction
import vn.hcmc.bustracker.domain.mapDestinationIndex
import vn.hcmc.bustracker.location.LocationProvider
import vn.hcmc.bustracker.tracking.TrackingService
import vn.hcmc.bustracker.tracking.TrackingState
import vn.hcmc.bustracker.tracking.TrackingStateHolder
import javax.inject.Inject

data class JourneyUiState(
    val loading: Boolean = true,
    val line: BusLine? = null,
    val stops: List<BusStop> = emptyList(),
    val direction: Direction = Direction.FORWARD,
    val destIndex: Int = 0,
    val threshold: Int = 3,
    val tracking: TrackingState? = null,
    /** An active trip on a *different* line — shown as a warning before starting. */
    val otherTrip: TrackingState? = null,
)

@HiltViewModel
class JourneyViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val busDataRepository: BusDataRepository,
    private val userPrefs: UserPrefsRepository,
    private val trackingStateHolder: TrackingStateHolder,
    private val locationProvider: LocationProvider,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    private val lineId: String = checkNotNull(savedStateHandle.get<String>("lineId"))

    private val _uiState = MutableStateFlow(JourneyUiState())
    val uiState: StateFlow<JourneyUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val line = busDataRepository.getLines().getOrNull()?.firstOrNull { it.id == lineId }
            // Restore direction & destination when re-entering a line that is being tracked.
            val active = trackingStateHolder.state.value?.takeIf { it.lineId == lineId }
            val direction = active?.direction ?: Direction.FORWARD
            val stops = line?.stopsIn(direction).orEmpty()
            // Index 0 is the boarding stop, never a valid destination on lines
            // with 2+ stops — clamp degenerate selections away.
            val destIndex = (active?.destIndex ?: stops.lastIndex)
                .coerceIn(minDestIndex(stops), stops.lastIndex.coerceAtLeast(0))
            _uiState.update {
                it.copy(loading = false, line = line, stops = stops, direction = direction, destIndex = destIndex)
            }
        }
        viewModelScope.launch {
            trackingStateHolder.state.collect { state ->
                _uiState.update {
                    it.copy(
                        tracking = state?.takeIf { s -> s.lineId == lineId },
                        otherTrip = state?.takeIf { s -> s.lineId != lineId },
                    )
                }
            }
        }
        viewModelScope.launch {
            userPrefs.alertThreshold.collect { threshold ->
                _uiState.update { it.copy(threshold = threshold) }
            }
        }
    }

    fun setDirection(direction: Direction) {
        val state = _uiState.value
        val line = state.line ?: return
        val oldStops = line.stopsIn(state.direction)
        val newStops = line.stopsIn(direction)
        // Geometric remapping: 106 of 138 real inbound lists differ in length
        // from the outbound list, so a lastIndex subtraction picks the wrong stop.
        val newDestIndex = mapDestinationIndex(oldStops, state.destIndex, newStops)
        _uiState.update { it.copy(direction = direction, stops = newStops, destIndex = newDestIndex) }
    }

    fun setDestIndex(index: Int) {
        val state = _uiState.value
        if (state.stops.isEmpty()) return
        _uiState.update { it.copy(destIndex = index.coerceIn(minDestIndex(state.stops), state.stops.lastIndex)) }
    }

    /** Index 0 is the boarding/start stop; destinations start at index 1. */
    private fun minDestIndex(stops: List<BusStop>): Int = if (stops.size >= 2) 1 else 0

    fun setThreshold(threshold: Int) {
        viewModelScope.launch { userPrefs.setAlertThreshold(threshold) }
    }

    fun hasLocationPermission(): Boolean = locationProvider.hasLocationPermission()

    fun startTracking() {
        val state = _uiState.value
        val line = state.line ?: return
        // Validate BEFORE stopping any previous trip or starting the service,
        // so a bad selection never kills a running trip or crashes startForeground.
        if (state.destIndex !in state.stops.indices) return
        if (state.destIndex < minDestIndex(state.stops)) return
        if (!locationProvider.hasLocationPermission()) return
        // Explicitly end any previous trip (including one on another line) first.
        stopTracking()
        val intent = Intent(context, TrackingService::class.java).apply {
            putExtra(TrackingService.EXTRA_LINE_ID, line.id)
            putExtra(TrackingService.EXTRA_DEST_INDEX, state.destIndex)
            putExtra(TrackingService.EXTRA_REVERSE, state.direction == Direction.REVERSE)
            putExtra(TrackingService.EXTRA_THRESHOLD, state.threshold)
        }
        ContextCompat.startForegroundService(context, intent)
    }

    fun stopTracking() {
        context.stopService(Intent(context, TrackingService::class.java))
        trackingStateHolder.update(null)
    }

    /** Drop the arrived snapshot so the UI unlocks (Arrived card Dismiss). */
    fun clearArrived() {
        trackingStateHolder.update(null)
    }
}
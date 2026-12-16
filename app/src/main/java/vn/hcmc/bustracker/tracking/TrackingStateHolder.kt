package vn.hcmc.bustracker.tracking

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Singleton bridge between the foreground service and the UI.
 *
 * This is in-memory only. If the process dies mid-trip, the system
 * redelivers the start intent (START_REDELIVER_INTENT) and the recreated
 * service republishes its state here — nothing else is persisted.
 */
@Singleton
class TrackingStateHolder @Inject constructor() {
    private val _state = MutableStateFlow<TrackingState?>(null)
    val state: StateFlow<TrackingState?> = _state.asStateFlow()

    fun update(state: TrackingState?) {
        _state.value = state
    }
}
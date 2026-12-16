package vn.hcmc.bustracker.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import vn.hcmc.bustracker.R
import vn.hcmc.bustracker.data.model.BusLine
import vn.hcmc.bustracker.tracking.TrackingState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(onLineClick: (String) -> Unit, viewModel: HomeViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    Scaffold(topBar = { TopAppBar(title = { Text(stringResource(R.string.app_name)) }) }) { padding ->
        Column(
            modifier = Modifier.padding(padding).fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val trip = uiState.activeTrip
            if (trip != null) {
                ActiveTripCard(
                    trip = trip,
                    onClick = { onLineClick(trip.lineId) },
                    onDismiss = if (trip.arrived) viewModel::dismissTrip else null,
                )
            }
            OutlinedTextField(
                value = uiState.query,
                onValueChange = viewModel::onQueryChange,
                label = { Text(stringResource(R.string.search_lines)) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                stringResource(R.string.offline_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            when {
                uiState.loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                uiState.loadError -> MessageState(
                    text = stringResource(R.string.load_error),
                    actionLabel = stringResource(R.string.retry),
                    onAction = viewModel::retry,
                )
                uiState.lines.isEmpty() && uiState.query.isNotBlank() ->
                    MessageState(text = stringResource(R.string.no_lines_match, uiState.query))
                uiState.lines.isEmpty() -> MessageState(text = stringResource(R.string.no_lines))
                else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(uiState.lines, key = { it.id }) { line ->
                        LineCard(line = line, onClick = { onLineClick(line.id) })
                    }
                }
            }
        }
    }
}

@Composable
private fun ActiveTripCard(trip: TrackingState, onClick: () -> Unit, onDismiss: (() -> Unit)? = null) {
    ElevatedCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = if (trip.arrived) {
                        stringResource(R.string.trip_arrived)
                    } else {
                        stringResource(R.string.trip_in_progress)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "${trip.lineName} → ${trip.destName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!trip.arrived && trip.currentIndex >= 0) {
                    Text(
                        text = when {
                            // Past the destination without arrival: never claim the
                            // destination stop is being approached.
                            trip.pastDestination -> stringResource(R.string.past_destination)
                            // Mid-gap, not yet within the arrival radius.
                            trip.remainingStops == 0 -> stringResource(R.string.approaching_stop, trip.destName)
                            trip.remainingStops == 1 -> stringResource(R.string.one_stop_to_go)
                            else -> stringResource(R.string.stops_to_go, trip.remainingStops)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (onDismiss != null) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.dismiss))
                }
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
    }
}

@Composable
private fun LineCard(line: BusLine, onClick: () -> Unit) {
    ElevatedCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(
                // defaultMinSize (not a fixed size) so long line IDs like
                // 72-1_TC widen the badge instead of clipping on one square.
                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.primaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp)) {
                    Text(
                        line.id,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
            Column(Modifier.padding(start = 16.dp).weight(1f)) {
                Text(line.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.stops_count, line.stops.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
    }
}

@Composable
private fun MessageState(text: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (actionLabel != null && onAction != null) {
            Button(onClick = onAction) { Text(actionLabel) }
        }
    }
}
package vn.hcmc.bustracker.ui.journey

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import vn.hcmc.bustracker.R
import vn.hcmc.bustracker.data.model.BusStop
import vn.hcmc.bustracker.data.model.Direction
import vn.hcmc.bustracker.domain.normalizeForSearch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JourneyScreen(onBack: () -> Unit, viewModel: JourneyViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    fun needsNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED

    // Notification permission is deferred to the first trip start: tracking
    // works without it, alerts just won't show. A denial starts the trip
    // anyway and warns via snackbar.
    val notificationPermissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) {
                scope.launch {
                    snackbarHostState.showSnackbar(context.getString(R.string.notifications_denied))
                }
            }
            viewModel.startTracking()
        }

    val locationPermissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            if (result.values.any { it }) {
                if (needsNotificationPermission()) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    viewModel.startTracking()
                }
            } else {
                scope.launch {
                    snackbarHostState.showSnackbar(context.getString(R.string.location_needed))
                }
            }
        }

    val onStartClick: () -> Unit = {
        when {
            !viewModel.hasLocationPermission() ->
                locationPermissionLauncher.launch(
                    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                )
            needsNotificationPermission() ->
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            else -> viewModel.startTracking()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(uiState.line?.name ?: stringResource(R.string.app_name)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    // 1-tap favorite toggle for the current (line, direction, dest).
                    if (uiState.line != null) {
                        IconButton(onClick = viewModel::toggleFavorite) {
                            Icon(
                                imageVector = if (uiState.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                contentDescription = stringResource(
                                    if (uiState.isFavorite) R.string.remove_favorite else R.string.add_favorite
                                ),
                                tint = if (uiState.isFavorite) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier = Modifier.padding(padding).fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when {
                uiState.loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                uiState.line == null -> Text(
                    stringResource(R.string.line_not_found),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                else -> JourneyContent(
                    uiState = uiState,
                    viewModel = viewModel,
                    onStartClick = onStartClick,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ColumnScope.JourneyContent(
    uiState: JourneyUiState,
    viewModel: JourneyViewModel,
    onStartClick: () -> Unit,
) {
    val line = uiState.line ?: return
    val stops = uiState.stops
    val tracking = uiState.tracking
    val isActivelyTracking = tracking != null && !tracking.arrived
    val hasArrived = tracking?.arrived == true
    val controlsEnabled = !isActivelyTracking
    var destinationPickerOpen by remember { mutableStateOf(false) }
    var routeMapExpanded by remember { mutableStateOf(false) }

    // Direction chips, labelled with their terminal stops. On loop routes both
    // directions share the same first stop, so differentiate with a stop about
    // a third of the way along each direction: the exact midpoint is the SAME
    // stop on odd-length loops (identical labels), while a third along yields
    // distinct labels on every bundled loop line. If even that collides, fall
    // back to generic Outbound / Reverse labels.
    val forwardStops = line.stopsIn(Direction.FORWARD)
    val reverseStops = line.stopsIn(Direction.REVERSE)
    val shareOrigin = forwardStops.isNotEmpty() &&
        reverseStops.isNotEmpty() &&
        forwardStops.first().name == reverseStops.first().name
    val viaForward = forwardStops.getOrNull(forwardStops.size / 3)?.name
    val viaReverse = reverseStops.getOrNull(reverseStops.size / 3)?.name
    val forwardLabel = when {
        !shareOrigin -> stringResource(R.string.direction_from, forwardStops.firstOrNull()?.name ?: "—")
        viaForward != null && viaForward != viaReverse -> stringResource(R.string.direction_via, viaForward)
        else -> stringResource(R.string.direction_outbound)
    }
    val reverseLabel = when {
        !shareOrigin -> stringResource(R.string.direction_from, reverseStops.firstOrNull()?.name ?: "—")
        viaReverse != null && viaReverse != viaForward -> stringResource(R.string.direction_via, viaReverse)
        else -> stringResource(R.string.direction_reverse)
    }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = uiState.direction == Direction.FORWARD,
            onClick = { viewModel.setDirection(Direction.FORWARD) },
            enabled = controlsEnabled,
            modifier = Modifier.weight(1f),
            label = { Text(forwardLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        )
        FilterChip(
            selected = uiState.direction == Direction.REVERSE,
            onClick = { viewModel.setDirection(Direction.REVERSE) },
            enabled = controlsEnabled,
            modifier = Modifier.weight(1f),
            label = { Text(reverseLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        )
    }

    // Alert threshold chips.
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = uiState.threshold == 2,
            onClick = { viewModel.setThreshold(2) },
            enabled = controlsEnabled,
            label = { Text(stringResource(R.string.alert_2_stops)) },
        )
        FilterChip(
            selected = uiState.threshold == 3,
            onClick = { viewModel.setThreshold(3) },
            enabled = controlsEnabled,
            label = { Text(stringResource(R.string.alert_3_stops)) },
        )
    }

    // Destination picker: read-only field opening a searchable bottom sheet —
    // lines like 180 have 94 stops, far too many for a plain dropdown. Index 0
    // is the boarding stop, never a destination. An enabled OutlinedTextField
    // (even readOnly) consumes taps through BasicTextField's pointer input, so
    // the field is disabled inside a clickable Box; the colors keep the
    // enabled appearance so it still reads as a form field.
    Box(
        Modifier.fillMaxWidth().clickable(enabled = controlsEnabled, role = Role.Button) {
            destinationPickerOpen = true
        },
    ) {
        OutlinedTextField(
            value = stops.getOrNull(uiState.destIndex)?.name ?: "",
            onValueChange = {},
            readOnly = true,
            label = { Text(stringResource(R.string.destination_stop)) },
            trailingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            enabled = false,
            colors = OutlinedTextFieldDefaults.colors(
                disabledContainerColor = Color.Transparent,
                disabledTextColor = MaterialTheme.colorScheme.onSurface,
                disabledBorderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                disabledPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                disabledTrailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
    if (destinationPickerOpen) {
        DestinationPickerSheet(
            stops = stops,
            selectedIndex = uiState.destIndex,
            onSelect = { index ->
                viewModel.setDestIndex(index)
                destinationPickerOpen = false
            },
            onDismiss = { destinationPickerOpen = false },
        )
    }

    // Live tracking card — visible from the moment tracking starts, even
    // before the first GPS fix arrives (with a working Stop button).
    if (tracking != null) {
        ElevatedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (hasArrived) {
                        stringResource(R.string.trip_arrived)
                    } else {
                        stringResource(R.string.tracking_live)
                    },
                    style = MaterialTheme.typography.titleMedium,
                )
                LinearProgressIndicator(progress = { tracking.percent / 100f }, modifier = Modifier.fillMaxWidth())
                Text(
                    text = when {
                        hasArrived -> stringResource(R.string.arrived_at, tracking.destName)
                        tracking.currentIndex < 0 -> stringResource(R.string.waiting_gps)
                        // Past the destination without arrival: never claim the
                        // destination stop is being approached.
                        tracking.pastDestination -> stringResource(R.string.past_destination)
                        // Mid-gap, not yet within the arrival radius.
                        tracking.remainingStops == 0 -> stringResource(R.string.approaching_stop, tracking.destName)
                        tracking.remainingStops == 1 ->
                            stringResource(R.string.one_stop_to_go) + " · " +
                                stringResource(R.string.nearest_stop, stops.getOrNull(tracking.currentIndex)?.name ?: "?")
                        else ->
                            stringResource(R.string.stops_to_go, tracking.remainingStops) + " · " +
                                stringResource(R.string.nearest_stop, stops.getOrNull(tracking.currentIndex)?.name ?: "?")
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (tracking.pastDestination && !hasArrived) MaterialTheme.colorScheme.error else Color.Unspecified,
                )
                // Wrong-direction warning with 1-tap recovery: remap the
                // destination onto the opposite direction and restart tracking.
                if (tracking.wrongDirection && !hasArrived) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            Icons.Default.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                        )
                        Text(
                            stringResource(R.string.wrong_direction_warning),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.weight(1f),
                        )
                        Button(onClick = viewModel::switchDirectionAndRestart) {
                            Text(stringResource(R.string.switch_direction))
                        }
                    }
                }
                if (hasArrived) {
                    Button(onClick = viewModel::clearArrived, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.dismiss))
                    }
                }
            }
        }
    }

    val other = uiState.otherTrip
    if (other != null) {
        Text(
            stringResource(R.string.other_trip_active, other.lineId),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    Button(
        onClick = onStartClick,
        enabled = !isActivelyTracking,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(if (isActivelyTracking) R.string.tracking_ongoing else R.string.start_tracking))
    }
    if (isActivelyTracking) {
        Button(onClick = viewModel::stopTracking, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.stop_tracking))
        }
    }

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.stops_header), style = MaterialTheme.typography.titleSmall)
        // Collapsed by default so small screens keep full vertical room for the
        // stop list; one tap reveals the offline mini-map.
        FilterChip(
            selected = routeMapExpanded,
            onClick = { routeMapExpanded = !routeMapExpanded },
            label = { Text(stringResource(R.string.route_map)) },
        )
    }
    if (routeMapExpanded) {
        RouteMiniMap(
            stops = stops,
            currentIndex = tracking?.currentIndex ?: -1,
            destIndex = uiState.destIndex,
            modifier = Modifier.fillMaxWidth(),
        )
    }

    LazyColumn(
        modifier = Modifier.weight(1f),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        itemsIndexed(stops) { index, stop ->
            val selectable = controlsEnabled && (index > 0 || stops.size < 2)
            StopRow(
                stop = stop,
                index = index,
                isDestination = index == uiState.destIndex,
                isNearest = tracking?.currentIndex == index,
                isPassed = tracking != null && index < tracking.currentIndex,
                isBoarding = index == 0 && stops.size >= 2,
                onClick = if (selectable) ({ viewModel.setDestIndex(index) }) else null,
            )
        }
    }
}

/**
 * Searchable destination picker: filters by diacritic-insensitive name match
 * or the 1-based stop number, keeps every stop's original index, highlights
 * the current selection, and dismisses on pick.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DestinationPickerSheet(
    stops: List<BusStop>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val normalizedQuery = normalizeForSearch(query.trim())
    val matches = buildList {
        stops.forEachIndexed { index, stop ->
            // Index 0 is the boarding stop, never a destination (2+ stop lines).
            if (index == 0 && stops.size >= 2) return@forEachIndexed
            val number = (index + 1).toString()
            if (normalizedQuery.isEmpty() ||
                normalizeForSearch(stop.name).contains(normalizedQuery) ||
                number.contains(query.trim())
            ) {
                add(index to stop)
            }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.destination_stop), style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text(stringResource(R.string.search_stops)) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = if (query.isNotEmpty()) {
                    {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Default.Clear, contentDescription = stringResource(R.string.clear_search))
                        }
                    }
                } else {
                    null
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            if (matches.isEmpty()) {
                Text(
                    stringResource(R.string.no_stops_match, query),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items(matches) { (index, stop) ->
                        val selected = index == selectedIndex
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
                                )
                                .clickable { onSelect(index) }
                                .padding(vertical = 10.dp, horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "${index + 1}. ${stop.name}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    Color.Unspecified
                                },
                                modifier = Modifier.weight(1f),
                            )
                            if (selected) {
                                Text(
                                    stringResource(R.string.destination),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StopRow(
    stop: BusStop,
    index: Int,
    isDestination: Boolean,
    isNearest: Boolean,
    isPassed: Boolean,
    isBoarding: Boolean,
    onClick: (() -> Unit)?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = if (isDestination) Icons.Default.Place else Icons.Default.LocationOn,
            contentDescription = null,
            tint = when {
                isDestination -> MaterialTheme.colorScheme.primary
                isNearest -> MaterialTheme.colorScheme.tertiary
                isPassed -> MaterialTheme.colorScheme.outline
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.size(20.dp),
        )
        Text("${index + 1}. ${stop.name}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        when {
            isDestination -> Text(
                stringResource(R.string.destination_stop),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            isBoarding -> Text(
                stringResource(R.string.boarding_stop),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
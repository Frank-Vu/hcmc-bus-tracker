package vn.hcmc.bustracker.ui.home

import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import vn.hcmc.bustracker.R
import vn.hcmc.bustracker.data.BusDataImportException
import vn.hcmc.bustracker.data.ImportFailure
import vn.hcmc.bustracker.data.model.BusLine
import vn.hcmc.bustracker.data.model.SavedTrip
import vn.hcmc.bustracker.tracking.TrackingState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onLineClick: (String) -> Unit,
    onTripClick: (SavedTrip) -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var settingsOpen by remember { mutableStateOf(false) }

    // SAF import: JSON/plain/octet-stream, any. The repository caps the read at
    // 20 MB, validates before touching disk, and bumps the dataset version so
    // the list below reloads automatically.
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                // The open Settings sheet covers the Scaffold snackbar (it
                // renders in its own dialog window); close it first so the
                // import result is actually visible.
                settingsOpen = false
                val result = viewModel.importData(uri)
                val message = when {
                    result.isSuccess ->
                        context.getString(R.string.imported_lines, result.getOrThrow().lines.size)
                    (result.exceptionOrNull() as? BusDataImportException)?.failure == ImportFailure.TOO_LARGE ->
                        context.getString(R.string.import_too_large)
                    else -> context.getString(R.string.import_invalid)
                }
                snackbarHostState.showSnackbar(message)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    IconButton(onClick = { settingsOpen = true }) {
                        Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.settings))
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
            // Data-freshness subtitle (bundled vs custom import + generation date).
            val dataset = uiState.dataset
            Text(
                stringResource(
                    when {
                        dataset?.isCustom == true && dataset.generated != null -> R.string.data_source_custom_dated
                        dataset?.isCustom == true -> R.string.data_source_custom
                        dataset?.generated != null -> R.string.data_source_offline_dated
                        else -> R.string.data_source_offline
                    },
                    dataset?.generated ?: "",
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // One-tap shortcuts, only while the line list is unfiltered.
            if (uiState.query.isBlank()) {
                if (uiState.favorites.isNotEmpty()) {
                    Text(
                        stringResource(R.string.favorites_header),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(uiState.favorites, key = { "${it.lineId}:${it.direction}:${it.destIndex}" }) { saved ->
                            TripShortcutCard(trip = saved, onClick = { onTripClick(saved) })
                        }
                    }
                }
                if (uiState.recents.isNotEmpty()) {
                    Text(
                        stringResource(R.string.recents_header),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(uiState.recents, key = { "${it.lineId}:${it.direction}:${it.destIndex}" }) { saved ->
                            TripShortcutCard(trip = saved, onClick = { onTripClick(saved) })
                        }
                    }
                }
            }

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

    if (settingsOpen) {
        SettingsSheet(
            uiState = uiState,
            viewModel = viewModel,
            onImportClick = {
                importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream", "*/*"))
            },
            scope = scope,
            snackbarHostState = snackbarHostState,
            onDismiss = { settingsOpen = false },
        )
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
                // Subtle wrong-direction hint (full recovery UI lives on JourneyScreen).
                if (!trip.arrived && trip.wrongDirection) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(
                            Icons.Default.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            stringResource(R.string.wrong_direction_warning),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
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

/** Compact favorite/recents shortcut: line badge + destination name. */
@Composable
private fun TripShortcutCard(trip: SavedTrip, onClick: () -> Unit) {
    ElevatedCard(onClick = onClick) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(
                modifier = Modifier.defaultMinSize(minWidth = 40.dp, minHeight = 40.dp),
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.primaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp)) {
                    Text(
                        trip.lineId,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
            Column(Modifier.padding(start = 12.dp)) {
                Text(
                    trip.lineName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    trip.destName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsSheet(
    uiState: HomeUiState,
    viewModel: HomeViewModel,
    onImportClick: () -> Unit,
    scope: CoroutineScope,
    snackbarHostState: SnackbarHostState,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val dataset = uiState.dataset
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.settings), style = MaterialTheme.typography.titleMedium)

            Text(stringResource(R.string.bus_data_section), style = MaterialTheme.typography.titleSmall)
            InfoRow(
                stringResource(R.string.source_label),
                stringResource(if (dataset?.isCustom == true) R.string.source_custom else R.string.source_bundled),
            )
            InfoRow(stringResource(R.string.generated_label), dataset?.generated ?: "—")
            Text(
                stringResource(R.string.lines_count, dataset?.lines?.size ?: 0),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = onImportClick, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.import_bus_data))
            }
            if (dataset?.isCustom == true) {
                OutlinedButton(onClick = {
                    scope.launch {
                        val result = viewModel.resetData()
                        // Dismiss first: the sheet window would cover the
                        // Scaffold snackbar and hide the result.
                        onDismiss()
                        snackbarHostState.showSnackbar(
                            if (result.isSuccess) {
                                context.getString(R.string.restored_bundled)
                            } else {
                                context.getString(R.string.import_invalid)
                            }
                        )
                    }
                }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.reset_bundled_data))
                }
            }

            SwitchRow(
                title = stringResource(R.string.voice_alerts),
                subtitle = stringResource(R.string.voice_alerts_note),
                checked = uiState.voiceAlertsEnabled,
                onCheckedChange = viewModel::setVoiceAlerts,
            )
            SwitchRow(
                title = stringResource(R.string.vibration),
                subtitle = null,
                checked = uiState.vibrationEnabled,
                onCheckedChange = viewModel::setVibration,
            )

            // Per-app language override (API 33+); older versions follow system.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                LanguageRow()
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String?, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/** System / English / Tiếng Việt chips via LocaleManager (API 33+). */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun LanguageRow() {
    val context = LocalContext.current
    val localeManager = context.getSystemService(LocaleManager::class.java) ?: return
    // State, not a plain val: switching between System and the language that
    // already matches the system locale doesn't recreate the activity, so the
    // chips must update their selection explicitly.
    val currentTags = remember { mutableStateOf(localeManager.applicationLocales?.toLanguageTags() ?: "") }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.language_section), style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = currentTags.value.isEmpty(),
                onClick = {
                    setAppLanguage(context, "")
                    currentTags.value = ""
                },
                label = { Text(stringResource(R.string.language_system)) },
            )
            FilterChip(
                selected = currentTags.value.startsWith("en"),
                onClick = {
                    setAppLanguage(context, "en")
                    currentTags.value = "en"
                },
                label = { Text(stringResource(R.string.language_en)) },
            )
            FilterChip(
                selected = currentTags.value.startsWith("vi"),
                onClick = {
                    setAppLanguage(context, "vi")
                    currentTags.value = "vi"
                },
                label = { Text(stringResource(R.string.language_vi)) },
            )
        }
    }
}

private fun setAppLanguage(context: Context, tag: String) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val localeManager = context.getSystemService(LocaleManager::class.java) ?: return
    localeManager.setApplicationLocales(LocaleList.forLanguageTags(tag))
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
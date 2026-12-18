/*
 *     Cardinal Maps
 *     Copyright (C) 2025 Cardinal Maps Authors
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package earth.maps.cardinal.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import earth.maps.cardinal.R
import earth.maps.cardinal.tileserver.CompactPlan
import earth.maps.cardinal.R.dimen
import earth.maps.cardinal.R.drawable
import earth.maps.cardinal.data.BoundingBox
import earth.maps.cardinal.data.EuropeanCountryDownloadRegion
import earth.maps.cardinal.data.EuropeanCountryDownloads
import earth.maps.cardinal.data.room.DownloadStatus
import earth.maps.cardinal.data.room.OfflineArea
import kotlinx.coroutines.launch
import org.maplibre.compose.util.VisibleRegion
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfflineAreasScreen(
    currentViewport: VisibleRegion,
    currentZoom: Double,
    viewModel: OfflineAreasViewModel = hiltViewModel(),
    snackBarHostState: SnackbarHostState,
    onDismiss: () -> Unit,
    onAreaSelected: (OfflineArea) -> Unit = {}
) {
    val offlineAreas by viewModel.offlineAreas
    val isDownloading by viewModel.isDownloading

    var showDownloadDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var areaToDelete by remember { mutableStateOf<OfflineArea?>(null) }
    var selectedArea by remember { mutableStateOf<OfflineArea?>(null) }
    var showEuropeCountries by remember { mutableStateOf(false) }
    var countryToDownload by remember { mutableStateOf<EuropeanCountryDownloadRegion?>(null) }

    // Format for displaying dates
    val dateFormat = remember { SimpleDateFormat("MMM dd, yyyy", Locale.getDefault()) }
    val zoomInMessage = stringResource(R.string.zoom_in_to_download_an_area)

    val coroutineScope = rememberCoroutineScope()

    var pack by remember { mutableStateOf<String?>(null) }
    pack?.let { id ->
        val graph = id == CompactPlan.EUROPE_ROADS
        val name = if (graph) "Европа · граф Valhalla" else "Европа · карта z11"
        AlertDialog(
            onDismissRequest = { pack = null },
            title = { Text(name) },
            text = { Text(if (graph)
                "Все три уровня дорог по регионам Европы. Граф может занять десятки или сотни ГБ. Можно выбрать отдельные страны. При нехватке места загрузка остановится."
                else "Обзорная карта z5–11. При увеличении детали загружаются онлайн. Для расчёта без сети скачайте ещё граф или выберите страну.") },
            confirmButton = { TextButton(onClick = {
                viewModel.startPack(id, CompactPlan.envelope, name)
                pack = null
                showEuropeCountries = false
            }) { Text("Скачать") } },
            dismissButton = { TextButton(onClick = { pack = null }) { Text("Отмена") } }
        )
    }

    if (showEuropeCountries) {
        EuropeCountryDownloadScreen(
            viewModel = viewModel,
            isDownloading = isDownloading,
            onBack = { showEuropeCountries = false },
            onPack = { pack = it },
            onCountrySelected = { countryToDownload = it }
        )

        countryToDownload?.let { country ->
            CountryDownloadConfirmationDialog(
                country = country,
                estimatedTileCount = viewModel.estimateTileCount(
                    country.boundingBox,
                    OfflineAreasViewModel.OFFLINE_AREA_MIN_ZOOM,
                    OfflineAreasViewModel.OFFLINE_AREA_MAX_ZOOM
                ),
                onDismiss = { countryToDownload = null },
                onDownload = {
                    viewModel.startPack("country-z11-" + country.countryCode, country.boundingBox, country.name)
                    countryToDownload = null
                    showEuropeCountries = false
                }
            )
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(dimensionResource(dimen.padding_minor))
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = dimensionResource(dimen.padding)),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.offline_areas_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )

            IconButton(onClick = onDismiss) {
                Icon(
                    painter = painterResource(drawable.ic_close),
                    contentDescription = stringResource(R.string.close)
                )
            }
        }

        Button(
            onClick = { showEuropeCountries = true },
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = dimensionResource(dimen.padding_minor)),
            enabled = !isDownloading
        ) {
            Icon(
                painter = painterResource(drawable.cloud_download_24dp),
                contentDescription = null,
                modifier = Modifier.padding(end = 8.dp)
            )
            Text("Европа · вся карта или страны")
        }

        // Existing viewport-area download is deliberately preserved as a secondary tool.
        Button(
            onClick = {
                if (currentZoom < 8) {
                    coroutineScope.launch {
                        snackBarHostState.showSnackbar(zoomInMessage)
                    }
                } else {
                    showDownloadDialog = true
                }
            }, modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = dimensionResource(dimen.padding)), enabled = !isDownloading
        ) {
            Icon(
                painter = painterResource(drawable.cloud_download_24dp),
                contentDescription = null,
                modifier = Modifier.padding(end = 8.dp)
            )
            Text(text = stringResource(R.string.download_new_area))
        }

        if (viewModel.progressText.value.isNotBlank()) {
            Text(viewModel.progressText.value, style = MaterialTheme.typography.bodyMedium)
        }
        if (isDownloading) {
            TextButton(onClick = { viewModel.pause() }) { Text("Пауза") }
        }
        // List of offline areas
        Text(
            text = stringResource(R.string.saved_offline_areas),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(bottom = 8.dp)
        )

        if (offlineAreas.isEmpty()) {
            Text(
                text = stringResource(R.string.no_offline_areas),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(dimensionResource(dimen.padding))
                    .align(Alignment.CenterHorizontally)
            )
        } else {
            LazyColumn {
                items(offlineAreas) { area ->
                    OfflineAreaItem(
                        area = area, dateFormat = dateFormat, onDeleteClick = {
                            if (!isDownloading) {
                                areaToDelete = area
                                showDeleteDialog = true
                            }
                        }, onSelected = {
                            selectedArea = area
                            onAreaSelected(area)
                        }, isSelected = selectedArea?.id == area.id
                    )
                    if (!isDownloading && area.status != DownloadStatus.COMPLETED) {
                        TextButton(onClick = { viewModel.startPack(area.id, area.boundingBox(), area.name) }) {
                            Text("Продолжить загрузку")
                        }
                    }
                }
            }
        }
    }

    // Download dialog
    if (showDownloadDialog) {
        DownloadAreaDialog(
            currentViewport = currentViewport,
            onDismiss = { showDownloadDialog = false },
            onDownload = { name, boundingBox ->
                viewModel.startDownload(boundingBox, name)
                showDownloadDialog = false
            })
    }

    // Delete confirmation dialog
    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text(stringResource(R.string.confirm_delete)) },
            text = {
                Text(
                    stringResource(
                        R.string.delete_area_confirmation, areaToDelete?.name ?: ""
                    )
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        areaToDelete?.let { viewModel.deleteOfflineArea(it) }
                        showDeleteDialog = false
                        areaToDelete = null
                    }) {
                    Text(stringResource(R.string.delete))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showDeleteDialog = false
                        areaToDelete = null
                    }) {
                    Text(stringResource(R.string.cancel))
                }
            })
    }
}

@Composable
fun OfflineAreaItem(
    area: OfflineArea,
    dateFormat: SimpleDateFormat,
    onDeleteClick: () -> Unit,
    onSelected: () -> Unit,
    isSelected: Boolean = false
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .clickable { onSelected() },
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surface
            }
        )
    ) {
        Column(
            modifier = Modifier.padding(dimensionResource(dimen.padding))
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = area.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )

                IconButton(onClick = onDeleteClick) {
                    Icon(
                        painter = painterResource(drawable.ic_delete),
                        contentDescription = stringResource(R.string.delete_area)
                    )
                }
            }

            // Status
            val statusText = when (area.status) {
                DownloadStatus.PENDING -> stringResource(R.string.status_pending)
                DownloadStatus.DOWNLOADING_BASEMAP -> stringResource(R.string.status_downloading_basemap)
                DownloadStatus.DOWNLOADING_VALHALLA -> stringResource(R.string.status_downloading_valhalla)
                DownloadStatus.PROCESSING_GEOCODER -> stringResource(R.string.status_processing)
                DownloadStatus.COMPLETED -> stringResource(R.string.status_completed)
                DownloadStatus.FAILED -> stringResource(R.string.status_failed)
            }

            Text(
                text = stringResource(R.string.status_label, statusText),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 4.dp)
            )

            // Date
            val dateString = dateFormat.format(Date(area.downloadDate))
            Text(
                text = stringResource(R.string.downloaded_on, dateString),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 4.dp)
            )

            // Zoom levels
            Text(
                text = stringResource(R.string.zoom_levels, area.minZoom, area.maxZoom),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 4.dp)
            )

            // File size
            val fileSizeText = formatFileSize(area.fileSize)
            Text(
                text = stringResource(R.string.file_size, fileSizeText),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}

@Composable
fun DownloadAreaDialog(
    currentViewport: VisibleRegion,
    onDismiss: () -> Unit,
    onDownload: (name: String, boundingBox: BoundingBox) -> Unit
) {
    val viewModel: OfflineAreasViewModel = hiltViewModel()

    // Calculate default bounding box from current viewport
    val (north, south, east, west) = calculateBoundingBoxFromViewport(
        currentViewport
    )

    // Pre-fill area name with current date/time
    val currentTime = System.currentTimeMillis()
    val date = Date(currentTime)
    val dateFormat = SimpleDateFormat("MMM dd, yyyy 'at' hh:mm a", Locale.getDefault())
    val initialName = "Offline Map ${dateFormat.format(date)}"

    var nameState by remember { mutableStateOf(initialName) }

    // Create a FocusRequester to request focus on the text field
    val focusRequester = remember { FocusRequester() }

    val minZoom = 5
    val maxZoom = OfflineAreasViewModel.OFFLINE_AREA_MAX_ZOOM

    var nameError by remember { mutableStateOf(false) }
    var isSubmitting by remember { mutableStateOf(false) }

    // Calculate estimated tile count (fixed zoom levels 7-14) - recalculate when bounds change
    val estimatedTileCount by remember(north, south, east, west) {
        mutableIntStateOf(
            if (north >= south && east >= west) {
                viewModel.estimateTileCount(BoundingBox(north, south, east, west), minZoom, maxZoom)
            } else {
                0
            }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.download_new_area)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                OutlinedTextField(
                    value = nameState,
                    onValueChange = { newValue ->
                        nameState = newValue
                        nameError = false
                    },
                    label = { Text(stringResource(R.string.area_name)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                    isError = nameError,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge
                )
                LaunchedEffect(Unit) {
                    focusRequester.requestFocus()
                }
                if (nameError) {
                    Text(
                        text = stringResource(R.string.name_required),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }

                Text(
                    text = stringResource(R.string.estimated_tiles, estimatedTileCount),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = dimensionResource(dimen.padding))
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = !isSubmitting,
                onClick = {
                    // Validate inputs
                    var valid = true
                    val name = nameState

                    if (name.isBlank()) {
                        nameError = true
                        valid = false
                    }

                    if (valid) {
                        isSubmitting = true
                        onDownload(
                            name, BoundingBox(north, south, east, west)
                        )
                    }
                }) {
                Text(stringResource(R.string.download))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        })
}

@Composable
private fun EuropeCountryDownloadScreen(
    viewModel: OfflineAreasViewModel,
    isDownloading: Boolean,
    onBack: () -> Unit,
    onPack: (String) -> Unit,
    onCountrySelected: (EuropeanCountryDownloadRegion) -> Unit
) {
    val countries = remember { EuropeanCountryDownloads.regions() }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(dimensionResource(dimen.padding_minor))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = dimensionResource(dimen.padding)),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    painter = painterResource(drawable.ic_arrow_back),
                    contentDescription = stringResource(R.string.back)
                )
            }
            Text(
                text = "Europe",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
        }
        LazyColumn {
            item {
                for (id in listOf(CompactPlan.EUROPE, CompactPlan.EUROPE_ROADS)) {
                    val installed = viewModel.offlineAreas.value.any {
                        it.id == id && it.status == DownloadStatus.COMPLETED
                    }
                    Button(onClick = { onPack(id) }, enabled = !isDownloading && !installed,
                        modifier = Modifier.fillMaxWidth()) {
                        val title = if (id == CompactPlan.EUROPE) "Вся Европа · карта z11" else "Вся Европа · граф дорог"
                        Text(title + if (installed) " ✓" else "")
                    }
                }
                Text("По странам · карта z11 и граф дорог", modifier = Modifier.padding(8.dp))
            }
            items(countries, key = { it.countryCode }) { country ->
                val installed = viewModel.offlineAreas.value.any {
                    it.id == "country-z11-" + country.countryCode && it.status == DownloadStatus.COMPLETED
                }
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .clickable(enabled = !isDownloading && !installed) { onCountrySelected(country) },
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(dimensionResource(dimen.padding)),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(country.name, style = MaterialTheme.typography.titleMedium)
                            Text(country.countryCode, style = MaterialTheme.typography.bodySmall)
                        }
                        val count = viewModel.estimateTileCount(
                            country.boundingBox,
                            OfflineAreasViewModel.OFFLINE_AREA_MIN_ZOOM,
                            OfflineAreasViewModel.OFFLINE_AREA_MAX_ZOOM
                        )
                        Text(if (installed) "✓" else "~$count тайлов", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun CountryDownloadConfirmationDialog(
    country: EuropeanCountryDownloadRegion,
    estimatedTileCount: Int,
    onDismiss: () -> Unit,
    onDownload: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(country.name) },
        text = {
            Column {
                Text("Скачать карту страны и все уровни дорожного графа?")
                Text(
                    "Фрагментов карты: $estimatedTileCount",
                    modifier = Modifier.padding(top = 8.dp),
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    "Адресный поиск онлайн. Без сети используйте координаты. Граф дорог может занять несколько ГБ.",
                    modifier = Modifier.padding(top = 8.dp),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDownload) { Text("Download") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

fun formatFileSize(bytes: Long): String {
    return when {
        bytes >= 1_000_000_000 -> "%.1f GB".format(bytes / 1_000_000_000.0)
        bytes >= 1_000_000 -> "%.1f MB".format(bytes / 1_000_000.0)
        bytes >= 1_000 -> "%.1f KB".format(bytes / 1_000.0)
        else -> "$bytes B"
    }
}

fun calculateBoundingBoxFromViewport(
    viewport: VisibleRegion
): BoundingBox {
    return BoundingBox(
        north = viewport.farLeft.latitude,
        south = viewport.nearRight.latitude,
        east = viewport.nearRight.longitude,
        west = viewport.farLeft.longitude,
    )
}

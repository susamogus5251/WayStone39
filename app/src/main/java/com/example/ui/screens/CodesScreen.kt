package com.example.ui.screens

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ai.AddressLookupCandidate
import com.example.data.local.AddressNormalizer
import com.example.data.local.DeliveryStopEntity
import com.example.data.local.ScannedParcelEntity
import com.example.data.local.WayStoneRepository
import com.example.ui.WayStoneViewModel
import com.example.ui.components.AppIcons
import com.example.ui.components.CreditsWatermarkFooter
import com.example.ui.components.MapPinPickerDialog
import com.example.ui.components.RealTimeAddressField
import com.example.ui.components.ScanImageInspectorDialog
import com.example.ui.components.ScanImageThumbnailBadge
import com.example.ui.components.WayStoneArtIcon
import com.example.ui.components.WayStoneIcon
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalWayStoneColors
import com.example.util.Code39Encoder
import com.example.util.LocalWayStoneSound
import com.example.util.UserCoordinates
import com.example.util.WayStoneSfx
import com.example.util.playSfx
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private enum class CodesFilter(val label: String) {
    ALL("Tutti"),
    TODAY("Oggi"),
    PACCHI("Pacchi"),
    RACCOMANDATE("Racc.")
}

@Composable
fun CodesScreen(
    viewModel: WayStoneViewModel,
    onNavigateToScanner: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val sfx = LocalWayStoneSound.current
    val scope = rememberCoroutineScope()
    val allParcels by viewModel.allParcels.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val userLocation by viewModel.userLocation.collectAsStateWithLifecycle()
    val isRecheckingAi by viewModel.isRecheckingAi.collectAsStateWithLifecycle()
    val recheckingParcelId by viewModel.recheckingParcelId.collectAsStateWithLifecycle()

    var searchQuery by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf(CodesFilter.ALL) }
    var selectionMode by remember { mutableStateOf(false) }
    val selectedIds = remember { mutableStateListOf<Long>() }
    var editingParcel by remember { mutableStateOf<ScannedParcelEntity?>(null) }
    var inspectingParcel by remember { mutableStateOf<ScannedParcelEntity?>(null) }
    var mapPinParcel by remember { mutableStateOf<Pair<ScannedParcelEntity, String>?>(null) }

    LaunchedEffect(allParcels) {
        val valid = allParcels.mapTo(HashSet(allParcels.size)) { it.id }
        selectedIds.removeAll { it !in valid }
        if (allParcels.isEmpty()) selectionMode = false
    }

    val todayKey = remember(allParcels) { WayStoneRepository.todayKey() }
    val filtered = remember(allParcels, searchQuery, activeFilter, todayKey) {
        val q = searchQuery.trim()
        allParcels.filter { parcel ->
            val matchesFilter = when (activeFilter) {
                CodesFilter.ALL -> true
                CodesFilter.TODAY -> parcel.dayKey == todayKey
                CodesFilter.PACCHI -> parcel.parcelType == "PACCO"
                CodesFilter.RACCOMANDATE -> parcel.parcelType == "RACCOMANDATA"
            }
            val matchesQuery = q.isEmpty() ||
                parcel.code39.contains(q, ignoreCase = true) ||
                parcel.parcelName.contains(q, ignoreCase = true) ||
                parcel.recipientName.contains(q, ignoreCase = true) ||
                parcel.details.contains(q, ignoreCase = true)
            matchesFilter && matchesQuery
        }
    }

    val todayParcels = remember(filtered, todayKey) { filtered.filter { it.dayKey == todayKey } }
    val previousParcels = remember(filtered, todayKey) { filtered.filter { it.dayKey != todayKey } }
    val isSelecting = selectionMode || selectedIds.isNotEmpty()

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 64.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier.fillMaxSize()
    ) {
        // Header
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Codici",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${allParcels.size} salvati • divisi per giorno",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        sfx.playSfx(WayStoneSfx.SCAN_SHUTTER)
                        onNavigateToScanner()
                    },
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("codes_new_button")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Nuovo", softWrap = false, fontWeight = FontWeight.Bold)
                }
            }
        }

        // Search Bar
        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { searchQuery = "" },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "Svuota ricerca")
                        }
                    }
                },
                label = { Text("Cerca codice, nome, indirizzo...") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )
        }

        // Sleek Filter Chips + Select Toggle + Animated Multi-Select Bar
        if (allParcels.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                    ) {
                        CodesFilter.entries.forEach { option ->
                            FilterChip(
                                selected = activeFilter == option,
                                onClick = {
                                    sfx.playSfx(WayStoneSfx.PEBBLE_TAP)
                                    activeFilter = option
                                },
                                label = { Text(option.label, softWrap = false) },
                                modifier = Modifier.testTag("codes_filter_${option.name.lowercase()}")
                            )
                        }
                        FilterChip(
                            selected = isSelecting,
                            onClick = {
                                sfx.playSfx(WayStoneSfx.PEBBLE_TAP)
                                if (isSelecting) {
                                    selectionMode = false
                                    selectedIds.clear()
                                } else {
                                    selectionMode = true
                                }
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (isSelecting) Icons.Filled.Check else AppIcons.SelectAll,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = {
                                Text(
                                    text = if (selectedIds.isNotEmpty()) "Seleziona (${selectedIds.size})" else "Seleziona",
                                    softWrap = false
                                )
                            },
                            modifier = Modifier.testTag("toggle_codes_selection_button")
                        )
                    }

                    AnimatedVisibility(visible = isSelecting) {
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(10.dp)
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            selectedIds.clear()
                                            selectedIds.addAll(filtered.map { it.id })
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("select_all_codes_button")
                                    ) {
                                        Icon(AppIcons.SelectAll, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Tutti (${filtered.size})", softWrap = false)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            selectedIds.clear()
                                            selectionMode = false
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("deselect_all_codes_button")
                                    ) {
                                        Icon(AppIcons.Deselect, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Chiudi", softWrap = false)
                                    }
                                }

                                AnimatedVisibility(visible = selectedIds.isNotEmpty()) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Button(
                                            onClick = {
                                                sfx.playSfx(WayStoneSfx.ROUTE_SPARK)
                                                val chosen = allParcels.filter { it.id in selectedIds }
                                                viewModel.addSelectedParcelsToActiveRoute(chosen)
                                                selectedIds.clear()
                                                selectionMode = false
                                            },
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                        ) {
                                            Icon(AppIcons.AddRoad, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Al giro (${selectedIds.size})", softWrap = false)
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                viewModel.deleteSelectedParcels(selectedIds.toList())
                                                selectedIds.clear()
                                                selectionMode = false
                                            },
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .testTag("delete_selected_codes_button")
                                        ) {
                                            Icon(Icons.Filled.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Elimina (${selectedIds.size})", color = MaterialTheme.colorScheme.error, softWrap = false)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Empty State
        if (filtered.isEmpty()) {
            item {
                val borderColor = MaterialTheme.colorScheme.outline
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(2.dp)
                ) {
                    Canvas(modifier = Modifier.matchParentSize()) {
                        drawRoundRect(
                            color = borderColor,
                            style = Stroke(
                                width = 3f,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 12f), 0f)
                            ),
                            cornerRadius = CornerRadius(44f, 44f)
                        )
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 34.dp)
                    ) {
                        WayStoneArtIcon(icon = WayStoneIcon.CODICI, contentDescription = null, modifier = Modifier.size(52.dp))
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = if (allParcels.isEmpty()) "Nessun codice" else "Nessun risultato",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (allParcels.isEmpty()) {
                                "Scansiona un'etichetta o inserisci un codice a mano."
                            } else {
                                "Prova a cambiare filtro o testo di ricerca."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else {
            if (todayParcels.isNotEmpty()) {
                item {
                    Text(
                        text = "Oggi (${todayParcels.size})",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                }
                items(todayParcels, key = { it.id }, contentType = { "parcel_card" }) { parcel ->
                    SavedParcelRowCard(
                        parcel = parcel,
                        showCheckbox = isSelecting,
                        isSelected = parcel.id in selectedIds,
                        onToggleSelect = {
                            if (parcel.id in selectedIds) selectedIds.remove(parcel.id) else selectedIds.add(parcel.id)
                        },
                        onToggleTrunk = {
                            sfx.playSfx(WayStoneSfx.SOFT_POP)
                            viewModel.toggleParcelInTrunk(parcel)
                        },
                        onChangeType = { newType ->
                            sfx.playSfx(WayStoneSfx.PEBBLE_TAP)
                            viewModel.updateParcelType(parcel, newType)
                        },
                        onEdit = { editingParcel = parcel },
                        onInspectImage = { inspectingParcel = parcel },
                        isRecheckingAi = isRecheckingAi,
                        isThisParcelRechecking = isRecheckingAi && recheckingParcelId == parcel.id,
                        onRetryWithAi = {
                            sfx.playSfx(WayStoneSfx.ROUTE_SPARK)
                            viewModel.retryParcelWithAi(parcel)
                        },
                        onExportPng = {
                            scope.launch {
                                val uri = withContext(Dispatchers.IO) {
                                    Code39Encoder.saveBarcodePngToGallery(
                                        context, parcel.code39, parcel.recipientName, parcel.parcelName, parcel.parcelType
                                    )
                                }
                                Toast.makeText(context, if (uri != null) "PNG esportato con nome e indirizzo" else "Errore export", Toast.LENGTH_SHORT).show()
                            }
                        }
                    )
                }
            }

            if (previousParcels.isNotEmpty()) {
                item(contentType = "section_header") {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Giorni Precedenti (${previousParcels.size})",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Bold
                    )
                }
                items(previousParcels, key = { "prev_${it.id}" }, contentType = { "parcel_card" }) { parcel ->
                    SavedParcelRowCard(
                        parcel = parcel,
                        showCheckbox = isSelecting,
                        isSelected = parcel.id in selectedIds,
                        onToggleSelect = {
                            if (parcel.id in selectedIds) selectedIds.remove(parcel.id) else selectedIds.add(parcel.id)
                        },
                        onToggleTrunk = {
                            sfx.playSfx(WayStoneSfx.SOFT_POP)
                            viewModel.toggleParcelInTrunk(parcel)
                        },
                        onChangeType = { newType ->
                            sfx.playSfx(WayStoneSfx.PEBBLE_TAP)
                            viewModel.updateParcelType(parcel, newType)
                        },
                        onEdit = { editingParcel = parcel },
                        onInspectImage = { inspectingParcel = parcel },
                        isRecheckingAi = isRecheckingAi,
                        isThisParcelRechecking = isRecheckingAi && recheckingParcelId == parcel.id,
                        onRetryWithAi = {
                            sfx.playSfx(WayStoneSfx.ROUTE_SPARK)
                            viewModel.retryParcelWithAi(parcel)
                        },
                        onExportPng = {
                            scope.launch {
                                val uri = withContext(Dispatchers.IO) {
                                    Code39Encoder.saveBarcodePngToGallery(
                                        context, parcel.code39, parcel.recipientName, parcel.parcelName, parcel.parcelType
                                    )
                                }
                                Toast.makeText(context, if (uri != null) "PNG esportato" else "Errore export", Toast.LENGTH_SHORT).show()
                            }
                        }
                    )
                }
            }
        }

        item { CreditsWatermarkFooter() }
    }

    editingParcel?.let { parcel ->
        EditParcelDialog(
            parcel = parcel,
            userLocation = userLocation,
            isOnline = prefs.isOnlineMode,
            isDarkTheme = prefs.isDarkMode,
            onCenterOnUserRequest = { viewModel.refreshUserLocation() },
            onSearchAddress = { q -> viewModel.searchAddressLive(q) },
            onInspectImage = if (parcel.scanImagePath.isNotBlank()) {
                {
                    editingParcel = null
                    inspectingParcel = parcel
                }
            } else null,
            onDismiss = { editingParcel = null },
            onSave = { updated, lat, lng ->
                viewModel.correctScannedParcel(
                    parcel = parcel,
                    editedCode39 = updated.code39,
                    editedAddress = updated.parcelName,
                    editedRecipient = updated.recipientName,
                    editedPhone = updated.phoneNumber,
                    editedDetails = updated.details,
                    editedParcelType = updated.parcelType,
                    editedInTrunk = updated.inTrunk,
                    overrideLat = lat,
                    overrideLng = lng
                )
                editingParcel = null
            }
        )
    }

    inspectingParcel?.let { p ->
        val freshParcel = allParcels.firstOrNull { it.id == p.id } ?: p
        ScanImageInspectorDialog(
            imagePath = freshParcel.scanImagePath,
            initialCode39 = freshParcel.code39,
            initialAddress = if (freshParcel.parcelName.equals("Indirizzo non rilevato", ignoreCase = true)) {
                ""
            } else freshParcel.parcelName,
            initialRecipient = freshParcel.recipientName,
            initialPhone = freshParcel.phoneNumber,
            initialDetails = freshParcel.details,
            initialParcelType = freshParcel.parcelType,
            initialInTrunk = freshParcel.inTrunk,
            showCode39Field = true,
            showParcelTypeSelector = true,
            isOnline = prefs.isOnlineMode,
            isRecheckingAi = isRecheckingAi,
            onSearchAddress = { q -> viewModel.searchAddressLive(q) },
            onOpenMapPin = { editedAddr ->
                mapPinParcel = freshParcel to editedAddr.ifBlank { freshParcel.parcelName }
            },
            onRetryWithAi = {
                sfx.playSfx(WayStoneSfx.ROUTE_SPARK)
                viewModel.retryParcelWithAi(freshParcel)
            },
            onSaveCorrections = { code, addr, rec, phone, details, parcelType, inTrunk, selLat, selLng ->
                viewModel.correctScannedParcel(
                    parcel = freshParcel,
                    editedCode39 = code,
                    editedAddress = addr,
                    editedRecipient = rec,
                    editedPhone = phone,
                    editedDetails = details,
                    editedParcelType = parcelType,
                    editedInTrunk = inTrunk,
                    overrideLat = selLat,
                    overrideLng = selLng
                )
                inspectingParcel = null
            },
            onDismiss = { inspectingParcel = null }
        )
    }

    mapPinParcel?.let { (parcel, initialAddr) ->
        val draftStop = DeliveryStopEntity(
            id = parcel.stopId ?: -1L,
            routeId = parcel.routeId ?: 0L,
            address = initialAddr,
            recipientName = parcel.recipientName,
            phoneNumber = parcel.phoneNumber,
            scanImagePath = parcel.scanImagePath
        )
        MapPinPickerDialog(
            stop = draftStop,
            userLocation = userLocation,
            isOnline = prefs.isOnlineMode,
            isDarkTheme = prefs.isDarkMode,
            onCenterOnUserRequest = { viewModel.refreshUserLocation() },
            onSearchAddress = { q -> viewModel.searchAddressLive(q) },
            onConfirmCoordinates = { lat, lng, updatedAddr ->
                viewModel.correctScannedParcel(
                    parcel = parcel,
                    editedCode39 = parcel.code39,
                    editedAddress = updatedAddr,
                    editedRecipient = parcel.recipientName,
                    editedPhone = parcel.phoneNumber,
                    editedDetails = parcel.details,
                    overrideLat = lat,
                    overrideLng = lng
                )
                mapPinParcel = null
            },
            onDismiss = { mapPinParcel = null },
            scanImagePath = parcel.scanImagePath
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SavedParcelRowCard(
    parcel: ScannedParcelEntity,
    showCheckbox: Boolean,
    isSelected: Boolean,
    isRecheckingAi: Boolean,
    isThisParcelRechecking: Boolean,
    onToggleSelect: () -> Unit,
    onToggleTrunk: () -> Unit,
    onChangeType: (String) -> Unit,
    onEdit: () -> Unit,
    onInspectImage: () -> Unit,
    onRetryWithAi: () -> Unit,
    onExportPng: () -> Unit
) {
    val semantic = LocalWayStoneColors.current
    val isRacc = parcel.parcelType == "RACCOMANDATA"
    val isMissingAddress = parcel.parcelName.equals("Indirizzo non rilevato", ignoreCase = true) ||
        AddressNormalizer.isPlaceholderAddress(parcel.parcelName)
    Card(
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            1.dp,
            if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
        ),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
            } else MaterialTheme.colorScheme.surface
        ),
        modifier = Modifier
            .fillMaxWidth()
            .then(if (showCheckbox) Modifier.clickable(onClick = onToggleSelect) else Modifier)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AnimatedVisibility(visible = showCheckbox) {
                    Checkbox(
                        checked = isSelected,
                        onCheckedChange = { onToggleSelect() },
                        modifier = Modifier.padding(end = 4.dp)
                    )
                }
                if (parcel.scanImagePath.isNotBlank()) {
                    ScanImageThumbnailBadge(
                        imagePath = parcel.scanImagePath,
                        onClick = onInspectImage,
                        modifier = Modifier
                            .padding(end = 10.dp)
                            .testTag("parcel_scan_thumb_${parcel.id}")
                    )
                } else {
                    Surface(
                        color = if (isRacc) semantic.raccomandataContainer else semantic.paccoContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .padding(end = 10.dp)
                            .size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            WayStoneArtIcon(
                                icon = if (isRacc) WayStoneIcon.RACCOMANDATA else WayStoneIcon.PACCO,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = parcel.code39.ifBlank { "FERMATA MANUALE" },
                            style = MaterialTheme.typography.titleSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Text(
                            text = "• ${parcel.dayKey}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            softWrap = false
                        )
                    }
                    Text(
                        text = parcel.parcelName,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (parcel.recipientName.isNotBlank() || parcel.details.isNotBlank()) {
                        Text(
                            text = listOf(parcel.recipientName, parcel.details).filter { it.isNotBlank() }.joinToString(" • "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(
                    onClick = onEdit,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Filled.Edit, contentDescription = "Modifica codice")
                }
                if (parcel.code39.isNotBlank()) {
                    IconButton(
                        onClick = onExportPng,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(AppIcons.Download, contentDescription = "Esporta PNG")
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier
                        .weight(1f)
                        .testTag("saved_parcel_type_toggle_${parcel.id}")
                ) {
                    SegmentedButton(
                        selected = !isRacc,
                        onClick = { onChangeType("PACCO") },
                        shape = SegmentedButtonDefaults.itemShape(0, 2)
                    ) { Text("Pacco", fontSize = 12.sp, softWrap = false) }
                    SegmentedButton(
                        selected = isRacc,
                        onClick = { onChangeType("RACCOMANDATA") },
                        shape = SegmentedButtonDefaults.itemShape(1, 2)
                    ) { Text("Racc.", fontSize = 12.sp, softWrap = false) }
                }

                if (!isRacc) {
                    FilterChip(
                        selected = parcel.inTrunk,
                        onClick = onToggleTrunk,
                        leadingIcon = { Icon(AppIcons.Luggage, contentDescription = null, modifier = Modifier.size(14.dp)) },
                        label = { Text("Baule", fontSize = 11.sp, softWrap = false) }
                    )
                }
            }

            FilledTonalButton(
                onClick = onRetryWithAi,
                enabled = !isRecheckingAi,
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                colors = if (isMissingAddress) {
                    ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                } else {
                    ButtonDefaults.filledTonalButtonColors()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("retry_parcel_ai_button_${parcel.id}")
            ) {
                if (isThisParcelRechecking) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(AppIcons.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (isThisParcelRechecking) "2° tentativo AI in corso..." else "2° tentativo AI su questo codice",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    softWrap = false,
                    maxLines = 1
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditParcelDialog(
    parcel: ScannedParcelEntity,
    userLocation: UserCoordinates?,
    isOnline: Boolean,
    isDarkTheme: Boolean,
    onCenterOnUserRequest: () -> Unit,
    onSearchAddress: suspend (String) -> List<AddressLookupCandidate>,
    onInspectImage: (() -> Unit)?,
    onDismiss: () -> Unit,
    onSave: (ScannedParcelEntity, Double?, Double?) -> Unit
) {
    var code by remember { mutableStateOf(parcel.code39) }
    var name by remember { mutableStateOf(parcel.parcelName) }
    var recipient by remember { mutableStateOf(parcel.recipientName) }
    var details by remember { mutableStateOf(parcel.details) }
    var type by remember { mutableStateOf(parcel.parcelType) }
    var inTrunk by remember { mutableStateOf(parcel.inTrunk) }
    var pickedCoords by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var showMapPicker by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(start = 10.dp, end = 10.dp, top = 12.dp, bottom = 26.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 760.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 6.dp)
                    ) {
                        Text(
                            text = "Modifica codice salvato",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "Chiudi")
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        if (onInspectImage != null && parcel.scanImagePath.isNotBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                ScanImageThumbnailBadge(
                                    imagePath = parcel.scanImagePath,
                                    onClick = onInspectImage,
                                    modifier = Modifier.testTag("edit_parcel_scan_thumb")
                                )
                                OutlinedButton(
                                    onClick = onInspectImage,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("edit_parcel_open_photo_button")
                                ) {
                                    Text("Apri foto scansione", softWrap = false)
                                }
                            }
                        }
                        OutlinedTextField(
                            value = code,
                            onValueChange = { code = Code39Encoder.sanitizeCode39(it) },
                            label = { Text("Codice CODE39 (opzionale)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        RealTimeAddressField(
                            value = name,
                            onValueChange = { next ->
                                name = next
                                pickedCoords = null
                            },
                            onSearchAddress = onSearchAddress,
                            onCandidateSelected = { candidate ->
                                pickedCoords = candidate.latitude to candidate.longitude
                            },
                            onOpenMapPicker = { showMapPicker = true },
                            isOnline = isOnline,
                            pinnedCoordinates = pickedCoords,
                            label = "Nome / Indirizzo destinatario",
                            placeholder = "Es. Via Roma 12, Torino",
                            testTagPrefix = "edit_parcel_address",
                            fieldTestTag = "edit_parcel_address_input"
                        )
                        OutlinedTextField(
                            value = recipient,
                            onValueChange = { recipient = it },
                            label = { Text("Destinatario") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = details,
                            onValueChange = { details = it },
                            label = { Text("Dettagli") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            SegmentedButton(selected = type == "PACCO", onClick = { type = "PACCO" }, shape = SegmentedButtonDefaults.itemShape(0, 2)) {
                                Text("Pacco", softWrap = false)
                            }
                            SegmentedButton(selected = type == "RACCOMANDATA", onClick = { type = "RACCOMANDATA"; inTrunk = false }, shape = SegmentedButtonDefaults.itemShape(1, 2)) {
                                Text("Raccomandata", softWrap = false)
                            }
                        }
                        if (type == "PACCO") {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = inTrunk, onCheckedChange = { inTrunk = it })
                                Text("Nel baule")
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 18.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showMapPicker = true },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            Icon(AppIcons.EditLocationAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Posiziona pin su mappa", softWrap = false)
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            TextButton(
                                onClick = onDismiss,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                            ) { Text("Annulla", softWrap = false) }
                            Button(
                                onClick = {
                                    onSave(
                                        parcel.copy(
                                            code39 = code.uppercase(Locale.ROOT),
                                            parcelName = name.trim(),
                                            recipientName = recipient.trim(),
                                            details = details.trim(),
                                            parcelType = type,
                                            inTrunk = inTrunk
                                        ),
                                        pickedCoords?.first,
                                        pickedCoords?.second
                                    )
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1.4f)
                                    .height(48.dp)
                            ) { Text("Salva", softWrap = false) }
                        }
                    }
                }
            }
        }
    }

    if (showMapPicker) {
        val draftStop = DeliveryStopEntity(
            id = parcel.stopId ?: -1L,
            routeId = parcel.routeId ?: 0L,
            address = name.trim().ifBlank { parcel.parcelName },
            recipientName = recipient.trim(),
            phoneNumber = parcel.phoneNumber,
            latitude = pickedCoords?.first,
            longitude = pickedCoords?.second,
            isAddressFound = pickedCoords != null,
            scanImagePath = parcel.scanImagePath
        )
        MapPinPickerDialog(
            stop = draftStop,
            userLocation = userLocation,
            isOnline = isOnline,
            isDarkTheme = isDarkTheme,
            onCenterOnUserRequest = onCenterOnUserRequest,
            onSearchAddress = onSearchAddress,
            onConfirmCoordinates = { lat, lng, updatedAddr ->
                pickedCoords = lat to lng
                if (updatedAddr.isNotBlank()) name = updatedAddr
                showMapPicker = false
            },
            onDismiss = { showMapPicker = false },
            scanImagePath = parcel.scanImagePath
        )
    }
}

package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.ScannedParcelEntity
import com.example.data.local.WayStoneRepository
import androidx.compose.runtime.LaunchedEffect
import com.example.ui.WayStoneViewModel
import com.example.ui.components.AppIcons
import com.example.ui.components.CreditsWatermarkFooter
import com.example.ui.components.ScanImageInspectorDialog
import com.example.ui.components.ScanImageThumbnailBadge
import com.example.ui.components.WayStoneArtIcon
import com.example.ui.components.WayStoneIcon
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalWayStoneColors
import com.example.util.Code39Encoder
import com.example.util.LocalWayStoneSound
import com.example.util.WayStoneSfx
import com.example.util.playSfx
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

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

    var searchQuery by remember { mutableStateOf("") }
    val selectedIds = remember { mutableStateListOf<Long>() }
    var editingParcel by remember { mutableStateOf<ScannedParcelEntity?>(null) }
    var inspectingParcel by remember { mutableStateOf<ScannedParcelEntity?>(null) }

    LaunchedEffect(allParcels) {
        val valid = allParcels.mapTo(HashSet(allParcels.size)) { it.id }
        selectedIds.removeAll { it !in valid }
    }

    val filtered = remember(allParcels, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) allParcels
        else allParcels.filter {
            it.code39.contains(q, ignoreCase = true) ||
                it.parcelName.contains(q, ignoreCase = true) ||
                it.recipientName.contains(q, ignoreCase = true) ||
                it.details.contains(q, ignoreCase = true)
        }
    }

    val todayKey = remember(allParcels) { WayStoneRepository.todayKey() }
    val todayParcels = remember(filtered, todayKey) { filtered.filter { it.dayKey == todayKey } }
    val previousParcels = remember(filtered, todayKey) { filtered.filter { it.dayKey != todayKey } }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier.fillMaxSize()
    ) {
        // Header matching Screenshot 5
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
                        text = "Codici CODE39 salvati, divisi per giorno.",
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
                    modifier = Modifier.testTag("codes_new_button")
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
                label = { Text("Cerca codice, nome, indirizzo...") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )
        }

        // Multi-Select Controls (spacious 2-button rows so every button shows full text)
        if (allParcels.isNotEmpty()) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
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
                                    .testTag("select_all_codes_button")
                            ) {
                                Icon(AppIcons.SelectAll, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Seleziona tutti", softWrap = false)
                            }
                            OutlinedButton(
                                onClick = { selectedIds.clear() },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("deselect_all_codes_button")
                            ) {
                                Icon(AppIcons.Deselect, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Deseleziona", softWrap = false)
                            }
                        }

                        if (selectedIds.isNotEmpty()) {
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
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(AppIcons.AddRoad, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Al giro (${selectedIds.size})", softWrap = false)
                                }
                                OutlinedButton(
                                    onClick = {
                                        viewModel.deleteSelectedParcels(selectedIds.toList())
                                        selectedIds.clear()
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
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

        // Empty State matching Screenshot 5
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
                        Text("Nessun codice", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Scansiona un'etichetta o inserisci un codice a mano.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else {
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
                    isSelected = parcel.id in selectedIds,
                    onToggleSelect = {
                        if (parcel.id in selectedIds) selectedIds.remove(parcel.id) else selectedIds.add(parcel.id)
                    },
                    onToggleTrunk = {
                        sfx.playSfx(WayStoneSfx.SOFT_POP)
                        viewModel.toggleParcelInTrunk(parcel)
                    },
                    onEdit = { editingParcel = parcel },
                    onInspectImage = { inspectingParcel = parcel },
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
                        isSelected = parcel.id in selectedIds,
                        onToggleSelect = {
                            if (parcel.id in selectedIds) selectedIds.remove(parcel.id) else selectedIds.add(parcel.id)
                        },
                        onToggleTrunk = {
                            sfx.playSfx(WayStoneSfx.SOFT_POP)
                            viewModel.toggleParcelInTrunk(parcel)
                        },
                        onEdit = { editingParcel = parcel },
                        onInspectImage = { inspectingParcel = parcel },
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
            onInspectImage = if (parcel.scanImagePath.isNotBlank()) {
                {
                    editingParcel = null
                    inspectingParcel = parcel
                }
            } else null,
            onDismiss = { editingParcel = null },
            onSave = { updated ->
                viewModel.updateParcel(updated)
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
            showCode39Field = true,
            onSaveCorrections = { code, addr, rec, phone, details ->
                viewModel.correctScannedParcel(
                    parcel = freshParcel,
                    editedCode39 = code,
                    editedAddress = addr,
                    editedRecipient = rec,
                    editedPhone = phone,
                    editedDetails = details
                )
                inspectingParcel = null
            },
            onDismiss = { inspectingParcel = null }
        )
    }
}

@Composable
private fun SavedParcelRowCard(
    parcel: ScannedParcelEntity,
    isSelected: Boolean,
    onToggleSelect: () -> Unit,
    onToggleTrunk: () -> Unit,
    onEdit: () -> Unit,
    onInspectImage: () -> Unit,
    onExportPng: () -> Unit
) {
    val semantic = LocalWayStoneColors.current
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
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = isSelected, onCheckedChange = { onToggleSelect() })
                if (parcel.scanImagePath.isNotBlank()) {
                    ScanImageThumbnailBadge(
                        imagePath = parcel.scanImagePath,
                        onClick = onInspectImage,
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .testTag("parcel_scan_thumb_${parcel.id}")
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = parcel.code39,
                        style = MaterialTheme.typography.titleSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold
                    )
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
                IconButton(onClick = onEdit) { Icon(Icons.Filled.Edit, contentDescription = "Modifica codice") }
                IconButton(onClick = onExportPng) { Icon(AppIcons.Download, contentDescription = "Esporta PNG") }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 12.dp)
            ) {
                Surface(
                    color = if (parcel.parcelType == "RACCOMANDATA") semantic.raccomandataContainer else semantic.paccoContainer,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        WayStoneArtIcon(
                            icon = if (parcel.parcelType == "RACCOMANDATA") WayStoneIcon.RACCOMANDATA else WayStoneIcon.PACCO,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = parcel.parcelType,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (parcel.parcelType == "RACCOMANDATA") semantic.raccomandataAccent else semantic.paccoAccent,
                            softWrap = false
                        )
                    }
                }
                if (parcel.parcelType == "PACCO") {
                    FilterChip(
                        selected = parcel.inTrunk,
                        onClick = onToggleTrunk,
                        label = { Text("Nel baule", fontSize = 11.sp, softWrap = false) }
                    )
                }
                Text(parcel.dayKey, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditParcelDialog(
    parcel: ScannedParcelEntity,
    onInspectImage: (() -> Unit)?,
    onDismiss: () -> Unit,
    onSave: (ScannedParcelEntity) -> Unit
) {
    var code by remember { mutableStateOf(parcel.code39) }
    var name by remember { mutableStateOf(parcel.parcelName) }
    var recipient by remember { mutableStateOf(parcel.recipientName) }
    var details by remember { mutableStateOf(parcel.details) }
    var type by remember { mutableStateOf(parcel.parcelType) }
    var inTrunk by remember { mutableStateOf(parcel.inTrunk) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Modifica codice salvato") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                .testTag("edit_parcel_open_photo_button")
                        ) {
                            Text("Apri foto scansione", softWrap = false)
                        }
                    }
                }
                OutlinedTextField(value = code, onValueChange = { code = Code39Encoder.sanitizeCode39(it) }, label = { Text("Codice CODE39") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nome / Indirizzo") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = recipient, onValueChange = { recipient = it }, label = { Text("Destinatario") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = details, onValueChange = { details = it }, label = { Text("Dettagli") }, singleLine = true, modifier = Modifier.fillMaxWidth())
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
        },
        confirmButton = {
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
                        )
                    )
                }
            ) { Text("Salva") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } }
    )
}

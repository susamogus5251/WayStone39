package com.example.ui.components

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.local.ArchiveMergeResult
import com.example.data.local.ArchiveMergeStrategy
import com.example.data.local.LearnedAddressEntity
import com.example.data.local.WayStoneRepository
import com.example.util.DeviceHelpers
import java.util.Locale

@Composable
fun LearnedArchiveDialog(
    entries: List<LearnedAddressEntity>,
    lastMergeResult: ArchiveMergeResult?,
    onExportArchive: (Uri) -> Unit,
    onShareArchive: ((Uri) -> Unit) -> Unit,
    onImportArchives: (List<Uri>, ArchiveMergeStrategy) -> Unit,
    onDeleteEntry: (String) -> Unit,
    onClearAll: () -> Unit,
    onDismissMergeBanner: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var selectedStrategy by remember { mutableStateOf(ArchiveMergeStrategy.PREFER_NEWER) }
    var confirmClearAll by remember { mutableStateOf(false) }

    val importMultipleLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            onImportArchives(uris, selectedStrategy)
        }
    }

    val exportDocumentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            onExportArchive(uri)
        }
    }

    val filteredEntries = remember(entries, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) entries
        else entries.filter {
            it.displayAddress.contains(q, ignoreCase = true) ||
                it.recipientHint.contains(q, ignoreCase = true)
        }
    }

    val totalReuses = remember(entries) { entries.sumOf { it.usageCount } }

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
                .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 28.dp)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                tonalElevation = 6.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp)
                    .heightIn(max = 760.dp)
                    .testTag("learned_archive_dialog")
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .testTag("learned_archive_list")
                    ) {
                        item(key = "archive_header") {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(
                                    imageVector = AppIcons.EditLocationAlt,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(24.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.learned_archive_title),
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "${entries.size} fermate salvate • $totalReuses riutilizzi automatici",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                IconButton(
                                    onClick = onDismiss,
                                    modifier = Modifier.testTag("close_learned_archive_button")
                                ) {
                                    Icon(Icons.Filled.Close, contentDescription = "Chiudi")
                                }
                            }
                        }

                        item(key = "archive_info") {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Ogni fermata corretta manualmente sulla mappa viene salvata automaticamente in questo archivio locale. Nei prossimi giri (anche offline) verrà localizzata subito e potrai integrare più archivi tra loro.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }

                        item(key = "merge_strategy") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "Modalità integrazione file importati",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                ) {
                                    ArchiveMergeStrategy.entries.forEach { strategy ->
                                        FilterChip(
                                            selected = selectedStrategy == strategy,
                                            onClick = { selectedStrategy = strategy },
                                            label = { Text(strategy.label, softWrap = false, fontSize = 12.sp) },
                                            modifier = Modifier.testTag("merge_strategy_${strategy.name.lowercase()}")
                                        )
                                    }
                                }
                                Text(
                                    text = selectedStrategy.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        item(key = "archive_actions") {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = {
                                        importMultipleLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 11.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("import_merge_archives_button")
                                ) {
                                    Icon(AppIcons.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Importa e integra uno o più archivi (.json)", fontWeight = FontWeight.SemiBold)
                                }

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            exportDocumentLauncher.launch("waystone39_coordinate_${WayStoneRepository.todayKey()}.json")
                                        },
                                        enabled = entries.isNotEmpty(),
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("export_learned_archive_button")
                                    ) {
                                        Icon(AppIcons.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Esporta (.json)", softWrap = false, maxLines = 1, fontSize = 13.sp)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            onShareArchive { shareUri ->
                                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                                    type = "application/json"
                                                    putExtra(Intent.EXTRA_STREAM, shareUri)
                                                    putExtra(Intent.EXTRA_SUBJECT, "Archivio coordinate WayStone39")
                                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                }
                                                val chooser = Intent.createChooser(sendIntent, "Condividi archivio coordinate").apply {
                                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                }
                                                runCatching {
                                                    context.startActivity(chooser)
                                                }.onFailure {
                                                    android.widget.Toast.makeText(
                                                        context,
                                                        "Nessuna app compatibile per la condivisione.",
                                                        android.widget.Toast.LENGTH_SHORT
                                                    ).show()
                                                }
                                            }
                                        },
                                        enabled = entries.isNotEmpty(),
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("share_learned_archive_button")
                                    ) {
                                        Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Condividi", softWrap = false, maxLines = 1, fontSize = 13.sp)
                                    }
                                }
                            }
                        }

                        if (lastMergeResult != null) {
                            item(key = "merge_banner") {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Integrazione completata",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer
                                            )
                                            val skippedNote = if (lastMergeResult.skippedInvalidCount > 0) {
                                                " • ${lastMergeResult.skippedInvalidCount} non validi ignorati"
                                            } else ""
                                            Text(
                                                text = "+${lastMergeResult.addedCount} nuovi • ${lastMergeResult.updatedCount} aggiornati • ${lastMergeResult.combinedCount} uniti$skippedNote",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer
                                            )
                                        }
                                        IconButton(onClick = onDismissMergeBanner) {
                                            Icon(Icons.Filled.Close, contentDescription = "Chiudi riepilogo")
                                        }
                                    }
                                }
                            }
                        }

                        item(key = "section_divider") {
                            HorizontalDivider()
                        }

                        if (entries.isEmpty()) {
                            item(key = "empty_state") {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Nessuna coordinata ancora salvata.\nPosiziona una fermata manualmente sulla mappa con 'Modifica pin su mappa' oppure importa un archivio esistente.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(14.dp)
                                    )
                                }
                            }
                        } else {
                            item(key = "search_bar") {
                                OutlinedTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    label = { Text("Cerca indirizzo o destinatario") },
                                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                                    trailingIcon = {
                                        if (searchQuery.isNotEmpty()) {
                                            IconButton(onClick = { searchQuery = "" }) {
                                                Icon(Icons.Filled.Close, contentDescription = "Pulisci ricerca")
                                            }
                                        }
                                    },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("search_learned_archive_input")
                                )
                            }

                            items(filteredEntries, key = { it.normalizedKey }) { entry ->
                                LearnedAddressRow(
                                    entry = entry,
                                    onOpenInMaps = {
                                        DeviceHelpers.openInGoogleMaps(
                                            context = context,
                                            latitude = entry.latitude,
                                            longitude = entry.longitude,
                                            address = entry.displayAddress,
                                            navigationMode = false
                                        )
                                    },
                                    onDelete = { onDeleteEntry(entry.normalizedKey) }
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 18.dp)
                    ) {
                        if (entries.isNotEmpty()) {
                            TextButton(
                                onClick = { confirmClearAll = true },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("clear_learned_archive_button")
                            ) {
                                Icon(
                                    imageVector = AppIcons.DeleteSweep,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Svuota archivio", color = MaterialTheme.colorScheme.error)
                            }
                        } else {
                            Spacer(Modifier.width(1.dp))
                        }
                        TextButton(
                            onClick = onDismiss,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Chiudi")
                        }
                    }
                }
            }
        }
    }

    if (confirmClearAll) {
        AlertDialog(
            onDismissRequest = { confirmClearAll = false },
            title = { Text("Svuotare archivio coordinate?") },
            text = {
                Text("Tutte le ${entries.size} coordinate memorizzate verranno eliminate dal dispositivo. Esporta prima un backup se vuoi conservarle.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmClearAll = false
                        onClearAll()
                    }
                ) {
                    Text("Elimina tutto")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearAll = false }) {
                    Text("Annulla")
                }
            }
        )
    }
}

@Composable
private fun LearnedAddressRow(
    entry: LearnedAddressEntity,
    onOpenInMaps: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("learned_entry_card")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.displayAddress,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (entry.recipientHint.isNotBlank()) {
                    Text(
                        text = entry.recipientHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(2.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = if (entry.source == "MANUAL") {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer
                        },
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = if (entry.source == "MANUAL") "Manuale" else "Integrato",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (entry.source == "MANUAL") {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            },
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = "${String.format(Locale.US, "%.4f, %.4f", entry.latitude, entry.longitude)} • Usi: ${entry.usageCount}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            IconButton(onClick = onOpenInMaps) {
                Icon(
                    imageVector = Icons.Filled.LocationOn,
                    contentDescription = "Apri in Google Maps",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Filled.Delete,
                    contentDescription = "Rimuovi coordinata",
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

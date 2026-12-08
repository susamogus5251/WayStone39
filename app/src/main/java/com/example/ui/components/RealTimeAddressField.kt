package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ai.AddressLookupCandidate
import com.example.data.local.AddressNormalizer
import kotlinx.coroutines.delay
import java.util.Locale

private sealed interface LiveAddressUiState {
    data object Idle : LiveAddressUiState
    data object Searching : LiveAddressUiState
    data class Found(val candidates: List<AddressLookupCandidate>) : LiveAddressUiState
    data class NotFound(val query: String) : LiveAddressUiState
}

@Composable
fun RealTimeAddressField(
    value: String,
    onValueChange: (String) -> Unit,
    onSearchAddress: (suspend (String) -> List<AddressLookupCandidate>)?,
    onCandidateSelected: (AddressLookupCandidate) -> Unit = {},
    onOpenMapPicker: (() -> Unit)? = null,
    isOnline: Boolean = true,
    pinnedCoordinates: Pair<Double, Double>? = null,
    label: String = "Indirizzo completo",
    placeholder: String = "Es. Via Roma 12, Torino",
    testTagPrefix: String = "address_lookup",
    fieldTestTag: String = "${testTagPrefix}_input",
    modifier: Modifier = Modifier
) {
    var lookupState by remember { mutableStateOf<LiveAddressUiState>(LiveAddressUiState.Idle) }
    var lastSelectedText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(value, isOnline, onSearchAddress) {
        if (onSearchAddress == null) {
            lookupState = LiveAddressUiState.Idle
            return@LaunchedEffect
        }
        val trimmed = value.trim()
        if (trimmed.length < 5 || AddressNormalizer.isPlaceholderAddress(trimmed)) {
            lookupState = LiveAddressUiState.Idle
            return@LaunchedEffect
        }
        if (lastSelectedText != null && lastSelectedText.equals(trimmed, ignoreCase = true)) {
            return@LaunchedEffect
        }
        lastSelectedText = null
        delay(450L)
        lookupState = LiveAddressUiState.Searching
        val hits = try {
            onSearchAddress(trimmed)
        } catch (_: Exception) {
            emptyList()
        }
        lookupState = if (hits.isNotEmpty()) {
            LiveAddressUiState.Found(hits)
        } else {
            LiveAddressUiState.NotFound(trimmed)
        }
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = { next ->
                lastSelectedText = null
                onValueChange(next)
            },
            label = { Text(label) },
            placeholder = { Text(placeholder) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(fieldTestTag)
        )

        if (pinnedCoordinates != null) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Icon(
                        Icons.Filled.LocationOn,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Posizione pin: ${String.format(Locale.US, "%.5f, %.5f", pinnedCoordinates.first, pinnedCoordinates.second)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    if (onOpenMapPicker != null) {
                        TextButton(
                            onClick = onOpenMapPicker,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.testTag("${testTagPrefix}_adjust_map_button")
                        ) {
                            Text("Modifica mappa", style = MaterialTheme.typography.labelSmall, softWrap = false)
                        }
                    }
                }
            }
        }

        when (val state = lookupState) {
            LiveAddressUiState.Idle -> Unit

            LiveAddressUiState.Searching -> {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                    ) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = if (isOnline) "Ricerca indirizzo in tempo reale..." else "Controllo archivio offline...",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            is LiveAddressUiState.Found -> {
                val top = state.candidates.first()
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("${testTagPrefix}_found_box")
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Filled.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Trovato (${top.sourceLabel}) • tocca un risultato per usare via e pin:",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        state.candidates.take(3).forEachIndexed { idx, candidate ->
                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        lastSelectedText = candidate.displayAddress
                                        onValueChange(candidate.displayAddress)
                                        onCandidateSelected(candidate)
                                    }
                                    .testTag("${testTagPrefix}_suggestion_$idx")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                ) {
                                    Icon(
                                        Icons.Filled.LocationOn,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = candidate.displayAddress,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = "Usa",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Bold,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                }
            }

            is LiveAddressUiState.NotFound -> {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("${testTagPrefix}_not_found_box")
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                AppIcons.Error,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (isOnline) {
                                    "Indirizzo non trovato: verifica via/civico o impostalo sulla mappa."
                                } else {
                                    "Non presente nell'archivio offline: puoi impostarlo sulla mappa."
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        if (onOpenMapPicker != null) {
                            OutlinedButton(
                                onClick = onOpenMapPicker,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("${testTagPrefix}_pick_on_map_button")
                            ) {
                                Icon(
                                    AppIcons.EditLocationAlt,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Imposta manualmente su mappa", softWrap = false)
                            }
                        }
                    }
                }
            }
        }
    }
}

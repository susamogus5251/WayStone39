package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.WayStoneViewModel
import com.example.ui.components.AppIcons
import com.example.ui.components.BlockedZoneDrawDialog
import com.example.ui.components.CreditsWatermarkFooter
import com.example.ui.components.WayStoneArtIcon
import com.example.ui.components.WayStoneIcon
import com.example.ui.theme.LocalWayStoneColors
import com.example.util.LocalWayStoneSound
import com.example.util.WayStoneSfx
import com.example.util.playSfx
import kotlin.math.roundToInt

@Composable
fun IcyRoadsScreen(
    viewModel: WayStoneViewModel,
    modifier: Modifier = Modifier
) {
    val icyRoads by viewModel.allIcyRoads.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val userLocation by viewModel.userLocation.collectAsStateWithLifecycle()
    val semantic = LocalWayStoneColors.current
    val sfx = LocalWayStoneSound.current

    var pointA by remember { mutableStateOf("") }
    var pointB by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var manualToggleForm by remember { mutableStateOf<Boolean?>(null) }
    var showDrawDialog by remember { mutableStateOf(false) }
    val showAddForm = manualToggleForm ?: icyRoads.isEmpty()

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 64.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier.fillMaxSize()
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Strade bloccate",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Tratti e zone disegnate aggirati in automatico.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                FilledTonalButton(
                    onClick = {
                        sfx.playSfx(WayStoneSfx.PEBBLE_TAP)
                        manualToggleForm = !showAddForm
                    },
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("toggle_add_icy_road_button")
                ) {
                    Icon(
                        imageVector = if (showAddForm) Icons.Filled.Close else Icons.Filled.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(if (showAddForm) "Chiudi" else "Nuovo", softWrap = false, fontWeight = FontWeight.Bold)
                }
            }
        }

        // Prominent Map-Drawing Territory Avoidance Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)),
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))
                    ) {
                        Icon(
                            imageVector = AppIcons.Brush,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Disegna territorio da evitare",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Evidenzia col pennello strade lontane da indirizzi.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(
                        onClick = {
                            sfx.playSfx(WayStoneSfx.NAV_SELECT)
                            showDrawDialog = true
                        },
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("open_draw_icy_zone_button")
                    ) {
                        Icon(AppIcons.MapIcon, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Disegna", softWrap = false, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        item {
            AnimatedVisibility(visible = showAddForm) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(semantic.iceAccent.copy(alpha = 0.14f))
                            ) {
                                WayStoneArtIcon(
                                    icon = WayStoneIcon.GHIACCIO,
                                    contentDescription = null,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Aggiungi tratto Da → A",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Ogni tratto attivo viene aggirato automaticamente ad ogni calcolo.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        OutlinedTextField(
                            value = pointA,
                            onValueChange = { pointA = it },
                            label = { Text("Da Punto A (es. Bivio Colle Braida)") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("icy_point_a_input")
                        )
                        OutlinedTextField(
                            value = pointB,
                            onValueChange = { pointB = it },
                            label = { Text("A Punto B (es. Borgata Molino)") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("icy_point_b_input")
                        )
                        OutlinedTextField(
                            value = notes,
                            onValueChange = { notes = it },
                            label = { Text("Note (es. Strada chiusa, lavori o ghiaccio)") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = {
                                if (pointA.isNotBlank() && pointB.isNotBlank()) {
                                    sfx.playSfx(WayStoneSfx.DELIVERY_DING)
                                    viewModel.addIcyRoad(pointA, pointB, notes)
                                    pointA = ""
                                    pointB = ""
                                    notes = ""
                                    manualToggleForm = false
                                }
                            },
                            enabled = pointA.isNotBlank() && pointB.isNotBlank(),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("add_icy_road_button")
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Aggiungi a Blacklist", softWrap = false, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = {
                                sfx.playSfx(WayStoneSfx.NAV_SELECT)
                                showDrawDialog = true
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                        ) {
                            Icon(AppIcons.Brush, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Oppure disegna area su mappa", softWrap = false)
                        }
                    }
                }
            }
        }

        if (icyRoads.isEmpty()) {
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
                            .padding(horizontal = 24.dp, vertical = 28.dp)
                    ) {
                        WayStoneArtIcon(icon = WayStoneIcon.GHIACCIO, contentDescription = null, modifier = Modifier.size(52.dp))
                        Spacer(Modifier.height(8.dp))
                        Text("Nessun blocco salvato", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Disegna un'area sulla mappa oppure inserisci un tratto Da Punto A a Punto B.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else {
            item {
                val activeCount = icyRoads.count { it.isActive }
                Text(
                    text = "Blocchi salvati (${icyRoads.size} • $activeCount attivi)",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
            }
            items(icyRoads, key = { it.id }, contentType = { "icy_road_card" }) { road ->
                val isBrushZone = road.zoneType == "BRUSH" || road.zonePointsJson.isNotBlank()
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(
                        1.dp,
                        if (road.isActive) semantic.iceAccent.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outline
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(14.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (road.isActive) semantic.iceAccent.copy(alpha = 0.14f)
                                    else MaterialTheme.colorScheme.surfaceVariant
                                )
                        ) {
                            if (isBrushZone) {
                                Icon(
                                    imageVector = AppIcons.Brush,
                                    contentDescription = null,
                                    tint = if (road.isActive) semantic.iceAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(26.dp)
                                )
                            } else {
                                WayStoneArtIcon(
                                    icon = WayStoneIcon.GHIACCIO,
                                    contentDescription = null,
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isBrushZone) road.pointA else "${road.pointA} → ${road.pointB}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            if (isBrushZone) {
                                Text(
                                    text = "Zona disegnata • raggio ${road.brushRadiusMeters.roundToInt()} m • ${road.pointB}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else if (road.notes.isNotBlank()) {
                                Text(
                                    text = road.notes,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = if (road.isActive) "Blocco attivo in ottimizzazione" else "Disattivato temporaneamente",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (road.isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = road.isActive,
                            onCheckedChange = {
                                sfx.playSfx(WayStoneSfx.SOFT_POP)
                                viewModel.toggleIcyRoadActive(road)
                            }
                        )
                        IconButton(
                            onClick = { viewModel.deleteIcyRoad(road) },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Filled.Delete, contentDescription = "Elimina blocco")
                        }
                    }
                }
            }
        }

        item { CreditsWatermarkFooter() }
    }

    if (showDrawDialog) {
        BlockedZoneDrawDialog(
            icyRoads = icyRoads,
            userLocation = userLocation,
            isOnline = prefs.isOnlineMode,
            isDarkTheme = prefs.isDarkMode,
            onCenterOnUserRequest = { viewModel.refreshUserLocation() },
            onSaveZone = { strokes, brushRadiusMeters, drawnNotes ->
                viewModel.addDrawnIcyZone(strokes, brushRadiusMeters, drawnNotes)
                showDrawDialog = false
                manualToggleForm = false
            },
            onDismiss = { showDrawDialog = false }
        )
    }
}

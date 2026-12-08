package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.local.AddressNormalizer
import com.example.data.local.ScanImageStorage
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.util.Code39Encoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun ScanImageThumbnailBadge(
    imagePath: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 52.dp
) {
    if (imagePath.isBlank()) return
    val thumbnail by produceState<ImageBitmap?>(initialValue = null, key1 = imagePath) {
        value = withContext(Dispatchers.IO) {
            ScanImageStorage.decodeBoundedBitmap(imagePath, maxDim = 240)?.asImageBitmap()
        }
    }
    val exists = remember(imagePath, thumbnail) {
        thumbnail != null || ScanImageStorage.imageExists(imagePath)
    }
    if (!exists) return

    Surface(
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier
            .size(size.coerceAtLeast(48.dp))
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
    ) {
        val img = thumbnail
        if (img != null) {
            Image(
                bitmap = img,
                contentDescription = stringResource(R.string.scan_image_thumb_cd),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                WayStoneArtIcon(
                    icon = WayStoneIcon.CAMERA,
                    contentDescription = stringResource(R.string.scan_image_thumb_cd),
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
fun ScanImageInspectorDialog(
    imagePath: String,
    initialAddress: String,
    initialRecipient: String,
    initialPhone: String,
    initialDetails: String,
    initialCode39: String = "",
    showCode39Field: Boolean = false,
    onOpenMapPin: (() -> Unit)? = null,
    onSaveCorrections: (code39: String, address: String, recipient: String, phone: String, details: String) -> Unit,
    onDismiss: () -> Unit
) {
    val fullBitmap by produceState<ImageBitmap?>(initialValue = null, key1 = imagePath) {
        value = withContext(Dispatchers.IO) {
            ScanImageStorage.decodeBoundedBitmap(imagePath, maxDim = 1600)?.asImageBitmap()
        }
    }

    var scale by remember(imagePath) { mutableFloatStateOf(1f) }
    var offset by remember(imagePath) { mutableStateOf(Offset.Zero) }

    var codeInput by remember(initialCode39) { mutableStateOf(initialCode39) }
    var addressInput by remember(initialAddress) {
        mutableStateOf(
            if (AddressNormalizer.isPlaceholderAddress(initialAddress)) "" else initialAddress
        )
    }
    var recipientInput by remember(initialRecipient) { mutableStateOf(initialRecipient) }
    var phoneInput by remember(initialPhone) { mutableStateOf(initialPhone) }
    var detailsInput by remember(initialDetails) { mutableStateOf(initialDetails) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .padding(vertical = 14.dp)
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.scan_image_dialog_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("scan_inspector_close_button")
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Chiudi")
                    }
                }

                // Zoomable / Pannable image viewport
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(270.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF111416))
                        .pointerInput(imagePath) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val newScale = (scale * zoom).coerceIn(1f, 4f)
                                scale = newScale
                                if (newScale <= 1.02f) {
                                    offset = Offset.Zero
                                } else {
                                    val maxOffsetX = (size.width * (newScale - 1f)) / 2f
                                    val maxOffsetY = (size.height * (newScale - 1f)) / 2f
                                    offset = Offset(
                                        x = (offset.x + pan.x).coerceIn(-maxOffsetX, maxOffsetX),
                                        y = (offset.y + pan.y).coerceIn(-maxOffsetY, maxOffsetY)
                                    )
                                }
                            }
                        }
                ) {
                    val img = fullBitmap
                    if (img != null) {
                        Image(
                            bitmap = img,
                            contentDescription = stringResource(R.string.scan_image_thumb_cd),
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer(
                                    scaleX = scale,
                                    scaleY = scale,
                                    translationX = offset.x,
                                    translationY = offset.y
                                )
                        )
                    } else {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(16.dp)
                        ) {
                            WayStoneArtIcon(
                                icon = WayStoneIcon.CAMERA,
                                contentDescription = null,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = "Immagine non più disponibile (archiviata o eliminata).",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.8f),
                                textAlign = TextAlign.Center
                            )
                        }
                    }

                    if (fullBitmap != null) {
                        Surface(
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = {
                                        val next = (scale - 0.5f).coerceIn(1f, 4f)
                                        scale = next
                                        if (next <= 1.02f) offset = Offset.Zero
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("scan_inspector_zoom_out_button")
                                ) {
                                    Icon(AppIcons.Remove, contentDescription = "Riduci zoom immagine")
                                }
                                TextButton(
                                    onClick = {
                                        scale = 1f
                                        offset = Offset.Zero
                                    },
                                    contentPadding = PaddingValues(horizontal = 6.dp),
                                    modifier = Modifier.height(48.dp)
                                ) {
                                    Text("${scale.toInt()}x", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                                IconButton(
                                    onClick = { scale = (scale + 0.5f).coerceIn(1f, 4f) },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("scan_inspector_zoom_in_button")
                                ) {
                                    Icon(Icons.Filled.Add, contentDescription = "Aumenta zoom immagine")
                                }
                            }
                        }
                    }
                }

                Text(
                    text = "Pizzica o usa +/- per ingrandire l'etichetta e correggere i dati sotto.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (showCode39Field) {
                    OutlinedTextField(
                        value = codeInput,
                        onValueChange = { codeInput = Code39Encoder.sanitizeCode39(it).take(20) },
                        label = { Text("Codice CODE39") },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("scan_inspector_code_input")
                    )
                }

                OutlinedTextField(
                    value = addressInput,
                    onValueChange = { addressInput = it },
                    label = { Text("Indirizzo destinatario") },
                    placeholder = { Text("Es. Via Roma 12, Torino") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("scan_inspector_address_input")
                )

                OutlinedTextField(
                    value = recipientInput,
                    onValueChange = { recipientInput = it },
                    label = { Text("Destinatario (opzionale)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("scan_inspector_recipient_input")
                )

                OutlinedTextField(
                    value = phoneInput,
                    onValueChange = { phoneInput = it },
                    label = { Text("Telefono (opzionale)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("scan_inspector_phone_input")
                )

                OutlinedTextField(
                    value = detailsInput,
                    onValueChange = { detailsInput = it },
                    label = { Text("Dettagli consegna (citofono, scala, note)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("scan_inspector_details_input")
                )

                if (onOpenMapPin != null) {
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onOpenMapPin()
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("scan_inspector_map_pin_button")
                    ) {
                        Icon(AppIcons.EditLocationAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Posiziona pin su mappa", softWrap = false)
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Annulla")
                    }
                    Button(
                        onClick = {
                            onSaveCorrections(
                                codeInput.trim(),
                                addressInput.trim(),
                                recipientInput.trim(),
                                phoneInput.trim(),
                                detailsInput.trim()
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1.5f)
                            .testTag("scan_inspector_save_button")
                    ) {
                        Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Salva correzioni", softWrap = false)
                    }
                }
            }
        }
    }
}

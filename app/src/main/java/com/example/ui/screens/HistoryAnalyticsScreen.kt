package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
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
import com.example.ui.components.AppIcons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.DeliveryHistoryEntity
import com.example.ui.WayStoneViewModel
import com.example.ui.components.CreditsWatermarkFooter
import com.example.ui.components.WayStoneArtIcon
import com.example.ui.components.WayStoneIcon
import com.example.ui.theme.LocalWayStoneColors
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private enum class AnalyticsRange(val label: String, val subtitle: String) {
    WEEK("Settimana", "Ultimi 7 giorni"),
    MONTH("Mese", "Ultime 4 settimane"),
    YEAR("Anno", "Ultimi 12 mesi")
}

@Composable
fun HistoryAnalyticsScreen(
    viewModel: WayStoneViewModel,
    modifier: Modifier = Modifier
) {
    val history by viewModel.allHistory.collectAsStateWithLifecycle()
    val semantic = LocalWayStoneColors.current

    var selectedRange by remember { mutableStateOf(AnalyticsRange.WEEK) }
    var showClearConfirm by remember { mutableStateOf(false) }

    val totalRoutes = history.size
    val totalDelivered = remember(history) { history.sumOf { it.totalDeliveries } }
    val totalPacchi = remember(history) { history.sumOf { it.pacchiCount } }
    val totalRaccomandate = remember(history) { history.sumOf { it.raccomandateCount } }

    val chartBuckets = remember(history, selectedRange) {
        buildChartBuckets(history, selectedRange)
    }
    val dateFormatter = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.ITALY) }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 64.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier.fillMaxSize()
    ) {
        // Header matching Screenshot 6
        item {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Storico",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "I giri conclusi e i totali consegnati.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // 2x2 Summary Totals Grid matching Screenshot 6
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    MetricBox(
                        artIcon = WayStoneIcon.GIRO,
                        title = "GIRI",
                        value = "$totalRoutes",
                        modifier = Modifier.weight(1f)
                    )
                    MetricBox(
                        artIcon = WayStoneIcon.FERMATA_PIN,
                        title = "FERMATE",
                        value = "$totalDelivered",
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    MetricBox(
                        artIcon = WayStoneIcon.PACCO,
                        title = "PACCHI",
                        value = "$totalPacchi",
                        modifier = Modifier.weight(1f)
                    )
                    MetricBox(
                        artIcon = WayStoneIcon.RACCOMANDATA,
                        title = "RACCOMANDATE",
                        value = "$totalRaccomandate",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Range Pill Switcher (Settimana | Mese | Anno)
        item {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(5.dp)
                ) {
                    AnalyticsRange.entries.forEach { range ->
                        val selected = selectedRange == range
                        Surface(
                            color = if (selected) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent,
                            shape = RoundedCornerShape(10.dp),
                            border = if (selected) {
                                BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            } else null,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { selectedRange = range }
                                .testTag("analytics_range_${range.name.lowercase()}")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp)
                            ) {
                                Text(
                                    text = range.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                    softWrap = false,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }

        // Analytics Chart Card with horizontal dashed grid lines matching Screenshot 6
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Consegne",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = selectedRange.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    DeliveriesBarChart(
                        buckets = chartBuckets,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(190.dp)
                    )
                }
            }
        }

        // History Header + Clear History button, or clean Empty State
        if (history.isEmpty()) {
            item {
                val borderColor = MaterialTheme.colorScheme.outline
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .padding(2.dp)
                ) {
                    Canvas(modifier = Modifier.matchParentSize()) {
                        drawRoundRect(
                            color = borderColor,
                            style = androidx.compose.ui.graphics.drawscope.Stroke(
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
                        WayStoneArtIcon(icon = WayStoneIcon.STORICO, contentDescription = null, modifier = Modifier.size(48.dp))
                        Spacer(Modifier.height(10.dp))
                        Text("Nessun giro archiviato", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "I giri conclusi manualmente o archiviati automaticamente a mezzanotte appariranno qui.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                }
            }
        } else {
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Giri Archiviati (${history.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = { showClearConfirm = true },
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        ),
                        modifier = Modifier.testTag("clear_history_button")
                    ) {
                        Icon(AppIcons.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Ripulisci", softWrap = false)
                    }
                }
            }

            items(history, key = { it.id }, contentType = { "history_card" }) { entry ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = entry.routeName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = dateFormatter.format(Date(entry.completedAt)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = "Totale: ${entry.totalDeliveries}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                            Surface(
                                color = semantic.paccoContainer,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    WayStoneArtIcon(icon = WayStoneIcon.PACCO, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("${entry.pacchiCount}", style = MaterialTheme.typography.labelMedium, color = semantic.paccoAccent)
                                }
                            }
                            Surface(
                                color = semantic.raccomandataContainer,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    WayStoneArtIcon(icon = WayStoneIcon.RACCOMANDATA, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("${entry.raccomandateCount}", style = MaterialTheme.typography.labelMedium, color = semantic.raccomandataAccent)
                                }
                            }
                        }
                    }
                }
            }
        }

        item { CreditsWatermarkFooter() }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Ripulire tutto lo storico?") },
            text = { Text("Questa azione eliminerà definitivamente tutte le consegne archiviate e i dati dei grafici.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        viewModel.clearHistory()
                        showClearConfirm = false
                    }
                ) { Text("Ripulisci", softWrap = false) }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("Annulla", softWrap = false) }
            }
        )
    }
}

@Composable
private fun MetricBox(
    artIcon: WayStoneIcon,
    title: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                WayStoneArtIcon(
                    icon = artIcon,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    letterSpacing = 0.7.sp,
                    maxLines = 1,
                    softWrap = false
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

private data class ChartBucket(
    val label: String,
    val count: Int
)

private fun buildChartBuckets(
    history: List<DeliveryHistoryEntity>,
    range: AnalyticsRange
): List<ChartBucket> {
    val now = Calendar.getInstance()
    return when (range) {
        AnalyticsRange.WEEK -> {
            val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.ITALY)
            val labelFmt = SimpleDateFormat("EE", Locale.ITALY)
            (6 downTo 0).map { daysAgo ->
                val cal = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -daysAgo) }
                val key = fmt.format(cal.time)
                val sum = history.filter { it.dayKey == key }.sumOf { it.totalDeliveries }
                ChartBucket(labelFmt.format(cal.time).take(3), sum)
            }
        }
        AnalyticsRange.MONTH -> {
            val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.ITALY)
            (3 downTo 0).map { weekAgo ->
                val keys = (0..6).map { d ->
                    val cal = (now.clone() as Calendar).apply {
                        add(Calendar.DAY_OF_YEAR, -(weekAgo * 7 + d))
                    }
                    fmt.format(cal.time)
                }.toSet()
                val sum = history.filter { it.dayKey in keys }.sumOf { it.totalDeliveries }
                ChartBucket("S${4 - weekAgo}", sum)
            }
        }
        AnalyticsRange.YEAR -> {
            val monthFmt = SimpleDateFormat("yyyy-MM", Locale.ITALY)
            val labelFmt = SimpleDateFormat("MMM", Locale.ITALY)
            (11 downTo 0).map { monthsAgo ->
                val cal = (now.clone() as Calendar).apply { add(Calendar.MONTH, -monthsAgo) }
                val prefix = monthFmt.format(cal.time)
                val sum = history.filter { it.dayKey.startsWith(prefix) }.sumOf { it.totalDeliveries }
                ChartBucket(labelFmt.format(cal.time).take(3), sum)
            }
        }
    }
}

@Composable
private fun DeliveriesBarChart(
    buckets: List<ChartBucket>,
    modifier: Modifier = Modifier
) {
    val barColor = MaterialTheme.colorScheme.primary
    val gridLineColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)
    val maxVal = (buckets.maxOfOrNull { it.count } ?: 0).coerceAtLeast(4)
    val scaleSteps = remember(maxVal) {
        val top = ((maxVal + 3) / 4) * 4
        listOf(top, (top * 3) / 4, top / 2, top / 4, 0)
    }

    Column(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            // Y-axis ticks matching Screenshot 6 (4, 3, 2, 1, 0)
            Column(
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End,
                modifier = Modifier
                    .width(26.dp)
                    .padding(end = 8.dp)
                    .fillMaxSize()
            ) {
                scaleSteps.forEach { step ->
                    Text(
                        text = "$step",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Chart area with dashed horizontal gridlines + bars
            Canvas(modifier = Modifier.weight(1f).fillMaxSize()) {
                val dashEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)
                val gridCount = 4
                for (i in 0..gridCount) {
                    val y = size.height * (i.toFloat() / gridCount.toFloat())
                    drawLine(
                        color = gridLineColor,
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 2f,
                        pathEffect = dashEffect
                    )
                }

                val count = buckets.size.coerceAtLeast(1)
                val slotW = size.width / count.toFloat()
                val barW = (slotW * 0.52f).coerceAtMost(38f)
                val effectiveMax = scaleSteps.first().coerceAtLeast(1)

                buckets.forEachIndexed { idx, bucket ->
                    if (bucket.count > 0) {
                        val left = idx * slotW + (slotW - barW) / 2f
                        val ratio = bucket.count.toFloat() / effectiveMax.toFloat()
                        val barH = (size.height * ratio).coerceAtLeast(10f)
                        drawRoundRect(
                            color = barColor,
                            topLeft = Offset(left, size.height - barH),
                            size = Size(barW, barH),
                            cornerRadius = CornerRadius(10f, 10f)
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        Row(
            horizontalArrangement = Arrangement.SpaceEvenly,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 26.dp)
        ) {
            buckets.forEach { b ->
                Text(
                    text = b.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (b.count > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

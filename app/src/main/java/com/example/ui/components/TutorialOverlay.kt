package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.AltRoute
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.EditLocationAlt
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.TipsAndUpdates
import androidx.compose.material.icons.filled.ViewWeek
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.UserPreferences

enum class AppTutorial(
    val id: String,
    val badge: String,
    val slides: List<TutorialSlide>
) {
    ROUTE_OVERVIEW(
        id = "route_overview",
        badge = "Guida • Giro",
        slides = listOf(
            TutorialSlide(
                artIcon = WayStoneIcon.GIRO,
                title = "Organizza il tuo giro & mappa live",
                description = "Appena scansioni un'etichetta, l'indirizzo appare subito sulla mappa per farti vedere la zona in tempo reale prima ancora di ottimizzare. Tocca la mascotte in alto per la notifica persistente.",
                highlightChips = listOf("Pin in tempo reale", "+ Nuovo giro", "Notifica Mascotte")
            ),
            TutorialSlide(
                artIcon = WayStoneIcon.ONLINE,
                title = "Ottimizzazione AI su Google Maps",
                description = "Tocca il banner in alto per calcolare l'ordine migliore delle fermate ed evitare in automatico tutte le strade bloccate/da evitare in blacklist (anche offline!).",
                highlightChips = listOf("AI Maps", "Evita blocchi", "Stima ETA")
            )
        )
    ),
    ROUTE_CHECKLIST_VOICE(
        id = "route_checklist_voice",
        badge = "Guida • Consegne",
        slides = listOf(
            TutorialSlide(
                artIcon = WayStoneIcon.PACCO,
                title = "Checklist fermate & Widget rapido",
                description = "Durante \"Avvia giro\", il widget flottante mostra la fermata attiva con \"Precedente\" e \"Prossima\" per rimediare subito a un tocco errato. Un suono dedicato ti avvisa all'arrivo a destinazione.",
                highlightChips = listOf("Precedente / Prossima", "Suono all'arrivo", "Nel baule")
            ),
            TutorialSlide(
                artIcon = WayStoneIcon.VOCE,
                title = "Guida a mani libere con la voce",
                description = "Attiva il microfono sul widget o nella barra comandi: pronuncia \"Prossima fermata\", \"Consegna fatta\" o \"Baule\" mentre guidi senza distrazioni.",
                highlightChips = listOf("Prossima fermata", "Consegna fatta", "Consegnato")
            )
        )
    ),
    ROUTE_UNFOUND_FIX(
        id = "route_unfound_fix",
        badge = "Guida • Mappa",
        slides = listOf(
            TutorialSlide(
                artIcon = WayStoneIcon.FERMATA_PIN,
                title = "Indirizzi non trovati in cima",
                description = "Le fermate evidenziate in alto non sono state trovate automaticamente. Tocca \"Posiziona su mappa\" per piazzare il segnaposto manuale, poi ricalcola il giro con l'AI.",
                highlightChips = listOf("Pin manuale", "Ri-ottimizza AI")
            )
        )
    ),
    SCANNER_INTRO(
        id = "scanner_intro",
        badge = "Guida • Scansione",
        slides = listOf(
            TutorialSlide(
                artIcon = WayStoneIcon.SCANSIONE,
                title = "Scatto, Galleria multipla & Mappa live",
                description = "Scatta o scegli più foto dalla galleria, ritaglia ogni etichetta trascinando e ridimensionando il riquadro sugli angoli: i codici vengono salvati subito nei Codici di oggi e posizionati sulla mappa in tempo reale.",
                highlightChips = listOf("Galleria multipla", "Riquadro trascinabile", "Auto-salvataggio")
            )
        )
    ),
    SCANNER_EDITOR_TIPS(
        id = "scanner_editor_tips",
        badge = "Guida • Verifica",
        slides = listOf(
            TutorialSlide(
                artIcon = WayStoneIcon.CODE_BTN,
                title = "Dettagli puliti, CODE39 & Baule",
                description = "I caratteri ambigui del CODE39 (es. 0/O, 1/I) vengono evidenziati e i Dettagli filtrano pesi o codici di linea per mostrarti solo citofono e note utili. Ogni modifica resta salvata anche se cambi schermata.",
                highlightChips = listOf("Check CODE39", "Solo note utili", "Pacco nel baule")
            )
        )
    ),
    CODES_INTRO(
        id = "codes_intro",
        badge = "Guida • Codici",
        slides = listOf(
            TutorialSlide(
                artIcon = WayStoneIcon.CODICI,
                title = "Codici CODE39 divisi per giorno",
                description = "Trovi gli invii divisi tra Oggi e Giorni Precedenti. Usa la selezione multipla per aggiungerli in blocco a un giro o esporta il barcode PNG con nome e indirizzo.",
                highlightChips = listOf("Oggi / Precedenti", "Al giro", "Esporta PNG")
            )
        )
    ),
    ICY_ROADS_INTRO(
        id = "icy_roads_intro",
        badge = "Guida • Strade da evitare",
        slides = listOf(
            TutorialSlide(
                artIcon = WayStoneIcon.GHIACCIO,
                title = "Blacklist Strade bloccate/da evitare",
                description = "Aggiungi tratti bloccati o da evitare da Punto A a Punto B. L'AI li ricorda ad ogni preparazione del giro; puoi attivarli o disattivarli in qualsiasi momento.",
                highlightChips = listOf("Da A → B", "Ricordato dall'AI", "Switch rapido")
            )
        )
    ),
    HISTORY_INTRO(
        id = "history_intro",
        badge = "Guida • Storico",
        slides = listOf(
            TutorialSlide(
                artIcon = WayStoneIcon.STORICO,
                title = "Statistiche e archivio giri",
                description = "Tieni d'occhio totali di Giri, Fermate, Pacchi e Raccomandate e analizza l'andamento per Settimana, Mese o Anno. Puoi ripulire lo storico quando vuoi.",
                highlightChips = listOf("Settimana/Mese/Anno", "Archivio auto")
            )
        )
    ),
    PHONEBOOK_INTRO(
        id = "phonebook_intro",
        badge = "Guida • Rubrica",
        slides = listOf(
            TutorialSlide(
                artIcon = WayStoneIcon.RUBRICA,
                title = "Rubrica automatica & duplicati",
                description = "Quando una scansione contiene un numero di telefono puoi salvarlo qui con un tocco. Raggruppa per Nome o Indirizzo e usa \"Cerca Duplicati\" per unire i doppioni.",
                highlightChips = listOf("Chiama subito", "Per Nome/Indirizzo", "Unisci duplicati")
            )
        )
    ),
    DRAWER_INTRO(
        id = "drawer_intro",
        badge = "Guida • Menu",
        slides = listOf(
            TutorialSlide(
                artIcon = WayStoneIcon.TUTORIAL,
                title = "Apri con uno swipe & personalizza",
                description = "Scorri da qualsiasi punto dello schermo (non serve partire dal bordo!) per aprire il menu, scegli il lato Sinistra/Destra per usarlo con una mano, attiva Suoni, Offline o Tema Antracite.",
                highlightChips = listOf("Swipe ovunque", "Sinistra / Destra", "Tema Antracite")
            )
        )
    );
}

data class TutorialSlide(
    val artIcon: WayStoneIcon,
    val title: String,
    val description: String,
    val highlightChips: List<String> = emptyList()
)

fun UserPreferences.shouldShowTutorial(tutorial: AppTutorial): Boolean {
    return !tutorialsDisabledAll && tutorial.id !in seenTutorials
}

@Composable
fun FloatingContextualTutorialCard(
    tutorial: AppTutorial?,
    onDismissCurrent: (AppTutorial) -> Unit,
    onSkipAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = tutorial != null,
        enter = fadeIn() + slideInVertically { it / 2 },
        exit = fadeOut() + slideOutVertically { it / 2 },
        modifier = modifier
    ) {
        if (tutorial != null) {
            TutorialCardBody(
                tutorial = tutorial,
                onDismissCurrent = { onDismissCurrent(tutorial) },
                onSkipAll = onSkipAll
            )
        }
    }
}

@Composable
fun InlineDrawerTutorialCard(
    visible: Boolean,
    onDismissCurrent: () -> Unit,
    onSkipAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(visible = visible, modifier = modifier) {
        TutorialCardBody(
            tutorial = AppTutorial.DRAWER_INTRO,
            onDismissCurrent = onDismissCurrent,
            onSkipAll = onSkipAll
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TutorialCardBody(
    tutorial: AppTutorial,
    onDismissCurrent: () -> Unit,
    onSkipAll: () -> Unit
) {
    var slideIndex by remember(tutorial.id) { mutableIntStateOf(0) }
    val safeIndex = slideIndex.coerceIn(0, tutorial.slides.lastIndex)
    val slide = tutorial.slides[safeIndex]
    val hasNext = safeIndex < tutorial.slides.lastIndex

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)),
        shadowElevation = 10.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("tutorial_card_${tutorial.id}")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            // Top bar: Bespoke WayStone Icon Badge + Badge + Skip All + Close
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                    modifier = Modifier.size(42.dp)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(5.dp)) {
                        WayStoneArtIcon(
                            icon = slide.artIcon,
                            contentDescription = null,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tutorial.badge,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                    if (tutorial.slides.size > 1) {
                        Text(
                            text = "Passo ${safeIndex + 1} di ${tutorial.slides.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                TextButton(
                    onClick = onSkipAll,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.testTag("tutorial_skip_all_button")
                ) {
                    Text("Salta tutti", softWrap = false, maxLines = 1)
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable { onDismissCurrent() }
                        .testTag("tutorial_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Salta questo tutorial",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            // Title & concise copy
            Text(
                text = slide.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = slide.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Feature highlight pills
            if (slide.highlightChips.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    slide.highlightChips.forEach { chip ->
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
                        ) {
                            Text(
                                text = chip,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                                softWrap = false,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            // Progress dots + Spacious full-text actions
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (tutorial.slides.size > 1) {
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        tutorial.slides.indices.forEach { idx ->
                            Box(
                                modifier = Modifier
                                    .width(if (idx == safeIndex) 16.dp else 6.dp)
                                    .height(6.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (idx == safeIndex) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outline
                                    )
                            )
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                OutlinedButton(
                    onClick = onDismissCurrent,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("tutorial_skip_one_button")
                ) {
                    Text("Salta", softWrap = false, maxLines = 1)
                }
                Button(
                    onClick = {
                        if (hasNext) slideIndex += 1 else onDismissCurrent()
                    },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("tutorial_next_done_button")
                ) {
                    Text(
                        text = if (hasNext) "Avanti" else "Capito",
                        softWrap = false,
                        maxLines = 1,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

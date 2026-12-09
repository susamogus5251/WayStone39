package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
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
                title = "Giro pulito & Mappa in tempo reale",
                description = "Aggiungi o scansiona fermate direttamente dai due pulsanti in alto: i segnaposto appaiono subito sulla mappa. Tocca il chip \"Giri\" o l'icona opzioni per gestire più giri, archivio e configurazioni.",
                highlightChips = listOf("Pin in tempo reale", "Menu Giri compatto", "Notifica Mascotte")
            ),
            TutorialSlide(
                artIcon = WayStoneIcon.ONLINE,
                title = "Ottimizzazione stradale intelligente",
                description = "Tocca il banner di preparazione in alto per ordinare le consegne su strade reali evitando in automatico le tratte in blacklist (funziona anche senza login).",
                highlightChips = listOf("Strade reali", "Evita blocchi", "Stima ETA")
            )
        )
    ),
    ROUTE_CHECKLIST_VOICE(
        id = "route_checklist_voice",
        badge = "Guida • Consegne & Voce",
        slides = listOf(
            TutorialSlide(
                artIcon = WayStoneIcon.PACCO,
                title = "Widget Google Maps & Cambio Rapido",
                description = "Con \"Avvia con Maps\", il widget flottante resta sopra Google Maps con frecce ◀ / ▶, microfono integrato e uscita automatica dal vecchio percorso quando cambi tappa.",
                highlightChips = listOf("Frecce ◀ / ▶", "Mic nel widget", "Auto-uscita Maps")
            ),
            TutorialSlide(
                artIcon = WayStoneIcon.VOCE,
                title = "Comandi vocali & Tipo sempre modificabile",
                description = "Pronuncia \"Prossima fermata\", \"Indietro\" (o \"Fermata precedente\"), \"Consegna fatta\" o \"Baule\". Puoi cambiare Pacco/Raccomandata o aprire la foto allegata anche dopo aver aggiunto la fermata.",
                highlightChips = listOf("\"Indietro\"", "\"Consegna fatta\"", "Foto allegata (00:00)")
            )
        )
    ),
    ROUTE_UNFOUND_FIX(
        id = "route_unfound_fix",
        badge = "Guida • Indirizzi & Mappa",
        slides = listOf(
            TutorialSlide(
                artIcon = WayStoneIcon.FERMATA_PIN,
                title = "Ricerca in tempo reale & Pin manuale",
                description = "Mentre scrivi un indirizzo vedi subito i suggerimenti stradali (via + civico). Se non viene trovato automaticamente, tocca \"Posiziona su mappa\" per salvare il pin nell'archivio locale.",
                highlightChips = listOf("Suggerimenti live", "Pin su mappa", "Archivio appreso")
            )
        )
    ),
    SCANNER_INTRO(
        id = "scanner_intro",
        badge = "Guida • Scansione",
        slides = listOf(
            TutorialSlide(
                artIcon = WayStoneIcon.SCANSIONE,
                title = "Fotocamera, Galleria & Foto Allegata",
                description = "Scatta o carica fino a 200 foto dalla galleria con ritaglio sugli angoli, oppure apri \"Manuale\". Ogni foto resta allegata al pacco fino all'archiviazione notturna (00:00) per poterla rivedere in ogni momento.",
                highlightChips = listOf("Galleria 200", "OCR / AI Gemini", "Foto fino a 00:00")
            )
        )
    ),
    SCANNER_EDITOR_TIPS(
        id = "scanner_editor_tips",
        badge = "Guida • Verifica Etichetta",
        slides = listOf(
            TutorialSlide(
                artIcon = WayStoneIcon.CODE_BTN,
                title = "Destinatario esatto, CODE39 & Mappa live",
                description = "Il lettore isola via e civico del destinatario ignorando mittenti e pesi. Verifica i caratteri ambigui CODE39, usa i suggerimenti indirizzo in tempo reale o piazza il pin su mappa; i dati extra sono nel pannello compatto.",
                highlightChips = listOf("Solo destinatario", "Check CODE39", "Ricerca live + Pin")
            )
        )
    ),
    CODES_INTRO(
        id = "codes_intro",
        badge = "Guida • Codici",
        slides = listOf(
            TutorialSlide(
                artIcon = WayStoneIcon.CODICI,
                title = "Filtri rapidi, Foto & Selezione multipla",
                description = "Filtra al volo tra Tutti, Oggi, Pacchi o Raccomandate. Tocca \"Seleziona\" per azioni in blocco, cambia Pacco/Raccomandata con un tocco o apri la miniatura foto per correggere i dati.",
                highlightChips = listOf("Filtri rapidi", "Seleziona in blocco", "Foto & PNG")
            )
        )
    ),
    ICY_ROADS_INTRO(
        id = "icy_roads_intro",
        badge = "Guida • Strade da evitare",
        slides = listOf(
            TutorialSlide(
                artIcon = WayStoneIcon.GHIACCIO,
                title = "Blacklist compatta A → B",
                description = "Premi \"Nuovo\" in alto per aggiungere tratte bloccate o ghiacciate da Punto A a Punto B. Ogni tratto attivo viene aggirato in automatico dal calcolo stradale.",
                highlightChips = listOf("Da A → B", "Aggirati su strada", "Switch rapido")
            )
        )
    ),
    HISTORY_INTRO(
        id = "history_intro",
        badge = "Guida • Storico",
        slides = listOf(
            TutorialSlide(
                artIcon = WayStoneIcon.STORICO,
                title = "Statistiche & Archiviazione 00:00",
                description = "Monitora i totali di Giri, Fermate, Pacchi e Raccomandate per Settimana, Mese o Anno. A mezzanotte (00:00) i giri conclusi vengono archiviati qui eliminando automaticamente le vecchie foto.",
                highlightChips = listOf("Settimana/Mese/Anno", "Pulizia foto 00:00")
            )
        )
    ),
    PHONEBOOK_INTRO(
        id = "phonebook_intro",
        badge = "Guida • Rubrica",
        slides = listOf(
            TutorialSlide(
                artIcon = WayStoneIcon.RUBRICA,
                title = "Rubrica intelligente & Duplicati",
                description = "Salva con un tocco i numeri trovati sulle etichette, raggruppa per Nome o Indirizzo e usa il tasto compatto \"Duplicati\" accanto alla ricerca per unire i contatti doppi.",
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
                title = "Menu ordinato a sezioni & Preferenze",
                description = "Scorri da qualsiasi punto dello schermo per aprire il menu, ora organizzato in sezioni chiare con \"Preferenze & Aspetto\" e \"Account Google & AI\" richiudibili, più aggiornamenti rapidi da GitHub.",
                highlightChips = listOf("Swipe ovunque", "Menu Sinistra/Destra", "Aggiornamenti GitHub")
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
    val hasPrev = safeIndex > 0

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
            // Top bar: Bespoke WayStone Icon Badge + Badge + Skip All + Accessible 48dp Close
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
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("tutorial_skip_all_button")
                ) {
                    Text("Salta tutti", softWrap = false, maxLines = 1)
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable { onDismissCurrent() }
                        .testTag("tutorial_close_button")
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Salta questo tutorial",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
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

            // Animated progress dots + Back / Skip / Next actions
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (tutorial.slides.size > 1) {
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        tutorial.slides.indices.forEach { idx ->
                            val dotWidth by animateDpAsState(
                                targetValue = if (idx == safeIndex) 18.dp else 6.dp,
                                label = "tutorialDotWidth"
                            )
                            Box(
                                modifier = Modifier
                                    .width(dotWidth)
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
                if (hasPrev) {
                    TextButton(
                        onClick = { slideIndex -= 1 },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Indietro", softWrap = false, maxLines = 1)
                    }
                } else {
                    OutlinedButton(
                        onClick = onDismissCurrent,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("tutorial_skip_one_button")
                    ) {
                        Text("Salta", softWrap = false, maxLines = 1)
                    }
                }
                Button(
                    onClick = {
                        if (hasNext) slideIndex += 1 else onDismissCurrent()
                    },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("tutorial_next_done_button")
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

package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.UserPreferences

/**
 * Contextual tutorials rewritten from scratch for the current WayStone39 UI.
 * Every step describes only controls, button labels, switches, and gestures
 * that actually exist on screen and can be tapped by the user.
 */
enum class AppTutorial(
    val id: String,
    val badge: String,
    val slides: List<TutorialSlide>
) {
    ROUTE_OVERVIEW(
        id = "v2_route_overview",
        badge = "Guida • Giro",
        slides = listOf(
            TutorialSlide(
                artIcon = WayStoneIcon.GIRO,
                title = "Mappa, nuove fermate e ottimizzazione",
                description = "Sulla mappa puoi pizzicare con due dita o premere \"+\" e \"-\" per lo zoom, e toccare l'icona GPS in alto a destra per centrarla su di te. Tocca \"Nuova fermata\" per scrivere un indirizzo a mano o \"Scansiona\" per acquisire etichette, poi premi il riquadro \"Ottimizza su strade più veloci e brevi (aggira strade bloccate).\" per ordinare il percorso.",
                highlightChips = listOf("Nuova fermata", "Scansiona", "Ottimizza")
            ),
            TutorialSlide(
                artIcon = WayStoneIcon.LIST,
                title = "Gestione giri e configurazione",
                description = "Tocca \"Giri (...)\" per aprire la lista dei giri attivi, cambiare giro, creare un \"Nuovo giro\" o premere \"Archivia\". Tocca l'icona di regolazione accanto a \"Giri (...)\" per modificare \"Nome del giro\", \"Partenza\" (anche con l'icona GPS), \"Arrivo / Deposito finale\", \"Durata media fermata\" (-/+), \"Archiviazione automatica\" (+1h e interruttore) e \"Archivio coordinate salvate\", poi premi \"Salva configurazione giro\".",
                highlightChips = listOf("Giri", "Nuovo giro", "Salva configurazione giro")
            )
        )
    ),
    ROUTE_CHECKLIST_VOICE(
        id = "v2_route_checklist_voice",
        badge = "Guida • Consegna & Maps",
        slides = listOf(
            TutorialSlide(
                artIcon = WayStoneIcon.AVVIA,
                title = "Avviare il giro, ricalcolare e riattivare",
                description = "Scegli tra \"Solo lista\" e \"Google Maps\", poi premi \"Avvia giro\" (o \"Avvia con Maps\") e usa \"Termina giro\" per fermarti. Durante il giro puoi spostarti con le frecce ◀ e ▶, toccare \"Consegna fatta\" o spuntare la casella di ogni scheda, premere \"Ricalcola da qui\" per riordinare le fermate dalla tua posizione o \"Riattiva (...)\" / \"Riattiva fermata\" per ripristinare una consegna completata. Su ciascuna fermata trovi i tasti \"Pacco\" / \"Raccomandata\", \"Nel baule\", \"Maps\" / \"Naviga Maps\", la matita, la scintilla AI, la bandierina, la puntina e il cestino.",
                highlightChips = listOf("Avvia giro", "Consegna fatta", "Ricalcola da qui", "Pacco / Raccomandata")
            ),
            TutorialSlide(
                artIcon = WayStoneIcon.VOCE,
                title = "Opzioni Google Maps e Voce guida",
                description = "Con \"Google Maps\" selezionato puoi espandere \"Opzioni Google Maps\" per attivare l'interruttore \"Mini-finestra PiP su Google Maps\", premere \"Mostra mini-finestra PiP ora\" mentre navighi oppure \"Apri giro multi-tappa su Google Maps\". Con \"Voce guida\" comandi il giro a voce dicendo \"Consegna fatta\", \"Avanti\", \"Indietro\", \"Fermata precedente\" o \"Baule\".",
                highlightChips = listOf("Opzioni Google Maps", "Mini-finestra PiP", "Voce guida", "Frecce ◀ / ▶")
            )
        )
    ),
    ROUTE_UNFOUND_FIX(
        id = "v2_route_unfound_fix",
        badge = "Guida • Indirizzi da posizionare",
        slides = listOf(
            TutorialSlide(
                artIcon = WayStoneIcon.FERMATA_PIN,
                title = "Posizionare sulla mappa e flaggare per l'AI",
                description = "Le fermate non localizzate vengono messe in cima con bordo rosso. Tocca \"Posiziona su mappa\" (o la scheda rossa), cerca l'indirizzo o tocca la mappa e premi \"OK, Conferma\" (salva anche in \"Archivio coordinate\"). Su qualsiasi fermata puoi anche premere l'icona bandierina per segnarla \"DA RICONTROLLARE AI\" (oppure \"Flagga non trovati\") e lanciare \"Ricontrolla (...) con AI\" o \"Azzera flag\" dal riquadro in alto.",
                highlightChips = listOf("Posiziona su mappa", "OK, Conferma", "Flagga & Ricontrolla AI")
            )
        )
    ),
    SCANNER_INTRO(
        id = "v2_scanner_intro",
        badge = "Guida • Scansione",
        slides = listOf(
            TutorialSlide(
                artIcon = WayStoneIcon.CAMERA,
                title = "Fotocamera, Galleria fino a 200 foto e Manuale",
                description = "Tocca \"Scatta foto\" per aprire la fotocamera con il pulsante torcia in alto a destra, \"Scatta (+1)\" per più etichette di fila e \"Analizza (...)\" per elaborarle (con una sola foto compare anche \"Ritaglia foto scattata\"). Tocca \"Galleria (200)\" per scegliere fino a 200 immagini, spostare o ridimensionare il quadrato dai bordi e premere \"Analizza tutte (...)\" o \"Analizza Ritaglio\". In alto trovi anche \"Codici\" per aprire subito i codici salvati e \"Manuale\" per inserire i dati a mano.",
                highlightChips = listOf("Scatta foto", "Galleria (200)", "Codici", "Manuale")
            ),
            TutorialSlide(
                artIcon = WayStoneIcon.ONLINE,
                title = "Scegliere tra OCR Locale e AI Gemini",
                description = "Usa i due pulsanti centrali per scegliere \"OCR Locale\" (funziona sempre senza login e offline) oppure \"AI Gemini\" (se non hai effettuato l'accesso si apre la finestra per \"Accedi con Google\" e per salvare la chiave). Dopo la scansione puoi sempre eseguire un 2° tentativo AI dalla scheda nei Codici, dal Giro o nell'editor.",
                highlightChips = listOf("OCR Locale", "AI Gemini", "Codici")
            )
        )
    ),
    SCANNER_EDITOR_TIPS(
        id = "v2_scanner_editor_tips",
        badge = "Guida • Editor CODE39",
        slides = listOf(
            TutorialSlide(
                artIcon = WayStoneIcon.CODE_BTN,
                title = "Verificare i campi, la foto e il 2° tentativo AI",
                description = "Controlla \"Codice CODE39 (13 caratteri)\" e verifica \"Indirizzo destinatario\" premendo \"Usa\" o \"Imposta manualmente su mappa\". Se l'indirizzo manca o è incompleto puoi premere \"2° tentativo AI\" direttamente nell'editor, oppure toccare \"Foto originale allegata\" per ingrandire con pizzico o -/+ e usare \"Ricontrolla con AI (2° tentativo)\" o \"Salva correzioni\". Poi imposta \"Pacco\"/\"Racc.\", \"Nel baule\", \"Salva PNG\" e \"Salva Codice CODE39\" (o \"Conferma e aggiungi al giro\").",
                highlightChips = listOf("Foto originale allegata", "2° tentativo AI", "Salva PNG", "Salva Codice CODE39")
            )
        )
    ),
    CODES_INTRO(
        id = "v2_codes_intro",
        badge = "Guida • Codici",
        slides = listOf(
            TutorialSlide(
                artIcon = WayStoneIcon.CODICI,
                title = "Cercare, modificare e selezionare più codici",
                description = "Usa \"Cerca codice, nome, indirizzo...\" e i filtri \"Tutti\", \"Oggi\", \"Pacchi\" e \"Racc.\", oppure premi \"Nuovo\" per scansionare subito. Su ogni scheda puoi cambiare \"Pacco\" / \"Racc.\" e \"Baule\", toccare la miniatura della foto per ingrandirla e correggerla, premere la matita per modificare o l'icona di scaricamento per esportare il PNG. Tocca \"Seleziona\" per scegliere più schede (anche con \"Tutti (...)\") e usare \"Al giro (...)\" o \"Elimina (...)\".",
                highlightChips = listOf("Nuovo", "Tutti / Oggi / Pacchi / Racc.", "Seleziona")
            )
        )
    ),
    ICY_ROADS_INTRO(
        id = "v2_icy_roads_intro",
        badge = "Guida • Strade da evitare",
        slides = listOf(
            TutorialSlide(
                artIcon = WayStoneIcon.GHIACCIO,
                title = "Segnalare tratti chiusi o ghiacciati",
                description = "Premi \"Nuovo\" in alto a destra (o \"Chiudi\" per ripiegare il modulo), compila \"Da Punto A\", \"A Punto B\" ed eventuali \"Note\", poi tocca \"Aggiungi a Blacklist\". Nella lista sotto puoi usare l'interruttore di ogni tratto per attivarlo o sospenderlo temporaneamente nei ricalcoli del giro, oppure il cestino per eliminarlo.",
                highlightChips = listOf("Nuovo", "Aggiungi a Blacklist", "Interruttore attivo")
            )
        )
    ),
    HISTORY_INTRO(
        id = "v2_history_intro",
        badge = "Guida • Storico",
        slides = listOf(
            TutorialSlide(
                artIcon = WayStoneIcon.STORICO,
                title = "Totali consegnati, grafico e pulizia",
                description = "I quattro riquadri in alto mostrano i totali archiviati per \"GIRI\", \"FERMATE\", \"PACCHI\" e \"RACCOMANDATE\". Sotto puoi premere \"Settimana\", \"Mese\" o \"Anno\" per cambiare l'intervallo del grafico \"Consegne\" e leggere l'elenco dei giri conclusi. Se vuoi azzerare tutto premi \"Ripulisci\" e conferma.",
                highlightChips = listOf("Settimana / Mese / Anno", "Consegne", "Ripulisci")
            )
        )
    ),
    PHONEBOOK_INTRO(
        id = "v2_phonebook_intro",
        badge = "Guida • Rubrica",
        slides = listOf(
            TutorialSlide(
                artIcon = WayStoneIcon.RUBRICA,
                title = "Contatti, chiamata rapida e duplicati",
                description = "Premi \"Nuovo\" per aggiungere un contatto oppure salva automaticamente i numeri trovati nelle etichette. Cerca da \"Cerca nome, via o numero...\", raggruppa con \"Tutti\", \"Per nome\" o \"Per indirizzo\" e tocca il pulsante con il numero di telefono per avviare la chiamata o l'indirizzo per aprirlo su Maps. Con \"Duplicati\" puoi trovare i contatti doppi e unirli con \"Unisci Contatti\", mentre matita e cestino modificano o eliminano la scheda.",
                highlightChips = listOf("Nuovo", "Duplicati", "Chiama / Apri Maps")
            )
        )
    ),
    DRAWER_INTRO(
        id = "v2_drawer_intro",
        badge = "Guida • Menu",
        slides = listOf(
            TutorialSlide(
                artIcon = WayStoneIcon.TUTORIAL,
                title = "Menu laterale, barra superiore e strumenti",
                description = "Apri questo menu dall'icona in alto (o scorrendo dal bordo). In alto nella barra trovi la mascotte per attivare o disattivare la notifica persistente, il tasto \"Online\" / \"Offline\" e l'icona del tema chiaro/scuro. Qui dentro puoi aprire le 6 sezioni, espandere \"Preferenze & Aspetto\" (incluso \"Sinistra\" / \"Destra\" per il menu e \"Suoni tasti\"), gestire \"Account Google & AI\", aprire \"Archivio coordinate\", premere \"Verifica\" o la riga \"Aggiornamenti\" per gli aggiornamenti GitHub, oppure usare \"Tutorial\" e \"Crediti\".",
                highlightChips = listOf("Preferenze & Aspetto", "Account Google & AI", "Aggiornamenti & Tutorial")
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

    val borderBrush = Brush.linearGradient(
        colors = listOf(
            MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.70f)
        )
    )

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.5.dp, borderBrush),
        tonalElevation = 4.dp,
        shadowElevation = 10.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("tutorial_card_${tutorial.id}")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            // Top bar: Icon Badge + Section Badge + Skip All + 48dp Close button
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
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

            // Scrollable body guarantees readability at any font scale without pushing buttons off-screen
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp)
                    .verticalScroll(rememberScrollState())
            ) {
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
            }

            // Progress dots + Back / Skip / Next actions (pinned at bottom with 48dp touch targets)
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
                                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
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
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("tutorial_back_button")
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

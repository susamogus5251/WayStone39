package com.example

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.data.local.UserPreferences
import com.example.ui.NavSection
import com.example.ui.components.AppTutorial
import com.example.ui.components.FloatingContextualTutorialCard
import com.example.ui.components.WayStoneDrawerContent
import com.example.ui.components.shouldShowTutorial
import com.example.update.UpdateCheckState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TutorialSystemTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun allTutorials_haveUniqueVersionedIdsAndNonEmptySlides() {
        val entries = AppTutorial.entries
        assertEquals(10, entries.size)
        val ids = entries.map { it.id }
        assertEquals(ids.size, ids.toSet().size)

        entries.forEach { tutorial ->
            assertTrue("Expected v2_ prefix for ${tutorial.name}", tutorial.id.startsWith("v2_"))
            assertTrue("Expected badge for ${tutorial.name}", tutorial.badge.isNotBlank())
            assertTrue("Expected slides for ${tutorial.name}", tutorial.slides.isNotEmpty())
            tutorial.slides.forEach { slide ->
                assertTrue(slide.title.isNotBlank())
                assertTrue(slide.description.isNotBlank())
                assertTrue(slide.highlightChips.isNotEmpty())
            }
        }
    }

    @Test
    fun allTutorials_excludeOldInaccurateLabelsAndMentionRealControls() {
        val obsoletePhrases = listOf(
            "Notifica Mascotte",
            "Check CODE39",
            "Ricerca live + Pin",
            "Auto-uscita Maps",
            "Conferma automatica uscita su Maps",
            "2° tentativo auto con AI",
            "Archivio appreso",
            "Swipe ovunque"
        )
        AppTutorial.entries.forEach { tutorial ->
            val combined = buildString {
                append(tutorial.badge)
                tutorial.slides.forEach { slide ->
                    append('\n').append(slide.title)
                    append('\n').append(slide.description)
                    append('\n').append(slide.highlightChips.joinToString(" "))
                }
            }
            obsoletePhrases.forEach { old ->
                assertFalse(
                    "Obsolete phrase '$old' found in ${tutorial.name}",
                    combined.contains(old)
                )
            }
        }

        fun textFor(tutorial: AppTutorial): String = tutorial.slides.joinToString("\n") {
            "${it.title}\n${it.description}\n${it.highlightChips.joinToString(" ")}"
        }

        assertTrue(textFor(AppTutorial.ROUTE_OVERVIEW).contains("Nuova fermata"))
        assertTrue(textFor(AppTutorial.ROUTE_OVERVIEW).contains("Scansiona"))
        assertTrue(textFor(AppTutorial.ROUTE_OVERVIEW).contains("Salva configurazione giro"))

        assertTrue(textFor(AppTutorial.ROUTE_CHECKLIST_VOICE).contains("Solo lista"))
        assertTrue(textFor(AppTutorial.ROUTE_CHECKLIST_VOICE).contains("Opzioni Google Maps"))
        assertTrue(textFor(AppTutorial.ROUTE_CHECKLIST_VOICE).contains("Mini-finestra PiP"))
        assertTrue(textFor(AppTutorial.ROUTE_CHECKLIST_VOICE).contains("Ricalcola da qui"))
        assertTrue(textFor(AppTutorial.ROUTE_CHECKLIST_VOICE).contains("Voce guida"))
        assertTrue(textFor(AppTutorial.ROUTE_CHECKLIST_VOICE).contains("Consegna fatta"))

        assertTrue(textFor(AppTutorial.ROUTE_UNFOUND_FIX).contains("Posiziona su mappa"))
        assertTrue(textFor(AppTutorial.ROUTE_UNFOUND_FIX).contains("OK, Conferma"))
        assertTrue(textFor(AppTutorial.ROUTE_UNFOUND_FIX).contains("Archivio coordinate"))
        assertTrue(textFor(AppTutorial.ROUTE_UNFOUND_FIX).contains("bandierina"))
        assertTrue(textFor(AppTutorial.ROUTE_UNFOUND_FIX).contains("Flagga non trovati"))
        assertTrue(textFor(AppTutorial.ROUTE_UNFOUND_FIX).contains("Ricontrolla"))

        assertTrue(textFor(AppTutorial.SCANNER_INTRO).contains("Scatta foto"))
        assertTrue(textFor(AppTutorial.SCANNER_INTRO).contains("Galleria (200)"))
        assertTrue(textFor(AppTutorial.SCANNER_INTRO).contains("Manuale"))
        assertTrue(textFor(AppTutorial.SCANNER_INTRO).contains("OCR Locale"))
        assertTrue(textFor(AppTutorial.SCANNER_INTRO).contains("AI Gemini"))
        assertTrue(textFor(AppTutorial.SCANNER_INTRO).contains("Codici"))

        assertTrue(textFor(AppTutorial.SCANNER_EDITOR_TIPS).contains("Foto originale allegata"))
        assertTrue(textFor(AppTutorial.SCANNER_EDITOR_TIPS).contains("2° tentativo AI"))
        assertTrue(textFor(AppTutorial.SCANNER_EDITOR_TIPS).contains("Ricontrolla con AI (2° tentativo)"))
        assertTrue(textFor(AppTutorial.SCANNER_EDITOR_TIPS).contains("Salva PNG"))
        assertTrue(textFor(AppTutorial.SCANNER_EDITOR_TIPS).contains("Salva Codice CODE39"))

        assertTrue(textFor(AppTutorial.CODES_INTRO).contains("Nuovo"))
        assertTrue(textFor(AppTutorial.CODES_INTRO).contains("Seleziona"))
        assertTrue(textFor(AppTutorial.CODES_INTRO).contains("Al giro"))

        assertTrue(textFor(AppTutorial.ICY_ROADS_INTRO).contains("Aggiungi a Blacklist"))
        assertTrue(textFor(AppTutorial.HISTORY_INTRO).contains("Settimana"))
        assertTrue(textFor(AppTutorial.HISTORY_INTRO).contains("Ripulisci"))

        assertTrue(textFor(AppTutorial.PHONEBOOK_INTRO).contains("Duplicati"))
        assertTrue(textFor(AppTutorial.PHONEBOOK_INTRO).contains("Unisci Contatti"))

        assertTrue(textFor(AppTutorial.DRAWER_INTRO).contains("Preferenze & Aspetto"))
        assertTrue(textFor(AppTutorial.DRAWER_INTRO).contains("Account Google & AI"))
        assertTrue(textFor(AppTutorial.DRAWER_INTRO).contains("Aggiornamenti"))
        assertTrue(textFor(AppTutorial.DRAWER_INTRO).contains("Tutorial"))
        assertTrue(textFor(AppTutorial.DRAWER_INTRO).contains("Crediti"))
    }

    @Test
    fun shouldShowTutorial_upgradesLegacyIdsAndHonorsSeenOrDisabled() {
        val legacyPrefs = UserPreferences(
            tutorialsDisabledAll = false,
            seenTutorials = setOf("route_overview", "drawer_intro")
        )
        // Old v1 IDs must not suppress the rewritten v2 tutorials
        assertTrue(legacyPrefs.shouldShowTutorial(AppTutorial.ROUTE_OVERVIEW))
        assertTrue(legacyPrefs.shouldShowTutorial(AppTutorial.DRAWER_INTRO))

        val seenV2 = UserPreferences(
            tutorialsDisabledAll = false,
            seenTutorials = setOf(AppTutorial.ROUTE_OVERVIEW.id)
        )
        assertFalse(seenV2.shouldShowTutorial(AppTutorial.ROUTE_OVERVIEW))
        assertTrue(seenV2.shouldShowTutorial(AppTutorial.SCANNER_INTRO))

        val disabledAll = UserPreferences(tutorialsDisabledAll = true)
        AppTutorial.entries.forEach { tutorial ->
            assertFalse(disabledAll.shouldShowTutorial(tutorial))
        }
    }

    @Test
    fun floatingContextualTutorialCard_navigatesSlidesBackAndDismisses() {
        var dismissed: AppTutorial? = null
        var skippedAllCount = 0

        composeRule.setContent {
            MaterialTheme {
                FloatingContextualTutorialCard(
                    tutorial = AppTutorial.ROUTE_OVERVIEW,
                    onDismissCurrent = { dismissed = it },
                    onSkipAll = { skippedAllCount++ }
                )
            }
        }

        composeRule.onNodeWithTag("tutorial_card_${AppTutorial.ROUTE_OVERVIEW.id}").assertIsDisplayed()
        composeRule.onNodeWithText("Passo 1 di 2").assertIsDisplayed()
        composeRule.onNodeWithTag("tutorial_skip_one_button").assertIsDisplayed()
        composeRule.onNodeWithText("Avanti").assertIsDisplayed()

        composeRule.onNodeWithTag("tutorial_next_done_button").performClick()
        composeRule.onNodeWithText("Passo 2 di 2").assertIsDisplayed()
        composeRule.onNodeWithTag("tutorial_back_button").assertIsDisplayed()
        composeRule.onNodeWithText("Capito").assertIsDisplayed()

        // Go back to slide 1
        composeRule.onNodeWithTag("tutorial_back_button").performClick()
        composeRule.onNodeWithText("Passo 1 di 2").assertIsDisplayed()

        // Advance to slide 2 and finish
        composeRule.onNodeWithTag("tutorial_next_done_button").performClick()
        composeRule.onNodeWithTag("tutorial_next_done_button").performClick()
        assertEquals(AppTutorial.ROUTE_OVERVIEW, dismissed)

        composeRule.onNodeWithTag("tutorial_skip_all_button").performClick()
        assertEquals(1, skippedAllCount)
    }

    @Test
    fun drawer_displaysInlineTutorialAndResetButtonTriggersRestart() {
        var resetClicks = 0
        var dismissDrawerClicks = 0

        composeRule.setContent {
            MaterialTheme {
                WayStoneDrawerContent(
                    selectedSection = NavSection.ROUTE,
                    prefs = UserPreferences(tutorialsDisabledAll = false, seenTutorials = emptySet()),
                    isUserSignedIn = false,
                    userEmail = "",
                    userDisplayName = "",
                    hasPersonalApiKey = false,
                    updateCheckState = UpdateCheckState.Idle,
                    onSelectSection = {},
                    onCloseDrawer = {},
                    onToggleDarkMode = {},
                    onToggleOnline = {},
                    onToggleSoundEffects = {},
                    onSetDrawerSide = {},
                    onSignInGoogle = {},
                    onOpenPersonalApiKeyDialog = {},
                    onSignOutGoogle = {},
                    onOpenLearnedArchive = {},
                    onOpenUpdateDialog = {},
                    onCheckUpdatesNow = {},
                    onDismissDrawerTutorial = { dismissDrawerClicks++ },
                    onSkipAllTutorials = {},
                    onResetTutorials = { resetClicks++ },
                    onOpenCreditsDisclaimer = {}
                )
            }
        }

        composeRule.onNodeWithTag("tutorial_card_${AppTutorial.DRAWER_INTRO.id}").assertIsDisplayed()
        composeRule.onNodeWithTag("tutorial_next_done_button").performClick()
        assertEquals(1, dismissDrawerClicks)

        composeRule.onNodeWithTag("reset_tutorials_button").performScrollTo().performClick()
        assertEquals(1, resetClicks)
    }
}

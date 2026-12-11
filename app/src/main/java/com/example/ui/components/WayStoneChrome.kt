package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.layout.widthIn
import com.example.BuildConfig
import com.example.R
import com.example.auth.isFirebaseGoogleSignInConfigured
import com.example.crash.CrashReport
import com.example.data.local.UserPreferences
import com.example.ui.NavSection
import com.example.update.GitHubUpdateManager
import com.example.update.UpdateCheckState
import com.example.update.UpdateInstallState
import com.example.util.DeviceHelpers
import com.example.util.LocalWayStoneSound
import com.example.util.WayStoneSfx
import com.example.util.playSfx
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun WayStoneTopBar(
    prefs: UserPreferences,
    onOpenDrawer: () -> Unit,
    onToggleOnline: () -> Unit,
    onToggleDarkMode: () -> Unit,
    onTogglePersistentNotification: () -> Unit
) {
    val sfx = LocalWayStoneSound.current
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp
    ) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                if (!prefs.drawerOnRight) {
                    TopSquareIconButton(
                        icon = Icons.Filled.Menu,
                        contentDescription = stringResource(R.string.open_menu_cd),
                        onClick = {
                            sfx.playSfx(WayStoneSfx.MENU_OPEN)
                            onOpenDrawer()
                        },
                        modifier = Modifier.testTag("side_menu_button")
                    )
                    Spacer(Modifier.width(8.dp))
                }

                // Dedicated mascot-shaped toggle button for persistent shade notification (unboxed silhouette)
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable {
                            sfx.playSfx(
                                if (prefs.persistentNotificationEnabled) WayStoneSfx.SWITCH_FLIP
                                else WayStoneSfx.DELIVERY_DING
                            )
                            onTogglePersistentNotification()
                        }
                        .testTag("mascot_notification_toggle")
                ) {
                    Image(
                        painter = painterResource(R.drawable.waystone_mascot_credits),
                        contentDescription = stringResource(
                            if (prefs.persistentNotificationEnabled) R.string.notif_toggle_on_cd
                            else R.string.notif_toggle_off_cd
                        ),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .size(40.dp)
                            .alpha(if (prefs.persistentNotificationEnabled) 1f else 0.42f)
                    )
                    if (prefs.persistentNotificationEnabled) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 3.dp, bottom = 3.dp)
                                .size(11.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                                .border(1.5.dp, MaterialTheme.colorScheme.surface, CircleShape)
                        )
                    } else {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 1.dp, bottom = 1.dp)
                                .size(16.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                        ) {
                            Icon(
                                imageVector = AppIcons.NotificationsOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(10.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.width(6.dp))

                Text(
                    text = "WayStone39",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                // Cohesive Online / Offline toggle pill using WayStoneOnline artwork
                Surface(
                    color = if (prefs.isOnlineMode) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(
                        1.dp,
                        if (prefs.isOnlineMode) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                        else MaterialTheme.colorScheme.outline
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            sfx.playSfx(WayStoneSfx.SWITCH_FLIP)
                            onToggleOnline()
                        }
                        .testTag("toggle_online_pill")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        if (prefs.isOnlineMode) {
                            WayStoneArtIcon(
                                icon = WayStoneIcon.ONLINE,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                        } else {
                            Icon(
                                imageVector = AppIcons.CloudOff,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (prefs.isOnlineMode) "Online" else "Offline",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            softWrap = false,
                            maxLines = 1,
                            color = if (prefs.isOnlineMode) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }

                Spacer(Modifier.width(6.dp))

                TopSquareIconButton(
                    icon = if (prefs.isDarkMode) AppIcons.LightMode else AppIcons.DarkMode,
                    contentDescription = "Cambia tema chiaro/scuro",
                    onClick = {
                        sfx.playSfx(WayStoneSfx.SWITCH_FLIP)
                        onToggleDarkMode()
                    },
                    modifier = Modifier.testTag("toggle_dark_mode_button")
                )

                if (prefs.drawerOnRight) {
                    Spacer(Modifier.width(6.dp))
                    TopSquareIconButton(
                        icon = Icons.Filled.Menu,
                        contentDescription = stringResource(R.string.open_menu_cd),
                        onClick = {
                            sfx.playSfx(WayStoneSfx.MENU_OPEN)
                            onOpenDrawer()
                        },
                        modifier = Modifier.testTag("side_menu_button")
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.65f))
        }
    }
}

@Composable
private fun TopSquareIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = modifier
            .size(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

private data class DrawerNavItem(
    val section: NavSection,
    val title: String,
    val subtitle: String,
    val artIcon: WayStoneIcon
)

@Composable
fun WayStoneDrawerContent(
    selectedSection: NavSection,
    prefs: UserPreferences,
    isUserSignedIn: Boolean,
    userEmail: String,
    userDisplayName: String,
    hasPersonalApiKey: Boolean,
    updateCheckState: UpdateCheckState,
    learnedCoordinatesCount: Int = 0,
    onSelectSection: (NavSection) -> Unit,
    onCloseDrawer: () -> Unit,
    onToggleDarkMode: () -> Unit,
    onToggleOnline: () -> Unit,
    onToggleSoundEffects: () -> Unit,
    onToggleFloatingOverlay: () -> Unit = {},
    onSetDrawerSide: (Boolean) -> Unit,
    onSignInGoogle: () -> Unit,
    onOpenPersonalApiKeyDialog: () -> Unit,
    onSignOutGoogle: () -> Unit,
    onOpenLearnedArchive: () -> Unit,
    onOpenUpdateDialog: () -> Unit,
    onCheckUpdatesNow: () -> Unit,
    onDismissDrawerTutorial: () -> Unit,
    onSkipAllTutorials: () -> Unit,
    onResetTutorials: () -> Unit,
    onOpenCreditsDisclaimer: () -> Unit
) {
    val sfx = LocalWayStoneSound.current
    val primaryNavItems = listOf(
        DrawerNavItem(NavSection.ROUTE, stringResource(R.string.nav_route), "Fermate, percorso e consegne", WayStoneIcon.GIRO),
        DrawerNavItem(NavSection.SCANNER, stringResource(R.string.nav_scanner), "Etichette e indirizzi", WayStoneIcon.SCANSIONE),
        DrawerNavItem(NavSection.CODES, stringResource(R.string.nav_codes), "Barcode CODE39 salvati", WayStoneIcon.CODICI)
    )
    val toolNavItems = listOf(
        DrawerNavItem(NavSection.ICY_ROADS, stringResource(R.string.nav_icy_roads), "Tratti chiusi o da evitare (A → B)", WayStoneIcon.GHIACCIO),
        DrawerNavItem(NavSection.HISTORY, stringResource(R.string.nav_history), "Giri conclusi e statistiche", WayStoneIcon.STORICO),
        DrawerNavItem(NavSection.PHONEBOOK, stringResource(R.string.nav_phonebook), "Contatti dei destinatari", WayStoneIcon.RUBRICA)
    )

    var prefsExpanded by remember { mutableStateOf(false) }
    var accountExpanded by remember { mutableStateOf(false) }

    ModalDrawerSheet(
        drawerContainerColor = MaterialTheme.colorScheme.surface,
        windowInsets = WindowInsets(0, 0, 0, 0),
        modifier = Modifier.width(322.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 36.dp)
        ) {
            // Drawer Header with WayStone Mascot + Title + Version pill + Accessible 48dp Close
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Image(
                    painter = painterResource(R.drawable.waystone_mascot),
                    contentDescription = null,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "WayStone39",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable {
                            sfx.playSfx(WayStoneSfx.MENU_CLOSE)
                            onCloseDrawer()
                        }
                        .testTag("close_drawer_button")
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(34.dp)
                            .border(1.5.dp, MaterialTheme.colorScheme.primary, CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Chiudi menu",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            InlineDrawerTutorialCard(
                visible = prefs.shouldShowTutorial(AppTutorial.DRAWER_INTRO),
                onDismissCurrent = onDismissDrawerTutorial,
                onSkipAll = onSkipAllTutorials,
                modifier = Modifier.padding(bottom = 10.dp)
            )

            DrawerSectionLabel(text = "OPERATIVITÀ")
            Spacer(Modifier.height(6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                primaryNavItems.forEach { item ->
                    DrawerNavRow(
                        item = item,
                        selected = selectedSection == item.section,
                        onClick = {
                            sfx.playSfx(WayStoneSfx.NAV_SELECT)
                            onSelectSection(item.section)
                        }
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            DrawerSectionLabel(text = "STRUMENTI")
            Spacer(Modifier.height(6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                toolNavItems.forEach { item ->
                    DrawerNavRow(
                        item = item,
                        selected = selectedSection == item.section,
                        onClick = {
                            sfx.playSfx(WayStoneSfx.NAV_SELECT)
                            onSelectSection(item.section)
                        }
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.65f))
            Spacer(Modifier.height(12.dp))

            // 1. Collapsible Preferenze & Aspetto accordion
            val prefsSummary = listOf(
                if (prefs.isOnlineMode) "Online" else "Offline",
                if (prefs.isDarkMode) "Antracite" else "Chiaro",
                if (prefs.drawerOnRight) "Menu Dx" else "Menu Sx"
            ).joinToString(" • ")

            DrawerAccordionCard(
                icon = AppIcons.Tune,
                title = "Preferenze & Aspetto",
                subtitle = prefsSummary,
                expanded = prefsExpanded,
                onToggleExpand = {
                    sfx.playSfx(if (!prefsExpanded) WayStoneSfx.MENU_OPEN else WayStoneSfx.MENU_CLOSE)
                    prefsExpanded = !prefsExpanded
                },
                testTag = "drawer_preferences_accordion"
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 6.dp)
                ) {
                    Text(
                        text = "Lato apertura menu",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(4.dp)
                        ) {
                            listOf(false to "Sinistra", true to "Destra").forEach { (isRight, label) ->
                                val active = prefs.drawerOnRight == isRight
                                Surface(
                                    color = if (active) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f) else Color.Transparent,
                                    shape = RoundedCornerShape(9.dp),
                                    border = if (active) BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)) else null,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 40.dp)
                                        .clip(RoundedCornerShape(9.dp))
                                        .clickable {
                                            sfx.playSfx(WayStoneSfx.SWITCH_FLIP)
                                            onSetDrawerSide(isRight)
                                        }
                                        .testTag(if (isRight) "drawer_side_right_button" else "drawer_side_left_button")
                                ) {
                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 8.dp)) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                    DrawerSwitchRow(
                        label = when {
                            !prefs.isOnlineMode -> "Offline (Locale)"
                            isUserSignedIn -> "Online (Maps + AI)"
                            else -> "Online (Maps & Routing)"
                        },
                        checked = prefs.isOnlineMode,
                        onToggle = {
                            sfx.playSfx(WayStoneSfx.SWITCH_FLIP)
                            onToggleOnline()
                        },
                        leadingContent = {
                            if (prefs.isOnlineMode) {
                                WayStoneArtIcon(icon = WayStoneIcon.ONLINE, modifier = Modifier.size(22.dp))
                            } else {
                                Icon(
                                    imageVector = AppIcons.CloudOff,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                    DrawerSwitchRow(
                        label = "Tema scuro (Antracite)",
                        checked = prefs.isDarkMode,
                        onToggle = {
                            sfx.playSfx(WayStoneSfx.SWITCH_FLIP)
                            onToggleDarkMode()
                        },
                        leadingContent = {
                            Icon(
                                imageVector = if (prefs.isDarkMode) AppIcons.DarkMode else AppIcons.LightMode,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                    DrawerSwitchRow(
                        label = stringResource(R.string.sound_effects_label),
                        checked = prefs.soundEffectsEnabled,
                        onToggle = {
                            if (!prefs.soundEffectsEnabled) {
                                sfx?.enabled = true
                                sfx.playSfx(WayStoneSfx.SWITCH_FLIP)
                            }
                            onToggleSoundEffects()
                        },
                        modifier = Modifier.testTag("drawer_sound_toggle_row"),
                        leadingContent = {
                            Icon(
                                imageVector = if (prefs.soundEffectsEnabled) AppIcons.VolumeUp else AppIcons.VolumeOff,
                                contentDescription = null,
                                tint = if (prefs.soundEffectsEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                    DrawerSwitchRow(
                        label = "Mini-finestra PiP su Maps",
                        checked = prefs.floatingOverlayEnabled,
                        onToggle = {
                            sfx.playSfx(WayStoneSfx.SWITCH_FLIP)
                            onToggleFloatingOverlay()
                        },
                        modifier = Modifier.testTag("drawer_floating_overlay_row"),
                        switchModifier = Modifier.testTag("drawer_floating_overlay_switch"),
                        leadingContent = {
                            Icon(
                                imageVector = AppIcons.Layers,
                                contentDescription = null,
                                tint = if (prefs.floatingOverlayEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            // 2. Collapsible Account Google & AI accordion
            val accountSummary = if (isUserSignedIn) {
                val base = userDisplayName.ifBlank { userEmail.ifBlank { "Connesso" } }
                if (hasPersonalApiKey) "$base • AI attiva" else "$base • Imposta chiave AI"
            } else {
                "Senza login • Maps e OCR attivi"
            }

            DrawerAccordionCard(
                icon = Icons.Filled.AccountCircle,
                title = "Account Google & AI",
                subtitle = accountSummary,
                accentSubtitle = isUserSignedIn && !hasPersonalApiKey,
                expanded = accountExpanded,
                onToggleExpand = {
                    sfx.playSfx(if (!accountExpanded) WayStoneSfx.MENU_OPEN else WayStoneSfx.MENU_CLOSE)
                    accountExpanded = !accountExpanded
                },
                testTag = "drawer_account_accordion"
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 6.dp)
                ) {
                    if (isUserSignedIn) {
                        if (userEmail.isNotBlank()) {
                            Text(
                                text = userEmail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = if (hasPersonalApiKey) {
                                "Chiave Google AI Studio personale attiva (token dal tuo account)."
                            } else {
                                "Chiave AI personale non configurata (opzionale per scansioni Gemini)."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (hasPersonalApiKey) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedButton(
                                onClick = {
                                    sfx.playSfx(WayStoneSfx.MENU_OPEN)
                                    onOpenPersonalApiKeyDialog()
                                },
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("drawer_configure_ai_key_button")
                            ) {
                                Icon(AppIcons.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (hasPersonalApiKey) "Chiave AI" else "Imposta AI", softWrap = false, maxLines = 1, fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = {
                                    sfx.playSfx(WayStoneSfx.MENU_CLOSE)
                                    onSignOutGoogle()
                                },
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("drawer_sign_out_button")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ExitToApp, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Esci", softWrap = false, maxLines = 1, fontSize = 12.sp)
                            }
                        }
                    } else {
                        val context = LocalContext.current
                        val firebaseConfigured = remember(context) { isFirebaseGoogleSignInConfigured(context) }
                        Text(
                            text = if (firebaseConfigured) {
                                "Accedi con Google solo se desideri usare l'AI Gemini. Mappe online, routing e OCR funzionano liberamente."
                            } else {
                                "Attiva la tua chiave personale Google AI Studio per sbloccare le funzioni AI. Mappe online, routing e OCR funzionano liberamente."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = {
                                sfx.playSfx(WayStoneSfx.MENU_OPEN)
                                onSignInGoogle()
                            },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("drawer_sign_in_button")
                        ) {
                            Icon(Icons.Filled.AccountCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (firebaseConfigured) stringResource(R.string.google_sign_in_button) else "Attiva Account & AI",
                                softWrap = false,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // 3. Grouped Dati & Aggiornamenti Card
            val updateSubtitle = when (updateCheckState) {
                is UpdateCheckState.Checking -> updateCheckState.statusMessage
                is UpdateCheckState.UpdateAvailable -> "Disponibile ${updateCheckState.release.tagName} su GitHub"
                is UpdateCheckState.UpToDate -> "Aggiornato • Auto ${if (prefs.autoUpdateEnabled) "attivo" else "off"}"
                is UpdateCheckState.Error -> updateCheckState.message
                UpdateCheckState.Idle -> if (prefs.autoUpdateEnabled) {
                    "Auto ogni ${prefs.updateFrequencyHours}h alle ${String.format(Locale.ITALY, "%02d:%02d", prefs.updateCheckHour, prefs.updateCheckMinute)}"
                } else {
                    "Controllo automatico disattivato"
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                sfx.playSfx(WayStoneSfx.MENU_OPEN)
                                onOpenLearnedArchive()
                            }
                            .padding(horizontal = 4.dp, vertical = 8.dp)
                            .testTag("drawer_learned_archive_button")
                    ) {
                        Icon(
                            imageVector = AppIcons.EditLocationAlt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.learned_archive_title),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (learnedCoordinatesCount > 0) "$learnedCoordinatesCount fermate salvate • JSON" else "Pin corretti salvati in locale",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                        modifier = Modifier.padding(vertical = 4.dp)
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    sfx.playSfx(WayStoneSfx.MENU_OPEN)
                                    onOpenUpdateDialog()
                                }
                                .padding(horizontal = 4.dp, vertical = 6.dp)
                                .testTag("open_updates_dialog_button")
                        ) {
                            Icon(
                                imageVector = AppIcons.TipsAndUpdates,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Aggiornamenti v${BuildConfig.VERSION_NAME}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = updateSubtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (updateCheckState is UpdateCheckState.UpdateAvailable) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            TextButton(
                                onClick = {
                                    sfx.playSfx(WayStoneSfx.SOFT_POP)
                                    onCheckUpdatesNow()
                                },
                                enabled = updateCheckState !is UpdateCheckState.Checking,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("drawer_check_updates_now_button")
                            ) {
                                Text(
                                    text = if (updateCheckState is UpdateCheckState.UpdateAvailable) "Installa" else "Verifica",
                                    softWrap = false,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        if (updateCheckState is UpdateCheckState.Checking) {
                            LinearProgressIndicator(
                                progress = { updateCheckState.progress.coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(999.dp))
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Compact balanced footer buttons (Tutorial + Crediti)
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = {
                        sfx.playSfx(WayStoneSfx.SOFT_POP)
                        onResetTutorials()
                    },
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("reset_tutorials_button")
                ) {
                    WayStoneArtIcon(
                        icon = WayStoneIcon.TUTORIAL,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Tutorial", softWrap = false, maxLines = 1, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }

                OutlinedButton(
                    onClick = {
                        sfx.playSfx(WayStoneSfx.ROUTE_SPARK)
                        onOpenCreditsDisclaimer()
                    },
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("credits_disclaimer_button")
                ) {
                    Image(
                        painter = painterResource(R.drawable.waystone_mascot_credits),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Crediti", softWrap = false, maxLines = 1, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
            }

            Spacer(Modifier.height(16.dp))
            CreditsWatermarkFooter()
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun DrawerSectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        letterSpacing = 0.9.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
}

@Composable
private fun DrawerNavRow(
    item: DrawerNavItem,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.52f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.36f)
        },
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.78f)
            } else {
                MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("drawer_item_${item.section.name.lowercase()}")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
        ) {
            Surface(
                color = if (selected) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(11.dp),
                border = BorderStroke(
                    1.dp,
                    if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                    else MaterialTheme.colorScheme.outline.copy(alpha = 0.75f)
                ),
                modifier = Modifier.size(42.dp)
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(5.dp)) {
                    WayStoneArtIcon(
                        icon = item.artIcon,
                        contentDescription = null,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = item.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun DrawerAccordionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accentSubtitle: Boolean = false,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    testTag: String,
    content: @Composable () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(
            1.dp,
            if (expanded) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onToggleExpand)
                    .padding(vertical = 2.dp)
                    .testTag(testTag)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (accentSubtitle) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    imageVector = if (expanded) AppIcons.ExpandLess else AppIcons.ExpandMore,
                    contentDescription = if (expanded) "Comprimi" else "Espandi",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                content()
            }
        }
    }
}

@Composable
private fun DrawerSwitchRow(
    label: String,
    checked: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    switchModifier: Modifier = Modifier,
    leadingContent: @Composable () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onToggle)
            .padding(vertical = 2.dp)
    ) {
        leadingContent()
        Spacer(Modifier.width(10.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Switch(
            checked = checked,
            onCheckedChange = { onToggle() },
            modifier = switchModifier
        )
    }
}

@Composable
fun CreditsDisclaimerDialog(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val sfx = LocalWayStoneSound.current
    val disclaimerBody = stringResource(R.string.credits_disclaimer_body)
    val emailAddress = stringResource(R.string.credits_email)
    val primaryColor = MaterialTheme.colorScheme.primary

    val annotatedDisclaimer = buildAnnotatedString {
        val emailStart = disclaimerBody.indexOf(emailAddress)
        if (emailStart >= 0) {
            append(disclaimerBody.substring(0, emailStart))
            withLink(
                LinkAnnotation.Clickable(
                    tag = "credits_email",
                    styles = TextLinkStyles(
                        style = SpanStyle(
                            color = primaryColor,
                            fontWeight = FontWeight.SemiBold,
                            textDecoration = TextDecoration.Underline
                        )
                    ),
                    linkInteractionListener = {
                        DeviceHelpers.openGmailFeedback(context, emailAddress)
                    }
                )
            ) {
                append(emailAddress)
            }
            append(disclaimerBody.substring(emailStart + emailAddress.length))
        } else {
            append(disclaimerBody)
        }
    }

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
                    .widthIn(max = 520.dp)
                    .heightIn(max = 760.dp)
                    .testTag("credits_disclaimer_dialog")
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = stringResource(R.string.credits_disclaimer_label),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f)
                            )
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        sfx.playSfx(WayStoneSfx.MENU_CLOSE)
                                        onDismiss()
                                    }
                                    .testTag("close_credits_disclaimer_icon")
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(34.dp)
                                        .border(1.5.dp, MaterialTheme.colorScheme.primary, CircleShape)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = stringResource(R.string.credits_disclaimer_close),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))

                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(20.dp))
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                                        )
                                    )
                                )
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.3f),
                                    RoundedCornerShape(20.dp)
                                )
                                .padding(vertical = 18.dp, horizontal = 16.dp)
                        ) {
                            Image(
                                painter = painterResource(R.drawable.waystone_mascot_credits),
                                contentDescription = stringResource(R.string.credits_disclaimer_mascot_cd),
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.height(190.dp)
                            )
                        }

                        Spacer(Modifier.height(16.dp))

                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = annotatedDisclaimer,
                                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(16.dp)
                            )
                        }

                        Spacer(Modifier.height(12.dp))

                        Text(
                            text = stringResource(R.string.credits_author),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                    Button(
                        onClick = {
                            sfx.playSfx(WayStoneSfx.MENU_CLOSE)
                            onDismiss()
                        },
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(vertical = 12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 18.dp)
                            .heightIn(min = 48.dp)
                            .testTag("close_credits_disclaimer_button")
                    ) {
                        Text(
                            text = stringResource(R.string.credits_disclaimer_close),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            softWrap = false,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun CreditsWatermarkFooter(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 22.dp)
    ) {
        Text(
            text = stringResource(R.string.credits_author),
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
            fontWeight = FontWeight.Medium
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Text(
                text = "${stringResource(R.string.credits_email_prefix)} ",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f)
            )
            Text(
                text = stringResource(R.string.credits_email),
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 11.5.sp,
                    textDecoration = TextDecoration.Underline
                ),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable {
                        DeviceHelpers.openGmailFeedback(context, "waystone39mailbox@gmail.com")
                    }
                    .padding(horizontal = 2.dp, vertical = 2.dp)
                    .testTag("credits_email_link")
            )
        }
    }
}

@Composable
fun PersonalAiKeyDialog(
    userEmail: String,
    currentApiKey: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val sfx = LocalWayStoneSound.current
    var apiKeyInput by remember(currentApiKey) { mutableStateOf(currentApiKey) }
    var revealKey by remember { mutableStateOf(false) }
    var validationError by remember { mutableStateOf<String?>(null) }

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
                    .widthIn(max = 520.dp)
                    .heightIn(max = 760.dp)
                    .testTag("personal_ai_key_dialog")
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 12.dp)
                    ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Icon(
                            imageVector = AppIcons.Key,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "Chiave Google AI Studio personale",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = {
                                sfx.playSfx(WayStoneSfx.MENU_CLOSE)
                                onDismiss()
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "Chiudi")
                        }
                    }

                    if (userEmail.isNotBlank()) {
                        Text(
                            text = "Account connesso: $userEmail",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Text(
                        text = "I token AI per la scansione etichette usano esclusivamente la chiave Google AI Studio del tuo account Google (mai quella dell'autore). L'ottimizzazione del percorso stradale e la scansione Offline usano 0 token AI.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    OutlinedButton(
                        onClick = {
                            sfx.playSfx(WayStoneSfx.NAV_SELECT)
                            DeviceHelpers.openUrl(context, "https://aistudio.google.com/apikey")
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(AppIcons.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Crea / copia chiave su Google AI Studio", softWrap = false)
                    }

                    OutlinedTextField(
                        value = apiKeyInput,
                        onValueChange = {
                            apiKeyInput = it
                            validationError = null
                        },
                        label = { Text("La tua Gemini API Key (AIza...)") },
                        singleLine = true,
                        isError = validationError != null,
                        supportingText = validationError?.let { err -> { Text(err) } },
                        visualTransformation = if (revealKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(
                                    onClick = {
                                        sfx.playSfx(WayStoneSfx.SOFT_POP)
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        val pasted = clipboard?.primaryClip
                                            ?.takeIf { it.itemCount > 0 }
                                            ?.getItemAt(0)
                                            ?.coerceToText(context)
                                            ?.toString()
                                            ?.trim()
                                            .orEmpty()
                                        if (pasted.isBlank()) {
                                            validationError = "Appunti vuoti: copia prima la tua API key."
                                        } else {
                                            apiKeyInput = pasted
                                            validationError = null
                                        }
                                    },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("dialog_paste_api_key_button")
                                ) {
                                    Text("Incolla", softWrap = false)
                                }
                                IconButton(
                                    onClick = {
                                        sfx.playSfx(WayStoneSfx.PEBBLE_TAP)
                                        revealKey = !revealKey
                                    },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = if (revealKey) AppIcons.VisibilityOff else AppIcons.Visibility,
                                        contentDescription = if (revealKey) "Nascondi chiave" else "Mostra chiave"
                                    )
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("personal_ai_key_input")
                    )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 18.dp)
                    ) {
                        if (currentApiKey.isNotBlank()) {
                            TextButton(
                                onClick = {
                                    sfx.playSfx(WayStoneSfx.MENU_CLOSE)
                                    onSave("")
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("Rimuovi", color = MaterialTheme.colorScheme.error)
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        TextButton(
                            onClick = {
                                sfx.playSfx(WayStoneSfx.MENU_CLOSE)
                                onDismiss()
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Annulla")
                        }
                        Button(
                            onClick = {
                                val cleaned = apiKeyInput.trim()
                                if (cleaned.length < 15) {
                                    sfx.playSfx(WayStoneSfx.PEBBLE_TAP)
                                    validationError = "Inserisci una Gemini API Key valida (oppure usa Rimuovi)."
                                } else {
                                    sfx.playSfx(WayStoneSfx.ROUTE_SPARK)
                                    onSave(cleaned)
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("save_personal_ai_key_button")
                        ) {
                            Text("Salva chiave")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AppUpdateDialog(
    prefs: UserPreferences,
    updateCheckState: UpdateCheckState,
    updateInstallState: UpdateInstallState = UpdateInstallState.Idle,
    onCheckNow: () -> Unit,
    onDownloadAndInstall: () -> Unit = {},
    onRequestInstallPermission: () -> Unit = {},
    onRetryInstallApk: () -> Unit = {},
    onSaveSchedule: (enabled: Boolean, frequencyHours: Int, hour: Int, minute: Int) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val sfx = LocalWayStoneSound.current
    var autoEnabled by remember(prefs.autoUpdateEnabled) { mutableStateOf(prefs.autoUpdateEnabled) }
    var freqHours by remember(prefs.updateFrequencyHours) { mutableIntStateOf(prefs.updateFrequencyHours) }
    var checkHour by remember(prefs.updateCheckHour) { mutableIntStateOf(prefs.updateCheckHour) }
    var checkMinute by remember(prefs.updateCheckMinute) { mutableIntStateOf(prefs.updateCheckMinute) }

    val formattedLastCheck = remember(prefs.lastUpdateCheckAt) {
        if (prefs.lastUpdateCheckAt <= 0L) {
            "Mai eseguito"
        } else {
            SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.ITALY).format(Date(prefs.lastUpdateCheckAt))
        }
    }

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
                    .widthIn(max = 540.dp)
                    .heightIn(max = 760.dp)
                    .testTag("app_update_dialog")
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 12.dp)
                    ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Icon(
                            imageVector = AppIcons.TipsAndUpdates,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Aggiornamenti GitHub",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Versione installata: v${BuildConfig.VERSION_NAME} • Ultimo controllo: $formattedLastCheck",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = {
                                sfx.playSfx(WayStoneSfx.MENU_CLOSE)
                                onDismiss()
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "Chiudi")
                        }
                    }

                    val isBusyChecking = updateCheckState is UpdateCheckState.Checking
                    val isBusyDownloading = updateInstallState is UpdateInstallState.Downloading

                    Button(
                        onClick = {
                            sfx.playSfx(WayStoneSfx.ROUTE_SPARK)
                            onCheckNow()
                        },
                        enabled = !isBusyChecking && !isBusyDownloading,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("check_updates_now_button")
                    ) {
                        Icon(AppIcons.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (isBusyChecking) {
                                "Controllo GitHub in corso..."
                            } else {
                                "Controlla aggiornamenti ora"
                            },
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    if (updateCheckState is UpdateCheckState.Checking) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            LinearProgressIndicator(
                                progress = { updateCheckState.progress.coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .testTag("update_check_progress_bar")
                            )
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = updateCheckState.statusMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "${(updateCheckState.progress.coerceIn(0f, 1f) * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    when (updateCheckState) {
                        is UpdateCheckState.UpdateAvailable -> {
                            val release = updateCheckState.release
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(12.dp)
                                ) {
                                    Text(
                                        text = "Nuova versione disponibile: ${release.tagName} (v${updateCheckState.currentVersion} → v${release.versionName})",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = buildString {
                                            append("Fonte: ${release.sourceLabel}")
                                            if (release.versionCode > 0) append(" • build ${release.versionCode}")
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    val sizeLabel = formatBytesCompact(release.apkSizeBytes)
                                    if (sizeLabel.isNotBlank() || release.apkAssetName.isNotBlank()) {
                                        val pkgName = release.apkAssetName.ifBlank { "WayStone39-v${release.versionName}.apk" }
                                        Text(
                                            text = buildString {
                                                append("Pacchetto: $pkgName")
                                                if (sizeLabel.isNotBlank()) append(" ($sizeLabel)")
                                            },
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (release.notes.isNotBlank()) {
                                        Text(
                                            text = release.notes.take(280),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }

                                    when (updateInstallState) {
                                        is UpdateInstallState.Downloading -> {
                                            val pct = (updateInstallState.progress.coerceIn(0f, 1f) * 100).toInt()
                                            val downloadedStr = formatBytesCompact(updateInstallState.downloadedBytes)
                                            val totalStr = formatBytesCompact(updateInstallState.totalBytes)
                                            Column(
                                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .testTag("in_app_update_download_progress")
                                            ) {
                                                LinearProgressIndicator(
                                                    progress = { updateInstallState.progress.coerceIn(0f, 1f) },
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(8.dp)
                                                        .clip(RoundedCornerShape(999.dp))
                                                )
                                                Row(
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    modifier = Modifier.fillMaxWidth()
                                                ) {
                                                    Text(
                                                        text = buildString {
                                                            append(updateInstallState.statusMessage)
                                                            if (downloadedStr.isNotBlank()) {
                                                                append(" ($downloadedStr")
                                                                if (totalStr.isNotBlank()) append(" / $totalStr")
                                                                append(")")
                                                            }
                                                        },
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                    Spacer(Modifier.width(8.dp))
                                                    Text(
                                                        text = "$pct%",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = MaterialTheme.colorScheme.primary,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                }
                                            }
                                        }
                                        is UpdateInstallState.NeedsUnknownSourcesPermission -> {
                                            Text(
                                                text = "APK scaricato e verificato. Consenti a WayStone39 di installare pacchetti da questa sorgente per avviare l'aggiornamento in-app.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Button(
                                                onClick = {
                                                    sfx.playSfx(WayStoneSfx.NAV_SELECT)
                                                    onRequestInstallPermission()
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 48.dp)
                                                    .testTag("grant_install_permission_button")
                                            ) {
                                                Icon(AppIcons.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text("Autorizza installazione in-app", fontWeight = FontWeight.SemiBold)
                                            }
                                        }
                                        is UpdateInstallState.ReadyToInstall -> {
                                            val readySize = formatBytesCompact(updateInstallState.apkFile.length())
                                            Text(
                                                text = buildString {
                                                    append("Pacchetto v${release.versionName} pronto")
                                                    if (readySize.isNotBlank()) append(" ($readySize)")
                                                    append(": avvia l'installazione Android senza uscire dall'app.")
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Button(
                                                onClick = {
                                                    sfx.playSfx(WayStoneSfx.ROUTE_SPARK)
                                                    onRetryInstallApk()
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 48.dp)
                                                    .testTag("launch_apk_installer_button")
                                            ) {
                                                Icon(AppIcons.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text("Installa aggiornamento ora", fontWeight = FontWeight.SemiBold)
                                            }
                                        }
                                        is UpdateInstallState.Error -> {
                                            Text(
                                                text = updateInstallState.message,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.error
                                            )
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Button(
                                                    onClick = {
                                                        sfx.playSfx(WayStoneSfx.ROUTE_SPARK)
                                                        onDownloadAndInstall()
                                                    },
                                                    shape = RoundedCornerShape(10.dp),
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .heightIn(min = 48.dp)
                                                        .testTag("in_app_update_download_button")
                                                ) {
                                                    Icon(AppIcons.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text("Riprova download", softWrap = false)
                                                }
                                                OutlinedButton(
                                                    onClick = {
                                                        sfx.playSfx(WayStoneSfx.NAV_SELECT)
                                                        GitHubUpdateManager.openReleaseInBrowser(context, release)
                                                    },
                                                    shape = RoundedCornerShape(10.dp),
                                                    modifier = Modifier.heightIn(min = 48.dp)
                                                ) {
                                                    Icon(AppIcons.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(4.dp))
                                                    Text("GitHub", softWrap = false)
                                                }
                                            }
                                        }
                                        UpdateInstallState.Idle -> {
                                            Button(
                                                onClick = {
                                                    sfx.playSfx(WayStoneSfx.ROUTE_SPARK)
                                                    onDownloadAndInstall()
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 48.dp)
                                                    .testTag("in_app_update_download_button")
                                            ) {
                                                Icon(AppIcons.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text(
                                                    text = "Scarica e installa (${release.tagName})",
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                        }
                                    }

                                    Text(
                                        text = "L'aggiornamento viene scaricato e installato direttamente in-app mantenendo intatti giri, codici e preferenze.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        is UpdateCheckState.UpToDate -> {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(12.dp)
                                ) {
                                    Text(
                                        text = "L'app è aggiornata (v${updateCheckState.currentVersion}).",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    val note = updateCheckState.statusNote.ifBlank {
                                        "Ultimo aggiornamento nel repository GitHub: ${updateCheckState.latestTag}"
                                    }
                                    Text(
                                        text = note,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        is UpdateCheckState.Error -> {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = updateCheckState.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                        else -> Unit
                    }

                    HorizontalDivider()

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Controllo automatico programmato",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Verifica automaticamente su GitHub in base a frequenza e orario",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = autoEnabled,
                            onCheckedChange = {
                                sfx.playSfx(WayStoneSfx.SWITCH_FLIP)
                                autoEnabled = it
                            }
                        )
                    }

                    if (autoEnabled) {
                        Text(
                            text = "Frequenza controllo",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            listOf(
                                24 to "24h (Giorno)",
                                72 to "3 giorni",
                                168 to "7 giorni"
                            ).forEach { (hours, label) ->
                                FilterChip(
                                    selected = freqHours == hours,
                                    onClick = {
                                        sfx.playSfx(WayStoneSfx.PEBBLE_TAP)
                                        freqHours = hours
                                    },
                                    label = { Text(label, softWrap = false, maxLines = 1) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                )
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Orario: ${String.format(Locale.ITALY, "%02d:%02d", checkHour, checkMinute)}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedButton(
                                onClick = {
                                    sfx.playSfx(WayStoneSfx.PEBBLE_TAP)
                                    checkHour = (checkHour + 1) % 24
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("+1h", softWrap = false)
                            }
                            OutlinedButton(
                                onClick = {
                                    sfx.playSfx(WayStoneSfx.PEBBLE_TAP)
                                    checkMinute = (checkMinute + 15) % 60
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("+15m", softWrap = false)
                            }
                        }
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Dati al sicuro: database giri/codici (Room) e preferenze (DataStore) restano intatti durante gli aggiornamenti scaricati e installati in-app.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 18.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                sfx.playSfx(WayStoneSfx.MENU_CLOSE)
                                onDismiss()
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                        ) {
                            Text("Chiudi", softWrap = false)
                        }
                        Button(
                            onClick = {
                                sfx.playSfx(WayStoneSfx.ROUTE_SPARK)
                                onSaveSchedule(autoEnabled, freqHours, checkHour, checkMinute)
                                onDismiss()
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1.2f)
                                .heightIn(min = 48.dp)
                                .testTag("save_update_schedule_button")
                        ) {
                            Text("Salva pianificazione", softWrap = false)
                        }
                    }
                }
            }
        }
    }
}

private fun formatBytesCompact(bytes: Long): String {
    if (bytes <= 0L) return ""
    val mb = bytes.toDouble() / (1024.0 * 1024.0)
    return if (mb >= 1.0) {
        String.format(Locale.ITALY, "%.1f MB", mb)
    } else {
        val kb = (bytes / 1024L).coerceAtLeast(1L)
        "$kb KB"
    }
}

@Composable
fun CrashRecoveryDialog(
    report: CrashReport,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var showTechnical by remember { mutableStateOf(false) }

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
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.55f)),
                tonalElevation = 6.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 540.dp)
                    .heightIn(max = 760.dp)
                    .testTag("crash_recovery_dialog")
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 22.dp)
                ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = CircleShape,
                            modifier = Modifier.size(44.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = AppIcons.Error,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.crash_recovery_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.error
                            )
                            Text(
                                text = report.formattedTimestamp(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("crash_recovery_close_icon")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.crash_recovery_dismiss)
                            )
                        }
                    }

                    Text(
                        text = stringResource(R.string.crash_recovery_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.42f),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.3f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(14.dp)
                        ) {
                            Text(
                                text = "Cosa è andato storto:",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = report.userExplanation,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.testTag("crash_recovery_explanation_text")
                            )
                            if (report.lastScreen.isNotBlank() || report.lastAction.isNotBlank()) {
                                Text(
                                    text = listOfNotNull(
                                        report.lastScreen.takeIf { it.isNotBlank() }?.let { "Sezione: $it" },
                                        report.lastAction.takeIf { it.isNotBlank() }?.let { "Operazione: $it" }
                                    ).joinToString(" • "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    if (report.technicalDetails.isNotBlank() || report.exceptionClass.isNotBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { showTechnical = !showTechnical }
                                .padding(horizontal = 6.dp, vertical = 6.dp)
                                .testTag("crash_recovery_toggle_technical")
                        ) {
                            Text(
                                text = if (showTechnical) "Nascondi dettagli tecnici" else "Mostra dettagli tecnici (${report.exceptionClass})",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = if (showTechnical) AppIcons.ExpandLess else AppIcons.ExpandMore,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }

                        AnimatedVisibility(visible = showTechnical) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = report.technicalDetails.ifBlank {
                                        "${report.exceptionClass}: ${report.exceptionMessage}"
                                    },
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedButton(
                        onClick = {
                            val copiedMsg = context.getString(R.string.crash_recovery_copied)
                            runCatching {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                clipboard?.setPrimaryClip(
                                    ClipData.newPlainText("WayStone39 Crash Report", report.toShareableText())
                                )
                            }
                            Toast.makeText(context, copiedMsg, Toast.LENGTH_SHORT).show()
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("crash_recovery_copy_button")
                    ) {
                        Text(
                            text = stringResource(R.string.crash_recovery_copy),
                            softWrap = false,
                            maxLines = 1
                        )
                    }
                    Button(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1.2f)
                            .heightIn(min = 48.dp)
                            .testTag("crash_recovery_dismiss_button")
                    ) {
                        Text(
                            text = stringResource(R.string.crash_recovery_dismiss),
                            fontWeight = FontWeight.Bold,
                            softWrap = false,
                            maxLines = 1
                        )
                    }
                }
            }
        }
        }
    }
}

package com.example.ui.components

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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import com.example.R
import com.example.data.local.UserPreferences
import com.example.ui.NavSection
import com.example.util.DeviceHelpers
import com.example.util.LocalWayStoneSound
import com.example.util.WayStoneSfx
import com.example.util.playSfx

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
                                imageVector = Icons.Filled.NotificationsOff,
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
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            sfx.playSfx(WayStoneSfx.SWITCH_FLIP)
                            onToggleOnline()
                        }
                        .testTag("toggle_online_pill")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                    ) {
                        if (prefs.isOnlineMode) {
                            WayStoneArtIcon(
                                icon = WayStoneIcon.ONLINE,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.CloudOff,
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

                Spacer(Modifier.width(8.dp))

                TopSquareIconButton(
                    icon = if (prefs.isDarkMode) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                    contentDescription = "Cambia tema chiaro/scuro",
                    onClick = {
                        sfx.playSfx(WayStoneSfx.SWITCH_FLIP)
                        onToggleDarkMode()
                    },
                    modifier = Modifier.testTag("toggle_dark_mode_button")
                )

                if (prefs.drawerOnRight) {
                    Spacer(Modifier.width(8.dp))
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
            .size(44.dp)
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
    onSelectSection: (NavSection) -> Unit,
    onCloseDrawer: () -> Unit,
    onToggleDarkMode: () -> Unit,
    onToggleOnline: () -> Unit,
    onToggleSoundEffects: () -> Unit,
    onSetDrawerSide: (Boolean) -> Unit,
    onSignInGoogle: () -> Unit,
    onOpenPersonalApiKeyDialog: () -> Unit,
    onSignOutGoogle: () -> Unit,
    onDismissDrawerTutorial: () -> Unit,
    onSkipAllTutorials: () -> Unit,
    onResetTutorials: () -> Unit,
    onOpenCreditsDisclaimer: () -> Unit
) {
    val sfx = LocalWayStoneSound.current
    val navItems = listOf(
        DrawerNavItem(NavSection.ROUTE, "Giro", "Fermate, percorso e consegne", WayStoneIcon.GIRO),
        DrawerNavItem(NavSection.SCANNER, "Scansione", "Etichette e indirizzi", WayStoneIcon.SCANSIONE),
        DrawerNavItem(NavSection.CODES, "Codici", "Barcode CODE39 salvati", WayStoneIcon.CODICI),
        DrawerNavItem(NavSection.ICY_ROADS, "Strade bloccate/da evitare", "Tratti chiusi o da evitare (A → B)", WayStoneIcon.GHIACCIO),
        DrawerNavItem(NavSection.HISTORY, "Storico", "Giri conclusi e statistiche", WayStoneIcon.STORICO),
        DrawerNavItem(NavSection.PHONEBOOK, "Rubrica", "Contatti dei destinatari", WayStoneIcon.RUBRICA)
    )

    ModalDrawerSheet(
        drawerContainerColor = MaterialTheme.colorScheme.surface,
        modifier = Modifier.width(322.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 18.dp)
        ) {
            // Drawer Header with WayStone Mascot + Menu title + Emerald-ringed Close X
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Image(
                    painter = painterResource(R.drawable.waystone_mascot),
                    contentDescription = null,
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(9.dp))
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "Menu",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .border(1.5.dp, MaterialTheme.colorScheme.primary, CircleShape)
                        .clickable {
                            sfx.playSfx(WayStoneSfx.MENU_CLOSE)
                            onCloseDrawer()
                        }
                        .testTag("close_drawer_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Chiudi menu",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            InlineDrawerTutorialCard(
                visible = prefs.shouldShowTutorial(AppTutorial.DRAWER_INTRO),
                onDismissCurrent = onDismissDrawerTutorial,
                onSkipAll = onSkipAllTutorials,
                modifier = Modifier.padding(bottom = 12.dp)
            )

            // Cohesive Menu Icon Cards using custom WayStone39 illustrations
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                navItems.forEach { item ->
                    val selected = selectedSection == item.section
                    Surface(
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.52f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f)
                        },
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(
                            width = if (selected) 1.5.dp else 1.dp,
                            color = if (selected) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.78f)
                            } else {
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable {
                                sfx.playSfx(WayStoneSfx.NAV_SELECT)
                                onSelectSection(item.section)
                            }
                            .testTag("drawer_item_${item.section.name.lowercase()}")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp)
                        ) {
                            Surface(
                                color = if (selected) {
                                    MaterialTheme.colorScheme.surface
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                },
                                shape = RoundedCornerShape(13.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                                    else MaterialTheme.colorScheme.outline
                                ),
                                modifier = Modifier.size(48.dp)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(6.dp)
                                ) {
                                    WayStoneArtIcon(
                                        icon = item.artIcon,
                                        contentDescription = null,
                                        modifier = Modifier.size(34.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = item.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            Spacer(Modifier.height(14.dp))

            // LATO DEL MENU cohesive segmented control (Sinistra / Destra)
            Text(
                text = "LATO DEL MENU",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                letterSpacing = 0.8.sp
            )
            Spacer(Modifier.height(8.dp))
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(4.dp)
                ) {
                    listOf(false to "Sinistra", true to "Destra").forEach { (isRight, label) ->
                        val active = prefs.drawerOnRight == isRight
                        Surface(
                            color = if (active) MaterialTheme.colorScheme.surface else Color.Transparent,
                            shape = RoundedCornerShape(10.dp),
                            border = if (active) {
                                BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f))
                            } else null,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    sfx.playSfx(WayStoneSfx.SWITCH_FLIP)
                                    onSetDrawerSide(isRight)
                                }
                                .testTag(if (isRight) "drawer_side_right_button" else "drawer_side_left_button")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    softWrap = false,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (prefs.drawerOnRight) {
                    "Scorri dal bordo destro dello schermo per riaprire il menu."
                } else {
                    "Scorri dal bordo sinistro dello schermo per riaprire il menu."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(12.dp))

            // Cohesive Online & Dark mode preference cards
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                sfx.playSfx(WayStoneSfx.SWITCH_FLIP)
                                onToggleOnline()
                            }
                            .padding(vertical = 4.dp)
                    ) {
                        if (prefs.isOnlineMode) {
                            WayStoneArtIcon(icon = WayStoneIcon.ONLINE, modifier = Modifier.size(24.dp))
                        } else {
                            Icon(
                                imageVector = Icons.Filled.CloudOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = when {
                                !prefs.isOnlineMode -> "Offline (Locale)"
                                isUserSignedIn -> "Online (AI + Maps)"
                                else -> "Online (Maps, senza AI)"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = prefs.isOnlineMode,
                            onCheckedChange = {
                                sfx.playSfx(WayStoneSfx.SWITCH_FLIP)
                                onToggleOnline()
                            }
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                sfx.playSfx(WayStoneSfx.SWITCH_FLIP)
                                onToggleDarkMode()
                            }
                            .padding(vertical = 4.dp)
                    ) {
                        Icon(
                            imageVector = if (prefs.isDarkMode) Icons.Filled.DarkMode else Icons.Filled.LightMode,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = "Tema scuro (Antracite)",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = prefs.isDarkMode,
                            onCheckedChange = {
                                sfx.playSfx(WayStoneSfx.SWITCH_FLIP)
                                onToggleDarkMode()
                            }
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                if (!prefs.soundEffectsEnabled) {
                                    sfx?.enabled = true
                                    sfx.playSfx(WayStoneSfx.SWITCH_FLIP)
                                }
                                onToggleSoundEffects()
                            }
                            .padding(vertical = 4.dp)
                            .testTag("drawer_sound_toggle_row")
                    ) {
                        Icon(
                            imageVector = if (prefs.soundEffectsEnabled) {
                                Icons.AutoMirrored.Filled.VolumeUp
                            } else {
                                Icons.AutoMirrored.Filled.VolumeOff
                            },
                            contentDescription = null,
                            tint = if (prefs.soundEffectsEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = stringResource(R.string.sound_effects_label),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = prefs.soundEffectsEnabled,
                            onCheckedChange = { enabled ->
                                if (enabled) {
                                    sfx?.enabled = true
                                    sfx.playSfx(WayStoneSfx.SWITCH_FLIP)
                                }
                                onToggleSoundEffects()
                            }
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // Account Google & Personal AI Quota Card
            Text(
                text = "ACCOUNT GOOGLE & QUOTA AI",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                letterSpacing = 0.8.sp
            )
            Spacer(Modifier.height(8.dp))
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(12.dp)
                ) {
                    if (isUserSignedIn) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.AccountCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(28.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = userDisplayName.ifBlank { userEmail.ifBlank { "Account Google" } },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (userEmail.isNotBlank()) {
                                    Text(
                                        text = userEmail,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        Text(
                            text = if (hasPersonalApiKey) {
                                "Chiave Google AI Studio personale attiva (token dal tuo account)."
                            } else {
                                "Chiave AI personale non configurata (impostala per scansioni online)."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (hasPersonalApiKey) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.error
                            }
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
                                Icon(Icons.Filled.Key, contentDescription = null, modifier = Modifier.size(16.dp))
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
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.AccountCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(28.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Modalità senza login",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Funzioni AI bloccate fino al login con Google",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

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
                            Text(stringResource(R.string.google_sign_in_button), softWrap = false, maxLines = 1)
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            OutlinedButton(
                onClick = {
                    sfx.playSfx(WayStoneSfx.SOFT_POP)
                    onResetTutorials()
                },
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("reset_tutorials_button")
            ) {
                WayStoneArtIcon(
                    icon = WayStoneIcon.TUTORIAL,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text("Rivedi tutorial funzioni", softWrap = false, maxLines = 1, fontWeight = FontWeight.SemiBold)
            }

            Spacer(Modifier.height(8.dp))

            OutlinedButton(
                onClick = {
                    sfx.playSfx(WayStoneSfx.ROUTE_SPARK)
                    onOpenCreditsDisclaimer()
                },
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("credits_disclaimer_button")
            ) {
                Image(
                    painter = painterResource(R.drawable.waystone_mascot_credits),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.credits_disclaimer_label),
                    softWrap = false,
                    maxLines = 1,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Spacer(Modifier.weight(1f))
            Spacer(Modifier.height(12.dp))
            CreditsWatermarkFooter()
        }
    }
}

@Composable
fun CreditsDisclaimerDialog(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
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
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 520.dp)
                .padding(vertical = 20.dp)
                .testTag("credits_disclaimer_dialog")
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp)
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
                            .clickable(onClick = onDismiss)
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

                Spacer(Modifier.height(14.dp))

                Button(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(vertical = 12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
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

@Composable
fun CreditsWatermarkFooter(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp)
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
    var apiKeyInput by remember(currentApiKey) { mutableStateOf(currentApiKey) }
    var revealKey by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 520.dp)
                .padding(vertical = 20.dp)
                .testTag("personal_ai_key_dialog")
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Icon(
                        imageVector = Icons.Filled.Key,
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
                    IconButton(onClick = onDismiss) {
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
                    onClick = { DeviceHelpers.openUrl(context, "https://aistudio.google.com/apikey") },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Crea / copia chiave su Google AI Studio", softWrap = false)
                }

                OutlinedTextField(
                    value = apiKeyInput,
                    onValueChange = { apiKeyInput = it },
                    label = { Text("La tua Gemini API Key (AIza...)") },
                    singleLine = true,
                    visualTransformation = if (revealKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { revealKey = !revealKey }) {
                            Icon(
                                imageVector = if (revealKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = if (revealKey) "Nascondi chiave" else "Mostra chiave"
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("personal_ai_key_input")
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (currentApiKey.isNotBlank()) {
                        TextButton(onClick = { onSave("") }) {
                            Text("Rimuovi", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) {
                        Text("Annulla")
                    }
                    Button(
                        onClick = { onSave(apiKeyInput.trim()) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("save_personal_ai_key_button")
                    ) {
                        Text("Salva chiave")
                    }
                }
            }
        }
    }
}

package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Immutable
data class WayStoneSemanticColors(
    val paccoAccent: Color,
    val paccoContainer: Color,
    val raccomandataAccent: Color,
    val raccomandataContainer: Color,
    val trunkAccent: Color,
    val iceAccent: Color,
    val successAccent: Color
)

private val LightSemanticColors = WayStoneSemanticColors(
    paccoAccent = Color(0xFFB45309),
    paccoContainer = Color(0xFFFEF3C7),
    raccomandataAccent = RaccomandataBlue,
    raccomandataContainer = Color(0xFFE0F2FE),
    trunkAccent = Color(0xFF047857),
    iceAccent = IceHazardBlue,
    successAccent = Color(0xFF059669)
)

private val DarkSemanticColors = WayStoneSemanticColors(
    paccoAccent = Color(0xFFFBBF24),
    paccoContainer = Color(0xFF362814),
    raccomandataAccent = RaccomandataBlueDark,
    raccomandataContainer = Color(0xFF1B3342),
    trunkAccent = Color(0xFF3AD992),
    iceAccent = IceHazardBlueDark,
    successAccent = Color(0xFF3AD992)
)

val LocalWayStoneColors = staticCompositionLocalOf { LightSemanticColors }
val LocalWayStoneIsDark = staticCompositionLocalOf { false }

private val DarkColorScheme = darkColorScheme(
    primary = WayStoneEmeraldBright,
    onPrimary = Color(0xFF07291B),
    primaryContainer = WayStoneEmeraldContainerDark,
    onPrimaryContainer = Color(0xFF96F7CA),
    secondary = WayStoneMossLight,
    onSecondary = Color(0xFF0B2E22),
    secondaryContainer = WayStoneMossContainerDark,
    onSecondaryContainer = Color(0xFFCAF7E3),
    tertiary = WayStoneKraftBright,
    onTertiary = Color(0xFF331D04),
    tertiaryContainer = WayStoneKraftContainerDark,
    onTertiaryContainer = Color(0xFFFDE68A),
    background = DarkBackground,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    outline = DarkOutline,
    error = ErrorDark,
    onError = Color(0xFF3A0A0C),
    errorContainer = ErrorContainerDark,
    onErrorContainer = Color(0xFFFECACA)
)

private val LightColorScheme = lightColorScheme(
    primary = WayStoneEmerald,
    onPrimary = Color.White,
    primaryContainer = WayStoneEmeraldContainerLight,
    onPrimaryContainer = Color(0xFF04462D),
    secondary = WayStoneMoss,
    onSecondary = Color.White,
    secondaryContainer = WayStoneMossContainerLight,
    onSecondaryContainer = Color(0xFF0E392B),
    tertiary = WayStoneKraft,
    onTertiary = Color.White,
    tertiaryContainer = WayStoneKraftContainerLight,
    onTertiaryContainer = Color(0xFF532705),
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    outline = LightOutline,
    error = ErrorLight,
    onError = Color.White,
    errorContainer = ErrorContainerLight,
    onErrorContainer = Color(0xFF7F1D1D)
)

private val WayStoneShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp)
)

@Composable
fun WayStoneTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val semanticColors = if (darkTheme) DarkSemanticColors else LightSemanticColors

    CompositionLocalProvider(
        LocalWayStoneColors provides semanticColors,
        LocalWayStoneIsDark provides darkTheme
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = WayStoneTypography,
            shapes = WayStoneShapes,
            content = content
        )
    }
}

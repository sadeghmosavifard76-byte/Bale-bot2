package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

private val LightLeatherColors = lightColorScheme(
    primary = LeatherCognac,
    onPrimary = Color.White,
    primaryContainer = LeatherSandContainer,
    onPrimaryContainer = OnLeatherSandContainer,
    secondary = AntiqueBrass,
    onSecondary = Color.White,
    secondaryContainer = BrassContainer,
    onSecondaryContainer = OnBrassContainer,
    tertiary = BaleTeal,
    onTertiary = Color.White,
    tertiaryContainer = BaleTealContainer,
    onTertiaryContainer = OnBaleTealContainer,
    background = ParchmentBg,
    onBackground = EspressoInk,
    surface = AlabasterSurface,
    onSurface = EspressoInk,
    surfaceVariant = WarmLinenSurface,
    onSurfaceVariant = WalnutMuted,
    outline = LeatherBorder,
    outlineVariant = LeatherBorderSubtle,
    error = ErrorCrimson,
    errorContainer = ErrorContainerLight
)

private val DarkLeatherColors = darkColorScheme(
    primary = DarkCognacLight,
    onPrimary = Color(0xFF3E1803),
    primaryContainer = DarkCognacContainer,
    onPrimaryContainer = LeatherSandContainer,
    secondary = DarkGoldAccent,
    onSecondary = Color(0xFF332300),
    secondaryContainer = DarkGoldContainer,
    onSecondaryContainer = BrassContainer,
    tertiary = DarkTealAccent,
    onTertiary = Color(0xFF003736),
    tertiaryContainer = DarkTealContainer,
    onTertiaryContainer = BaleTealContainer,
    background = DarkEspressoBg,
    onBackground = DarkParchmentText,
    surface = DarkMahoganySurface,
    onSurface = DarkParchmentText,
    surfaceVariant = DarkMahoganyHigh,
    onSurfaceVariant = DarkWarmMuted,
    outline = DarkLeatherBorder,
    outlineVariant = Color(0xFF372921)
)

val CharmYarShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun CharmYarTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkLeatherColors else LightLeatherColors
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = CharmYarShapes,
            content = content
        )
    }
}

package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection

@Immutable
data class AtelierColors(
    val bannerGradientStart: Color,
    val bannerGradientEnd: Color,
    val scrimTop: Color,
    val scrimBottom: Color,
    val scrimAuthBottom: Color,
    val scrimPill: Color,
    val goldSpotlight: Color,
    val goldGrain: Color,
    val stitchGoldStrong: Color,
    val stitchGoldSoft: Color,
    val medallionStart: Color,
    val medallionEnd: Color,
    val badgeBg: Color,
    val badgeText: Color,
    val onBannerTitle: Color,
    val onBannerSubtitle: Color,
    val onBannerMuted: Color,
    val goldIconTint: Color,
    val success: Color
)

private val DefaultAtelierColors = AtelierColors(
    bannerGradientStart = AtelierBannerStart,
    bannerGradientEnd = AtelierBannerEnd,
    scrimTop = AtelierScrimTop,
    scrimBottom = AtelierScrimBottom,
    scrimAuthBottom = AtelierScrimAuthBottom,
    scrimPill = AtelierScrimPill,
    goldSpotlight = AtelierGoldSpotlight,
    goldGrain = AtelierGoldGrain,
    stitchGoldStrong = AtelierStitchGoldStrong,
    stitchGoldSoft = AtelierStitchGoldSoft,
    medallionStart = BrassGoldBright,
    medallionEnd = LeatherCognac,
    badgeBg = AtelierGoldSpotlight,
    badgeText = AtelierBadgeGoldText,
    onBannerTitle = AtelierOnDarkBanner,
    onBannerSubtitle = AtelierBannerSubtitle,
    onBannerMuted = AtelierBannerMuted,
    goldIconTint = AtelierGoldIconTint,
    success = SuccessEmerald
)

val LocalAtelierColors = staticCompositionLocalOf { DefaultAtelierColors }

val MaterialTheme.atelierColors: AtelierColors
    @Composable
    @ReadOnlyComposable
    get() = LocalAtelierColors.current

private val LightLeatherColors = lightColorScheme(
    primary = LeatherCognac,
    onPrimary = AtelierOnDarkBanner,
    primaryContainer = LeatherSandContainer,
    onPrimaryContainer = OnLeatherSandContainer,
    secondary = AntiqueBrass,
    onSecondary = AtelierOnDarkBanner,
    secondaryContainer = BrassContainer,
    onSecondaryContainer = OnBrassContainer,
    tertiary = BaleTeal,
    onTertiary = AtelierOnDarkBanner,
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
    onPrimary = DarkOnPrimary,
    primaryContainer = DarkCognacContainer,
    onPrimaryContainer = LeatherSandContainer,
    secondary = DarkGoldAccent,
    onSecondary = DarkOnSecondary,
    secondaryContainer = DarkGoldContainer,
    onSecondaryContainer = BrassContainer,
    tertiary = DarkTealAccent,
    onTertiary = DarkOnTertiary,
    tertiaryContainer = DarkTealContainer,
    onTertiaryContainer = BaleTealContainer,
    background = DarkEspressoBg,
    onBackground = DarkParchmentText,
    surface = DarkMahoganySurface,
    onSurface = DarkParchmentText,
    surfaceVariant = DarkMahoganyHigh,
    onSurfaceVariant = DarkWarmMuted,
    outline = DarkLeatherBorder,
    outlineVariant = DarkOutlineVariant,
    error = DarkErrorRed,
    errorContainer = DarkErrorContainer
)

@Composable
fun CharmYarTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkLeatherColors else LightLeatherColors
    CompositionLocalProvider(
        LocalLayoutDirection provides LayoutDirection.Rtl,
        LocalAtelierColors provides DefaultAtelierColors
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = CharmYarShapes,
            content = content
        )
    }
}

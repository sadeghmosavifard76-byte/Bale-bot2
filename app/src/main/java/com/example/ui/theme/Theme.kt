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
    val success: Color,
    val navBadgeRed: Color
)

private val LightBazoyarExtendedColors = AtelierColors(
    bannerGradientStart = BazoyarHeroStart,
    bannerGradientEnd = BazoyarHeroEnd,
    scrimTop = BazoyarScrimTop,
    scrimBottom = BazoyarScrimBottom,
    scrimAuthBottom = BazoyarScrimAuthBottom,
    scrimPill = BazoyarScrimPill,
    goldSpotlight = BazoyarGoldSpotlight,
    goldGrain = BazoyarTealGrain,
    stitchGoldStrong = BazoyarBorderHighlight,
    stitchGoldSoft = BazoyarBorderSoft,
    medallionStart = SaffronGoldDark,
    medallionEnd = EmeraldPrimaryLight,
    badgeBg = BazoyarGoldSpotlight,
    badgeText = BazoyarBadgeGoldText,
    onBannerTitle = BazoyarOnDarkBanner,
    onBannerSubtitle = BazoyarBannerSubtitle,
    onBannerMuted = BazoyarBannerMuted,
    goldIconTint = BazoyarGoldIconTint,
    success = OnlineGreenLight,
    navBadgeRed = BazoyarBadgeRed
)

private val DarkBazoyarExtendedColors = LightBazoyarExtendedColors.copy(
    success = OnlineGreenDark
)

val LocalAtelierColors = staticCompositionLocalOf { LightBazoyarExtendedColors }

val MaterialTheme.atelierColors: AtelierColors
    @Composable
    @ReadOnlyComposable
    get() = LocalAtelierColors.current

private val LightBazoyarColors = lightColorScheme(
    primary = EmeraldPrimaryLight,
    onPrimary = BazoyarOnDarkBanner,
    primaryContainer = EmeraldPrimaryContainerLight,
    onPrimaryContainer = OnEmeraldPrimaryContainerLight,
    secondary = EmeraldSecondaryLight,
    onSecondary = BazoyarOnDarkBanner,
    secondaryContainer = EmeraldSecondaryContainerLight,
    onSecondaryContainer = OnEmeraldSecondaryContainerLight,
    tertiary = SaffronGoldLight,
    onTertiary = BazoyarOnDarkBanner,
    tertiaryContainer = SaffronGoldContainerLight,
    onTertiaryContainer = OnSaffronGoldContainerLight,
    background = EmeraldBgLight,
    onBackground = EmeraldInkLight,
    surface = EmeraldSurfaceLight,
    onSurface = EmeraldInkLight,
    surfaceVariant = EmeraldSurfaceVariantLight,
    onSurfaceVariant = EmeraldMutedLight,
    outline = EmeraldOutlineLight,
    outlineVariant = EmeraldOutlineVariantLight,
    error = ErrorLight,
    errorContainer = ErrorContainerLight
)

private val DarkBazoyarColors = darkColorScheme(
    primary = EmeraldPrimaryDark,
    onPrimary = OnEmeraldPrimaryDark,
    primaryContainer = EmeraldPrimaryContainerDark,
    onPrimaryContainer = OnEmeraldPrimaryContainerDark,
    secondary = EmeraldSecondaryDark,
    onSecondary = OnEmeraldSecondaryDark,
    secondaryContainer = EmeraldSecondaryContainerDark,
    onSecondaryContainer = OnEmeraldSecondaryContainerDark,
    tertiary = SaffronGoldDark,
    onTertiary = OnSaffronGoldDark,
    tertiaryContainer = SaffronGoldContainerDark,
    onTertiaryContainer = OnSaffronGoldContainerDark,
    background = EmeraldBgDark,
    onBackground = EmeraldInkDark,
    surface = EmeraldSurfaceDark,
    onSurface = EmeraldInkDark,
    surfaceVariant = EmeraldSurfaceVariantDark,
    onSurfaceVariant = EmeraldMutedDark,
    outline = EmeraldOutlineDark,
    outlineVariant = EmeraldOutlineVariantDark,
    error = ErrorDark,
    errorContainer = ErrorContainerDark
)

@Composable
fun CharmYarTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkBazoyarColors else LightBazoyarColors
    val extendedColors = if (darkTheme) DarkBazoyarExtendedColors else LightBazoyarExtendedColors
    CompositionLocalProvider(
        LocalLayoutDirection provides LayoutDirection.Rtl,
        LocalAtelierColors provides extendedColors
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = CharmYarShapes,
            content = content
        )
    }
}

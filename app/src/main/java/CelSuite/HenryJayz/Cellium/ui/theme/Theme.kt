package CelSuite.HenryJayz.Cellium.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import CelSuite.HenryJayz.Cellium.core.CelliumPreferences

data class CelliumVisuals(
    val isNormalTheme: Boolean = false,
    val isLightTheme: Boolean = false,
    val primary: Color = CelViolet,
    val secondary: Color = CelMagenta,
    val tertiary: Color = CelCyanTear,
    val voidBg: Color = CelVoid,
    val surfaceBg: Color = CelDeepSpace,
    val cardBg: Color = CelCardGlass,
    val textPrimary: Color = CelTextPrimary,
    val textSecondary: Color = CelTextSecondary,
    val textMuted: Color = CelTextMuted,
    val dividerColor: Color = CelBorderSubtle,
    val glassOpacity: Float = 0.84f,
    val borderGlow: Float = 0.65f,
    val wallpaperDim: Float = 0.48f,
    val customWallpaperUri: String = "",
    val particlesEnabled: Boolean = true,
    val particleDensity: Int = 24,
    val highFpsMode: Boolean = true,
    val fontScale: Float = 1.0f,
) {
    val glassSurface: Color = if (isNormalTheme) {
        cardBg
    } else {
        surfaceBg.copy(alpha = glassOpacity.coerceIn(0.35f, 0.96f))
    }
    val activeBorder: Color = if (isNormalTheme) {
        primary.copy(alpha = if (isLightTheme) 0.55f else 0.60f)
    } else {
        primary.copy(alpha = (0.35f + borderGlow * 0.55f).coerceIn(0.25f, 0.95f))
    }
    val subtleBorder: Color = if (isNormalTheme) {
        dividerColor
    } else {
        primary.copy(alpha = (0.12f + borderGlow * 0.22f).coerceIn(0.10f, 0.42f))
    }
}

val LocalCelliumVisuals = staticCompositionLocalOf { CelliumVisuals() }

val CelliumShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun CelliumTheme(
    prefs: CelliumPreferences = CelliumPreferences(),
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val isNormal = prefs.mainThemeMode == "normal"
    val isLight = isNormal && when (prefs.normalThemeTone) {
        "light" -> true
        "dark" -> false
        else -> !systemDark
    }

    val visuals = remember(
        isNormal,
        isLight,
        prefs.themePresetId,
        prefs.customPrimaryHex,
        prefs.glassOpacity,
        prefs.borderGlow,
        prefs.wallpaperDim,
        prefs.customWallpaperUri,
        prefs.particlesEnabled,
        prefs.particleDensity,
        prefs.highFpsMode,
        prefs.fontScale,
    ) {
        val preset = CelliumThemePresets.byId(prefs.themePresetId)
        val primaryColor = if (prefs.themePresetId == "custom") {
            CelliumThemePresets.parseHexColor(prefs.customPrimaryHex, CelViolet)
        } else {
            preset.primary
        }

        if (isNormal) {
            if (isLight) {
                CelliumVisuals(
                    isNormalTheme = true,
                    isLightTheme = true,
                    primary = Color(0xFF6D28D9),
                    secondary = Color(0xFF7C3AED),
                    tertiary = Color(0xFF0284C7),
                    voidBg = Color(0xFFF8F9FA),
                    surfaceBg = Color(0xFFFFFFFF),
                    cardBg = Color(0xFFF1F3F5),
                    textPrimary = Color(0xFF111827),
                    textSecondary = Color(0xFF4B5563),
                    textMuted = Color(0xFF6B7280),
                    dividerColor = Color(0xFFE2E8F0),
                    glassOpacity = 1f,
                    borderGlow = 0f,
                    wallpaperDim = 0f,
                    customWallpaperUri = "",
                    particlesEnabled = false,
                    particleDensity = 0,
                    highFpsMode = prefs.highFpsMode,
                    fontScale = prefs.fontScale,
                )
            } else {
                // Gemini / Claude clean flat dark mode
                CelliumVisuals(
                    isNormalTheme = true,
                    isLightTheme = false,
                    primary = Color(0xFFA78BFA),
                    secondary = Color(0xFFC084FC),
                    tertiary = Color(0xFF38BDF8),
                    voidBg = Color(0xFF131314),
                    surfaceBg = Color(0xFF1B1C1E),
                    cardBg = Color(0xFF1E1F22),
                    textPrimary = Color(0xFFE8EAED),
                    textSecondary = Color(0xFFBDC1C6),
                    textMuted = Color(0xFF8E918F),
                    dividerColor = Color(0xFF2D2F33),
                    glassOpacity = 1f,
                    borderGlow = 0f,
                    wallpaperDim = 0f,
                    customWallpaperUri = "",
                    particlesEnabled = false,
                    particleDensity = 0,
                    highFpsMode = prefs.highFpsMode,
                    fontScale = prefs.fontScale,
                )
            }
        } else {
            CelliumVisuals(
                isNormalTheme = false,
                isLightTheme = false,
                primary = primaryColor,
                secondary = preset.secondary,
                tertiary = preset.tertiary,
                voidBg = preset.voidBg,
                surfaceBg = preset.surfaceBg,
                cardBg = CelCardGlass,
                textPrimary = CelTextPrimary,
                textSecondary = CelTextSecondary,
                textMuted = CelTextMuted,
                dividerColor = CelBorderSubtle,
                glassOpacity = prefs.glassOpacity,
                borderGlow = prefs.borderGlow,
                wallpaperDim = prefs.wallpaperDim,
                customWallpaperUri = prefs.customWallpaperUri,
                particlesEnabled = prefs.particlesEnabled,
                particleDensity = prefs.particleDensity,
                highFpsMode = prefs.highFpsMode,
                fontScale = prefs.fontScale,
            )
        }
    }

    val scheme = remember(visuals) {
        if (visuals.isLightTheme) {
            lightColorScheme(
                primary = visuals.primary,
                onPrimary = Color.White,
                primaryContainer = visuals.primary.copy(alpha = 0.14f),
                onPrimaryContainer = Color(0xFF4C1D95),
                secondary = visuals.secondary,
                onSecondary = Color.White,
                secondaryContainer = visuals.secondary.copy(alpha = 0.12f),
                onSecondaryContainer = Color(0xFF5B21B6),
                tertiary = visuals.tertiary,
                onTertiary = Color.White,
                background = visuals.voidBg,
                onBackground = visuals.textPrimary,
                surface = visuals.surfaceBg,
                onSurface = visuals.textPrimary,
                surfaceVariant = visuals.cardBg,
                onSurfaceVariant = visuals.textSecondary,
                outline = visuals.activeBorder,
                outlineVariant = visuals.dividerColor,
                error = Color(0xFFDC2626),
                onError = Color.White,
            )
        } else {
            darkColorScheme(
                primary = visuals.primary,
                onPrimary = Color.White,
                primaryContainer = visuals.primary.copy(alpha = 0.24f),
                onPrimaryContainer = if (visuals.isNormalTheme) visuals.textPrimary else CelSoftLavender,
                secondary = visuals.secondary,
                onSecondary = Color(0xFF1F0930),
                secondaryContainer = visuals.secondary.copy(alpha = 0.20f),
                onSecondaryContainer = Color(0xFFFBD5FF),
                tertiary = visuals.tertiary,
                onTertiary = Color(0xFF042235),
                tertiaryContainer = visuals.tertiary.copy(alpha = 0.20f),
                onTertiaryContainer = Color(0xFFBAE6FD),
                background = visuals.voidBg,
                onBackground = visuals.textPrimary,
                surface = visuals.surfaceBg,
                onSurface = visuals.textPrimary,
                surfaceVariant = if (visuals.isNormalTheme) Color(0xFF24262A) else Color(0xFF21173C),
                onSurfaceVariant = visuals.textSecondary,
                outline = visuals.activeBorder,
                outlineVariant = visuals.subtleBorder,
                error = CelDangerRed,
                onError = Color(0xFF2E0707),
                errorContainer = Color(0xFF4C1419),
                onErrorContainer = Color(0xFFFECACA),
            )
        }
    }

    CompositionLocalProvider(LocalCelliumVisuals provides visuals) {
        MaterialTheme(
            colorScheme = scheme,
            typography = CelliumTypography,
            shapes = CelliumShapes,
            content = content,
        )
    }
}

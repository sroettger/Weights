package com.tsuro.weights.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

@Immutable
data class StationDeckColors(
    val isDark: Boolean,
    val bg: Color,
    val surface1: Color,
    val surface2: Color,
    val surface3: Color,
    val border: Color,
    val borderStrong: Color,
    val text: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accent: Color,
    val accentSoft: Color,
    val accentFg: Color,
    val success: Color,
    val successSoft: Color,
    val teal: Color,
    val tealSoft: Color,
    val warning: Color,
    val warningSoft: Color,
    val danger: Color,
    val dangerSoft: Color,
)

val DarkDeckColors = StationDeckColors(
    isDark = true,
    bg = Color(0xFF0D1115),
    surface1 = Color(0xFF141A21),
    surface2 = Color(0xFF1A222B),
    surface3 = Color(0xFF232F3B),
    border = Color(0x18D3DCE5),
    borderStrong = Color(0x2CD3DCE5),
    text = Color(0xFFEEF2F6),
    textSecondary = Color(0xFF94A3B8),
    textMuted = Color(0xFF64748B),
    accent = Color(0xFF10B981),
    accentSoft = Color(0x2410B981),
    accentFg = Color(0xFF042414),
    success = Color(0xFF10B981),
    successSoft = Color(0x2410B981),
    teal = Color(0xFF38BDF8),
    tealSoft = Color(0x2438BDF8),
    warning = Color(0xFFF59E0B),
    warningSoft = Color(0x26F59E0B),
    danger = Color(0xFFEF4444),
    dangerSoft = Color(0x26EF4444),
)

val LightDeckColors = StationDeckColors(
    isDark = false,
    bg = Color(0xFFF4F3EE),
    surface1 = Color(0xFFFFFFFF),
    surface2 = Color(0xFFECEAE2),
    surface3 = Color(0xFFDFDCD2),
    border = Color(0x17141A21),
    borderStrong = Color(0x2B141A21),
    text = Color(0xFF14181D),
    textSecondary = Color(0xFF525C68),
    textMuted = Color(0xFF7B8490),
    accent = Color(0xFF0F7652),
    accentSoft = Color(0x1F0F7652),
    accentFg = Color(0xFFFFFFFF),
    success = Color(0xFF0F7652),
    successSoft = Color(0x1F0F7652),
    teal = Color(0xFF0284C7),
    tealSoft = Color(0x1F0284C7),
    warning = Color(0xFFC27803),
    warningSoft = Color(0x24C27803),
    danger = Color(0xFFDC2626),
    dangerSoft = Color(0x1FDC2626),
)

val LocalDeckColors = staticCompositionLocalOf { DarkDeckColors }

val TabularMonoStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontWeight = FontWeight.Bold,
    fontFeatureSettings = "tnum",
)

private val DeckTypography = Typography(
    headlineSmall = TextStyle(
        fontWeight = FontWeight.ExtraBold,
        fontSize = 22.sp,
        lineHeight = 27.sp,
        letterSpacing = (-0.4).sp,
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 16.sp,
        lineHeight = 21.sp,
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    labelSmall = TextStyle(
        fontWeight = FontWeight.ExtraBold,
        fontSize = 11.sp,
        letterSpacing = 0.7.sp,
    ),
)

@Composable
fun WeightsTheme(
    themeMode: String = "dark",
    content: @Composable () -> Unit,
) {
    val deckColors = if (themeMode == "light") LightDeckColors else DarkDeckColors
    val m3Scheme = if (deckColors.isDark) {
        darkColorScheme(
            primary = deckColors.accent,
            onPrimary = deckColors.accentFg,
            secondary = deckColors.teal,
            background = deckColors.bg,
            surface = deckColors.surface1,
            surfaceVariant = deckColors.surface2,
            onBackground = deckColors.text,
            onSurface = deckColors.text,
            error = deckColors.danger,
        )
    } else {
        lightColorScheme(
            primary = deckColors.accent,
            onPrimary = deckColors.accentFg,
            secondary = deckColors.teal,
            background = deckColors.bg,
            surface = deckColors.surface1,
            surfaceVariant = deckColors.surface2,
            onBackground = deckColors.text,
            onSurface = deckColors.text,
            error = deckColors.danger,
        )
    }

    CompositionLocalProvider(LocalDeckColors provides deckColors) {
        MaterialTheme(
            colorScheme = m3Scheme,
            typography = DeckTypography,
            content = content,
        )
    }
}

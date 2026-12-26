package com.github.melancholic.fintrace.core.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// What Material has no role for.
@Immutable
data class FintraceColors(
    val dark: Boolean,
    val positive: Color,
    val negative: Color,
    val income: Entry,
    val expense: Entry,
    val transfer: Entry,
    val anchor: Entry,
    val warning: Color,
    val warningSoft: Color,
    val warningBorder: Color,
    val onWarningSoft: Color,
) {
    @Immutable
    data class Entry(
        val soft: Color,
        val border: Color
    )
}

internal val LocalFintraceColors = staticCompositionLocalOf<FintraceColors> { error("Not inside FintraceTheme") }

internal val LightColors = FintraceColors(
    dark = false,
    positive = Color(0xFF1F6E36),
    negative = Color(0xFFB42318),
    income = FintraceColors.Entry(Color(0xFFEEF7F0), Color(0xFFBFDEC9)),
    expense = FintraceColors.Entry(Color(0xFFFDF2E8), Color(0xFFF1CBA8)),
    transfer = FintraceColors.Entry(Color(0xFFEEF3FC), Color(0xFFC3D4F0)),
    anchor = FintraceColors.Entry(Color(0xFFF4F2EE), Color(0xFFDEDAD2)),
    warning = Color(0xFFD97706),
    warningSoft = Color(0xFFFDF6E3),
    warningBorder = Color(0xFFE8B860),
    onWarningSoft = Color(0xFF7A4A05),
)

internal val DarkColors = FintraceColors(
    dark = true,
    positive = Color(0xFF53BE70),
    negative = Color(0xFFF9786A),
    income = FintraceColors.Entry(Color(0xFF14261A), Color(0xFF2D5539)),
    expense = FintraceColors.Entry(Color(0xFF2A1D12), Color(0xFF654024)),
    transfer = FintraceColors.Entry(Color(0xFF141F31), Color(0xFF2F4870)),
    anchor = FintraceColors.Entry(Color(0xFF232220), Color(0xFF3D3B37)),
    warning = Color(0xFFF59E0B),
    warningSoft = Color(0xFF3A2C10),
    warningBorder = Color(0xFF8A6520),
    onWarningSoft = Color(0xFFF6D58E),
)

private val INK = Color(0xFF1A1A1A)
private val PAPER = Color(0xFFF6F5F2)
private val NIGHT = Color(0xFF0A0A0A)
private val SNOW = Color(0xFFFAFAFA)

internal fun lightScheme(accent: Accent.Tone?): ColorScheme {
    val primary = accent?.strong ?: INK
    val tint = accent?.tint ?: Color(0xFFF3F1EC)
    return lightColorScheme(
        background = accent?.tint ?: PAPER,
        onBackground = INK,
        onSurface = INK,
        surfaceVariant = Color(0xFFF0EDE7),
        onSurfaceVariant = Color(0xFF5E5A52),
        outline = Color(0xFF8A857B),
        outlineVariant = Color(0xFFE6E3DC),
        error = Color(0xFFC10011),
        onError = Color.White,
        errorContainer = Color(0xFFF9E6E7),
        inverseSurface = INK,
        inverseOnSurface = PAPER,
    ).with(card = Color.White, primary = primary, onPrimary = Color.White, tint = tint)
}

internal fun darkScheme(accent: Accent.Tone?): ColorScheme {
    val primary = accent?.strong ?: Color(0xFFE5E5E5)
    val tint = accent?.tint ?: Color(0xFF404040)
    return darkColorScheme(
        background = accent?.tint ?: NIGHT,
        onBackground = SNOW,
        onSurface = SNOW,
        surfaceVariant = Color(0xFF383838),
        onSurfaceVariant = Color(0xFFA1A1A1),
        outline = Color(0xFF737373),
        outlineVariant = Color.White.copy(alpha = 0.1f),
        error = Color(0xFFFF6668),
        onError = NIGHT,
        errorContainer = Color(0xFF452828),
        inverseSurface = SNOW,
        inverseOnSurface = INK,
    ).with(card = Color(0xFF2B2B2B), primary = primary, onPrimary = NIGHT, tint = tint)
}

// The accent takes every accented role and the card every surface: Material's own violets and tones show nowhere.
private fun ColorScheme.with(
    card: Color,
    primary: Color,
    onPrimary: Color,
    tint: Color
) = copy(
    primary = primary,
    onPrimary = onPrimary,
    primaryContainer = tint,
    onPrimaryContainer = primary,
    inversePrimary = tint,
    secondary = primary,
    onSecondary = onPrimary,
    secondaryContainer = tint,
    onSecondaryContainer = primary,
    tertiary = primary,
    onTertiary = onPrimary,
    tertiaryContainer = tint,
    onTertiaryContainer = primary,
    surface = card,
    surfaceTint = card,
    surfaceBright = card,
    surfaceDim = card,
    surfaceContainerLowest = card,
    surfaceContainerLow = card,
    surfaceContainer = card,
    surfaceContainerHigh = card,
    surfaceContainerHighest = card,
    onErrorContainer = error,
)

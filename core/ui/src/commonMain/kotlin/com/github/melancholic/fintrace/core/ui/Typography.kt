package com.github.melancholic.fintrace.core.ui

import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.github.melancholic.fintrace.core.ui.resources.Res
import com.github.melancholic.fintrace.core.ui.resources.manrope
import org.jetbrains.compose.resources.Font

@Composable
internal fun fintraceTypography(): Typography {
    val manrope = FontFamily(
        manrope(FontWeight.Normal),
        manrope(FontWeight.Medium),
        manrope(FontWeight.SemiBold),
        manrope(FontWeight.Bold),
        manrope(FontWeight.ExtraBold),
    )
    return remember(manrope) { typographyOf(manrope) }
}

@Composable
private fun manrope(weight: FontWeight) = Font(
    Res.font.manrope,
    weight = weight,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
)

private fun typographyOf(family: FontFamily): Typography {
    fun style(size: Int, weight: FontWeight) = TextStyle(
        fontFamily = family,
        fontSize = size.sp,
        fontWeight = weight,
        lineHeight = if (size >= 22) 1.2.em else 1.4.em,
        letterSpacing = if (size >= 22) (-0.025).em else 0.em,
        // Figures of one width, so that they stand in columns.
        fontFeatureSettings = "tnum",
    )
    return Typography(
        displayLarge = style(36, FontWeight.ExtraBold),
        displayMedium = style(36, FontWeight.ExtraBold),
        displaySmall = style(36, FontWeight.ExtraBold),
        headlineLarge = style(24, FontWeight.ExtraBold),
        headlineMedium = style(24, FontWeight.ExtraBold),
        headlineSmall = style(22, FontWeight.ExtraBold),
        titleLarge = style(22, FontWeight.ExtraBold),
        titleMedium = style(16, FontWeight.Bold),
        titleSmall = style(15, FontWeight.Bold),
        bodyLarge = style(16, FontWeight.Normal),
        bodyMedium = style(14, FontWeight.Normal),
        bodySmall = style(13, FontWeight.Normal),
        labelLarge = style(14, FontWeight.SemiBold),
        labelMedium = style(12, FontWeight.SemiBold),
        labelSmall = style(11, FontWeight.Medium),
    )
}

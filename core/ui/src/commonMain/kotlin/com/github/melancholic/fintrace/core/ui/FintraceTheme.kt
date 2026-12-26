package com.github.melancholic.fintrace.core.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp

// Entries, controls and avatars, buttons and fields, menus, cards.
private val SHAPES = Shapes(
    extraSmall = RoundedCornerShape(7.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(17.dp),
    extraLarge = RoundedCornerShape(22.dp),
)

// Without an accent, the neutral look outside a workspace.
@Composable
fun FintraceTheme(
    accent: Accent? = null,
    dark: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val scheme = remember(accent, dark) { if (dark) darkScheme(accent?.dark) else lightScheme(accent?.light) }
    CompositionLocalProvider(LocalFintraceColors provides if (dark) DarkColors else LightColors) {
        MaterialTheme(colorScheme = scheme, shapes = SHAPES, typography = fintraceTypography(), content = content)
    }
}

object FintraceTheme {
    val colors: FintraceColors
        @Composable @ReadOnlyComposable
        get() = LocalFintraceColors.current
}

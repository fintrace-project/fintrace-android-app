package com.github.melancholic.fintrace.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.painterResource

// The name beside it says the same, so a screen reader skips it.
@Composable
fun EntityIcon(
    id: String,
    name: String,
    icon: String?,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
) {
    val accent = accentOf(id)
    val tone = if (FintraceTheme.colors.dark) accent.dark else accent.light
    Box(
        modifier.size(size).background(tone.tint, MaterialTheme.shapes.small).clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        val picture = catalogIcon(icon)?.picture
        if (picture != null) {
            Icon(painterResource(picture), contentDescription = null, Modifier.fillMaxSize(0.55f), tint = tone.strong)
        } else {
            // In the box's measure, not the phone's text size: the box does not grow.
            val letters = with(LocalDensity.current) { (size * 0.36f).toSp() }
            Text(
                initials(name),
                color = tone.strong,
                fontSize = letters,
                lineHeight = letters,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

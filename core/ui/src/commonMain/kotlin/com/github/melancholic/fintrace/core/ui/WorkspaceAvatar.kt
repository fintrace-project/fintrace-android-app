package com.github.melancholic.fintrace.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.github.melancholic.fintrace.core.domain.WorkspaceId

// Filled, where an entity's icon is pale: a workspace's colour is how it is told. The name beside it says the same.
@Composable
fun WorkspaceAvatar(
    id: WorkspaceId,
    name: String,
    modifier: Modifier = Modifier
) {
    val accent = accentOf(id)
    val dark = FintraceTheme.colors.dark
    val tone = if (dark) accent.dark else accent.light
    Box(
        modifier.size(40.dp).background(tone.strong, MaterialTheme.shapes.small).clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        // In the box's measure, not the phone's text size: the box does not grow.
        val letters = with(LocalDensity.current) { 14.dp.toSp() }
        Text(
            initials(name),
            color = if (dark) tone.tint else Color.White,
            fontSize = letters,
            lineHeight = letters,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            softWrap = false,
        )
    }
}

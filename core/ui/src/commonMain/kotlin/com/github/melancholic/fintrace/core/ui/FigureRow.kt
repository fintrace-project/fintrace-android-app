package com.github.melancholic.fintrace.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.max

// What the text keeps beside the figure, in units of the phone's small text. `sp` would not do: large sizes grow less.
private const val TEXT_WIDTH_IN_LETTERS = 9
private val LETTER = 12.sp

// An icon, what it stands for, and a figure at the right edge. Where the text would be squeezed, the figure goes under it.
@Composable
fun FigureRow(
    icon: @Composable () -> Unit,
    text: @Composable () -> Unit,
    figure: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    gap: Dp = 14.dp,
    keepAtEdge: Boolean = false,
) {
    Layout(listOf(icon, text, figure), modifier) { (icons, texts, figures), constraints ->
        val space = gap.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val iconPlaced = icons.single().measure(loose)
        val start = iconPlaced.width + space
        val free = (constraints.maxWidth - start).coerceAtLeast(0)
        val figurePlaced = figures.single().measure(loose.copy(maxWidth = free))
        val beside = free - figurePlaced.width - space
        val below = beside < TEXT_WIDTH_IN_LETTERS * LETTER.roundToPx()
        val textPlaced = texts.single().measure(loose.copy(maxWidth = if (below) free else beside))

        val content = if (below) textPlaced.height + figurePlaced.height else max(textPlaced.height, figurePlaced.height)
        val height = max(max(iconPlaced.height, content), constraints.minHeight)
        layout(constraints.maxWidth, height) {
            iconPlaced.placeRelative(0, (height - iconPlaced.height) / 2)
            if (below) {
                val top = (height - content) / 2
                textPlaced.placeRelative(start, top)
                val left = if (keepAtEdge) constraints.maxWidth - figurePlaced.width else start
                figurePlaced.placeRelative(left, top + textPlaced.height)
            } else {
                textPlaced.placeRelative(start, (height - textPlaced.height) / 2)
                figurePlaced.placeRelative(constraints.maxWidth - figurePlaced.width, (height - figurePlaced.height) / 2)
            }
        }
    }
}

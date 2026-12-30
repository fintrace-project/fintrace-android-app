package com.github.melancholic.fintrace.feature.statistics

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import com.github.melancholic.fintrace.core.domain.Money
import com.github.melancholic.fintrace.core.ui.formatAxisAmount

private val PLOT_HEIGHT = 150.dp
private val GAP = 6.dp

internal data class ItemLabel(
    val item: Int,
    val text: String
)

internal class PlacedLabel(
    val text: TextLayoutResult,
    val at: Offset,
    val picked: Boolean
) {
    val bounds get() = Rect(at, text.size.toSize())
}

// The labels as measured: the room they take is known before the chart has a size.
internal class ChartTexts(
    density: Density,
    private val axis: Axis,
    private val amounts: List<TextLayoutResult>,
    private val labels: Map<Int, TextLayoutResult>,
    private val selected: Pair<Int, TextLayoutResult>?
) {
    private val gap = with(density) { GAP.toPx() }
    private val line = amounts.maxOf { it.size.height }
    private val left = amounts.maxOf { it.size.width } + gap

    // Kept clear for the amounts, at the left.
    val edge: Dp = with(density) { left.toDp() }

    // An amount stands on its step's line, so the top one needs a line of text above the plot.
    val height: Dp = with(density) { (2 * (line + gap)).toDp() } + PLOT_HEIGHT

    fun plot(items: Int, size: Size) = Plot(Rect(left, line + gap, size.width, size.height - line - gap), axis, items)

    fun placed(plot: Plot, size: Size): List<PlacedLabel> {
        fun span(item: Int, text: TextLayoutResult): Span? {
            val room = size.width - text.size.width
            if (room < 0) return null
            val start = (plot.centre(item) - text.size.width / 2f).coerceIn(0f, room)
            return Span(item, start, start + text.size.width)
        }
        val picked = selected?.let { (item, text) -> span(item, text) }
        val top = size.height - line
        val named = withRoom(labels.mapNotNull { (item, text) -> span(item, text) }, picked, gap).map {
            if (it === picked) {
                PlacedLabel(selected.second, Offset(it.start, top), picked = true)
            } else {
                PlacedLabel(labels.getValue(it.item), Offset(it.start, top), picked = false)
            }
        }
        return named + axis.steps.zip(amounts) { step, text ->
            PlacedLabel(text, Offset(0f, plot.y(step) - text.size.height), picked = false)
        }
    }
}

@Composable
internal fun rememberChartTexts(
    axis: Axis,
    currency: String,
    labels: List<ItemLabel>,
    selected: ItemLabel?
): ChartTexts {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val style = MaterialTheme.typography.labelSmall
    return remember(measurer, density, style, axis, currency, labels, selected) {
        fun measured(text: String, weight: FontWeight? = style.fontWeight) =
            measurer.measure(text, style.copy(fontWeight = weight), softWrap = false, maxLines = 1)
        ChartTexts(
            density,
            axis,
            axis.steps.map { measured(formatAxisAmount(Money(it, currency))) },
            labels.associate { it.item to measured(it.text) },
            selected?.let { it.item to measured(it.text, FontWeight.Bold) },
        )
    }
}

// The room an item's label takes along the edge, in pixels.
internal data class Span(
    val item: Int,
    val start: Float,
    val end: Float
)

// Every label, or every second, or every third… Where labels still touch, the selected one goes before the first,
// the first before the last, and the last before the others.
internal fun withRoom(
    spans: List<Span>,
    selected: Span?,
    gap: Float
): List<Span> {
    fun touch(one: Span, other: Span) = one.start < other.end + gap && other.start < one.end + gap

    fun List<Span>.with(span: Span) = filterNot { touch(it, span) } + span

    // The last one apart: it may stand closer than the rest, as the 31st does to the 29th, and would thin them all.
    val others = spans.dropLast(1)
    val spread = (1..others.size).asSequence()
        .map { every -> others.filterIndexed { index, _ -> index % every == 0 } }
        .firstOrNull { kept -> kept.zipWithNext().none { (one, next) -> touch(one, next) } }
        .orEmpty()
    val last = spans.lastOrNull()?.takeUnless { spread.isNotEmpty() && touch(spread.first(), it) }
    val kept = if (last == null) spread else spread.with(last)
    return if (selected == null) kept else kept.with(selected)
}

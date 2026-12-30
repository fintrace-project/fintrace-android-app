package com.github.melancholic.fintrace.feature.statistics

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import com.github.melancholic.fintrace.core.domain.Amount
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

// What a screen reader gets, the canvas having nothing for it.
internal sealed interface Reading {
    // One element moved an item at a time, for more items than anyone would step through. [state] is the picked item,
    // or the last one while none is.
    data class Adjustable(
        val name: String,
        val state: String
    ) : Reading

    // An element for each item.
    class Elements(
        val text: (Int) -> String
    ) : Reading
}

// Where the marks go: each item has an equal share of the width.
internal class Plot(
    val area: Rect,
    private val axis: Axis,
    private val items: Int
) {
    val itemWidth = area.width / items.coerceAtLeast(1)

    fun centre(item: Int) = area.left + itemWidth * (item + 0.5f)

    fun y(amount: Amount) = area.bottom - area.height * position(amount, axis.low, axis.high)

    fun nearest(x: Float) = floor((x - area.left) / itemWidth).toInt().coerceIn(0, items - 1)
}

// The steps and the labels around [marks], as high as they need. [labels] are those to show where there is room, in the
// items' order; the picked item has its own whatever stood there.
@Composable
internal fun ChartFrame(
    axis: Axis,
    currency: String,
    items: Int,
    labels: List<ItemLabel>,
    selected: ItemLabel?,
    onSelect: (Int) -> Unit,
    reading: Reading,
    modifier: Modifier = Modifier,
    marks: DrawScope.(Plot) -> Unit,
) {
    val texts = rememberChartTexts(axis, currency, labels, selected)
    val line = MaterialTheme.colorScheme.outlineVariant
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val strong = MaterialTheme.colorScheme.onSurface
    Box(
        modifier.fillMaxWidth().height(texts.height)
            .pickedByTouch(items, onSelect) { x, size -> texts.plot(items, size).nearest(x) }
            .then(if (reading is Reading.Adjustable) Modifier.adjustable(reading, items, selected?.item, onSelect) else Modifier),
    ) {
        Canvas(Modifier.matchParentSize()) {
            val plot = texts.plot(items, size)
            axis.steps.forEach { drawLine(line, Offset(0f, plot.y(it)), Offset(size.width, plot.y(it)), 1.dp.toPx()) }
            marks(plot)
            texts.placed(plot, size).forEach { drawText(it.text, if (it.picked) strong else quiet, it.at) }
        }
        if (reading is Reading.Elements) {
            Row(Modifier.matchParentSize().padding(start = texts.edge).selectableGroup()) {
                repeat(items) { item ->
                    Box(Modifier.weight(1f).fillMaxHeight().element(reading.text(item), item == selected?.item) { onSelect(item) })
                }
            }
        }
    }
}

// A tap, or a slide once it is clearly sideways: Compose's own drag detector looks at one axis alone, and would take a
// quick vertical flick with some sideways drift from the page.
@Composable
internal fun Modifier.pickedByTouch(
    items: Int,
    onSelect: (Int) -> Unit,
    itemAt: (Float, Size) -> Int
): Modifier {
    // Picking an item draws the chart anew, which must not end the slide that did it.
    val select by rememberUpdatedState(onSelect)
    val item by rememberUpdatedState(itemAt)
    if (items == 0) return this
    return pointerInput(items) {
        awaitEachGesture {
            val down = awaitFirstDown()
            var sliding = false
            var picked: Int? = null
            fun pick(x: Float) {
                val next = item(x, size.toSize())
                if (next != picked) select(next)
                picked = next
            }
            while (true) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                // Consumed by the page, which is scrolling.
                if (change == null || change.isConsumed) break
                val moved = change.position - down.position
                if (!sliding && moved.getDistance() > viewConfiguration.touchSlop) {
                    if (abs(moved.x) <= abs(moved.y)) break
                    sliding = true
                }
                if (sliding || change.changedToUp()) {
                    pick(change.position.x)
                    change.consume()
                }
                if (!change.pressed) break
            }
        }
    }
}

internal fun Modifier.adjustable(
    reading: Reading.Adjustable,
    items: Int,
    selected: Int?,
    onSelect: (Int) -> Unit
): Modifier = semantics {
    contentDescription = reading.name
    stateDescription = reading.state
    if (items > 1) {
        val last = items - 1
        val current = selected ?: last
        progressBarRangeInfo = ProgressBarRangeInfo(current.toFloat(), 0f..last.toFloat(), steps = items - 2)
        setProgress { to ->
            // Outward, so that less than a whole item still moves by one: between two there are no steps to announce.
            val next = (if (to > current) ceil(to) else floor(to)).toInt().coerceIn(0, last)
            if (next != current) onSelect(next)
            next != current
        }
    }
}

// Its touches are the chart's.
private fun Modifier.element(
    text: String,
    picked: Boolean,
    onPick: () -> Unit
): Modifier = semantics {
    contentDescription = text
    selected = picked
    role = Role.RadioButton
    onClick {
        onPick()
        true
    }
}

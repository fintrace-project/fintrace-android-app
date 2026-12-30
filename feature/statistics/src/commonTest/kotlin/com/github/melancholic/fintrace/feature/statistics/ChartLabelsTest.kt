package com.github.melancholic.fintrace.feature.statistics

import kotlin.test.Test
import kotlin.test.assertEquals

class ChartLabelsTest {
    // [count] labels of [width], one every ten.
    private fun row(count: Int, width: Float) = List(count) { Span(it, it * 10f, it * 10f + width) }

    private fun shown(spans: List<Span>, selected: Span? = null) = withRoom(spans, selected, gap = 2f).map { it.item }.sorted()

    @Test
    fun `labels with room all stay`() {
        assertEquals(listOf(0, 1, 2, 3, 4, 5), shown(row(6, width = 8f)))
        assertEquals(emptyList(), shown(emptyList()))
    }

    @Test
    fun `labels too long thin out evenly and the last one stays`() {
        assertEquals(listOf(0, 2, 4, 6), shown(row(7, width = 15f)))
        assertEquals(listOf(0, 2, 5), shown(row(6, width = 15f)))
    }

    @Test
    fun `a last one closer than the rest takes the place of its neighbour alone`() {
        assertEquals(listOf(0, 1, 2, 3, 5), shown(row(5, width = 8f) + Span(5, 44f, 52f)))
    }

    @Test
    fun `the selected one takes the place of those it would touch`() {
        val row = row(6, width = 8f)
        assertEquals(listOf(0, 1, 2, 3, 4, 5), shown(row, selected = row[3]))
        // Wider when picked.
        assertEquals(listOf(0, 1, 3, 4, 5), shown(row, selected = Span(3, 28f, 38f)))
        // Items the row has no label for.
        assertEquals(listOf(0, 1, 4, 5, 9), shown(row, selected = Span(9, 24f, 34f)))
        assertEquals(listOf(2, 3, 4, 5, 9), shown(row, selected = Span(9, 4f, 14f)))
    }

    @Test
    fun `with room for one alone the first stays`() {
        assertEquals(listOf(0), shown(row(3, width = 40f)))
    }
}

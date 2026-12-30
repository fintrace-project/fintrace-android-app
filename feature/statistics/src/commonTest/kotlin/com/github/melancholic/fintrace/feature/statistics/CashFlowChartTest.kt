package com.github.melancholic.fintrace.feature.statistics

import androidx.compose.ui.geometry.Rect
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.Flows
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private fun units(value: Long) = Amount(value * 10_000)

private fun flows(income: Long?, expenses: Long?) = Flows(income?.let(::units), expenses?.let(::units), null, null)

class CashFlowChartTest {
    // 50 wide a month and 100 high for 100 units, columns 15 wide with 2 between them.
    private fun columns(vararg months: Flows, itemWidth: Int = 50) = cashFlowColumns(
        months.toList(),
        Plot(Rect(10f, 0f, 10f + itemWidth * months.size, 100f), axisOf(listOf(units(100))), months.size),
        widest = 15f,
        space = 2f,
    )

    @Test
    fun `income stands left of the month's middle and expenses right, both upward`() {
        assertEquals(
            listOf(
                Column(0, income = true, Rect(19f, 0f, 34f, 100f)),
                Column(0, income = false, Rect(36f, 50f, 51f, 100f)),
                Column(1, income = true, Rect(69f, 75f, 84f, 100f)),
                Column(1, income = false, Rect(86f, 0f, 101f, 100f)),
            ),
            columns(flows(100, 50), flows(25, 100)),
        )
    }

    @Test
    fun `no rate and nothing draw no column`() {
        assertEquals(listOf(Column(0, income = false, Rect(36f, 50f, 51f, 100f))), columns(flows(null, 50)))
        assertEquals(emptyList(), columns(flows(0, 0), flows(null, null)))
        assertEquals(emptyList(), columns())
    }

    @Test
    fun `narrow months keep both columns inside their own`() {
        val drawn = columns(*Array(24) { flows(100, 100) }, itemWidth = 10)
        assertEquals(48, drawn.size)
        drawn.forEach {
            val left = 10f + 10f * it.month
            assertTrue(it.bounds.left >= left && it.bounds.right <= left + 10f && it.bounds.width > 0f, "$it")
        }
        drawn.chunked(2).forEach { (came, went) -> assertTrue(came.bounds.right < went.bounds.left) }
    }
}

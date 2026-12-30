package com.github.melancholic.fintrace.feature.statistics

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.ui.FintraceTheme
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private val MONTHS = listOf("Aug", "Sep", "Oct", "Nov", "Dec", "Jan")

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "en-rUS-w380dp-h891dp-xhdpi", application = Application::class)
class ChartFrameTest {
    private var selected by mutableStateOf<Int?>(null)
    private val picked = mutableListOf<Int>()
    private val scroll = ScrollState(0)

    @Before
    fun registerActivity() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app.packageName, ComponentActivity::class.java.name))
    }

    private fun ComposeUiTest.chart(items: Int, reading: () -> Reading) = setContent {
        FintraceTheme {
            Column(Modifier.verticalScroll(scroll)) {
                ChartFrame(
                    axis = axisOf(listOf(Amount(30_000_000))),
                    currency = "EUR",
                    items = items,
                    labels = emptyList(),
                    selected = selected?.let { ItemLabel(it, "$it") },
                    onSelect = {
                        picked += it
                        selected = it
                    },
                    reading = reading(),
                    modifier = Modifier.width(348.dp).testTag("chart"),
                ) {}
                Spacer(Modifier.height(2_000.dp))
            }
        }
    }

    private fun ComposeUiTest.months() = chart(6) { Reading.Elements { "${MONTHS[it]}, income and expenses" } }

    private fun ComposeUiTest.days(count: Int = 31) =
        chart(count) { Reading.Adjustable("Balance by day", "Day ${(selected ?: (count - 1)) + 1}") }

    private fun ComposeUiTest.touch(gesture: TouchInjectionScope.() -> Unit) {
        onNodeWithTag("chart").performTouchInput(gesture)
        waitForIdle()
    }

    private fun TouchInjectionScope.at(x: Float, y: Float) = Offset(width * x, height * y)

    @Test
    fun `a tap picks the nearest item`() = runComposeUiTest {
        months()
        touch { click(at(0.99f, 0.5f)) }
        touch { click(at(0.01f, 0.9f)) }
        assertEquals(listOf(5, 0), picked)
    }

    @Test
    fun `a slide picks every item it passes once`() = runComposeUiTest {
        months()
        touch { swipe(at(0.99f, 0.5f), at(0.2f, 0.55f), 400) }
        assertEquals(listOf(5, 4, 3, 2, 1, 0), picked)
        assertEquals(0, scroll.value)
    }

    @Test
    fun `a slide keeps picking once the finger drifts up`() = runComposeUiTest {
        months()
        touch {
            down(at(0.95f, 0.9f))
            repeat(5) { moveBy(Offset(-width * 0.04f, 0f)) }
            repeat(5) { moveBy(Offset(0f, -height * 0.1f)) }
            moveTo(at(0.2f, 0.4f))
            up()
        }
        assertEquals(0, picked.last())
        assertEquals(0, scroll.value)
    }

    @Test
    fun `a vertical drag scrolls the page and picks nothing`() = runComposeUiTest {
        months()
        touch { swipe(at(0.6f, 0.9f), at(0.6f, -0.6f), 400) }
        assertEquals(emptyList(), picked)
        assertTrue(scroll.value > 0)
    }

    @Test
    fun `a quick flick that is mostly vertical scrolls the page`() = runComposeUiTest {
        months()
        // Each move is past the slop both ways, so the first of them has to decide.
        touch {
            down(at(0.7f, 0.9f))
            repeat(5) { moveBy(Offset(-viewConfiguration.touchSlop * 2, -viewConfiguration.touchSlop * 4)) }
            up()
        }
        assertEquals(emptyList(), picked)
        assertTrue(scroll.value > 0)
    }

    @Test
    fun `a chart of nothing cannot be picked from`() = runComposeUiTest {
        days(count = 0)
        touch { click(center) }
        assertEquals(emptyList(), picked)
    }

    private fun ComposeUiTest.adjust(to: Float) {
        onNodeWithTag("chart").performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(to)) }
        waitForIdle()
    }

    @Test
    fun `a screen reader moves one day at a time from the last`() = runComposeUiTest {
        days()
        onNodeWithContentDescription("Balance by day").assert(hasStateDescription("Day 31"))
        val range = onNodeWithTag("chart").fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        // How far a screen reader goes at once.
        assertEquals(1f, range.range.endInclusive / (range.steps + 1))
        adjust(29f)
        onNodeWithContentDescription("Balance by day").assert(hasStateDescription("Day 30"))
        assertEquals(listOf(29), picked)
    }

    @Test
    fun `between two days a small adjustment is enough`() = runComposeUiTest {
        days(count = 2)
        // A range without steps between its ends is moved by a twentieth.
        adjust(0.95f)
        adjust(0.05f)
        assertEquals(listOf(0, 1), picked)
    }

    @Test
    fun `a screen reader finds each month and picks it`() = runComposeUiTest {
        selected = 5
        months()
        onNodeWithContentDescription("Jan", substring = true).assertIsSelected()
        onNodeWithContentDescription("Oct", substring = true).assertIsNotSelected().performSemanticsAction(SemanticsActions.OnClick)
        waitForIdle()
        onNodeWithContentDescription("Oct", substring = true).assertIsSelected()
        assertEquals(listOf(2), picked)
    }

    @Test
    fun `an element lies where a tap picks its month`() = runComposeUiTest {
        months()
        MONTHS.forEach { onNodeWithContentDescription(it, substring = true).performClick() }
        waitForIdle()
        assertEquals(listOf(0, 1, 2, 3, 4, 5), picked)
    }

    // A card on a narrow phone, with nothing picked and then each item in turn.
    private fun ComposeUiTest.eachLayout(
        labels: List<ItemLabel>,
        items: List<ItemLabel>,
        fewest: Int
    ) {
        var pick by mutableStateOf<ItemLabel?>(null)
        lateinit var texts: ChartTexts
        val axis = axisOf(listOf(Amount(-250_000_000_000), Amount(990_000_000_000)))
        setContent { FintraceTheme { texts = rememberChartTexts(axis, "EUR", labels, pick) } }
        for (item in listOf(null) + items) {
            pick = item
            waitForIdle()
            val size = with(density) { Size(288.dp.toPx(), texts.height.toPx()) }
            val plot = texts.plot(items.size, size)
            val placed = texts.placed(plot, size)
            noneTouch(plot, placed, size)
            assertTrue(placed.size >= axis.steps.size + fewest, "${placed.size} labels with $item picked")
        }
    }

    private fun noneTouch(
        plot: Plot,
        labels: List<PlacedLabel>,
        size: Size
    ) = labels.forEachIndexed { i, label ->
        val one = label.bounds
        assertFalse(label.text.hasVisualOverflow)
        assertTrue(one.left >= 0 && one.top >= 0 && one.right <= size.width && one.bottom <= size.height, "$one in $size")
        assertFalse(one.overlaps(plot.area), "$one over the marks in ${plot.area}")
        labels.drop(i + 1).forEach { assertFalse(one.overlaps(it.bounds), "$one over ${it.bounds}") }
    }

    private val months = MONTHS.mapIndexed(::ItemLabel)
    private val days = List(31) { ItemLabel(it, "${it + 1}") }

    @Test
    fun `at the largest text no label touches another or the marks`() {
        RuntimeEnvironment.setFontScale(2f)
        runComposeUiTest { eachLayout(months, months, fewest = 2) }
    }

    @Test
    fun `days stay apart at the largest text`() {
        RuntimeEnvironment.setFontScale(2f)
        runComposeUiTest { eachLayout(days.filter { it.item % 7 == 0 || it.item == 30 }, days, fewest = 2) }
    }

    @Test
    fun `at the usual text a label is left out only beside the picked day`() = runComposeUiTest {
        eachLayout(days.filter { it.item % 7 == 0 || it.item == 30 }, days, fewest = 4)
    }
}

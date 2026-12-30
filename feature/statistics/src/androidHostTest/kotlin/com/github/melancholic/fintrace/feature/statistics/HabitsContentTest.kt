package com.github.melancholic.fintrace.feature.statistics

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.fakes.FakeWorld
import com.github.melancholic.fintrace.core.fakes.Scenario
import com.github.melancholic.fintrace.core.ui.FintraceTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.YearMonth
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private val JANUARY = Period.Month(YearMonth(2027, 1))
private val FEBRUARY = Period.Month(YearMonth(2027, 2))
private val YEAR = Period.Year(2026)

private fun habitsOf(
    period: Period = JANUARY,
    year: Int = 2027,
    scenario: Scenario = Scenario.STATISTICS,
    days: Boolean = true,
    stopped: Stopped? = null,
): HabitsState = runBlocking {
    val world = FakeWorld(scenario)
    val workspace = world.ledger.openWorkspace().first()!!
    val id = workspace.id
    val accounts = world.ledger.accounts(id).first()
    val filter = StatisticsFilter()
    val daysOf = period as? Period.Dated ?: Period.Year(year)
    val statistics = world.statistics
    habitsState(
        StatisticsPick(id, period, filter, world.clock.today.value, accounts, workspace.defaultCurrency),
        HabitsAnswers(
            statistics.days(id, daysOf, filter).first().takeIf { days },
            statistics.weekdays(id, period, filter).first(),
            statistics.cashFlow(id, period, filter).first(),
            statistics.cashFlow(id, Period.AllTime, filter).first(),
        ),
        accounts,
        year = year,
        stopped = stopped,
    )
}

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "en-rUS-w412dp-h891dp-xhdpi", application = Application::class)
class HabitsContentTest {
    private var state by mutableStateOf<HabitsState?>(null)
    private val years = mutableListOf<Int>()

    @Before
    fun registerActivity() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app.packageName, ComponentActivity::class.java.name))
    }

    private fun ComposeUiTest.page(shown: HabitsState = habitsOf()) {
        state = shown
        setContent {
            FintraceTheme {
                HabitsContent(state, HabitsActions(back = {}, year = { years += it }, period = {}, filter = {}, refresh = {}))
            }
        }
    }

    private fun ComposeUiTest.day(start: String) = onNodeWithContentDescription(start, substring = true)

    private fun ComposeUiTest.spoken(part: String) = onAllNodesWithContentDescription(part, substring = true).fetchSemanticsNodes().size

    private fun ComposeUiTest.texts(part: String) = onAllNodesWithText(part, substring = true).fetchSemanticsNodes().size

    private fun ComposeUiTest.row(month: String) = onNodeWithContentDescription("Spending in $month 2026, by day")

    private fun reads(part: String) = SemanticsMatcher("reads $part") {
        part in it.config.getOrElse(SemanticsProperties.StateDescription) { "" }
    }

    @Test
    fun `a day of a month is read with its date and amount`() = runComposeUiTest {
        page()

        assertEquals(31, spoken(" January, "))
        day("Saturday 16 January, €").assertExists()
    }

    @Test
    fun `the month is a calendar from Monday, its days tall enough for a finger`() = runComposeUiTest {
        page()

        val friday = day("Friday 1 January").getUnclippedBoundsInRoot()
        val monday = day("Monday 4 January").getUnclippedBoundsInRoot()

        assertTrue(monday.left < friday.left)
        assertTrue(monday.top > friday.top)
        assertTrue(friday.bottom - friday.top >= 48.dp)
    }

    @Test
    fun `a day picked stands above the calendar until it is cleared`() = runComposeUiTest {
        page()
        assertEquals(1, texts("Tap a day to read it"))

        day("Saturday 16 January").performScrollTo().performClick()
        waitForIdle()

        assertEquals(1, texts("Saturday 16 January"))
        assertEquals(0, texts("Tap a day"))

        onNodeWithText("Clear the day").performScrollTo().performClick()
        waitForIdle()

        assertEquals(0, texts("Saturday 16 January"))
    }

    @Test
    fun `a day not come is read as that, and cannot be picked`() = runComposeUiTest {
        page(habitsOf(FEBRUARY))

        day("Thursday 4 February, not come yet").assertHasNoClickAction()
    }

    @Test
    fun `a year has a row a month, each moved a day at a time`() = runComposeUiTest {
        page(habitsOf(YEAR))

        assertEquals(12, spoken("Spending in "))
        row("December").assert(reads("Thursday, 31 December 2026"))

        row("December").performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(29.5f) }
        waitForIdle()

        row("December").assert(reads("Wednesday, 30 December 2026, "))
        assertEquals(1, texts("Wednesday, 30 December 2026"))
    }

    @Test
    fun `a tap picks the nearest day of a month's row, and a vertical drag none`() = runComposeUiTest {
        page(habitsOf(YEAR))

        row("December").performScrollTo().performTouchInput {
            down(Offset(width - 2f, centerY))
            moveBy(Offset(0f, -200f))
            up()
        }
        waitForIdle()
        assertEquals(1, texts("Slide along a month"))

        row("December").performScrollTo().performTouchInput {
            down(Offset(width - 2f, centerY))
            up()
        }
        waitForIdle()
        assertEquals(1, texts("Thursday, 31 December 2026"))
    }

    @Test
    fun `all time shows one year, its arrows labelled and shut at the ends`() = runComposeUiTest {
        page(habitsOf(Period.AllTime))

        onNodeWithText("2027").assertExists()
        onNodeWithContentDescription("The year after").assertIsNotEnabled()
        onNodeWithContentDescription("The year before").performClick()
        waitForIdle()

        assertEquals(listOf(2026), years)
    }

    @Test
    fun `the weekdays come with Core's average day`() = runComposeUiTest {
        page()

        onNodeWithText("on an average day").assertExists()
        day("Saturday, €").assertExists()
    }

    @Test
    fun `a card without its answer says so, and the other shows`() = runComposeUiTest {
        page(habitsOf(days = false, stopped = Stopped.Offline))

        onNodeWithText("Not on the phone").assertExists()
        day("Saturday, €").assertExists()
    }

    // The dark theme's shades grow lighter, so the words cannot say darker.
    @Test
    fun `the legend speaks of the colour's strength`() = runComposeUiTest {
        page()

        onNodeWithContentDescription("The stronger the colour, the more was spent").assertExists()
    }

    @Test
    fun `one account picked brings no note of transfers, which the days never count`() = runComposeUiTest {
        val shown = habitsOf()
        val one = shown.pick.accounts.first().id
        page(shown.copy(pick = shown.pick.copy(filter = StatisticsFilter(setOf(one)))))

        assertEquals(0, texts("Transfers"))
    }

    // WCAG's ratio of two luminances.
    private fun contrast(a: Color, b: Color): Float {
        val (high, low) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (high + 0.05f) / (low + 0.05f)
    }

    @Test
    fun `a day's number can be read on every shade, light and dark`() = runComposeUiTest {
        val failed = mutableListOf<String>()
        setContent {
            listOf(false, true).forEach { dark ->
                FintraceTheme(dark = dark) {
                    val colors = MaterialTheme.colorScheme
                    (1..4).forEach { level ->
                        val fill = shade(level, FintraceTheme.colors.negative, colors.surface)
                        val text = if (level == 4) colors.onPrimary else colors.onSurface
                        if (contrast(fill, text) < 4.5f) failed += "$dark $level ${contrast(fill, text)}"
                    }
                }
            }
        }
        waitForIdle()

        assertEquals(emptyList(), failed)
    }
}

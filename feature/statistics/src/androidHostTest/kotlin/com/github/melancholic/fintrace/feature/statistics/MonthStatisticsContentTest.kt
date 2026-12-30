package com.github.melancholic.fintrace.feature.statistics

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.Flows
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.Ratio
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.fakes.FakeWorld
import com.github.melancholic.fintrace.core.fakes.Scenario
import com.github.melancholic.fintrace.core.ui.FintraceTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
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

private val MARCH = YearMonth(2027, 3)
private val FEBRUARY = YearMonth(2027, 2)
private val JANUARY = YearMonth(2027, 1)
private val DECEMBER = YearMonth(2026, 12)

private fun flows(
    income: Long,
    expenses: Long,
    ratio: Long?
) = Flows(
    Amount(income * 10_000),
    Amount(expenses * 10_000),
    Amount((income - expenses) * 10_000),
    ratio?.let(::Ratio),
)

private val ROWS = listOf(
    MonthRow(MARCH, flows(2_300, 1_820, 2_087)),
    MonthRow(FEBRUARY, null),
    MonthRow(JANUARY, flows(2_000, 2_310, -1_550)),
    MonthRow(DECEMBER, flows(2_600, 2_380, null)),
)

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "en-rUS-w380dp-h891dp-xhdpi", application = Application::class)
class MonthStatisticsContentTest {
    private val months = mutableListOf<YearMonth>()

    @Before
    fun registerActivity() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app.packageName, ComponentActivity::class.java.name))
    }

    // Today is past the rows' months unless said: none of them is running.
    private fun state(
        period: Period = Period.AllTime,
        rows: List<MonthRow>? = ROWS,
        today: LocalDate = LocalDate(2027, 4, 1),
        filter: StatisticsFilter = StatisticsFilter(),
    ): MonthStatisticsState = runBlocking {
        val world = FakeWorld(Scenario.STATISTICS)
        val workspace = world.ledger.openWorkspace().first()!!
        val accounts = world.ledger.accounts(workspace.id).first()
        val pick = StatisticsPick(
            workspace.id,
            period,
            filter,
            today,
            accounts,
            workspace.defaultCurrency,
        )
        MonthStatisticsState(pick, listedPeriod(period), rows?.let { MonthFigures("EUR", it) })
    }

    private fun ComposeUiTest.page(shown: MonthStatisticsState = state()) {
        val actions = MonthStatisticsActions({}, { months += it }, {}, {}, {})
        setContent { FintraceTheme { MonthStatisticsContent(shown, actions) } }
    }

    private fun ComposeUiTest.row(month: String) = onNodeWithContentDescription("$month,", substring = true)

    private fun ComposeUiTest.texts(text: String) = onAllNodesWithText(text, substring = true).fetchSemanticsNodes().size

    private fun ComposeUiTest.spoken(part: String) = onAllNodesWithContentDescription(part, substring = true).fetchSemanticsNodes().size

    @Test
    fun `a month reads in one piece, with exact amounts and the share kept`() = runComposeUiTest {
        page()

        onNodeWithContentDescription("March 2027, left over +€480.00, income €2,300.00, expenses €1,820.00, 21% kept")
            .assertExists()
        assertTrue(row("March 2027").getUnclippedBoundsInRoot().top < row("January 2027").getUnclippedBoundsInRoot().top)
    }

    @Test
    fun `each year has its heading`() = runComposeUiTest {
        page()

        onNodeWithText("2027").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        onNodeWithText("2026").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
    }

    @Test
    fun `a month that spent more says so, with or without a share`() = runComposeUiTest {
        val older = ROWS.map { it.copy(flows = it.flows?.copy(netRatio = null)) }
        page(state(rows = older))

        onNodeWithContentDescription(
            "January 2027, left over −€310.00, income €2,000.00, expenses €2,310.00, spent more than came in",
        ).assertExists()
        onNodeWithContentDescription("March 2027, left over +€480.00, income €2,300.00, expenses €1,820.00").assertExists()
        assertEquals(0, spoken("%") + texts("%"))
    }

    @Test
    fun `a month without entries is short`() = runComposeUiTest {
        page()

        onNodeWithContentDescription("February 2027, no income or expenses").assertExists()
        assertEquals(0, texts("€0.00"))
    }

    @Test
    fun `a tap picks the month and says so`() = runComposeUiTest {
        page()
        val january = row("January 2027")
        january.assertHasClickAction()
        january.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        january.assert(SemanticsMatcher("shows") { it.config[SemanticsActions.OnClick].label == "Show this month" })
        assertTrue(row("February 2027").getUnclippedBoundsInRoot().height >= 48.dp)

        january.performClick()

        assertEquals(listOf(JANUARY), months)
    }

    @Test
    fun `the picked month is marked, and the page says which year it lists`() = runComposeUiTest {
        page(state(Period.Month(MARCH)))

        row("March 2027").assertIsSelected()
        row("January 2027").assertIsNotSelected()
        onNodeWithText("The list shows all of 2027.").assertExists()
    }

    @Test
    fun `a picked year needs no such words`() = runComposeUiTest {
        page(state(Period.Year(2027)))

        assertEquals(0, texts("The list shows"))
    }

    @Test
    fun `one account picked says that its transfers are counted`() = runComposeUiTest {
        val one = state().pick.accounts.first().id
        page(state(filter = StatisticsFilter(setOf(one))))

        onNodeWithText("Transfers are counted").assertExists()
    }

    @Test
    fun `the running month is read as so far`() = runComposeUiTest {
        page(state(today = LocalDate(2027, 3, 10)))

        onNodeWithContentDescription(
            "March 2027 so far, left over +€480.00, income €2,300.00, expenses €1,820.00, 21% kept",
        ).assertExists()
        assertEquals(1, spoken("so far"))
    }

    // The row is one piece to a screen reader, so what it shows is read off the picture.
    @Test
    fun `the running month shows that it is not finished`() = runComposeUiTest {
        var shown by mutableStateOf(state())
        val actions = MonthStatisticsActions({}, {}, {}, {}, {})
        setContent { FintraceTheme { MonthStatisticsContent(shown, actions) } }
        fun picture() = onNodeWithContentDescription("March 2027", substring = true).captureToImage().toPixelMap().buffer.toList()
        val finished = picture()

        shown = state(today = LocalDate(2027, 3, 10))
        waitForIdle()

        assertTrue(finished != picture())
    }

    @Test
    fun `without an answer yet it is loading`() = runComposeUiTest {
        page(state(rows = null))

        onNodeWithContentDescription("Cash flow, loading").assertExists()
    }

    @Test
    fun `a year not on the phone is named, not the picked month`() = runComposeUiTest {
        page(state(Period.Month(MARCH), rows = null).copy(instead = Instead.NotHeld(Stopped.Offline, null)))

        onNodeWithText("2027 is not on the phone").assertExists()
        onNodeWithText("March 2027").assertExists()
    }

    @Test
    fun `a long list scrolls its pickers away with it`() = runComposeUiTest {
        val many = (0 until 120).map { MonthRow(YearMonth(2026 - it / 12, 12 - it % 12), flows(1, 1, 0)) }
        page(state(rows = many))
        onNodeWithText("All time").assertExists()

        onNode(hasScrollToNodeAction()).performScrollToNode(hasContentDescription("January 2017,", substring = true))

        row("January 2017").assertExists()
        assertEquals(0, texts("All time"))
    }
}

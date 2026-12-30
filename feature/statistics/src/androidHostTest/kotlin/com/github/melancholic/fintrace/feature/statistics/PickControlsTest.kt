package com.github.melancholic.fintrace.feature.statistics

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import com.github.melancholic.fintrace.core.domain.Account
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.Balance
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.ui.FintraceTheme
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
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private val FEBRUARY = Period.Month(YearMonth(2027, 2))
private val JANUARY = Period.Month(YearMonth(2027, 1))

private fun account(
    name: String,
    currency: String = "EUR",
    archived: Boolean = false
) = Account(
    AccountId(name),
    name,
    currency,
    icon = null,
    archived,
    Balance(Amount(0), estimated = false, waiting = 0),
    touchedAt = null,
    pending = false,
)

private val ACCOUNTS = listOf(account("Card"), account("Cash"), account("Savings", "USD"), account("Old card", archived = true))

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "en-rUS-w380dp-h891dp-xhdpi", application = Application::class)
class PickControlsTest {
    private var pick by mutableStateOf(
        StatisticsPick(WorkspaceId("w"), FEBRUARY, StatisticsFilter(), LocalDate(2027, 2, 3), ACCOUNTS, "EUR"),
    )
    private val periods = mutableListOf<Period>()
    private val filters = mutableListOf<StatisticsFilter>()

    @Before
    fun registerActivity() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app.packageName, ComponentActivity::class.java.name))
    }

    private fun ComposeUiTest.controls() = setContent {
        FintraceTheme {
            PickControls(
                pick,
                onPeriod = {
                    periods += it
                    pick = pick.copy(period = it)
                },
                onFilter = {
                    filters += it
                    pick = pick.copy(filter = it)
                },
            )
        }
    }

    private fun ComposeUiTest.tap(text: String) {
        onNodeWithText(text).performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.tapNamed(description: String) {
        onNodeWithContentDescription(description).performClick()
        waitForIdle()
    }

    @Test
    fun `the month before is an arrow away and there is none after the running one`() = runComposeUiTest {
        controls()
        onNodeWithContentDescription("The month after").assertIsNotEnabled()

        tapNamed("The month before")
        onNodeWithText("January 2027").assertHasClickAction()
        tapNamed("The month after")

        assertEquals<List<Period>>(listOf(JANUARY, FEBRUARY), periods)
    }

    @Test
    fun `a year has arrows of its own and all time none`() = runComposeUiTest {
        pick = pick.copy(period = Period.Year(2026))
        controls()
        tapNamed("The year after")
        assertEquals<List<Period>>(listOf(Period.Year(2027)), periods)
        onNodeWithContentDescription("The year after").assertIsNotEnabled()

        pick = pick.copy(period = Period.AllTime)
        waitForIdle()

        onNodeWithText("All time").assertHasClickAction()
        onNodeWithContentDescription("The year before").assertDoesNotExist()
        onNodeWithContentDescription("The month before").assertDoesNotExist()
    }

    @Test
    fun `a month is chosen from its year, those to come shut`() = runComposeUiTest {
        controls()
        tap("February 2027")
        onNodeWithContentDescription("February 2027").assertIsSelected()
        onNodeWithContentDescription("March 2027").assertIsNotEnabled()
        onNodeWithContentDescription("Next year").assertIsNotEnabled()

        tapNamed("Previous year")
        tapNamed("November 2026")

        assertEquals<List<Period>>(listOf(Period.Month(YearMonth(2026, 11))), periods)
        onNodeWithContentDescription("November 2026").assertDoesNotExist()
    }

    @Test
    fun `a year is chosen from a dozen of them`() = runComposeUiTest {
        controls()
        tap("February 2027")
        tap("Year")
        onNodeWithText("2016").assertHasClickAction()
        onNodeWithContentDescription("Later years").assertIsNotEnabled()
        tapNamed("Earlier years")

        tap("2010")

        assertEquals<List<Period>>(listOf(Period.Year(2010)), periods)
    }

    @Test
    fun `all time is chosen at once`() = runComposeUiTest {
        controls()
        tap("February 2027")

        tap("All time")

        assertEquals<List<Period>>(listOf(Period.AllTime), periods)
        onNodeWithText("Month").assertDoesNotExist()
    }

    @Test
    fun `the accounts are picked and shown at once`() = runComposeUiTest {
        controls()
        tap("All accounts")
        onNodeWithText("Old card, archived").assertIsNotSelected()

        tap("Card")
        tap("Cash")
        assertEquals(emptyList(), filters)
        tap("Show 2 accounts")

        assertEquals(listOf(StatisticsFilter(setOf(AccountId("Card"), AccountId("Cash")))), filters)
        onNodeWithText("2 accounts").assertHasClickAction()
    }

    @Test
    fun `one picked account is named on the button`() = runComposeUiTest {
        pick = pick.copy(filter = StatisticsFilter(setOf(AccountId("Cash"))))
        controls()

        onNodeWithText("Cash").assertHasClickAction()
    }

    @Test
    fun `a currency is offered only among accounts of several`() = runComposeUiTest {
        controls()
        tap("All accounts")
        onNodeWithText("Show in").assertExists()
        onNodeWithText("EUR").assertIsSelected()

        tap("Card")
        onNodeWithText("Show in").assertDoesNotExist()
        onNodeWithText("Show 1 account").assertExists()
        tap("Savings")
        tap("USD")
        tap("Show 2 accounts")

        assertEquals(listOf(StatisticsFilter(setOf(AccountId("Card"), AccountId("Savings")), "USD")), filters)
    }

    @Test
    fun `all takes every pick back`() = runComposeUiTest {
        pick = pick.copy(filter = StatisticsFilter(setOf(AccountId("Card"), AccountId("Cash"))))
        controls()
        tap("2 accounts")

        tap("All")
        tap("Show all accounts")

        assertEquals(listOf(StatisticsFilter()), filters)
    }

    @Test
    fun `with the picked accounts gone the button asks for others`() = runComposeUiTest {
        pick = pick.copy(filter = StatisticsFilter(setOf(AccountId("gone"))))
        controls()

        onNodeWithText("Choose accounts").assertHasClickAction()
        onNodeWithText("All accounts").assertDoesNotExist()
    }

    private fun ComposeUiTest.assertNothingCut() {
        val texts = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true)
        val count = texts.fetchSemanticsNodes().size
        assertTrue(count > 0)
        repeat(count) {
            val layouts = mutableListOf<TextLayoutResult>()
            texts[it].fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
            val layout = layouts.single()
            val text = layout.layoutInput.text.text
            // Not hasVisualOverflow: for centred text it compares the box with the width offered, not with the line.
            assertFalse(layout.didOverflowHeight, "$text is cut")
            repeat(layout.lineCount) { line ->
                assertFalse(layout.isLineEllipsized(line), "$text is cut")
                assertTrue(layout.getLineRight(line) - layout.getLineLeft(line) <= layout.size.width + 1, "$text is cut")
            }
            (0 until layout.lineCount - 1).forEach { line ->
                val end = layout.getLineEnd(line)
                assertTrue(text[end - 1].isWhitespace() || text[end].isWhitespace(), "$text breaks a word")
            }
        }
    }

    private fun ComposeUiTest.assertTouchable() {
        val nodes = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)).fetchSemanticsNodes()
        assertTrue(nodes.isNotEmpty())
        nodes.forEach {
            val bounds = it.touchBoundsInRoot
            val name = it.config.getOrNull(SemanticsProperties.ContentDescription) ?: it.config.getOrNull(SemanticsProperties.Text)
            with(density) {
                assertTrue(bounds.width >= 48.dp.toPx() - 1 && bounds.height >= 48.dp.toPx() - 1, "$name is $bounds")
            }
        }
    }

    @Test
    fun `at the largest text no word of the period is cut`() {
        RuntimeEnvironment.setFontScale(2f)
        runComposeUiTest {
            pick = pick.copy(period = Period.Month(YearMonth(2026, 9)))
            controls()
            assertNothingCut()
            tap("September 2026")
            assertNothingCut()
            tap("Year")
            assertNothingCut()
        }
    }

    @Test
    fun `at the largest text no word of the accounts is cut`() {
        RuntimeEnvironment.setFontScale(2f)
        runComposeUiTest {
            controls()
            tap("All accounts")
            assertNothingCut()
        }
    }

    @Test
    fun `everything to tap is 48 dp`() = runComposeUiTest {
        controls()
        assertTouchable()
        tap("February 2027")
        assertTouchable()
    }
}

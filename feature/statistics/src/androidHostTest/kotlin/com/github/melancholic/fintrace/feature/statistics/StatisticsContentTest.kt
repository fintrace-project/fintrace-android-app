package com.github.melancholic.fintrace.feature.statistics

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.v2.runComposeUiTest
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.CategoryTree
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.Ratio
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.fakes.FakeWorld
import com.github.melancholic.fintrace.core.fakes.Scenario
import com.github.melancholic.fintrace.core.ui.FintraceTheme
import com.github.melancholic.fintrace.core.ui.FirstPull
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
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

private val JANUARY = Period.Month(YearMonth(2027, 1))
private val FEBRUARY = Period.Month(YearMonth(2027, 2))
private val JULY = Period.Month(YearMonth(2026, 7))

// The page as the fakes answer it, for one scenario and pick.
private fun stateOf(
    scenario: Scenario = Scenario.STATISTICS,
    period: Period = JANUARY,
    filter: StatisticsFilter = StatisticsFilter(),
): StatisticsState = runBlocking {
    val world = FakeWorld(scenario)
    val workspace = world.ledger.openWorkspace().first()!!
    val accounts = world.ledger.accounts(workspace.id).first()
    val id = workspace.id
    val statistics = world.statistics
    statisticsState(
        StatisticsPick(id, period, filter, world.clock.today.value, accounts.filterNot { it.pending }, workspace.defaultCurrency),
        HeldAnswers(
            statistics.cashFlow(id, period, filter).first(),
            statistics.sixMonths(id, period, filter).first(),
            statistics.balance(id, period, filter).first(),
            statistics.categories(id, period, Kind.EXPENSE, filter).first(),
            statistics.accounts(id, period, filter).first(),
            statistics.weekdays(id, period, filter).first(),
        ),
        world.ledger.categories(id).first(),
        accounts,
    )
}

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "en-rUS-w380dp-h891dp-xhdpi", application = Application::class)
class StatisticsContentTest {
    private var state by mutableStateOf<StatisticsState?>(null)
    private val periods = mutableListOf<Period>()
    private val filters = mutableListOf<StatisticsFilter>()
    private var refreshes = 0

    @Before
    fun registerActivity() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app.packageName, ComponentActivity::class.java.name))
    }

    private fun ComposeUiTest.page(shown: StatisticsState = stateOf(), links: StatisticsLinks = StatisticsLinks()) {
        state = shown
        setContent {
            FintraceTheme {
                StatisticsContent(state, links, onPeriod = { periods += it }, onFilter = { filters += it }, onRefresh = { refreshes++ })
            }
        }
    }

    private fun ComposeUiTest.says(description: String) = onNodeWithContentDescription(description).assertExists()

    private fun ComposeUiTest.texts(text: String) = onAllNodesWithText(text, substring = true).fetchSemanticsNodes().size

    private fun ComposeUiTest.spoken(part: String) = onAllNodesWithContentDescription(part, substring = true).fetchSemanticsNodes().size

    private fun ComposeUiTest.tap(text: String) {
        onNodeWithText(text).performScrollTo().performClick()
        waitForIdle()
    }

    @Test
    fun `the cards come in the mock's order`() = runComposeUiTest {
        page()

        val tops = listOf("Balance", "Cash flow", "Top expenses", "Accounts on 31 Jan", "By weekday")
            .map { onNodeWithText(it).getUnclippedBoundsInRoot().top }

        assertEquals(tops.sorted(), tops)
        assertTrue(onNodeWithContentDescription("Left over,", substring = true).getUnclippedBoundsInRoot().top < tops.first())
    }

    @Test
    fun `what is left over is read with its share, then income and expenses`() = runComposeUiTest {
        page()

        says("Left over, €423.00, 21% of what came in")
        says("Income, €2,000.00")
        says("Expenses, €1,577.00")
    }

    @Test
    fun `a share of income that Core did not give, or that is negative, is left out`() = runComposeUiTest {
        val shown = stateOf()
        val flow = shown.cashFlow!!
        fun with(ratio: Ratio?) = shown.copy(cashFlow = flow.copy(total = flow.total.copy(netRatio = ratio)))
        page(with(null))
        assertEquals(0, texts("of what came in") + spoken("of what came in"))

        state = with(Ratio(-500))
        waitForIdle()

        assertEquals(0, texts("of what came in") + spoken("of what came in"))
    }

    @Test
    fun `one account picked says that its transfers are counted`() = runComposeUiTest {
        val card = stateOf().pick.accounts.first()
        page(stateOf(filter = StatisticsFilter(setOf(card.id))))

        onNodeWithText("Transfers are counted").assertExists()
    }

    @Test
    fun `with money and no entries the cash flow card says that transfers are counted`() = runComposeUiTest {
        val card = stateOf().pick.accounts.first()
        page(stateOf(filter = StatisticsFilter(setOf(card.id))).copy(noEntries = NoEntries(null, alone = false)))

        onNodeWithText("Transfers are counted").assertExists()
    }

    @Test
    fun `over all time the change is said from a month, not from a day`() = runComposeUiTest {
        page(stateOf(period = Period.AllTime))

        assertEquals(1, spoken("since August 2026"))
        assertEquals(0, spoken("since 1 Aug"))
    }

    @Test
    fun `categories the phone does not know are left out without claiming no expenses`() = runComposeUiTest {
        val world = FakeWorld(Scenario.STATISTICS)
        val (answers, accounts) = runBlocking {
            val workspace = world.ledger.openWorkspace().first()!!
            val categories = world.statistics.categories(workspace.id, JANUARY, Kind.EXPENSE, StatisticsFilter()).first()
            HeldAnswers(null, null, null, categories, null, null) to world.ledger.accounts(workspace.id).first()
        }
        page(statisticsState(stateOf().pick, answers, CategoryTree(emptyList()), accounts))

        onNodeWithText("Top expenses").assertExists()
        assertEquals(0, texts("No expenses in this period"))
    }

    @Test
    fun `the two links to all are told apart by where they lead`() = runComposeUiTest {
        var categories = 0
        var accounts = 0
        page(links = StatisticsLinks(categories = { categories++ }, accounts = { accounts++ }))
        onAllNodesWithText("All").assertCountEquals(2)

        fun labelled(label: String) = SemanticsMatcher(label) { it.config.getOrNull(SemanticsActions.OnClick)?.label == label }
        onNode(labelled("Show all top expenses")).performScrollTo().performClick()
        onNode(labelled("Show all accounts")).performScrollTo().performClick()

        assertEquals(1 to 1, categories to accounts)
    }

    // 200 dp: what a phone held sideways leaves a page between the system's bars and the tabs.
    @Test
    @Config(qualifiers = "en-rUS-w914dp-h200dp-land-xhdpi")
    fun `a message too tall for the screen scrolls with its pickers to the button`() {
        RuntimeEnvironment.setFontScale(2f)
        runComposeUiTest {
            page(notHeld())

            onNodeWithText("Go to January 2027").performScrollTo().assertIsDisplayed().performClick()

            assertEquals(listOf<Period>(JANUARY), periods)

            state = stateOf(period = JULY).copy(noEntries = NoEntries(null, alone = true))
            waitForIdle()
            onNodeWithText("No income or expenses in this period.").performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    fun `a picked day takes the closing figure's place, and a button leads back`() = runComposeUiTest {
        page()
        assertEquals(1, spoken("since 31 Dec 2026"))

        onNodeWithContentDescription("Balance by day").performSemanticsAction(SemanticsActions.SetProgress) { it(15f) }
        waitForIdle()

        onNodeWithText("Saturday 16 January").assertExists()
        assertEquals(0, spoken("since 31 Dec"))

        tap("Show the closing balance")

        assertEquals(1, spoken("since 31 Dec 2026"))
        assertEquals(0, texts("Show the closing balance"))
    }

    @Test
    fun `picking a day leaves the chart where the finger is`() = runComposeUiTest {
        page()
        val chart = onNodeWithContentDescription("Balance by day")
        val before = chart.getUnclippedBoundsInRoot().top

        chart.performSemanticsAction(SemanticsActions.SetProgress) { it(15f) }
        waitForIdle()

        assertEquals(before, chart.getUnclippedBoundsInRoot().top)
    }

    @Test
    fun `the month of the period is picked, and another shows its own figures`() = runComposeUiTest {
        page()
        onNodeWithText("January 2027").assertExists()
        says("Left over in January 2027, +€423.00, income €2,000.00, expenses €1,577.00")

        onNodeWithContentDescription("November 2026", substring = true).performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        waitForIdle()

        onNodeWithContentDescription("November 2026: income", substring = true).assertIsSelected()
        onAllNodesWithContentDescription("Left over in November 2026", substring = true).assertCountEquals(1)
        assertEquals(emptyList(), periods)
    }

    @Test
    fun `a top category reads in one piece`() = runComposeUiTest {
        page()

        says("Food, €708.00, 45%")
        says("Rent, €600.00, 38%")
        says("Clothes, €125.00, 8%")
    }

    @Test
    fun `without Core's shares and changes the rows show none`() = runComposeUiTest {
        page(stateOf(Scenario.STATISTICS_OLDER_CORE))

        says("Food, €708.00")
        assertEquals(0, spoken("change"))
    }

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h3000dp-xhdpi")
    fun `every top category's track is as long as the next, at the largest text`() {
        RuntimeEnvironment.setFontScale(2f)
        runComposeUiTest {
            var track = Color.Unspecified
            state = stateOf()
            setContent {
                FintraceTheme {
                    track = MaterialTheme.colorScheme.outlineVariant
                    StatisticsContent(state, StatisticsLinks(), {}, {}, {})
                }
            }

            val ends = listOf("Food", "Rent", "Clothes")
                .map { trackEnd(onNodeWithContentDescription("$it, €", substring = true), track) }

            assertEquals(1, ends.distinct().size, "$ends")
        }
    }

    @Test
    fun `an average is written with two decimals`() = runComposeUiTest {
        val shown = stateOf()
        val weekdays = shown.weekdays!!
        val monday = weekdays.weekdays.first().copy(average = Amount(228_333))
        page(shown.copy(weekdays = weekdays.copy(weekdays = listOf(monday) + weekdays.weekdays.drop(1))))

        says("Monday, €22.83")
    }

    @Test
    fun `no rate for any account offers their currencies, and no card`() = runComposeUiTest {
        page(stateOf(Scenario.STATISTICS_NO_RATE))

        onNodeWithText("No exchange rate").assertExists()
        assertEquals(0, texts("Balance") + texts("Cash flow") + texts("By weekday") + spoken("Balance by day"))

        tap("Show USD accounts")

        val usd = state!!.pick.accounts.filter { it.currency == "USD" }.map { it.id }.toSet()
        assertEquals(listOf(StatisticsFilter(usd)), filters)
    }

    @Test
    fun `the filter a currency button hands back gives a page with figures`() = runComposeUiTest {
        page(stateOf(Scenario.STATISTICS_NO_RATE))
        tap("Show USD accounts")

        state = stateOf(Scenario.STATISTICS_NO_RATE, filter = filters.single())
        waitForIdle()

        assertNull(state!!.noRate)
        onNodeWithText("No exchange rate").assertDoesNotExist()
        says("Savings, ${'$'}1,210.00, change +${'$'}110.00")
    }

    @Test
    fun `an answer not held leaves a placeholder where its card goes`() = runComposeUiTest {
        page(stateOf().copy(cashFlow = null, balance = null, weekdays = null))

        onAllNodesWithTag(PLACEHOLDER).assertCountEquals(3)
        onNodeWithText("Top expenses").assertExists()
        assertEquals(0, texts("By weekday") + spoken("Left over, €"))
    }

    private fun notHeld(why: Stopped = Stopped.Offline, goTo: Period.Dated? = JANUARY) =
        stateOf(period = FEBRUARY).copy(instead = Instead.NotHeld(why, goTo), stopped = why)

    @Test
    fun `a period not on the phone says so in place of the cards, and leads to one that is`() = runComposeUiTest {
        page(notHeld())

        onNodeWithText("February 2027 is not on the phone").assertExists()
        onNodeWithText("Statistics are counted on the server. A period you have opened before can be read offline.").assertExists()
        onAllNodesWithTag(PLACEHOLDER).assertCountEquals(0)
        assertEquals(0, texts("Top expenses") + texts("Offline"))

        tap("Go to January 2027")

        assertEquals(listOf<Period>(JANUARY), periods)
    }

    @Test
    fun `with no period on the phone there is no button to go to one`() = runComposeUiTest {
        page(notHeld(goTo = null))

        assertEquals(0, texts("Go to"))
    }

    @Test
    fun `a reason other than the network is said as the status line says it`() = runComposeUiTest {
        page(notHeld(Stopped.SignInNeeded))
        onNodeWithText("Sign in again to sync").assertExists()

        state = notHeld(Stopped.Unavailable(503))
        onNodeWithText("fintrace does not answer").assertExists()

        state = notHeld(Stopped.Until(Instant.parse("2027-02-03T09:00:00Z")))
        onNodeWithText("Waiting for the clock").assertExists()
    }

    @Test
    fun `a period with nothing at all in it says where the entries begin, and shows no card`() = runComposeUiTest {
        page(stateOf(period = JULY).copy(noEntries = NoEntries(YearMonth(2026, 8), alone = true)))

        onNodeWithText("Nothing in July 2026").assertExists()
        onNodeWithText("No income or expenses in this period. The first are from August 2026.").assertExists()
        assertEquals(0, texts("Balance") + texts("Top expenses") + texts("By weekday"))
    }

    @Test
    fun `a pull refreshes also where a message stands in place of the cards`() = runComposeUiTest {
        val gone = stateOf().let {
            it.copy(pick = it.pick.copy(filter = StatisticsFilter(setOf(AccountId("gone")))), instead = Instead.AccountsGone)
        }
        val pages = listOf(
            notHeld(),
            stateOf(period = JULY).copy(noEntries = NoEntries(null, alone = true)),
            stateOf().copy(instead = Instead.NoAccounts),
            gone,
        )
        page(pages.first())

        pages.forEachIndexed { index, shown ->
            state = shown
            waitForIdle()
            onRoot().performTouchInput { swipeDown(startY = centerY, endY = bottom) }
            waitForIdle()

            assertEquals(index + 1, refreshes, "page $index")
        }
    }

    @Test
    fun `without all time on the phone the first entries are not named`() = runComposeUiTest {
        page(stateOf(period = JULY).copy(noEntries = NoEntries(null, alone = true)))

        onNodeWithText("No income or expenses in this period.").assertExists()
        assertEquals(0, texts("The first are"))
    }

    @Test
    fun `all time without income or expenses says so`() = runComposeUiTest {
        page(stateOf(period = Period.AllTime).copy(noEntries = NoEntries(null, alone = true)))

        onNodeWithText("Nothing yet").assertExists()
        onNodeWithText("No income or expenses yet.").assertExists()
    }

    @Test
    fun `a period with money and no entries keeps the balance and the accounts`() = runComposeUiTest {
        page(stateOf().copy(noEntries = NoEntries(null, alone = false)))

        onNodeWithText("Nothing in January 2027").assertExists()
        onNodeWithText("Balance").assertExists()
        onNodeWithText("Cash flow").assertExists()
        onNodeWithText("Accounts on 31 Jan").assertExists()
        assertEquals(0, texts("Top expenses") + texts("By weekday") + spoken("Left over,"))
    }

    @Test
    fun `a card not held when the rest are says so in a line`() = runComposeUiTest {
        page(stateOf().copy(cashFlow = null, balance = null, weekdays = null, stopped = Stopped.Offline))

        onAllNodesWithTag(PLACEHOLDER).assertCountEquals(0)
        onAllNodesWithText("Not on the phone").assertCountEquals(3)
        listOf("Left over", "Balance", "By weekday", "Top expenses").forEach { onNodeWithText(it).assertExists() }
        assertEquals(0, texts("Offline"))
    }

    @Test
    fun `a card not held for another reason than the network says it once`() = runComposeUiTest {
        page(stateOf().copy(balance = null, weekdays = null, stopped = Stopped.SignInNeeded))

        onAllNodesWithText("Sign in again to sync").assertCountEquals(1)
    }

    @Test
    fun `a card being fetched is read as loading`() = runComposeUiTest {
        page(stateOf().copy(cashFlow = null, sixMonths = null, balance = null, expenses = null, accounts = null, weekdays = null))

        listOf("Left over", "Balance", "Cash flow", "Top expenses", "Accounts", "By weekday").forEach { says("$it, loading") }
    }

    @Test
    fun `a workspace still being fetched says what the overview says`() = runComposeUiTest {
        page(stateOf().copy(instead = Instead.Pulling(FirstPull.OFFLINE)))

        onNodeWithText("Connect once to begin").assertExists()
        onAllNodesWithTag(PLACEHOLDER).assertCountEquals(0)

        tap("Try again")

        assertEquals(1, refreshes)
    }

    @Test
    fun `a workspace without accounts, or with the picked ones gone, says what to do`() = runComposeUiTest {
        page(stateOf().copy(instead = Instead.NoAccounts))
        onNodeWithText("No accounts yet").assertExists()
        onNodeWithText("Statistics start with an account. Add one on the Accounts tab.").assertExists()

        val gone = StatisticsFilter(setOf(AccountId("gone")))
        state = stateOf().let { it.copy(pick = it.pick.copy(filter = gone), instead = Instead.AccountsGone) }
        onNodeWithText("These accounts are gone").assertExists()
        onNodeWithText("Choose other accounts above.").assertExists()
        onNodeWithText("Choose accounts").assertExists()
    }

    @Test
    fun `no card leads anywhere until there is a page for it`() = runComposeUiTest {
        page()

        assertEquals(0, texts("By month") + texts("Habits"))
        onAllNodesWithText("All").assertCountEquals(0)
    }

    @Test
    fun `a card given a way on shows its link`() = runComposeUiTest {
        var opened = 0
        page(links = StatisticsLinks(months = { opened++ }))

        tap("By month")

        assertEquals(1, opened)
        onAllNodesWithText("All").assertCountEquals(0)
    }

    @Test
    fun `old figures say their age and that pending entries are not in them`() = runComposeUiTest {
        val shown = stateOf()
        val at = kotlinx.datetime.LocalDateTime(2027, 2, 3, 9, 0)
        page(shown.copy(age = Age(at, kotlin.time.Duration.parse("1h")), withoutPending = true))

        onNodeWithText("As of 9:00", substring = true).assertExists()
        onNodeWithText("1 h ago", substring = true).assertExists()
        onNodeWithText("Pending entries are not in these figures").assertExists()
    }

    @Test
    fun `a currency without a rate is named once`() = runComposeUiTest {
        page(stateOf().copy(withoutRate = listOf("GEL", "RSD")))

        onAllNodesWithText("GEL · RSD not included: no rate").assertCountEquals(1)
    }
}

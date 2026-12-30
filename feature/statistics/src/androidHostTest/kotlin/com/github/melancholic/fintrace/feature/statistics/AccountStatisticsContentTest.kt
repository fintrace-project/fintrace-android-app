package com.github.melancholic.fintrace.feature.statistics

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.Money
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.Ratio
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

private val JANUARY = Period.Month(YearMonth(2027, 1))

// The page as the fakes answer it.
private fun accountsState(scenario: Scenario = Scenario.STATISTICS, period: Period = JANUARY): AccountStatisticsState = runBlocking {
    val world = FakeWorld(scenario)
    val workspace = world.ledger.openWorkspace().first()!!
    val accounts = world.ledger.accounts(workspace.id).first()
    val filter = StatisticsFilter()
    val balances = world.statistics.accounts(workspace.id, period, filter).first()!!.value
    val card = accountsOf(balances, accounts)
    AccountStatisticsState(
        StatisticsPick(
            workspace.id,
            period,
            filter,
            world.clock.today.value,
            accounts.filterNot { it.pending },
            workspace.defaultCurrency,
        ),
        card,
        currencyCard(world.statistics.balance(workspace.id, period, filter).first()!!.value, card.rows.size),
    )
}

private val EURO = Money(Amount(20_000_000), "EUR")
private val DOLLARS = Money(Amount(12_100_000), "USD")
private val POUNDS = Money(Amount(100_000), "GBP")

private fun currencies(vararg rows: CurrencyRow, converted: Boolean = false) = CurrencyCard(rows.toList(), converted)

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "en-rUS-w380dp-h891dp-xhdpi", application = Application::class)
class AccountStatisticsContentTest {
    private var state by mutableStateOf<AccountStatisticsState?>(null)
    private var backs = 0

    @Before
    fun registerActivity() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app.packageName, ComponentActivity::class.java.name))
    }

    private fun ComposeUiTest.page(shown: AccountStatisticsState = accountsState()) {
        state = shown
        setContent {
            FintraceTheme {
                AccountStatisticsContent(state, AccountStatisticsActions({ backs++ }, {}, {}, {}))
            }
        }
    }

    private fun ComposeUiTest.texts(text: String) = onAllNodesWithText(text, substring = true).fetchSemanticsNodes().size

    private fun ComposeUiTest.spoken(part: String) = onAllNodesWithContentDescription(part, substring = true).fetchSemanticsNodes().size

    private fun ComposeUiTest.track(currency: String) = onNodeWithContentDescription("$currency,", substring = true)

    @Test
    fun `the accounts come first, on their day, then the currencies`() = runComposeUiTest {
        page()

        val on = onNodeWithText("On 31 Jan").getUnclippedBoundsInRoot().top
        val by = onNodeWithText("By currency").getUnclippedBoundsInRoot().top
        assert(on < by)
        onNodeWithText("Change since 31 Dec 2026").assertExists()
        assertEquals(state!!.accounts!!.rows.size, spoken(", change "))
    }

    @Test
    fun `without a change from Core neither the changes nor their line show`() = runComposeUiTest {
        page(accountsState(Scenario.STATISTICS_OLDER_CORE))

        assertEquals(0, texts("Change since") + spoken("change "))
    }

    @Test
    fun `over all time the change has no day to start from`() = runComposeUiTest {
        page(accountsState(period = Period.AllTime))

        onNodeWithText("Change over all time").assertExists()
    }

    @Test
    fun `an archived account says so`() = runComposeUiTest {
        val shown = accountsState()
        val rows = shown.accounts!!.rows
        page(shown.copy(accounts = shown.accounts!!.copy(rows = listOf(rows.first().copy(archived = true)))))

        assertEquals(1, spoken("${rows.first().name}, archived, "))
    }

    @Test
    fun `a currency is read with its total and share, and the rates are named after a conversion`() = runComposeUiTest {
        page(
            accountsState().copy(
                currencies = currencies(
                    CurrencyRow(EURO, Ratio(6_500), false),
                    CurrencyRow(DOLLARS, Ratio(3_500), false),
                    converted = true,
                ),
            ),
        )

        onNodeWithContentDescription("EUR, €2,000.00, 65%").assertExists()
        onNodeWithContentDescription("USD, $1,210.00, 35%").assertExists()
        onNodeWithText("At the rates of the period's end").assertExists()
    }

    @Test
    fun `no rate, no share and no line about rates`() = runComposeUiTest {
        page(accountsState().copy(currencies = currencies(CurrencyRow(EURO, null, false), CurrencyRow(POUNDS, null, true))))

        onNodeWithContentDescription("EUR, €2,000.00").assertExists()
        onNodeWithContentDescription("GBP, £10.00, no rate").assertExists()
        assertEquals(0, spoken("%") + texts("%") + texts("At the rates"))
    }

    @Test
    fun `no currency rows, no card`() = runComposeUiTest {
        page(accountsState().copy(currencies = currencies()))

        assertEquals(0, texts("By currency"))
    }

    @Test
    fun `the percentages' widths do not change the bars'`() = runComposeUiTest {
        var track = Color.Unspecified
        state = accountsState().copy(
            currencies = currencies(
                CurrencyRow(EURO, Ratio(6_500), false),
                CurrencyRow(DOLLARS, Ratio(500), false),
                converted = true,
            ),
        )
        setContent {
            FintraceTheme {
                track = MaterialTheme.colorScheme.outlineVariant
                AccountStatisticsContent(state, AccountStatisticsActions({}, {}, {}, {}))
            }
        }

        assertEquals(trackEnd(track("EUR"), track), trackEnd(track("USD"), track))
    }

    @Test
    fun `a card without an answer says it is loading, then that it is not on the phone`() = runComposeUiTest {
        page(accountsState().copy(currencies = null))
        onNodeWithContentDescription("By currency, loading").assertExists()
        onNodeWithText("On 31 Jan").assertExists()

        state = state!!.copy(stopped = Stopped.Offline)
        waitForIdle()

        onNodeWithText("Not on the phone").assertExists()
        onNodeWithText("On 31 Jan").assertExists()

        state = accountsState().copy(accounts = null)
        waitForIdle()

        onNodeWithContentDescription("Accounts, loading").assertExists()
        onNodeWithText("By currency").assertExists()
    }

    @Test
    fun `the page's notes are the main page's`() = runComposeUiTest {
        page(accountsState().copy(withoutPending = true, withoutRate = listOf("GBP")))

        onNodeWithText("Pending entries are not in these figures").assertExists()
        onNodeWithText("GBP not included: no rate").assertExists()
    }

    @Test
    fun `it has a title and leads back`() = runComposeUiTest {
        page()

        onNodeWithText("Accounts").assertExists()
        onNodeWithContentDescription("Back").performClick()

        assertEquals(1, backs)
    }
}

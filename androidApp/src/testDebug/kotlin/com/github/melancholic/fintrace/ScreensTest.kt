package com.github.melancholic.fintrace

import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runEmptyComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import com.github.melancholic.fintrace.core.domain.Account
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.AccountRef
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.AnchorId
import com.github.melancholic.fintrace.core.domain.Balance
import com.github.melancholic.fintrace.core.domain.Booking
import com.github.melancholic.fintrace.core.domain.Category
import com.github.melancholic.fintrace.core.domain.CategoryId
import com.github.melancholic.fintrace.core.domain.CategoryRef
import com.github.melancholic.fintrace.core.domain.FeedItem
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.OccurredAt
import com.github.melancholic.fintrace.core.domain.Operation
import com.github.melancholic.fintrace.core.domain.OperationId
import com.github.melancholic.fintrace.core.domain.RecordedBalance
import com.github.melancholic.fintrace.core.domain.SyncState
import com.github.melancholic.fintrace.core.fakes.Scenario
import com.github.melancholic.fintrace.core.ui.FintraceTheme
import com.github.melancholic.fintrace.core.ui.StatusTarget
import com.github.melancholic.fintrace.feature.accounts.AccountActions
import com.github.melancholic.fintrace.feature.accounts.AccountContent
import com.github.melancholic.fintrace.feature.accounts.AccountPageActions
import com.github.melancholic.fintrace.feature.accounts.AccountState
import com.github.melancholic.fintrace.feature.accounts.BalanceSheetContent
import com.github.melancholic.fintrace.feature.accounts.OpenBalance
import com.github.melancholic.fintrace.feature.manage.CategoryFormActions
import com.github.melancholic.fintrace.feature.manage.CategoryFormContent
import com.github.melancholic.fintrace.feature.manage.CategoryFormState
import com.github.melancholic.fintrace.feature.manage.ListStage
import com.github.melancholic.fintrace.feature.manage.WorkspacesActions
import com.github.melancholic.fintrace.feature.manage.WorkspacesContent
import com.github.melancholic.fintrace.feature.manage.WorkspacesState
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// The whole app over a FakeWorld, as FakeActivity starts it.
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xhdpi")
class ScreensTest {
    @After
    fun stop() = stopKoin()

    private fun app(scenario: Scenario, test: ComposeUiTest.() -> Unit) = runEmptyComposeUiTest {
        val intent = Intent(RuntimeEnvironment.getApplication(), FakeActivity::class.java)
            .putExtra("scenario", scenario.name)
        Robolectric.buildActivity(FakeActivity::class.java, intent).use {
            it.setup()
            test()
        }
    }

    // One page alone, for what no scenario holds.
    private fun page(test: ComposeUiTest.(show: (@Composable () -> Unit) -> Unit) -> Unit) = runEmptyComposeUiTest {
        Robolectric.buildActivity(ComponentActivity::class.java).use { activity ->
            activity.setup()
            test { content -> activity.get().setContent(content = content) }
        }
    }

    private fun ComposeUiTest.shows(text: String) = waitUntil(timeoutMillis = TIMEOUT) {
        onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    private fun ComposeUiTest.lacks(text: String) = onAllNodesWithText(text, substring = true).assertCountEquals(0)

    private fun ComposeUiTest.open(text: String) {
        shows(text)
        onAllNodes(hasText(text) and hasClickAction()).onFirst().performClick()
    }

    private fun ComposeUiTest.back() {
        onNodeWithContentDescription("Back").performClick()
    }

    @Test
    fun `the overview shows four accounts and how many there are`() = app(Scenario.MANY_ACCOUNTS) {
        shows("All 8")

        listOf("Investment account", "Mortgage on the flat, shared").forEach { shows(it) }
        lacks("Savings for the new roof")
        lacks("Coin jar")
    }

    @Test
    fun `a planned entry is not among the latest, and folded on its account's page`() = app(Scenario.ORDINARY) {
        shows("Latest")
        lacks("Monthly pass")

        open("Card")
        shows("1 planned")
        lacks("Monthly pass")

        open("1 planned")
        onNodeWithText("Monthly pass", substring = true).assertExists()
    }

    @Test
    fun `there is no plus before the first pull`() = app(Scenario.FIRST_PULL) {
        shows("Getting your ledger")

        onAllNodesWithContentDescription("Add an operation").assertCountEquals(0)
    }

    @Test
    fun `there is no plus in an archived workspace, which says so`() = app(Scenario.ARCHIVED) {
        shows("Archived, read only")
        shows("Latest")

        onAllNodesWithContentDescription("Add an operation").assertCountEquals(0)
    }

    @Test
    fun `back from an account opened on the overview returns there`() = app(Scenario.ORDINARY) {
        open("Cash")
        shows("Record balance")

        back()

        shows("Latest")
    }

    @Test
    fun `back from an account opened on the accounts tab returns to the list`() = app(Scenario.ORDINARY) {
        open("Accounts")
        shows("Savings")
        lacks("Latest")
        open("Cash")
        shows("Record balance")

        back()

        shows("Savings")
        lacks("Record balance")
        lacks("Latest")
    }

    @Test
    fun `a recorded balance and a planned entry of one day do not clash`() = page { show ->
        val balance = RecordedBalance(AnchorId("n"), REF, Amount(0), null, at("2027-02-04T01:00:00+09:00"), true, false)
        val planned = listOf(entry("2027-02-04T12:00:00+02:00"))
        show { AccountPage(planned, listOf(balance)) }

        onNodeWithText("1 planned").performClick()

        onNodeWithText("Food").assertExists()
    }

    @Test
    fun `the planned line is a button that says whether it is open`() = page { show ->
        show { AccountPage(listOf(entry("2027-02-10T12:00:00+02:00")), emptyList()) }
        val line = onNodeWithText("1 planned")

        line.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        line.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
        line.performClick()
        line.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expanded"))
    }

    @Test
    fun `a tile is a button`() = app(Scenario.ORDINARY) {
        shows("Savings")

        onNode(hasText("Savings") and hasClickAction()).assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
    }

    @Test
    fun `a rate reads without the zeros the wire pads it with`() = app(Scenario.ORDINARY) {
        open("Savings")
        shows("Record balance")

        onNodeWithText("Rate 1.1", substring = true).assertExists()
        lacks("1.100000")
    }

    @Test
    fun `a currency without a rate is named under the total`() = app(Scenario.MISSING_RATE) {
        shows("GEL not included: no rate")
    }

    @Test
    fun `the feed folds what is planned and opens on today`() = app(Scenario.ORDINARY) {
        open("Operations")
        shows("1 planned")
        lacks("Monthly pass")

        open("1 planned")
        onNodeWithText("Monthly pass", substring = true).assertExists()
    }

    @Test
    fun `an empty feed says so`() = app(Scenario.EMPTY) {
        open("Operations")

        shows("No operations yet")
    }

    @Test
    fun `a workspace tapped in the list opens, and another from the sheet of its name`() = app(Scenario.WORKSPACES) {
        shows("Archived")

        open("Personal")
        shows("Latest")

        open("Personal")
        shows("Household")
        open("Holiday")
        shows("Nothing here yet")
    }

    @Test
    fun `settings are behind the menu of the list`() = app(Scenario.WORKSPACES) {
        shows("Workspaces")
        onNodeWithContentDescription("Menu").performClick()

        open("Settings")

        shows("Sign out")
    }

    @Test
    fun `a workspace not on the phone does not read as an empty one`() = app(Scenario.NOT_FETCHED) {
        open("Holiday")

        shows("Getting your ledger")
    }

    @Test
    fun `a list not fetched says so, and none is said only when fetched`() = app(Scenario.UNLISTED_OFFLINE) {
        shows("Connect once to begin")
        lacks("No workspaces yet")
    }

    @Test
    fun `no workspaces`() = app(Scenario.NO_WORKSPACES) {
        shows("No workspaces yet")
    }

    @Test
    fun `a long sync shows how far it is, on the list and over a tab`() = app(Scenario.SYNCING) {
        shows("Syncing · 1 of 3 workspaces")
        onNodeWithContentDescription("Syncing").assertExists()

        open("Personal")
        shows("Latest")
        shows("Syncing · 1 of 3 workspaces")
    }

    @Test
    fun `one workspace to pull is not counted`() = app(Scenario.SYNCING_ONE) {
        shows("Syncing")
        lacks("of 1")
    }

    @Test
    fun `a list not fetched for want of a sign-in leads to it`() = page { show ->
        val asked = mutableListOf<StatusTarget>()
        val state = WorkspacesState.Unlisted(ListStage.SIGN_IN_NEEDED)
        val actions = WorkspacesActions({}, {}, { asked += it })
        show { FintraceTheme { WorkspacesContent(state, SyncState(), null, actions, {}, {}) } }
        lacks("Try again")

        onNodeWithText("Sign in").performClick()

        assertEquals(listOf(StatusTarget.SIGN_IN), asked)
    }

    @Test
    fun `a second tap on Close reaches neither the menu nor the workspace's name`() = app(Scenario.ORDINARY) {
        shows("Latest")
        listOf("Menu" to "Settings", "Personal" to "Holiday").forEach { (under, opens) ->
            onNodeWithContentDescription("Add an operation").performClick()
            shows("Add expense")
            waitForIdle()

            // Held in the middle of the way back.
            mainClock.autoAdvance = false
            onNodeWithContentDescription("Close").performClick()
            mainClock.advanceTimeByFrame()
            mainClock.advanceTimeByFrame()
            if (under == "Menu") {
                onNodeWithContentDescription(under).performClick()
            } else {
                onNodeWithText(under).performClick()
            }
            mainClock.autoAdvance = true
            waitForIdle()

            lacks(opens)
        }
        onNodeWithContentDescription("Menu").performClick()
        shows("Settings")
    }

    @Test
    fun `the pencil tapped twice opens one form`() = app(Scenario.ORDINARY) {
        shows("Latest")
        open("Cash")
        shows("Record balance")
        waitForIdle()

        mainClock.autoAdvance = false
        onNodeWithContentDescription("Edit the account").performClick()
        mainClock.advanceTimeByFrame()
        onNodeWithContentDescription("Edit the account").performClick()
        mainClock.autoAdvance = true
        waitForIdle()
        onNodeWithContentDescription("Close").performClick()
        waitForIdle()

        lacks("Edit account")
        shows("Record balance")
    }

    @Test
    fun `a difference is booked from its account's page`() = app(Scenario.ORDINARY) {
        shows("Latest")
        open("Cash")
        open("Not accounted for")
        onNodeWithText("The entries said", substring = true).assertExists()

        onNode(BOOK).performClick()
        waitUntil(timeoutMillis = TIMEOUT) {
            onAllNodesWithText("Where did", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        onNode(BOOK).performClick()

        waitUntil(timeoutMillis = TIMEOUT) { onAllNodesWithText("Where did", substring = true).fetchSemanticsNodes().isEmpty() }
        lacks("Book it as an operation")
    }

    @Test
    fun `a balance is recorded from its account's page`() = app(Scenario.ORDINARY) {
        shows("Latest")
        open("Cash")
        open("Record balance")
        shows("Now")

        onNodeWithContentDescription("Balance").performTextInput("135")
        onNode(hasText("Record balance") and hasClickAction()).performClick()

        shows("1 pending")
    }

    @Test
    fun `the delete question names no difference which may be stale`() = page { show ->
        val balance = RecordedBalance(AnchorId("b"), REF, Amount(600_000), Amount(-123_400), at("2027-02-01T21:00:00+02:00"), true, false)
        val opened = OpenBalance(balance, balance.copy(id = AnchorId("a")), Amount(723_400), true, Booking.Stale)
        show { FintraceTheme { BalanceSheetContent(opened, LocalDate(2027, 2, 3), false, {}, {}, startAsking = true) } }

        shows("Delete this balance?")

        lacks("accounted for")
    }

    private fun category(parentArchived: Boolean = false) = CategoryFormState.Form(
        id = "c",
        editing = !parentArchived,
        name = "Food",
        icon = null,
        parent = Category(CategoryId("p"), null, "Home", Kind.EXPENSE, null, parentArchived, null, null, false),
        targets = emptyList(),
        top = CategoryId("root"),
        subcategories = emptyList(),
        descendants = emptyList(),
        savedName = "Food",
        closesImport = false,
        problem = null,
        parentUnusable = parentArchived,
    )

    private val noActions = CategoryFormActions({}, {}, {}, {}, {}, {}, {}, {})

    @Test
    fun `the archive question stacks its buttons where the text is large`() {
        RuntimeEnvironment.setFontScale(2f)
        page { show ->
            show { FintraceTheme { CategoryFormContent(category(), noActions) } }
            open("Archive")

            shows("Cancel")

            assertTrue(onNodeWithText("Cancel").getUnclippedBoundsInRoot().width > 300.dp)
        }
    }

    @Test
    fun `an archived parent holds the button and says why`() = page { show ->
        show { FintraceTheme { CategoryFormContent(category(parentArchived = true), noActions) } }

        shows("Home cannot be used. Pick another.")

        onNode(hasText("Add category") and hasClickAction()).assertIsNotEnabled()
    }

    @Composable
    private fun AccountPage(planned: List<FeedItem>, past: List<FeedItem>) {
        val account = Account(REF.id, "Card", "EUR", null, false, Balance(Amount(0), false, 0), null, false)
        val state = AccountState.Loaded(account, true, LocalDate(2027, 2, 3), planned, past, false)
        FintraceTheme {
            AccountContent(state, AccountActions({}, {}, {}, {}, {}), AccountPageActions({}, {}, {}, {}, {}, {}))
        }
    }

    private fun at(text: String) = OccurredAt.parse(text)

    private fun entry(at: String) = Operation(
        OperationId("p"),
        REF,
        CategoryRef(CategoryId("c"), "Food", null),
        Kind.EXPENSE,
        Amount(10_000),
        at(at),
        null,
        true,
        false,
    )

    private companion object {
        val REF = AccountRef(AccountId("a"), "Card", "EUR", null)
        const val TIMEOUT = 5_000L

        // The sheet's button, not the row under it that offers to book.
        val BOOK = hasText("Book ", substring = true) and hasClickAction() and !hasText("Book it", substring = true)
    }
}

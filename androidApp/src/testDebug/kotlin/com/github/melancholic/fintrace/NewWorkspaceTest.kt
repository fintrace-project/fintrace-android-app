package com.github.melancholic.fintrace

import android.content.Intent
import androidx.activity.compose.setContent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runEmptyComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.DraftAccount
import com.github.melancholic.fintrace.core.domain.DraftCategory
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.WorkspaceDraft
import com.github.melancholic.fintrace.core.fakes.FakeWorld
import com.github.melancholic.fintrace.core.ui.FintraceTheme
import com.github.melancholic.fintrace.feature.manage.NewContent
import com.github.melancholic.fintrace.feature.manage.NewStep
import com.github.melancholic.fintrace.feature.manage.NewWorkspaceActions
import com.github.melancholic.fintrace.feature.manage.NewWorkspaceContent
import com.github.melancholic.fintrace.feature.manage.NewWorkspaceState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.context.stopKoin
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// The web wizard's starting set, name for name and icon for icon.
private val EXPENSE = listOf(
    "Food icon.food.restaurant",
    "  Groceries icon.food.groceries",
    "  Cafes icon.food.cafe",
    "  Restaurants icon.food.restaurant",
    "  Delivery icon.food.delivery",
    "Home icon.home.house",
    "  Rent icon.home.rent",
    "  Utilities icon.home.utilities",
    "  Internet icon.home.internet",
    "  Mobile phone icon.home.phone",
    "  Repairs icon.home.repair",
    "  Appliances icon.home.appliances",
    "Transport icon.transport.vehicle",
    "  Fuel icon.transport.fuel",
    "  Public transport icon.transport.public-transport",
    "  Taxi icon.transport.taxi",
    "  Parking icon.transport.parking",
    "  Car service icon.transport.car-service",
    "Health icon.health.medical",
    "  Pharmacy icon.health.pharmacy",
    "  Doctor icon.health.doctor",
    "  Dental icon.health.dental",
    "  Fitness icon.health.fitness",
    "Family icon.family.relatives",
    "  Kids icon.family.kids",
    "  Pets icon.family.pets",
    "  Partner icon.family.partner",
    "  Relatives icon.family.relatives",
    "Personal care icon.personal.beauty",
    "  Hairdresser icon.personal.beauty",
    "  Cosmetics icon.shopping.purchases",
    "  Beauty salon icon.personal.beauty",
    "  Accessories icon.shopping.accessories",
    "  Jewelry icon.shopping.jewelry",
    "Clothes icon.shopping.clothes",
    "Entertainment icon.entertainment.events",
    "  Cinema icon.entertainment.cinema",
    "  Hobbies icon.leisure.hobby",
    "Subscriptions icon.online.subscriptions",
    "  Streaming icon.online.streaming",
    "  Software icon.online.software",
    "Travel icon.travel.trip",
    "  Hotels icon.travel.hotel",
    "  Flights icon.transport.flight",
    "  Excursions icon.travel.sightseeing",
    "  Attractions icon.entertainment.attractions",
    "  Museums icon.travel.museum",
    "  Souvenirs icon.giving.gift",
    "  Documents icon.personal.documents",
    "Gifts icon.giving.gift",
    "  Celebrations icon.entertainment.party",
    "  Flowers icon.leisure.flowers",
    "  Charity icon.giving.charity",
    "Education icon.leisure.education",
    "Fees and taxes icon.finance.taxes",
    "  Taxes icon.finance.taxes",
    "  Insurance icon.finance.insurance",
    "  Fees icon.finance.fees",
    "  Fines icon.finance.fines",
)

private val INCOME = listOf(
    "Salary icon.work.salary",
    "Bonus icon.work.bonus",
    "Freelance icon.work.freelance",
    "Transfer icon.finance.exchange",
    "Gifts icon.giving.gift",
    "Interest icon.finance.interest",
    "Cashback icon.finance.cashback",
    "Investments icon.finance.investment",
    "Rental income icon.work.rental",
)

private val ACCOUNTS = listOf(
    "Current icon.finance.card",
    "Savings icon.finance.safe",
    "Cash icon.finance.cash",
)

private fun said(tree: List<DraftCategory>): List<String> =
    tree.flatMap { listOf("${it.name} ${it.icon}") + said(it.children).map { child -> "  $child" } }

// The wizard over the whole app as FakeActivity starts it.
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xhdpi")
class NewWorkspaceTest {
    @After
    fun stop() = stopKoin()

    private lateinit var activity: FakeActivity

    private fun app(scenario: String, test: ComposeUiTest.() -> Unit) = runEmptyComposeUiTest {
        val intent = Intent(RuntimeEnvironment.getApplication(), FakeActivity::class.java).putExtra("scenario", scenario)
        Robolectric.buildActivity(FakeActivity::class.java, intent).use {
            it.setup()
            activity = it.get()
            test()
        }
    }

    private fun ComposeUiTest.shows(text: String) = waitUntil(timeoutMillis = 10_000) {
        onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun ComposeUiTest.press(text: String) {
        shows(text)
        // Longer than the wizard ignores a tap after its step changed.
        Thread.sleep(400)
        onAllNodes(hasText(text) and hasClickAction()).onFirst().performClick()
    }

    private fun ComposeUiTest.walk() {
        shows("1 of 4")
        press("Next")
        shows("Expense categories")
        press("Food")
        shows("Edit category")
        shows("Subcategories")
        press("Done")
        press("Next")
        shows("Income categories")
        press("Next")
        shows("4 of 4")
        press("Current")
        shows("Edit account")
        press("Done")
        press("Create workspace")
    }

    @Test
    fun `the empty page's button leads through the steps to the new workspace`() = app("NO_WORKSPACES") {
        press("New workspace")
        walk()

        shows("Overview")
        shows("My finances")
    }

    @Test
    fun `from an open workspace the sheet leads to the wizard, and it can be created at once`() = app("ORDINARY") {
        shows("Latest")
        onAllNodes(hasText("Personal") and hasClickAction()).onFirst().performClick()
        shows("Workspaces")
        onNodeWithContentDescription("New workspace").performClick()
        press("Create it now")

        shows("My finances")
    }

    @Test
    fun `what is missing is named on a page of its own`() = app("CREATION_PARTIAL") {
        shows("Latest")
        onAllNodes(hasText("Personal") and hasClickAction()).onFirst().performClick()
        onNodeWithContentDescription("New workspace").performClick()
        press("Create it now")

        shows("Not created: Current, Savings, Cash")
        press("Open the workspace without them")
        shows("My finances")
    }

    @Test
    fun `at twice the text size, in the dark, every step can be passed`() {
        RuntimeEnvironment.setFontScale(2f)
        RuntimeEnvironment.setQualifiers("+night")
        app("NO_WORKSPACES") {
            press("New workspace")
            shows("1 of 4")
            press("Next")
            shows("2 of 4")
            press("Skip")
            shows("3 of 4")
            press("Back")
            shows("2 of 4")
            press("Next")
            press("Next")
            shows("4 of 4")
            onNode(hasContentDescription("Remove Cash")).performScrollTo().performClick()
            press("Create workspace")
            shows("My finances")
        }
    }

    @Test
    fun `what is created untouched is the web's starting set`() = app("NO_WORKSPACES") {
        press("New workspace")
        walk()
        shows("Overview")

        val sent = GlobalContext.get().get<FakeWorld>().drafts.value.single()
        assertEquals(EXPENSE, said(sent.expense))
        assertEquals(INCOME, said(sent.income))
        assertEquals(ACCOUNTS, sent.accounts.map { "${it.name} ${it.icon}" })
        assertEquals(List(3) { Amount(0) }, sent.accounts.map { it.initialBalance })
    }

    @Test
    fun `typing goes on after a rotation`() = runEmptyComposeUiTest {
        val intent = Intent(RuntimeEnvironment.getApplication(), FakeActivity::class.java).putExtra("scenario", "NO_WORKSPACES")
        Robolectric.buildActivity(FakeActivity::class.java, intent).use {
            it.setup()
            press("New workspace")
            shows("1 of 4")
            onNode(hasSetTextAction()).performTextInput("Fam")
            waitForIdle()
            it.recreate()
            shows("1 of 4")
            waitForIdle()

            onNode(hasSetTextAction()).performTextInput("ily")

            shows("Family")
        }
    }

    @Test
    fun `a send that failed behind the user's back is told of by the workspaces`() = app("CREATION_PARTIAL") {
        shows("Latest")
        val accounts = listOf(DraftAccount("a", "Till", null, "EUR", null))
        GlobalContext.get().get<FakeWorld>().creation.create(WorkspaceDraft("Trips", "EUR", emptyList(), emptyList(), accounts))
        onAllNodes(hasText("Personal") and hasClickAction()).onFirst().performClick()

        press("A new workspace was not finished. See it")

        shows("Not created: Till")
    }

    @Test
    fun `a sign-in that is needed is named, and leads to it`() = app("ORDINARY") {
        val state = NewWorkspaceState.Editing(
            NewContent("Trips", "EUR", emptyList(), emptyList(), emptyList()),
            NewStep.NAME,
            editor = null,
            editorProblem = null,
            nameProblem = null,
            refusal = null,
            unknownOutcome = false,
            blocked = Stopped.SignInNeeded,
            suggested = false,
            offline = false,
            canCreateNow = false,
            edited = false,
            seeded = false,
            depth = 0,
        )
        var asked = 0
        val actions = NewWorkspaceActions(signIn = { asked++ })
        activity.setContent { FintraceTheme { NewWorkspaceContent(state, actions) } }
        waitForIdle()

        press("Sign in again to sync")
        waitForIdle()

        assertEquals(1, asked)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun `the last step's button keeps to one line`() = app("NO_WORKSPACES") {
        press("New workspace")
        press("Next")
        press("Next")
        press("Next")
        shows("4 of 4")

        val layouts = mutableListOf<TextLayoutResult>()
        onNode(hasText("Create workspace"), useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }

        assertEquals(1, layouts.single().lineCount)
    }
}

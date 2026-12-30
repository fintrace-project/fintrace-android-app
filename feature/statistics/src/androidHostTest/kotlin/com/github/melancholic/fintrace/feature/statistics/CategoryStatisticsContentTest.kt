package com.github.melancholic.fintrace.feature.statistics

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.github.melancholic.fintrace.core.domain.CategoryId
import com.github.melancholic.fintrace.core.domain.CategoryTree
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.Period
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
import kotlin.test.assertTrue

// The page as the fakes answer it: one level of one kind.
internal fun categoryStateOf(
    scenario: Scenario = Scenario.STATISTICS,
    kind: Kind = Kind.EXPENSE,
    inside: String? = null,
    filter: StatisticsFilter = StatisticsFilter(),
): CategoryStatisticsState = runBlocking {
    val world = FakeWorld(scenario)
    val workspace = world.ledger.openWorkspace().first()!!
    val id = workspace.id
    val period = Period.Month(YearMonth(2027, 1))
    val accounts = world.ledger.accounts(id).first().filterNot { it.pending }
    val tree = world.ledger.categories(id).first()
    val level = inside?.let { name -> tree.all.single { it.name == name && it.kind == kind }.id }
    val totals = world.statistics.categories(id, period, kind, filter).first()!!.value
    val figures = levelFigures(totals, tree, level)
    CategoryStatisticsState(
        StatisticsPick(id, period, filter, world.clock.today.value, accounts, workspace.defaultCurrency),
        kind,
        openCategory(level, tree),
        figures,
        withoutRate = totals.withoutRate,
    )
}

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "en-rUS-w380dp-h891dp-xhdpi", application = Application::class)
class CategoryStatisticsContentTest {
    private var state by mutableStateOf<CategoryStatisticsState?>(null)
    private val opened = mutableListOf<CategoryId>()
    private val kinds = mutableListOf<Kind>()
    private var backs = 0
    private var ups = 0
    private var refreshes = 0
    private val periods = mutableListOf<Period>()
    private val filters = mutableListOf<StatisticsFilter>()

    @Before
    fun registerActivity() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app.packageName, ComponentActivity::class.java.name))
    }

    private fun ComposeUiTest.page(shown: CategoryStatisticsState = categoryStateOf()) {
        state = shown
        val actions = CategoryStatisticsActions(
            { backs++ },
            { kinds += it },
            { opened += it },
            { ups++ },
            { periods += it },
            { filters += it },
            { refreshes++ },
        )
        setContent { FintraceTheme { CategoryStatisticsContent(state, actions) } }
    }

    private fun ComposeUiTest.row(start: String) = onNodeWithContentDescription("$start,", substring = true)

    private fun ComposeUiTest.texts(text: String) = onAllNodesWithText(text, substring = true).fetchSemanticsNodes().size

    private fun ComposeUiTest.spoken(part: String) = onAllNodesWithContentDescription(part, substring = true).fetchSemanticsNodes().size

    @Test
    fun `a row reads in one piece, the largest first`() = runComposeUiTest {
        page()

        onNodeWithContentDescription("Food, €708.00, 45%").assertExists()
        onNodeWithContentDescription("Rent, €600.00, 38%").assertExists()
        assertTrue(row("Food").getUnclippedBoundsInRoot().top < row("Rent").getUnclippedBoundsInRoot().top)
        onNodeWithText("Categories").assertExists()
        onNodeWithText("€1,577.00").assertExists()
        onNodeWithText("January 2027").assertExists()
    }

    @Test
    fun `a row with subcategories opens them, and says so`() = runComposeUiTest {
        page()
        val food = row("Food")
        food.assertHasClickAction()
        food.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        food.assert(SemanticsMatcher("opens") { it.config[SemanticsActions.OnClick].label == "Open the subcategories" })
        assertTrue(food.getUnclippedBoundsInRoot().height >= 48.dp)

        food.performClick()

        assertEquals(listOf(state!!.figures!!.rows.first().line.id), opened)
        row("Rent").assertHasNoClickAction()
    }

    @Test
    fun `back leaves from the top`() = runComposeUiTest {
        page()

        onNodeWithContentDescription("Back").performClick()

        assertEquals(1 to 0, backs to ups)
    }

    @Test
    fun `inside a category its name heads the page, with its share, and back goes up`() = runComposeUiTest {
        page(categoryStateOf(inside = "Food"))

        onNodeWithText("Food").assertExists()
        onNodeWithText("€708.00").assertExists()
        onNodeWithText("45% of all expenses").assertExists()
        row("Groceries").assertExists()
        assertEquals(0, texts("Income"))

        onNodeWithContentDescription("Back").performClick()

        assertEquals(0 to 1, backs to ups)
    }

    @Test
    fun `deeper down the share is of the category above, and own operations are called so`() = runComposeUiTest {
        val inside = categoryStateOf(inside = "Food")
        val own = inside.figures!!.rows.first().copy(own = true)
        page(
            inside.copy(
                level = inside.level!!.copy(parentName = "Home"),
                figures = inside.figures.copy(rows = listOf(own)),
            ),
        )

        onNodeWithText("45% of Home").assertExists()
        onNodeWithContentDescription("${own.line.name} itself,", substring = true).assertExists()
    }

    @Test
    fun `income is chosen by the switch`() = runComposeUiTest {
        page()
        onNodeWithText("Expenses").assertIsSelected()

        onNodeWithText("Income").performClick()

        assertEquals(listOf(Kind.INCOME), kinds)
    }

    @Test
    fun `an older Core gives rows without percentages`() = runComposeUiTest {
        page(categoryStateOf(Scenario.STATISTICS_OLDER_CORE))

        onNodeWithContentDescription("Food, €708.00").assertExists()
        assertEquals(0, texts("%") + spoken("%"))

        state = categoryStateOf(Scenario.STATISTICS_OLDER_CORE, inside = "Food")
        waitForIdle()

        assertEquals(0, texts("%") + spoken("%") + texts("of all"))
    }

    @Test
    fun `a row without a rate says so, never zero, and the currencies are named`() = runComposeUiTest {
        val shown = categoryStateOf()
        val rows = shown.figures!!.rows
        val first = rows.first().let { it.copy(line = it.line.copy(amount = null, ratio = null)) }
        page(shown.copy(figures = shown.figures.copy(rows = listOf(first) + rows.drop(1)), withoutRate = listOf("EUR")))

        onNodeWithContentDescription("Food, no rate").assertExists()
        onNodeWithText("EUR not included: no rate").assertExists()
        assertEquals(0, texts("€0.00") + spoken("€0.00"))
    }

    @Test
    fun `no rate for any account offers their currencies, as the other pages do`() = runComposeUiTest {
        page(categoryStateOf(Scenario.STATISTICS_NO_RATE))

        onNodeWithText("No exchange rate").assertExists()
        assertEquals(0, spoken("Food,") + texts("not included"))

        onNodeWithText("Show USD accounts").performScrollTo().performClick()

        val usd = state!!.pick.accounts.filter { it.currency == "USD" }.map { it.id }.toSet()
        assertEquals(listOf(StatisticsFilter(usd)), filters)
    }

    @Test
    fun `categories the phone does not know are left out without claiming no expenses`() = runComposeUiTest {
        val world = FakeWorld(Scenario.STATISTICS)
        val totals = runBlocking {
            val id = world.ledger.openWorkspace().first()!!.id
            world.statistics.categories(id, Period.Month(YearMonth(2027, 1)), Kind.EXPENSE, StatisticsFilter()).first()!!.value
        }
        page(categoryStateOf().copy(figures = levelFigures(totals, CategoryTree(emptyList()), null)))

        onNodeWithText("€1,577.00").assertExists()
        assertEquals(0, texts("No expenses in this period"))
    }

    @Test
    fun `the chosen half of the switch is filled with the accent, the other is not`() = runComposeUiTest {
        var accent = Color.Unspecified
        state = categoryStateOf()
        setContent {
            FintraceTheme {
                accent = MaterialTheme.colorScheme.primary
                CategoryStatisticsContent(state, CategoryStatisticsActions({}, {}, {}, {}, {}, {}, {}))
            }
        }

        fun filled(label: String): Float {
            val pixels = onNodeWithText(label).captureToImage().toPixelMap().buffer
            return pixels.count { it == accent.toArgb() }.toFloat() / pixels.size
        }

        assertTrue(filled("Expenses") > 0.5f, "${filled("Expenses")}")
        // Without an accent its letters are of the accent's ink, a few pixels of the half.
        assertTrue(filled("Income") < 0.1f, "${filled("Income")}")
    }

    @Test
    fun `an empty branch says so for its kind`() = runComposeUiTest {
        val shown = categoryStateOf()
        val nothing = shown.figures!!.copy(total = null, rows = emptyList(), empty = true)
        page(shown.copy(figures = nothing))
        onNodeWithText("No expenses in this period").assertExists()
        assertEquals(0, texts("no rate"))

        state = shown.copy(kind = Kind.INCOME, figures = nothing)
        waitForIdle()

        onNodeWithText("No income in this period").assertExists()
    }

    @Test
    fun `an empty level offers the way back to all categories`() = runComposeUiTest {
        val shown = categoryStateOf(inside = "Food")
        page(shown.copy(figures = shown.figures!!.copy(total = null, rows = emptyList(), empty = true)))

        onNodeWithText("Nothing in Food in this period").assertExists()
        onNodeWithText("All categories").performClick()

        assertEquals(1, ups)
    }

    @Test
    fun `no answer leaves a placeholder under the pickers`() = runComposeUiTest {
        page(categoryStateOf().copy(figures = null))

        onAllNodesWithTag(PLACEHOLDER).fetchSemanticsNodes().let { assertEquals(1, it.size) }
        onNodeWithText("January 2027").assertExists()
        assertEquals(0, texts("in this period"))
    }

    private fun notHeld(goTo: Period.Dated? = Period.Month(YearMonth(2027, 1))) = categoryStateOf()
        .copy(figures = null, stopped = Stopped.Offline, instead = Instead.NotHeld(Stopped.Offline, goTo))

    @Test
    fun `a period not on the phone says so, leads to one that is, and keeps the switch`() = runComposeUiTest {
        page(notHeld())

        onNodeWithText("January 2027 is not on the phone").assertExists()
        onAllNodesWithTag(PLACEHOLDER).fetchSemanticsNodes().let { assertEquals(0, it.size) }

        onNodeWithText("Go to January 2027").performClick()
        onNodeWithText("Income").performClick()

        assertEquals(listOf<Period>(Period.Month(YearMonth(2027, 1))), periods)
        assertEquals(listOf(Kind.INCOME), kinds)
    }

    @Test
    fun `without a period to go to there is no button`() = runComposeUiTest {
        page(notHeld(goTo = null))

        assertEquals(0, texts("Go to"))
    }

    @Test
    fun `a workspace being fetched, without accounts or with the picked ones gone, says so`() = runComposeUiTest {
        val shown = categoryStateOf().copy(figures = null)
        page(shown.copy(instead = Instead.Pulling(FirstPull.OFFLINE)))
        onNodeWithText("Connect once to begin").assertExists()

        state = shown.copy(instead = Instead.NoAccounts)
        onNodeWithText("No accounts yet").assertExists()

        state = shown.copy(instead = Instead.AccountsGone)
        onNodeWithText("These accounts are gone").assertExists()
        onNodeWithText("January 2027").assertExists()
    }

    @Test
    fun `a pull refreshes also where a message stands in place of the list`() = runComposeUiTest {
        page(notHeld())

        onRoot().performTouchInput { swipeDown(startY = centerY, endY = bottom) }
        waitForIdle()

        assertEquals(1, refreshes)
    }

    @Test
    fun `an answer on its way is read as loading`() = runComposeUiTest {
        page(categoryStateOf().copy(figures = null))
        onNodeWithContentDescription("Categories, loading").assertExists()

        state = categoryStateOf(inside = "Food").copy(figures = null)
        waitForIdle()

        onNodeWithContentDescription("Food, loading").assertExists()
    }

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h1600dp-xhdpi")
    fun `every bar's track is as long as the next, at the largest text`() {
        RuntimeEnvironment.setFontScale(2f)
        runComposeUiTest {
            var track = Color.Unspecified
            state = categoryStateOf()
            val actions = CategoryStatisticsActions({}, {}, {}, {}, {}, {}, {})
            setContent {
                FintraceTheme {
                    track = MaterialTheme.colorScheme.outlineVariant
                    CategoryStatisticsContent(state, actions)
                }
            }

            val ends = listOf("Food", "Rent", "Clothes", "Subscriptions").map { trackEnd(row(it), track) }

            assertEquals(1, ends.distinct().size, "$ends")
        }
    }

    @Test
    fun `a level opens at its top, however far the one above was scrolled`() = runComposeUiTest {
        val shown = categoryStateOf()
        val rows = shown.figures!!.rows
        val long = shown.figures.copy(rows = rows + rows + rows)
        page(shown.copy(figures = long))
        onAllNodesWithContentDescription("Rent,", substring = true)[2].performScrollTo()

        state = categoryStateOf(inside = "Food").copy(figures = long)
        waitForIdle()

        onNodeWithText("January 2027").assertIsDisplayed()
    }
}

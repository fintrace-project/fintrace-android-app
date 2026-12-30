package com.github.melancholic.fintrace

import android.content.Intent
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runEmptyComposeUiTest
import com.github.melancholic.fintrace.core.fakes.Scenario
import org.junit.After
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import kotlin.test.Test

private const val TIMEOUT = 15_000L

// The categories page inside the whole app: how it is reached and left.
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xhdpi")
class CategoryStatisticsPagesTest {
    @After
    fun stop() = stopKoin()

    private fun app(test: ComposeUiTest.(ActivityController<FakeActivity>) -> Unit) = runEmptyComposeUiTest {
        val intent = Intent(RuntimeEnvironment.getApplication(), FakeActivity::class.java)
            .putExtra("scenario", Scenario.STATISTICS.name)
        Robolectric.buildActivity(FakeActivity::class.java, intent).use {
            it.setup()
            test(it)
        }
    }

    private fun ComposeUiTest.shows(text: String) = waitUntil(timeoutMillis = TIMEOUT) {
        onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    private fun ComposeUiTest.says(start: String) = waitUntil(timeoutMillis = TIMEOUT) {
        onAllNodesWithContentDescription(start, substring = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun ComposeUiTest.press(description: String) {
        says(description)
        onNodeWithContentDescription(description, substring = true).performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.open(text: String) {
        shows(text)
        onAllNodes(hasText(text) and hasClickAction()).onFirst().performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.categories() {
        open("Statistics")
        press("The month before")
        shows("January 2027")
        shows("All")
        onAllNodes(hasText("All") and hasClickAction()).onFirst().performScrollTo().performClick()
        says("Food, €708.00")
    }

    @Test
    fun `the top expenses lead to the categories, which share the period with the page`() = app {
        categories()
        shows("Categories")
        shows("January 2027")

        press("The month before")
        shows("December 2026")
        press("Back")

        shows("Top expenses")
        shows("December 2026")
    }

    @Test
    fun `the system's back goes up a level before it leaves the page`() = app { activity ->
        categories()
        press("Food, €708.00")
        says("Groceries,")

        activity.get().onBackPressedDispatcher.onBackPressed()
        waitForIdle()

        shows("Categories")
        says("Rent,")

        activity.get().onBackPressedDispatcher.onBackPressed()
        waitForIdle()

        shows("Top expenses")
    }

    @Test
    fun `the level is still open after a rotation`() = app { activity ->
        categories()
        press("Food, €708.00")
        says("Groceries,")

        activity.recreate()
        waitForIdle()

        says("Groceries,")
        shows("Food")
    }
}

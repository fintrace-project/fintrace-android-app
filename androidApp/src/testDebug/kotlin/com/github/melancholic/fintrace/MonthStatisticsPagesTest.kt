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
import org.robolectric.annotation.Config
import kotlin.test.Test

private const val TIMEOUT = 15_000L

// The months page inside the whole app: how it is reached and left.
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xhdpi")
class MonthStatisticsPagesTest {
    @After
    fun stop() = stopKoin()

    private fun app(test: ComposeUiTest.() -> Unit) = runEmptyComposeUiTest {
        val intent = Intent(RuntimeEnvironment.getApplication(), FakeActivity::class.java)
            .putExtra("scenario", Scenario.STATISTICS.name)
        Robolectric.buildActivity(FakeActivity::class.java, intent).use {
            it.setup()
            test()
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

    private fun ComposeUiTest.months() {
        open("Statistics")
        press("The month before")
        shows("January 2027")
        shows("By month")
        onAllNodes(hasText("By month") and hasClickAction()).onFirst().performScrollTo().performClick()
        says("January 2027, left over")
    }

    @Test
    fun `by month leads to the months, and back returns`() = app {
        months()
        shows("The list shows all of 2027.")

        press("Back")

        shows("By month")
        shows("January 2027")
    }

    @Test
    fun `a month tapped is shown by the whole page`() = app {
        months()
        press("The month before")
        says("November 2026, left over")

        press("November 2026, left over")

        shows("By month")
        shows("November 2026")
    }
}

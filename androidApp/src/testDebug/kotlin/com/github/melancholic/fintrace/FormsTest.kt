package com.github.melancholic.fintrace

import android.content.Intent
import android.os.Bundle
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runEmptyComposeUiTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

// The forms, over the whole app as FakeActivity starts it. The fake clock stands at 2027-02-03 10:00.
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xhdpi")
class FormsTest {
    @After
    fun stop() = stopKoin()

    private fun launch() = Intent(RuntimeEnvironment.getApplication(), FakeActivity::class.java)
        .putExtra("scenario", "ORDINARY")

    private fun app(test: ComposeUiTest.() -> Unit) = runEmptyComposeUiTest {
        Robolectric.buildActivity(FakeActivity::class.java, launch()).use {
            it.setup()
            test()
        }
    }

    private fun ComposeUiTest.shows(text: String) = waitUntil(timeoutMillis = TIMEOUT) {
        onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun ComposeUiTest.lacks(text: String) = onAllNodesWithText(text, substring = true).assertCountEquals(0)

    private fun ComposeUiTest.open(text: String) {
        shows(text)
        onAllNodes(hasText(text) and hasClickAction()).onFirst().performClick()
    }

    private fun ComposeUiTest.add() {
        shows("Latest")
        onNodeWithContentDescription("Add an operation").performClick()
        shows("Add expense")
    }

    private fun ComposeUiTest.type(text: String, into: String = "Amount") = onNodeWithContentDescription(into).performTextInput(text)

    private fun ComposeUiTest.figure(into: String = "Amount") = onNodeWithContentDescription(into)
        .fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    private fun ComposeUiTest.button(text: String) = onNode(hasText(text) and hasClickAction())

    @Test
    fun `an expense is added and shows at once, pending`() = app {
        add()
        button("Add expense").assertIsNotEnabled()
        type("12.5")
        button("Add expense").assertIsEnabled().performClick()

        shows("Latest")
        shows("−€12.50")
        shows("Pending")
    }

    @Test
    fun `two taps on add make one entry`() = app {
        add()
        type("12.5")
        val add = button("Add expense")

        // Both before anything is drawn again.
        add.performTouchInput {
            click()
            advanceEventTime(60)
            click()
        }

        shows("Latest")
        onAllNodesWithText("−€12.50", substring = true).assertCountEquals(1)
    }

    @Test
    @Config(qualifiers = "de-rDE-w412dp-h915dp-xhdpi")
    fun `a figure typed with a German comma is shown the app's way`() = app {
        add()
        type("12,5")

        onNodeWithContentDescription("Amount").assert(
            SemanticsMatcher("shows 12.5") { it.config[SemanticsProperties.EditableText].text == "12.5" },
        )
        button("Add expense").performClick()
        shows("€12.50")
    }

    @Test
    fun `only a figure can be typed`() = app {
        add()
        type("12")
        type("a")
        type(".5")
        type(".")

        check(figure() == "12.5") { figure() }
    }

    @Test
    fun `an entry opens from the overview, the feed and an account's page`() = app {
        shows("Latest")
        open("Salary")
        shows("Save")
        onNodeWithContentDescription("Close").performClick()

        open("Operations")
        open("Salary")
        shows("Save")
        onNodeWithContentDescription("Close").performClick()

        open("Accounts")
        open("Card")
        open("Salary")
        shows("Repeat")
    }

    @Test
    fun `delete is asked once more`() = app {
        open("Salary")
        open("Delete")
        shows("Delete this operation?")
        open("Cancel")

        shows("Save")
    }

    @Test
    fun `from an account's page the form opens on it`() = app {
        open("Accounts")
        open("Cash")
        shows("Record balance")
        onNodeWithContentDescription("Add an operation").performClick()

        shows("Add expense")
        onNode(hasText("Cash") and hasClickAction()).assertExists()
    }

    @Test
    fun `a later day makes the entry planned`() = app {
        add()
        type("5")
        open("Now")
        onNode(hasText("February 10, 2027", substring = true) and hasClickAction()).performClick()

        shows("Planned for Wednesday 10 February")
        button("Add planned expense").assertIsEnabled()
    }

    @Test
    fun `the time step starts from the phone's time`() = app {
        add()
        open("Now")
        open("Time")

        open("Set the time")

        shows("Today, 10:00")
    }

    @Test
    fun `yesterday is two taps`() = app {
        add()
        open("Now")
        open("Yesterday")

        shows("Yesterday, ")
        lacks("Planned for")
    }

    @Test
    fun `a transfer between two currencies takes two figures`() = app {
        add()
        type("200")
        open("Transfer")
        open("To")
        open("Savings")

        check(figure("Leaves Card") == "200")
        button("Add transfer").assertIsNotEnabled()
        type("220", into = "Arrives on Savings")
        button("Add transfer").assertIsEnabled().performClick()
        shows("Card")
        shows("Pending")
    }

    @Test
    fun `a category is found among all of them`() = app {
        add()
        open("All")
        waitUntil(timeoutMillis = TIMEOUT) {
            onAllNodesWithContentDescription("Search").fetchSemanticsNodes().isNotEmpty()
        }
        // The form behind the sheet has tiles of the same names.
        onAllNodes(hasText("Food") and hasClickAction()).onLast().performClick()
        shows("In Food")
        onAllNodes(hasText("Groceries") and hasClickAction()).onLast().performClick()

        onNode(hasText("Groceries") and hasClickAction()).assert(
            SemanticsMatcher.expectValue(SemanticsProperties.Selected, true),
        )
    }

    @Test
    fun `a parent category found by search is chosen at once`() = app {
        add()
        open("All")
        waitUntil(timeoutMillis = TIMEOUT) {
            onAllNodesWithContentDescription("Search").fetchSemanticsNodes().isNotEmpty()
        }
        type("Food", into = "Search")
        // The search field holds the word too, and takes no click action of a button.
        onAllNodes(hasText("Food") and hasClickAction() and !hasContentDescription("Search")).onLast().performClick()
        waitForIdle()

        onAllNodesWithContentDescription("Search").assertCountEquals(0)
        onNode(hasText("Food") and hasClickAction()).assert(
            SemanticsMatcher.expectValue(SemanticsProperties.Selected, true),
        )
    }

    @Test
    fun `swapped sides show their figures swapped`() = app {
        add()
        type("200")
        open("Transfer")
        open("To")
        open("Savings")
        type("220", into = "Arrives on Savings")

        onNodeWithContentDescription("Swap the accounts").performClick()

        shows("Leaves Savings")
        check(figure("Leaves Savings") == "220") { figure("Leaves Savings") }
        check(figure("Arrives on Card") == "200") { figure("Arrives on Card") }
    }

    @Test
    fun `what is typed survives a rotation`() = runEmptyComposeUiTest {
        Robolectric.buildActivity(FakeActivity::class.java, launch()).use {
            it.setup()
            add()
            type("12.5")

            it.recreate()

            shows("Add expense")
            check(figure() == "12.5") { figure() }
        }
    }

    @Test
    fun `what is typed survives the death of the process`() = runEmptyComposeUiTest {
        val state = Bundle()
        Robolectric.buildActivity(FakeActivity::class.java, launch()).use {
            it.setup()
            add()
            type("12.5")
            it.pause().stop().saveInstanceState(state)
        }
        // A new process: its own Koin, and nothing of the fakes but what FakeActivity loads again.
        stopKoin()
        FakeActivity::class.java.getDeclaredField("loaded").apply { isAccessible = true }.setBoolean(null, false)
        (RuntimeEnvironment.getApplication() as FintraceApplication).onCreate()

        Robolectric.buildActivity(FakeActivity::class.java, launch()).use {
            it.setup(state)

            shows("Add expense")
            check(figure() == "12.5") { figure() }
        }
    }

    private companion object {
        const val TIMEOUT = 15_000L
    }
}

package com.github.melancholic.fintrace

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.setContent
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runEmptyComposeUiTest
import com.github.melancholic.fintrace.core.domain.ImportFile
import com.github.melancholic.fintrace.core.domain.ImportTarget
import com.github.melancholic.fintrace.core.fakes.FakeWorld
import com.github.melancholic.fintrace.core.ui.FintraceTheme
import com.github.melancholic.fintrace.feature.manage.ImportActions
import com.github.melancholic.fintrace.feature.manage.ImportContent
import com.github.melancholic.fintrace.feature.manage.ImportPage
import kotlinx.io.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.context.stopKoin
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

private object Named : ImportFile {
    override val name = "history.mok"
    override val size = 10L

    override fun open() = Buffer()
}

// The import over the whole app as FakeActivity starts it.
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xhdpi")
class ImportTest {
    @After
    fun stop() = stopKoin()

    private lateinit var controller: ActivityController<FakeActivity>

    private fun app(scenario: String, test: ComposeUiTest.() -> Unit) = runEmptyComposeUiTest {
        val intent = Intent(RuntimeEnvironment.getApplication(), FakeActivity::class.java).putExtra("scenario", scenario)
        Robolectric.buildActivity(FakeActivity::class.java, intent).use {
            controller = it
            it.setup()
            test()
        }
    }

    private fun ComposeUiTest.shows(text: String) = waitUntil(timeoutMillis = 10_000) {
        onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun ComposeUiTest.press(text: String) {
        shows(text)
        onAllNodes(hasText(text) and hasClickAction()).onFirst().performClick()
    }

    // What the phone's picker would give back.
    private fun ComposeUiTest.pick() {
        press("Choose a file")
        waitForIdle()
        val activity = controller.get()
        val asked = shadowOf(activity).nextStartedActivityForResult.intent
        shadowOf(activity).receiveResult(asked, Activity.RESULT_OK, Intent().setData(Uri.parse("content://files/history.mok")))
        shows("history.mok")
    }

    private fun ComposeUiTest.toImportStep() {
        onAllNodes(hasText("Import history") and hasClickAction()).onFirst().performScrollTo()
        press("Import history")
        press("Next")
        shows("2 of 2")
    }

    private fun ComposeUiTest.fromSheet() {
        shows("Latest")
        press("Personal")
        shows("Workspaces")
        waitForIdle()
        onNodeWithContentDescription("New workspace").performClick()
        toImportStep()
    }

    private val started get() = GlobalContext.get().get<FakeWorld>().startedImports.value

    @Test
    fun `the first workspace can be made from a file`() = app("NO_WORKSPACES") {
        press("New workspace")
        toImportStep()
        pick()

        press("Import")
        shows("Your history is here")
        shows("500")
        press("Open the workspace")

        shows("Overview")
        assertEquals(listOf(ImportTarget.New("My finances", "EUR")), started.map { it.first })
    }

    @Test
    fun `an empty workspace's overview leads to the import without steps`() = app("EMPTY") {
        press("Import history")
        shows("Into ")
        pick()

        press("Import")
        shows("Your history is here")
        press("Open the workspace")

        shows("Overview")
        assertEquals(1, started.size)
    }

    @Test
    fun `the chosen file survives a rotation, with nothing sent`() = app("NO_WORKSPACES") {
        press("New workspace")
        toImportStep()
        pick()

        controller.recreate()

        shows("history.mok")
        assertEquals(0, started.size)
    }

    @Test
    fun `a refused file says so, with the workspace left empty`() = app("IMPORT_REFUSED") {
        fromSheet()
        pick()
        press("Import")

        shows("Nothing was imported")
        shows("was created and is still empty")
        shows("Open the workspace")
        // The workspace is there: the choice is not to be gone back to.
        assertEquals(0, onAllNodesWithText("Back").fetchSemanticsNodes().size)
    }

    @Test
    fun `an import that failed behind the user's back is told of by the workspaces`() = app("IMPORT_REFUSED") {
        shows("Latest")
        GlobalContext.get().get<FakeWorld>().imports.start(ImportTarget.New("Trips", "EUR"), Named)
        press("Personal")

        press("A new workspace was not finished. See it")

        shows("Into Trips")
    }

    @Test
    fun `an end read from the status alone does not claim the history`() = app("ORDINARY") {
        shows("Latest")
        controller.get().setContent {
            FintraceTheme { ImportContent(ImportPage.Done("Trips", null, null, null), ImportActions()) }
        }

        shows("The workspace is ready")
    }

    @Test
    fun `an import with no answer is being checked`() = app("IMPORT_UNKNOWN") {
        fromSheet()
        pick()
        press("Import")

        shows("Checking the import")
    }

    @Test
    fun `an import that lost the network can be pressed again`() = app("IMPORT_OFFLINE") {
        fromSheet()
        pick()
        press("Import")

        shows("The connection was lost before the file was sent")
    }

    @Test
    fun `at twice the text size, in the dark, a file too big is said`() {
        RuntimeEnvironment.setFontScale(2f)
        RuntimeEnvironment.setQualifiers("+night")
        app("IMPORT_TOO_LARGE") {
            fromSheet()
            pick()
            press("Import")

            shows("Up to 50 MB can be imported")
        }
    }
}

package com.github.melancholic.fintrace

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import com.github.melancholic.fintrace.core.domain.SyncState
import com.github.melancholic.fintrace.core.ui.FintraceTheme
import com.github.melancholic.fintrace.core.ui.StatusStrip
import com.github.melancholic.fintrace.feature.settings.SettingsContent
import com.github.melancholic.fintrace.feature.settings.SettingsState
import com.github.melancholic.fintrace.feature.settings.SignOutWarning
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "ru-rRU", application = Application::class)
class LanguageTest {
    @Before
    fun registerActivity() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app.packageName, ComponentActivity::class.java.name))
    }

    // Russian counts 21 as one.
    @Test
    fun `a plural takes English's form on a Russian phone`() = runComposeUiTest {
        setContent {
            FintraceTheme {
                StatusStrip(SyncState(activity = SyncState.Activity.PULLING), {}, progress = SyncState.Progress(done = 1, of = 21))
            }
        }
        onNodeWithText("Syncing · 1 of 21 workspaces").assertExists()
    }

    @Test
    fun `one is still one`() = runComposeUiTest {
        setContent {
            FintraceTheme { SettingsContent(SettingsState(warning = SignOutWarning(unsent = 1)), {}, {}, {}, {}, {}) }
        }
        onNodeWithText("1 change was not sent and will be lost.", substring = true).assertExists()
    }
}

package com.github.melancholic.fintrace.feature.statistics

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.BalanceHistory
import com.github.melancholic.fintrace.core.ui.FintraceTheme
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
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

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "en-rUS-w380dp-h891dp-xhdpi", application = Application::class)
class BalanceChartUiTest {
    private var picked by mutableStateOf<LocalDate?>(null)
    private val picks = mutableListOf<LocalDate>()

    @Before
    fun registerActivity() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app.packageName, ComponentActivity::class.java.name))
    }

    private fun history(
        vararg units: Long?,
        from: LocalDate = LocalDate(2027, 1, 1),
        step: DateTimeUnit.DateBased = DateTimeUnit.DAY
    ) = BalanceHistory(
        currency = "EUR",
        withoutRate = emptyList(),
        from = from,
        points = units.mapIndexed { i, value -> BalanceHistory.Point(from.plus(i, step), value?.let { Amount(it * 10_000) }) },
        closing = null,
        change = null,
        changeRatio = null,
        byCurrency = emptyList(),
    )

    private fun ComposeUiTest.chart(history: BalanceHistory, byMonth: Boolean = false) = setContent {
        FintraceTheme {
            BalanceChart(
                history = history,
                byMonth = byMonth,
                today = LocalDate(2027, 2, 3),
                picked = picked,
                onPick = {
                    picks += it
                    picked = it
                },
                modifier = Modifier.width(348.dp).testTag("chart"),
            )
        }
    }

    private fun ComposeUiTest.says(state: String, name: String = "Balance by day") {
        onNodeWithContentDescription(name).assert(hasStateDescription(state))
    }

    @Test
    fun `with nothing picked the last day is spoken`() = runComposeUiTest {
        chart(history(100, -20))
        says("Jan 2: −€20.00")
    }

    @Test
    fun `the picked day is spoken and a tap picks by date`() = runComposeUiTest {
        picked = LocalDate(2027, 1, 2)
        chart(history(100, 200, 300))
        says("Jan 2: €200.00")
        onNodeWithTag("chart").performTouchInput { click(Offset(width * 0.99f, height * 0.5f)) }
        waitForIdle()
        assertEquals(listOf(LocalDate(2027, 1, 3)), picks)
        says("Jan 3: €300.00")
    }

    @Test
    fun `a screen reader moves through the days`() = runComposeUiTest {
        chart(history(100, 200, 300))
        onNodeWithTag("chart").performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(1f)) }
        waitForIdle()
        assertEquals(listOf(LocalDate(2027, 1, 2)), picks)
    }

    @Test
    fun `a day without a rate is not zero`() = runComposeUiTest {
        chart(history(100, null))
        says("Jan 2: no rate")
    }

    @Test
    fun `a month is spoken with its year`() = runComposeUiTest {
        chart(history(5, 6, from = LocalDate(2026, 8, 1), step = DateTimeUnit.MONTH), byMonth = true)
        says("September 2026: €6.00", name = "Balance by month")
    }

    @Test
    fun `no points cannot be picked from`() = runComposeUiTest {
        chart(history())
        onNodeWithTag("chart").performTouchInput { click(center) }
        waitForIdle()
        assertEquals(emptyList(), picks)
        says("")
    }

    @Test
    fun `a picked day that is not there picks nothing`() = runComposeUiTest {
        picked = LocalDate(2026, 5, 5)
        chart(history(100))
        says("Jan 1: €100.00")
    }

    @Test
    fun `zeros and twelve digits are drawn at the largest text`() {
        RuntimeEnvironment.setFontScale(2f)
        runComposeUiTest {
            picked = LocalDate(2027, 1, 1)
            chart(history(0, 999_999_999_999, -999_999_999_999))
            says("Jan 1: €0.00")
        }
    }
}

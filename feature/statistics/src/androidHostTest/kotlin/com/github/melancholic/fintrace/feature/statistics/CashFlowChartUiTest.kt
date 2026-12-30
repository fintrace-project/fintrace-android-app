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
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.CashFlow
import com.github.melancholic.fintrace.core.domain.Flows
import com.github.melancholic.fintrace.core.ui.FintraceTheme
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.plusMonth
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals

private val DECEMBER = YearMonth(2026, 12)
private val JANUARY = YearMonth(2027, 1)

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "en-rUS-w380dp-h891dp-xhdpi", application = Application::class)
class CashFlowChartUiTest {
    private var picked by mutableStateOf<YearMonth?>(null)
    private val picks = mutableListOf<YearMonth>()

    @Before
    fun registerActivity() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app.packageName, ComponentActivity::class.java.name))
    }

    private fun flows(
        income: Long?,
        expenses: Long?,
        net: Long?
    ) = Flows(
        income?.let { Amount(it * 10_000) },
        expenses?.let { Amount(it * 10_000) },
        net?.let { Amount(it * 10_000) },
        netRatio = null,
    )

    private fun ComposeUiTest.chart(vararg months: Flows) = setContent {
        var month = DECEMBER
        val cashFlow = CashFlow(
            currency = "EUR",
            withoutRate = emptyList(),
            empty = months.isEmpty(),
            from = LocalDate(2026, 12, 1),
            total = flows(null, null, null),
            months = months.map { flows -> CashFlow.Month(month, flows).also { month = month.plusMonth() } },
        )
        FintraceTheme {
            CashFlowChart(
                cashFlow = cashFlow,
                picked = picked,
                onPick = {
                    picks += it
                    picked = it
                },
                modifier = Modifier.width(348.dp).testTag("chart"),
            )
        }
    }

    private fun ComposeUiTest.month(spoken: String) = onNodeWithContentDescription(spoken)

    @Test
    fun `each month is spoken with its three figures`() = runComposeUiTest {
        chart(flows(2000, 1500, 500), flows(100, 400, -300))
        month("December 2026: income €2,000.00, expenses €1,500.00, left over +€500.00").assertExists()
        month("January 2027: income €100.00, expenses €400.00, left over −€300.00").assertExists()
    }

    @Test
    fun `a figure without a rate is not zero`() = runComposeUiTest {
        chart(flows(null, 0, null))
        month("December 2026: income no rate, expenses €0.00, left over no rate").assertExists()
    }

    @Test
    fun `the picked month is selected and another is picked by its element or a tap`() = runComposeUiTest {
        picked = JANUARY
        chart(flows(1, 1, 0), flows(2, 2, 0))
        onNodeWithContentDescription("January", substring = true).assertIsSelected()
        onNodeWithContentDescription("December", substring = true).assertIsNotSelected().performClick()
        waitForIdle()
        onNodeWithContentDescription("December", substring = true).assertIsSelected()
        onNodeWithTag("chart").performTouchInput { click(Offset(width * 0.99f, height * 0.5f)) }
        waitForIdle()
        assertEquals(listOf(DECEMBER, JANUARY), picks)
    }

    @Test
    fun `no months cannot be picked from`() = runComposeUiTest {
        chart()
        onNodeWithTag("chart").performTouchInput { click(center) }
        waitForIdle()
        assertEquals(emptyList(), picks)
    }

    @Test
    fun `one side and twelve digits are drawn at the largest text`() {
        RuntimeEnvironment.setFontScale(2f)
        runComposeUiTest {
            chart(flows(999_999_999_999, 0, 999_999_999_999))
            month("December 2026: income €999,999,999,999.00, expenses €0.00, left over +€999,999,999,999.00").assertExists()
        }
    }
}

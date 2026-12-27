package com.github.melancholic.fintrace.feature.manage

import com.github.melancholic.fintrace.core.domain.SyncState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class LongPullTest {
    private val state = MutableStateFlow(SyncState())
    private var shown: SyncState.Progress? = null

    private fun pulling(done: Int) = SyncState(SyncState.Activity.PULLING, pulled = SyncState.Progress(done, 3))

    private fun test(body: suspend kotlinx.coroutines.test.TestScope.() -> Unit) = runTest {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { state.longPull().collect { shown = it } }
        body()
    }

    @Test
    fun `a pull shorter than a second shows nothing`() = test {
        state.value = pulling(0)
        advanceTimeBy(900)
        state.value = SyncState()
        advanceTimeBy(2_000)

        assertNull(shown)

        // The next one starts its own second.
        state.value = pulling(0)
        advanceTimeBy(900)
        assertNull(shown)
    }

    @Test
    fun `a longer one is shown as far as it has got, until it ends`() = test {
        state.value = pulling(0)
        advanceTimeBy(600)
        state.value = pulling(1)
        advanceTimeBy(600)

        assertEquals(SyncState.Progress(1, 3), shown)

        state.value = pulling(2)
        assertEquals(SyncState.Progress(2, 3), shown)

        state.value = SyncState()
        assertNull(shown)
    }

    @Test
    fun `the second counts from the start of the pass, before the list has answered`() = test {
        state.value = SyncState(SyncState.Activity.PULLING)
        advanceTimeBy(1_500)
        assertNull(shown)

        state.value = pulling(0)

        assertEquals(SyncState.Progress(0, 3), shown)
    }
}

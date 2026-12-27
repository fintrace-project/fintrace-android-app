package com.github.melancholic.fintrace.core.data

import androidx.work.Configuration
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import com.github.melancholic.fintrace.core.domain.OperationId
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.Write
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.IOException
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AndroidBackgroundWorkTest {
    private val context = RuntimeEnvironment.getApplication()

    private val scope = CoroutineScope(Dispatchers.Default)
    private val background = AndroidBackgroundWork(context, scope)

    // Runs the work on the calling thread, as soon as its conditions are said to be met.
    @BeforeTest
    fun start() {
        val configuration = Configuration.Builder().setExecutor(SynchronousExecutor()).setTaskExecutor(SynchronousExecutor()).build()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, configuration)
    }

    @AfterTest
    fun stop() {
        scope.cancel()
        stopKoin()
    }

    private fun work() = WorkManager.getInstance(context).getWorkInfosForUniqueWork(REPLAY_WORK).get().single()

    @Test
    fun `asked for twice it is the same work, and it needs a network`() {
        background.ask(newWrite = false)
        val first = work()
        background.ask(newWrite = true)

        assertEquals(first.id, work().id)
        assertEquals(WorkInfo.State.ENQUEUED, first.state)
        assertEquals(NetworkType.CONNECTED, first.constraints.requiredNetworkType)
    }

    @Test
    fun `a new write starts the pauses anew, a failed pass does not`() = runBlocking {
        Phone().use { phone ->
            phone.pass()
            phone.core.onWrite = { _, _ -> throw IOException("no network") }
            val sync = LocalSync(phone.pull, phone.store, phone.scope, phone.time)
            LocalOutbox(phone.store, phone.time).submit(WorkspaceId("w1"), Write.CancelOperation(OperationId("o1")))
            startKoin { modules(module { single { BackgroundReplay(phone.store, sync) } }) }
            background.ask(newWrite = false)
            val first = work().id
            WorkManagerTestInitHelper.getTestDriver(context)!!.run {
                setInitialDelayMet(first)
                setAllConstraintsMet(first)
            }
            val works = WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(REPLAY_WORK)
            withTimeout(10_000) { works.first { it.single().run { runAttemptCount == 1 && state == WorkInfo.State.ENQUEUED } } }

            background.ask(newWrite = false)
            assertEquals(first, work().id)

            background.ask(newWrite = true)
            withTimeout(10_000) { works.first { it.single().run { id != first && runAttemptCount == 0 } } }
            Unit
        }
    }
}

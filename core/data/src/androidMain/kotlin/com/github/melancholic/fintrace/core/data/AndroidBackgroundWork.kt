package com.github.melancholic.fintrace.core.data

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.koin.mp.KoinPlatform
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

internal const val REPLAY_WORK = "replay"

// The open app sends at once by itself: this is for one closed or killed meanwhile.
private val DELAY = 15.seconds

internal class AndroidBackgroundWork(
    private val context: Context,
    private val scope: CoroutineScope,
) : BackgroundWork {
    override fun ask(newWrite: Boolean) {
        enqueue(ExistingWorkPolicy.KEEP)
        if (newWrite) {
            scope.launch {
                val work = WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(REPLAY_WORK).first().singleOrNull()
                // One running counts the queue again when it is done.
                if (work?.state == WorkInfo.State.ENQUEUED && work.runAttemptCount > 0) enqueue(ExistingWorkPolicy.REPLACE)
            }
        }
    }

    private fun enqueue(policy: ExistingWorkPolicy) {
        val work = OneTimeWorkRequestBuilder<ReplayWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInitialDelay(DELAY.toJavaDuration())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(REPLAY_WORK, policy, work)
    }
}

internal class ReplayWorker(
    context: Context,
    parameters: WorkerParameters,
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = if (KoinPlatform.getKoin().get<BackgroundReplay>().run()) Result.retry() else Result.success()
}

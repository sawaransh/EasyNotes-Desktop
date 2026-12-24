package com.sawaransh.lilacnotes.sync

import android.content.Context
import androidx.work.*
import com.sawaransh.lilacnotes.App
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

class BackgroundSync(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val service = (applicationContext as App).sync
        if (!service.cloudEnabled()) return Result.success()
        if (editing) return Result.retry()
        return try {
            service.sync(background = true)
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (runAttemptCount < 4) Result.retry() else Result.failure()
        }
    }

    companion object {
        @Volatile var editing = false
        private val connected = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun periodic(context: Context, enable: Boolean, replace: Boolean = false) {
            val manager = WorkManager.getInstance(context)
            if (!enable) {
                manager.cancelUniqueWork("cloud-periodic")
                manager.cancelUniqueWork("cloud-write")
                return
            }
            manager.enqueueUniquePeriodicWork("cloud-periodic", if (replace) ExistingPeriodicWorkPolicy.REPLACE else ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<BackgroundSync>(15, TimeUnit.MINUTES).setConstraints(connected).build())
        }

        fun soon(context: Context) {
            MarkdownFiles.enqueue(context)
            val sync = (context.applicationContext as App).sync
            if (!sync.cloudEnabled()) return
            // Fast foreground sync so switching devices feels instant; WorkManager backs it up offline.
            sync.requestSoon(650L)
            WorkManager.getInstance(context).enqueueUniqueWork("cloud-write", ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<BackgroundSync>().setConstraints(connected)
                    .setInitialDelay(4, TimeUnit.SECONDS).build())
        }
    }
}

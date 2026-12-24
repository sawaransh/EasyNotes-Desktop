package com.sawaransh.lilacnotes

import android.app.Application
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class App : Application() {
    @javax.inject.Inject lateinit var notes: com.sawaransh.lilacnotes.data.local.database.NoteDatabaseProvider
    @javax.inject.Inject lateinit var sync: com.sawaransh.lilacnotes.sync.DesktopSync

    override fun onCreate() {
        super.onCreate()
        val work = androidx.work.WorkManager.getInstance(this)
        work.enqueueUniquePeriodicWork("clean-trash", androidx.work.ExistingPeriodicWorkPolicy.KEEP,
            androidx.work.PeriodicWorkRequestBuilder<com.sawaransh.lilacnotes.sync.TrashCleanup>(12, java.util.concurrent.TimeUnit.HOURS).build())
        val status = getSharedPreferences("sync-status", MODE_PRIVATE)
        // Replace persisted worker class names once after an app upgrade.
        if (status.getInt("workerVersion", 0) != BuildConfig.VERSION_CODE && sync.cloudEnabled()) {
            com.sawaransh.lilacnotes.sync.BackgroundSync.periodic(this, true, replace = true)
            status.edit().putInt("workerVersion", BuildConfig.VERSION_CODE).apply()
        }
        if (sync.cloudEnabled()) sync.watchNetwork()
    }
}
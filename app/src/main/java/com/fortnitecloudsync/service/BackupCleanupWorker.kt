package com.fortnitecloudsync.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.fortnitecloudsync.data.SettingsBackupStore
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * The one background job WorkManager runs: once a day it deletes settings
 * backups older than the newest [SettingsBackupStore.KEPT].
 *
 * The party link stays a foreground service. Its heartbeat is 15 seconds with
 * the screen open, and WorkManager's smallest periodic interval is 15 minutes,
 * so WorkManager cannot carry that loop without ending the link he relies on.
 * This cleanup touches no network, no token and no account, and does nothing
 * when there are no old backups.
 */
class BackupCleanupWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return runCatching {
            val folder = File(applicationContext.filesDir, SettingsBackupStore.FOLDER)
            SettingsBackupStore(folder).prune()
            Result.success()
        }.getOrElse { Result.retry() }
    }

    companion object {
        const val UNIQUE_NAME = "settings-backup-cleanup"

        /** Ask WorkManager for the daily cleanup. A second call keeps the one job. */
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<BackupCleanupWorker>(1, TimeUnit.DAYS).build()
            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                UNIQUE_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }
    }
}

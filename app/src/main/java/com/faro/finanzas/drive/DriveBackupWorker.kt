package com.faro.finanzas.drive

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.faro.finanzas.FaroApp

/** Daily WorkManager job that uploads the portfolio without any user interaction. */
class DriveBackupWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? FaroApp ?: return Result.failure()
        return when (app.container.driveSyncManager.runAutoBackup()) {
            AutoBackupOutcome.Success,
            AutoBackupOutcome.Skipped,
            AutoBackupOutcome.NeedsAttention,
            -> Result.success()

            AutoBackupOutcome.Retry -> Result.retry()
        }
    }
}

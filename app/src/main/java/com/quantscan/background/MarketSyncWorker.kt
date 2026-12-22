package com.quantscan.background

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.quantscan.QuantScanApplication

class MarketSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? QuantScanApplication ?: return Result.failure()
        return runCatching {
            val config = app.container.preferencesStore.config.value
            app.container.database.enforceRetention(config.dataRetentionDays)
            app.container.apiClient.fetchMetaAndMarketSnapshots(config.network)
            Result.success()
        }.getOrElse {
            Result.retry()
        }
    }
}

package com.sonnik.topower.garmin

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.sonnik.topower.Flavor
import com.sonnik.topower.SonnikApp
import java.util.concurrent.TimeUnit

/** Синхронизация с Garmin в фоне при наличии сети. */
class GarminWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (!Flavor.GARMIN) return Result.success()
        val sync = (applicationContext as SonnikApp).garmin
        if (!sync.state.value.connected) return Result.success()
        val ok = sync.syncNow()
        // Сбой сети — повторим попозже; плохой ключ, отказ Garmin и исчерпанный предел запросов
        // повтор не исправит — они видны в настройках.
        val kind = sync.state.value.errorKind
        val hopeless = kind == GarminError.KEY || kind == GarminError.RATE_LIMIT || kind == GarminError.BUDGET
        return if (ok || hopeless || runAttemptCount >= 3) Result.success() else Result.retry()
    }

    companion object {
        private const val PERIODIC = "garmin-periodic"
        private const val SOON = "garmin-soon"

        private const val PERIOD_HOURS = 6L

        /** Часам нужно время, чтобы отдать тренировку в Garmin Connect. */
        const val AFTER_WORKOUT_MINUTES = 15L

        private val network = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<GarminWorker>(PERIOD_HOURS, TimeUnit.HOURS)
                .setConstraints(network)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        fun cancel(context: Context) {
            if (!WorkManager.isInitialized()) return
            WorkManager.getInstance(context).cancelUniqueWork(PERIODIC)
            WorkManager.getInstance(context).cancelUniqueWork(SOON)
        }

        /** Разовая синхронизация через [delayMinutes] — после завершения тренировки. */
        fun requestSoon(context: Context, delayMinutes: Long = AFTER_WORKOUT_MINUTES) {
            val request = OneTimeWorkRequestBuilder<GarminWorker>()
                .setConstraints(network)
                .setInitialDelay(delayMinutes, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(SOON, ExistingWorkPolicy.REPLACE, request)
        }
    }
}

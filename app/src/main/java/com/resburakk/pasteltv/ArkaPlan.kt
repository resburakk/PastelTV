package com.resburakk.pasteltv

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Wi-Fi varken listeyi yeniler ve robotun karar veremediği yayınları
 * Türkiye'deki bu telefondan yoklar.
 */
class ArkaPlan(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val depo = Depo.al(applicationContext)
        depo.yenile()
        depo.kanallar().flatMap { it.kaynaklar }
            .filter { it.durum != "calisiyor" && !depo.denendiMi(it.url) }
            .take(40)
            .forEach { y ->
                if (isStopped) return@withContext Result.success()
                val t = System.nanoTime()
                if (depo.yokla(y)) depo.basarili(y.url, (System.nanoTime() - t) / 1e9) else depo.hatali(y.url)
            }
        Result.success()
    }

    companion object {
        fun kur(ctx: Context) {
            val is_ = PeriodicWorkRequestBuilder<ArkaPlan>(6, TimeUnit.HOURS)
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED)
                        .setRequiresBatteryNotLow(true).build(),
                ).build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("liste", ExistingPeriodicWorkPolicy.KEEP, is_)
        }
    }
}

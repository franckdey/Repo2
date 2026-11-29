package fr.fdscan.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import fr.fdscan.data.RecentRepository
import java.io.File
import java.util.concurrent.TimeUnit

/** Hourly clean-up: removes documents kept for more than 10 days and stale temporary scans. */
class PurgeWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        RecentRepository(applicationContext).purge()
        val limit = System.currentTimeMillis() - RecentRepository.RETENTION_MS
        File(applicationContext.cacheDir, "share").listFiles()?.forEach { if (it.lastModified() < limit) it.deleteRecursively() }
        return Result.success()
    }

    companion object {
        fun schedule(context: Context) {
            val req = PeriodicWorkRequestBuilder<PurgeWorker>(1, TimeUnit.HOURS).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("purge-recent", ExistingPeriodicWorkPolicy.KEEP, req)
        }
    }
}

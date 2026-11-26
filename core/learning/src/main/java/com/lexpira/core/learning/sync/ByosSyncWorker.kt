package com.lexpira.core.learning.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.database.LexpiraDatabase
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@EntryPoint
@InstallIn(SingletonComponent::class)
interface ByosSyncWorkerEntryPoint {
    fun syncEngine(): SyncEngine
    fun preferenceSource(): UserPreferenceSource
}

/**
 * Background WorkManager job executing periodic accountless BYOS synchronization when enabled.
 */
class ByosSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val entryPoint = runCatching {
            EntryPointAccessors.fromApplication(
                applicationContext,
                ByosSyncWorkerEntryPoint::class.java,
            )
        }.getOrNull() ?: return Result.failure()

        val prefs = entryPoint.preferenceSource().preferences.first()
        if (!prefs.byosSyncEnabled) {
            return Result.success()
        }

        return when (val res = entryPoint.syncEngine().syncAllConfiguredPeers()) {
            is AppResult.Ok -> Result.success()
            is AppResult.Err -> when (res.error) {
                is AppError.Network, is AppError.Timeout, is AppError.RateLimited -> Result.retry()
                else -> Result.failure()
            }
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME = "tomevo_byos_periodic_sync"
    }
}

/**
 * Schedules or cancels periodic WorkManager BYOS sync according to user preferences and
 * active peer backend types.
 */
@Singleton
class ByosSyncScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: LexpiraDatabase,
) {
    suspend fun refreshSchedule(
        enabled: Boolean,
        intervalHours: Int,
        wifiOnly: Boolean,
    ) {
        val workManager = runCatching { WorkManager.getInstance(context) }.getOrNull() ?: return
        if (!enabled) {
            workManager.cancelUniqueWork(ByosSyncWorker.UNIQUE_WORK_NAME)
            return
        }
        val peers = db.syncDao().allPeers()
        if (peers.isEmpty()) {
            workManager.cancelUniqueWork(ByosSyncWorker.UNIQUE_WORK_NAME)
            return
        }
        val hasRemoteWebDav = peers.any { it.backendType == SyncBackendType.WEBDAV_HTTPS.name }
        val networkType = when {
            !hasRemoteWebDav -> NetworkType.NOT_REQUIRED
            wifiOnly -> NetworkType.UNMETERED
            else -> NetworkType.CONNECTED
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(networkType)
            .setRequiresBatteryNotLow(true)
            .build()

        val safeHours = intervalHours.coerceIn(1, 168).toLong()
        val request = PeriodicWorkRequestBuilder<ByosSyncWorker>(safeHours, TimeUnit.HOURS)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()

        workManager.enqueueUniquePeriodicWork(
            ByosSyncWorker.UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }
}

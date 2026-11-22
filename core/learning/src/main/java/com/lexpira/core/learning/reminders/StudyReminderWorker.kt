package com.lexpira.core.learning.reminders

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.room.Room
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.LexpiraMigrations
import com.lexpira.core.learning.domain.LearningEntityMappers
import com.lexpira.core.learning.scheduler.SchedulerConfiguration
import com.lexpira.core.learning.scheduler.StudyDayClock
import com.lexpira.core.learning.scheduler.SystemStudyDayClock
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

/**
 * Hilt entry point allowing [StudyReminderWorker] to reuse the application's singleton
 * [LexpiraDatabase] and [StudyDayClock] without spinning up a competing Room instance.
 */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface StudyReminderWorkerEntryPoint {
    fun database(): LexpiraDatabase
    fun clock(): StudyDayClock
}

/**
 * WorkManager worker that evaluates due card counts locally without network access and
 * posts a single neutral notification when due threshold, quiet hours, and permission allow.
 * Tapping the notification deep-links directly to the Learning Studio (`vocabulary` route).
 */
class StudyReminderWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return Result.success()
        }

        val entryPoint = runCatching {
            EntryPointAccessors.fromApplication(
                applicationContext,
                StudyReminderWorkerEntryPoint::class.java,
            )
        }.getOrNull()

        val ownedFallbackDb: LexpiraDatabase? = if (entryPoint == null) {
            Room.databaseBuilder(
                applicationContext,
                LexpiraDatabase::class.java,
                LexpiraDatabase.NAME,
            ).addMigrations(*LexpiraMigrations.ALL).build()
        } else {
            null
        }
        val db = entryPoint?.database() ?: ownedFallbackDb!!
        val clock = entryPoint?.clock() ?: SystemStudyDayClock()

        return try {
            val settingsEntity = db.learningSettingsDao().get() ?: return Result.success()
            val settings = LearningEntityMappers.toDomain(settingsEntity)
            if (!settings.remindersEnabled) return Result.success()

            val nowInstant = clock.nowInstant()
            val zoned = nowInstant.atZone(clock.zoneId())
            val defaultPreset = db.schedulerPresetDao().byId(settings.defaultPresetId)
                ?.let(LearningEntityMappers::toDomain)
            val dayStartHour = defaultPreset?.configuration?.dayStartHour
                ?: SchedulerConfiguration.DEFAULT_DAY_START_HOUR
            val studyDay = clock.studyDayFor(nowInstant, clock.zoneId(), dayStartHour).toString()
            val dueCount = db.cardSchedulingStateDao().countDueReviews(nowInstant.toEpochMilli(), studyDay)

            if (!StudyReminderPolicy.shouldSendReminder(settings, dueCount, zoned.hour, studyDay)) {
                return Result.success()
            }

            val (title, body) = StudyReminderPolicy.formatMessage(dueCount, settings.reminderLanguage)
            ensureChannel()
            val launchIntent = applicationContext.packageManager
                .getLaunchIntentForPackage(applicationContext.packageName)
                ?.apply {
                    addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    putExtra(EXTRA_NAVIGATE_ROUTE, ROUTE_VOCABULARY)
                }
            val pendingIntent = launchIntent?.let {
                PendingIntent.getActivity(
                    applicationContext,
                    StudyReminderManager.NOTIFICATION_ID,
                    it,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            }
            val notification = NotificationCompat.Builder(applicationContext, StudyReminderManager.CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_agenda)
                .setContentTitle(title)
                .setContentText(body)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setAutoCancel(true)
                .apply { if (pendingIntent != null) setContentIntent(pendingIntent) }
                .build()

            NotificationManagerCompat.from(applicationContext)
                .notify(StudyReminderManager.NOTIFICATION_ID, notification)

            db.learningSettingsDao().upsert(
                settingsEntity.copy(
                    lastReminderSentStudyDay = studyDay,
                    updatedAt = nowInstant.toEpochMilli(),
                ),
            )
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        } finally {
            ownedFallbackDb?.close()
        }
    }

    private fun ensureChannel() {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        val channel = NotificationChannel(
            StudyReminderManager.CHANNEL_ID,
            "Vocabulary Review Reminders",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Optional daily reminders when vocabulary cards are ready for review."
        }
        manager.createNotificationChannel(channel)
    }

    companion object {
        const val EXTRA_NAVIGATE_ROUTE = "com.lexpira.extra.NAVIGATE_ROUTE"
        const val ROUTE_VOCABULARY = "vocabulary"
    }
}

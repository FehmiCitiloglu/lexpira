package com.lexpira.core.learning.reminders

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.lexpira.core.learning.domain.LearningSettings
import com.lexpira.core.learning.scheduler.StudyDayClock
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Duration
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Pure policy evaluator for optional study reminders (Section 27).
 *
 * Enforces:
 * - Respects quiet hours (including wrap-around spans such as 22:00..08:00).
 * - Never sends duplicate notifications on the same study day.
 * - Enforces minimum due card threshold.
 * - Produces neutral, supportive, guilt-free copy in English or Turkish.
 */
object StudyReminderPolicy {

    fun isInQuietHours(localHour: Int, quietStartHour: Int, quietEndHour: Int): Boolean {
        val h = localHour.coerceIn(0, 23)
        val start = quietStartHour.coerceIn(0, 23)
        val end = quietEndHour.coerceIn(0, 23)
        if (start == end) return false
        return if (start < end) {
            h in start until end
        } else {
            // Wrap across midnight, e.g., 22..8 means 22,23,0,1,2,3,4,5,6,7
            h >= start || h < end
        }
    }

    fun shouldSendReminder(
        settings: LearningSettings,
        dueCardCount: Int,
        localHour: Int,
        currentStudyDay: String,
    ): Boolean {
        if (!settings.remindersEnabled) return false
        if (dueCardCount < settings.reminderMinDueCards.coerceAtLeast(1)) return false
        if (isInQuietHours(localHour, settings.quietHoursStartHour, settings.quietHoursEndHour)) return false
        if (settings.lastReminderSentStudyDay == currentStudyDay) return false
        return true
    }

    fun formatMessage(dueCardCount: Int, language: String): Pair<String, String> =
        if (language.lowercase().startsWith("tr")) {
            val title = "Tekrar zamanı"
            val body = if (dueCardCount == 1) {
                "1 kart tekrar için hazır."
            } else {
                "$dueCardCount kart tekrar için hazır."
            }
            title to body
        } else {
            val title = "Study reminder"
            val body = if (dueCardCount == 1) {
                "1 card is ready for review."
            } else {
                "$dueCardCount cards are ready for review."
            }
            title to body
        }

    fun computeInitialDelayMillis(
        now: ZonedDateTime,
        targetHour: Int,
        targetMinute: Int,
    ): Long {
        val h = targetHour.coerceIn(0, 23)
        val m = targetMinute.coerceIn(0, 59)
        var next = now.withHour(h).withMinute(m).withSecond(0).withNano(0)
        if (!next.isAfter(now)) {
            next = next.plusDays(1)
        }
        return Duration.between(now, next).toMillis().coerceAtLeast(60_000L)
    }
}

/**
 * Schedules or cancels respectful WorkManager reminders without requesting exact-alarm privileges.
 */
@Singleton
class StudyReminderManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val clock: StudyDayClock,
) {
    fun hasNotificationPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun syncSchedule(settings: LearningSettings) {
        val workManager = runCatching { WorkManager.getInstance(context) }.getOrNull() ?: return
        if (!settings.remindersEnabled) {
            workManager.cancelUniqueWork(UNIQUE_WORK_NAME)
            return
        }
        val nowZoned = clock.nowInstant().atZone(clock.zoneId())
        val initialDelayMs = StudyReminderPolicy.computeInitialDelayMillis(
            now = nowZoned,
            targetHour = settings.reminderHour,
            targetMinute = settings.reminderMinute,
        )
        val repeatDays = settings.reminderFrequencyDays.coerceIn(1, 7).toLong()
        val request = PeriodicWorkRequestBuilder<StudyReminderWorker>(repeatDays, TimeUnit.DAYS)
            .setInitialDelay(initialDelayMs, TimeUnit.MILLISECONDS)
            .build()
        workManager.enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    companion object {
        const val UNIQUE_WORK_NAME = "lexpira_study_review_reminder"
        const val CHANNEL_ID = "lexpira_study_reminders"
        const val NOTIFICATION_ID = 5051
    }
}

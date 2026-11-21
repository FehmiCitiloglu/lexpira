package com.lexpira.core.learning.scheduler

import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/**
 * Timezone- and DST-safe clock for spaced repetition scheduling (Section 12).
 *
 * Separates three distinct temporal concepts:
 * 1. **UTC Instant** (`Instant` / epoch millis): authoritative durable timestamp for `dueAt` and `reviewedAt`.
 * 2. **Local Study Day** (`LocalDate`): user's calendar review day under an explicit [dayStartHour] rollover
 *    (default 04:00 local time, so late-night studying before 4 AM stays in the same study day).
 * 3. **Session Display Date**: formatted from the current [ZoneId].
 *
 * Never assumes every local day lasts 24 hours — uses `ZonedDateTime` transitions so 23-hour
 * spring-forward and 25-hour fall-back DST days compute exact UTC boundaries.
 */
interface StudyDayClock {
    fun nowInstant(): Instant
    fun nowMillis(): Long = nowInstant().toEpochMilli()
    fun zoneId(): ZoneId

    fun studyDayFor(
        instant: Instant = nowInstant(),
        zone: ZoneId = zoneId(),
        dayStartHour: Int = SchedulerConfiguration.DEFAULT_DAY_START_HOUR,
    ): LocalDate {
        val safeHour = dayStartHour.coerceIn(0, 12)
        val local = instant.atZone(zone)
        return if (local.hour < safeHour) local.toLocalDate().minusDays(1) else local.toLocalDate()
    }

    fun startOfStudyDay(
        studyDay: LocalDate,
        zone: ZoneId = zoneId(),
        dayStartHour: Int = SchedulerConfiguration.DEFAULT_DAY_START_HOUR,
    ): Instant {
        val safeHour = dayStartHour.coerceIn(0, 12)
        return ZonedDateTime.of(studyDay, LocalTime.of(safeHour, 0), zone).toInstant()
    }

    fun endOfStudyDay(
        studyDay: LocalDate,
        zone: ZoneId = zoneId(),
        dayStartHour: Int = SchedulerConfiguration.DEFAULT_DAY_START_HOUR,
    ): Instant = startOfStudyDay(studyDay.plusDays(1), zone, dayStartHour)

    fun isDueOnOrBeforeEndOfStudyDay(
        dueAt: Instant,
        studyDay: LocalDate = studyDayFor(),
        zone: ZoneId = zoneId(),
        dayStartHour: Int = SchedulerConfiguration.DEFAULT_DAY_START_HOUR,
    ): Boolean = dueAt.isBefore(endOfStudyDay(studyDay, zone, dayStartHour))

    fun elapsedStudyDays(
        from: Instant,
        to: Instant,
        zone: ZoneId = zoneId(),
        dayStartHour: Int = SchedulerConfiguration.DEFAULT_DAY_START_HOUR,
    ): Long {
        val startDay = studyDayFor(from, zone, dayStartHour)
        val endDay = studyDayFor(to, zone, dayStartHour)
        return ChronoUnit.DAYS.between(startDay, endDay).coerceAtLeast(0L)
    }
}

class SystemStudyDayClock(
    private val clockProvider: () -> Clock = { Clock.systemDefaultZone() },
) : StudyDayClock {
    override fun nowInstant(): Instant = clockProvider().instant()
    override fun zoneId(): ZoneId = clockProvider().zone
}

class FixedStudyDayClock(
    private var instant: Instant,
    private var zone: ZoneId = ZoneId.of("UTC"),
) : StudyDayClock {
    override fun nowInstant(): Instant = instant
    override fun zoneId(): ZoneId = zone

    fun advanceByMillis(millis: Long) {
        instant = instant.plusMillis(millis)
    }

    fun advanceByHours(hours: Long) {
        instant = instant.plus(hours, ChronoUnit.HOURS)
    }

    fun advanceByDays(days: Long) {
        instant = instant.plus(days, ChronoUnit.DAYS)
    }

    fun setInstant(newInstant: Instant) {
        instant = newInstant
    }

    fun setZone(newZone: ZoneId) {
        zone = newZone
    }
}

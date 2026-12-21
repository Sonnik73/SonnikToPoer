package com.sonnik.topower.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class PeriodTest {
    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 10, 22) // четверг
    private fun at(d: LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli() + 18 * 3_600_000L

    @Test fun ninetyDaysLimitAlsoAppliesToPartialWeeks() {
        val since = today.minusDays(89)
        assertEquals(since.atStartOfDay(zone).toInstant().toEpochMilli(), StatsPeriod.NINETY.start(today, zone))
        val (unit, buckets) = activityBuckets(
            listOf(at(since.minusDays(1)), at(since), at(today), at(today.plusDays(1))),
            StatsPeriod.NINETY, today, zone,
        )
        assertEquals(BucketUnit.WEEK, unit)
        assertEquals(2, buckets.sumOf { it.count })
    }

    @Test fun calendarComparesSameDaysAndCountsTwoSessionsOnOneDay() {
        val month = java.time.YearMonth.of(2026, 1)
        val day = month.atDay(10)
        val result = trainingMonth(
            listOf(day, day, day.plusDays(1), day.minusMonths(1), day.minusMonths(1).plusDays(1)).map(::at),
            month, day, zone,
        )
        assertEquals(2, result.count)
        assertEquals(1, result.days.size)
        assertEquals(1, result.previousCount)
        assertEquals(1, result.change)
        assertEquals(LocalDate.of(2025, 12, 10), result.previousEnd)
    }

    @Test fun leapMonthAndLocalMidnight() {
        val month = java.time.YearMonth.of(2024, 2)
        val dates = listOf("2024-01-31T23:00:00Z", "2024-02-29T22:59:59Z", "2024-02-29T23:00:00Z")
            .map { java.time.Instant.parse(it).toEpochMilli() }
        val result = trainingMonth(dates, month, today, java.time.ZoneId.of("Europe/Paris"))
        assertEquals(setOf(month.atDay(1), month.atEndOfMonth()), result.days.keys)
        assertEquals(LocalDate.of(2024, 1, 31), result.previousEnd)
    }

    @Test fun periodStart() {
        assertEquals(at(today.minusDays(6)) - 18 * 3_600_000L, StatsPeriod.WEEK.start(today, zone))
        assertNull(StatsPeriod.ALL.start(today, zone))
    }

    @Test fun weekIsDaily() {
        val (unit, b) = activityBuckets(listOf(at(today), at(today), at(today.minusDays(3)), at(today.minusDays(20))), StatsPeriod.WEEK, today, zone)
        assertEquals(BucketUnit.DAY, unit)
        assertEquals(7, b.size)
        assertEquals(today, b.last().start)
        assertEquals(listOf(0, 0, 0, 1, 0, 0, 2), b.map { it.count })
    }

    @Test fun monthIsWeeklyYearIsMonthly() {
        val (mu, m) = activityBuckets(listOf(at(today)), StatsPeriod.MONTH, today, zone)
        assertEquals(BucketUnit.WEEK, mu)
        assertEquals(weekStart(today), m.last().start)
        assertEquals(1, m.last().count)
        val (yu, y) = activityBuckets(listOf(at(today), at(today.minusMonths(5))), StatsPeriod.YEAR, today, zone)
        assertEquals(BucketUnit.MONTH, yu)
        assertEquals(13, y.size) // от октября прошлого года до текущего
        assertEquals(2, y.sumOf { it.count })
    }

    @Test fun allSwitchesToMonthsForLongHistory() {
        assertEquals(BucketUnit.WEEK, activityBuckets(listOf(at(today.minusWeeks(10))), StatsPeriod.ALL, today, zone).first)
        val (unit, b) = activityBuckets(listOf(at(today.minusMonths(14)), at(today)), StatsPeriod.ALL, today, zone)
        assertEquals(BucketUnit.MONTH, unit)
        assertEquals(15, b.size)
        assertEquals(1, b.first().count)
    }
}

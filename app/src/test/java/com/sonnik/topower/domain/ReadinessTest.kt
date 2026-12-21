package com.sonnik.topower.domain

import com.sonnik.topower.data.HealthDayEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Оценка готовности по суткам: что учитывается, чего не хватает и когда оценки не будет. */
class ReadinessTest {
    private val hour = 3600

    private fun day(date: String, sleepHours: Int? = null, rhr: Int? = null, stress: Int? = null, battery: Int? = null, hrv: Int? = null) =
        HealthDayEntity(
            date = date,
            sleepSec = sleepHours?.times(hour),
            restingHr = rhr,
            avgStress = stress,
            bodyBatteryMax = battery,
            hrv = hrv,
        )

    /** Выспался, пульс в норме, спокоен: сон 40 %, пульс покоя 25 %, стресс 15 %, HRV 10 %, Body Battery 10 %. */
    @Test fun goodDayScoresHigh() {
        val r = readiness(
            day("2026-12-06", sleepHours = 8, rhr = 54, stress = 20, battery = 92, hrv = 42),
            previous = listOf(day("2026-12-05", rhr = 55, hrv = 40)),
        )!!
        // (40·100 + 25·100 + 15·89 + 10·100 + 10·100) / 100 = 98,35
        assertNull(r.onlyFactor)
        assertEquals(98, r.score)
        assertEquals(ReadinessVerdict.GOOD, r.verdict)
        assertEquals(-1, r.restingHrDelta)
        assertEquals(105, r.hrvPercent)
        assertEquals(emptyList<ReadinessIssue>(), r.issues)
    }

    @Test fun badDayScoresLowWithEveryIssue() {
        val r = readiness(
            day("2026-12-06", sleepHours = 5, rhr = 61, stress = 48, battery = 45, hrv = 32),
            previous = listOf(day("2026-12-05", rhr = 55, hrv = 40)),
        )!!
        // (40·29 + 25·40 + 15·25 + 10·0 + 10·28) / 100 = 28,15
        assertEquals(28, r.score)
        assertEquals(ReadinessVerdict.LOW, r.verdict)
        assertEquals(
            listOf(
                ReadinessIssue.SLEEP_SHORT,
                ReadinessIssue.RHR_HIGH,
                ReadinessIssue.STRESS_HIGH,
                ReadinessIssue.HRV_LOW,
                ReadinessIssue.BATTERY_LOW,
            ),
            r.issues,
        )
    }

    /** Чего в сутках нет, то не учитывается: оценка только по сну. */
    @Test fun missingReadingsAreSkipped() {
        val r = readiness(day("2026-12-06").copy(sleepSec = 6 * hour + hour / 2), previous = emptyList())!!
        // 6,5 часа: (6,5 − 4) / 3,5 = 71
        assertEquals(71, r.score)
        assertEquals(ReadinessVerdict.NORMAL, r.verdict)
        assertNull(r.restingHrDelta)
        assertNull(r.avgStress)
    }

    @Test fun missingBaselinesDoNotCountAsIndependentReadings() {
        val limited = day("2026-12-06", sleepHours = 8, rhr = 54, hrv = 50)
        val r = readiness(limited, emptyList())!!
        assertEquals(100, r.score)
        assertEquals(ReadinessFactor.SLEEP, r.onlyFactor)
        assertNull(readiness(limited, listOf(day("2026-12-05", rhr = 56)))!!.onlyFactor)
    }

    @Test fun noScoreWithoutSleepAndPulse() {
        assertNull(readiness(day("2026-12-06", stress = 30, battery = 80), previous = emptyList()))
        assertNull(readiness(day("2026-12-06", sleepHours = 0), previous = emptyList()))
    }

    /** Обычный уровень — середина значений за предыдущие дни, не меньше и не больше. */
    @Test fun baselineIsMedianOfPreviousDays() {
        val previous = listOf(
            day("2026-11-01", rhr = 90), // старше 14 дней — не учитывается
            day("2026-12-01", rhr = 56),
            day("2026-12-02", rhr = 54),
            day("2026-12-03", rhr = 58),
            day("2026-12-04", rhr = 55),
        )
        val r = readiness(day("2026-12-06", rhr = 59, hrv = 36), previous = previous)!!
        // Медиана 54, 55, 56, 58 = 55,5 → отличие 3,5 → 4; HRV без базы — без процентов.
        assertEquals(4, r.restingHrDelta)
        assertEquals(ReadinessIssue.RHR_HIGH, r.issues.single())
        assertNull(r.hrvPercent)
    }

    @Test fun hrvPercentAgainstMedian() {
        val previous = listOf(day("2026-12-05", hrv = 40))
        assertEquals(90, readiness(day("2026-12-06", rhr = 55, hrv = 36), previous)!!.hrvPercent)
        assertEquals(ReadinessIssue.HRV_LOW, readiness(day("2026-12-06", rhr = 55, hrv = 36), previous)!!.issues.single())
    }

    /** Берутся последние сутки, где оценка возможна, — даже если они не последние в базе. */
    @Test fun latestReadinessSkipsEmptyDays() {
        val days = listOf(
            day("2026-12-06"),
            day("2026-12-04", sleepHours = 7),
            day("2026-12-05"),
            day("2026-12-07", rhr = 60), // пульс без истории — не оценивается
        )
        val latest = latestReadiness(days)!!
        assertEquals("2026-12-04", latest.date)
        assertEquals(7 * hour, latest.readiness.sleepSec)
        assertNull(latestReadiness(listOf(day("2026-12-06"), day("2026-12-07"))))
    }

    /** Пульс покоя без истории не с чем сравнивать — оценки по нему одному не будет. */
    @Test fun pulseWithoutHistoryGivesNoScore() {
        assertNull(readiness(day("2026-12-06", rhr = 60), previous = emptyList()))
        assertEquals(100, readiness(day("2026-12-06", rhr = 55), previous = listOf(day("2026-12-05", rhr = 55)))!!.score)
    }
}

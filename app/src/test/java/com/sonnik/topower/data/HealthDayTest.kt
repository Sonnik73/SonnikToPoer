package com.sonnik.topower.data

import com.sonnik.topower.domain.resampleHeartRate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Сутки собираются из нескольких ответов Garmin: что считать данными и как склеивать ответы. */
class HealthDayTest {
    /** День без часов приходит с одними целями — это не данные. */
    @Test fun goalsAloneAreNotData() {
        assertFalse(HealthDayEntity(date = "2026-12-05").hasData)
        assertFalse(
            HealthDayEntity(date = "2026-12-05", steps = 0, stepGoal = 10_000, waterGoalMl = 2500, fitnessAgeChrono = 40).hasData
        )
        assertFalse(HealthDayEntity(date = "2026-12-05", stressQualifier = "  ", sleepScores = "").hasData)
        assertTrue(HealthDayEntity(date = "2026-12-05", steps = 8123).hasData)
        assertTrue(HealthDayEntity(date = "2026-12-05", hrvStatus = "BALANCED").hasData)
        assertTrue(HealthDayEntity(date = "2026-12-05", weightKg = 82.4).hasData)
        assertTrue(HealthDayEntity(date = "2026-12-05", floorsDown = 2).hasData)
    }

    /** Новый ответ несёт свою группу полей: пустое в нём не затирает сохранённое, заполненное — побеждает. */
    @Test fun fillFromKeepsWhatIsAlreadyKnown() {
        val saved = HealthDayEntity(
            date = "2026-12-05", steps = 8123, restingHr = 54, sleepSec = 26_100, hrv = 41, weightKg = 82.4, updatedAt = 1,
        )
        val fresh = HealthDayEntity(date = "2026-12-05", steps = 9100, hrvWeek = 40)
        val merged = fresh.fillFrom(saved)
        assertEquals(9100, merged.steps)
        assertEquals(54, merged.restingHr)
        assertEquals(26_100, merged.sleepSec)
        assertEquals(40, merged.hrvWeek)
        assertEquals(41, merged.hrv)
        assertEquals(82.4, merged.weightKg!!, 1e-12)
        assertSame(fresh, fresh.fillFrom(null))
    }

    /** Кривая за день хранится тем же форматом, что и пульс тренировки; ноль — «нет отсчёта». */
    @Test fun dayCurveRoundTrip() {
        val start = 1_790_000_000_000L
        val series = resampleHeartRate(listOf(start to 70, start + 60_000 to 72), stepMs = 60_000, maxGapMs = 5 * 60_000L)!!
        val entity = series.toDayCurve(LocalDate.of(2026, 12, 5), CURVE_DAY_HR)
        assertEquals("2026-12-05", entity.date)
        assertEquals(CURVE_DAY_HR, entity.kind)
        assertEquals(60_000, entity.stepMs)
        assertFalse(entity.isEmpty)
        val restored = entity.toSeries()
        assertEquals(start, restored.startAt)
        assertEquals(72, restored.at(start + 60_000))
        assertNull(restored.at(start + 5 * 60_000))
        assertTrue(DayCurveEntity("2026-12-04", CURVE_DAY_HR, start, 60_000, "").isEmpty)
    }

    /** Body Battery хранится на единицу больше: ноль занят «нет отсчёта». */
    @Test fun batteryLevelIsShifted() {
        val start = 1_790_000_000_000L
        val samples = listOf(start to 0, start + 300_000 to 55, start + 600_000 to 100)
        val series = resampleHeartRate(samples.map { (t, level) -> t to level + 1 }, stepMs = 300_000, maxGapMs = 1_200_000)!!
        val curve = series.toDayCurve(LocalDate.of(2026, 12, 5), CURVE_DAY_BATTERY)
        assertEquals(0, curve.batteryAt(start))
        assertEquals(55, curve.batteryAt(start + 300_000))
        assertEquals(100, curve.batteryAt(start + 600_000))
        // Кривая кончается последним отсчётом.
        assertNull(curve.batteryAt(start + 900_000))
    }
}

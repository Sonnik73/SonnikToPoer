package com.sonnik.topower.domain

import com.sonnik.topower.data.WatchActivityEntity
import com.sonnik.topower.data.WorkoutEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

/** Расчёты по пульсу тренировки: сетка кривой, зоны, восстановление после подходов, недельная нагрузка. */
class HrTest {
    private val sec = 1000L
    private val start = 1_790_000_000_000L

    /** Сетка в секунду: между отсчётами держится предыдущее значение, разрыв больше 15 секунд — неизвестно. */
    @Test fun resamplesToEvenGrid() {
        val series = resampleHeartRate(
            listOf(start + 60 * sec to 130, start + 20 * sec to 120, start + 5 * sec to 110, start to 100, start + 7 * sec to 0)
        )!!
        assertEquals(start, series.startAt)
        assertEquals(61_000L, series.durationMs)
        assertEquals(100, series.at(start))
        assertEquals(100, series.at(start + 4 * sec))
        assertEquals(110, series.at(start + 5 * sec))
        assertEquals(110, series.at(start + 19 * sec))
        assertEquals(120, series.at(start + 35 * sec))
        assertNull(series.at(start + 36 * sec))
        assertNull(series.at(start + 59 * sec))
        assertEquals(130, series.at(start + 60 * sec))
        assertNull(series.at(start - sec))
        // (100·5 + 110·15 + 120·16 + 130) / 37 = 113,5
        assertEquals(114, series.average())
        assertEquals(130, series.maximum())
    }

    @Test fun noSamplesMeansNoCurve() {
        assertNull(resampleHeartRate(emptyList()))
        assertNull(resampleHeartRate(listOf(start to 0, start + sec to -1)))
    }

    /** Зоны по доле от максимума: 60, 70, 80, 90 %. */
    @Test fun zoneSecondsByShareOfMaximum() {
        val series = resampleHeartRate(listOf(start to 100, start + 5 * sec to 110, start + 20 * sec to 120, start + 60 * sec to 130))!!
        assertEquals(listOf(20, 17, 0, 0, 0), series.zoneSeconds(200).toList())
        assertEquals(listOf(0, 0, 0, 0, 0), series.zoneSeconds(0).toList())
    }

    /** Для графика — по точке на окно, разрывы тянутся последним значением. */
    @Test fun chartPointsAreDownsampled() {
        val series = resampleHeartRate(listOf(start to 100, start + 5 * sec to 110, start + 20 * sec to 120, start + 60 * sec to 130))!!
        assertEquals(
            listOf(start + 0L to 108, start + 20 * sec to 120, start + 40 * sec to 120, start + 60 * sec to 130),
            series.chartPoints(perPoint = 20),
        )
        assertEquals(37, series.chartPoints(perPoint = 1).size)
    }

    /** Пик ищется до сохранения подхода (его заносят с опозданием), «после» — через минуту. */
    @Test fun recoveryAfterSets() {
        // Десять минут с шагом в секунду: одну минуту пульс поднят, в остальное время — покой.
        val samples = (0..600).map { s -> start + s * sec to if (s in 30..90) 150 else 100 }
        val series = resampleHeartRate(samples)!!
        val recovery = hrRecovery(series, listOf(start + 300 * sec, start + 70 * sec, start + 590 * sec, start + 20 * 60 * sec))
        // Второй подход — сразу после подъёма; у третьего нет отсчётов через минуту, у четвёртого — совсем.
        assertEquals(listOf(50, 0), recovery.map { it.drop })
        assertEquals(HrRecovery(150, 100), recovery.first())
        assertEquals(40, medianOf(listOf(30, 50, 40)))
        assertEquals(40, medianOf(listOf(30, 50)))
        assertNull(medianOf(emptyList()))
    }

    /** Слишком длинная кривая значит, что в файле испорчена метка времени. */
    @Test fun absurdLengthIsRejected() {
        assertNull(resampleHeartRate(listOf(start to 100, start + 2L * MAX_SERIES_POINTS * sec to 110)))
        assertNotNull(resampleHeartRate(listOf(start to 100, start + (MAX_SERIES_POINTS - 1) * sec to 110)))
    }

    @Test fun zoneLoadIsEdwardsSum() {
        // 10·1 + 20·2 + 15·3 + 5·4
        assertEquals(115, zoneLoad(listOf(600, 1200, 900, 300, 0)))
        assertEquals(0, zoneLoad(emptyList()))
    }

    @Test fun weeklyLoadEndsWithCurrentWeek() {
        val today = LocalDate.of(2026, 12, 5)
        val workouts = listOf(
            WorkoutEntity(startedAt = at("2026-12-02"), hrZones = "600,1200,900,300,0"),
            WorkoutEntity(startedAt = at("2026-11-23"), hrZones = "0,1800,0,0,0"),
            WorkoutEntity(startedAt = at("2026-12-03")), // без зон — не считается
        )
        val weeks = weeklyLoad(workouts, emptyList(), today, ZoneOffset.UTC)
        assertEquals(12, weeks.size)
        assertEquals(LocalDate.of(2026, 9, 14), weeks.first().weekStart)
        assertEquals(LocalDate.of(2026, 11, 30), weeks.last().weekStart)
        assertEquals(60, weeks[10].points)
        assertEquals(115, weeks[11].points)
        assertEquals(0, weeks[9].points)
    }

    /** Активности часов считаются наравне с тренировками, кроме привязанной — она уже в своей тренировке. */
    @Test fun weeklyLoadCountsUnlinkedWatchActivities() {
        val today = LocalDate.of(2026, 12, 5)
        val workouts = listOf(
            WorkoutEntity(startedAt = at("2026-12-02"), hrZones = "600,1200,900,300,0", garminActivityId = 42),
        )
        val activities = listOf(
            // Прогулка без пульса — не считается.
            WatchActivityEntity(id = 43, startAt = at("2026-12-01"), typeKey = "walking"),
            // Привязана к тренировке выше — уже посчитана её зонами (115), а не своими (95).
            WatchActivityEntity(id = 42, startAt = at("2026-12-02"), typeKey = "strength_training", hrZones = "300,900,900,300,0"),
            WatchActivityEntity(id = 44, startAt = at("2026-12-03"), typeKey = "running", hrZones = "0,600,1200,600,0", manual = true),
            WatchActivityEntity(id = 45, startAt = at("2026-12-04"), typeKey = "running", hrZones = "0,600,1200,600,0"),
        )
        val weeks = weeklyLoad(workouts, activities, today, ZoneOffset.UTC)
        // 115 за тренировку и 2·10 + 3·20 + 4·10 = 120 за пробежку; ручная запись без пульса пропущена.
        assertEquals(235, weeks.last().points)
    }

    /** Предупреждение — только когда прошлая полная неделя тяжелее предыдущей больше чем на треть. */
    @Test fun loadIncreaseWarnsOnSharpRise() {
        fun weeks(current: Int, previous: Int) = List(12) { i ->
            WeekLoad(LocalDate.of(2026, 9, 14).plusWeeks(i.toLong()), when (i) { 9 -> previous; 10 -> current; else -> 0 })
        }
        assertEquals(50, loadIncrease(weeks(current = 150, previous = 100)))
        assertNull(loadIncrease(weeks(current = 120, previous = 100)))
        assertNull(loadIncrease(weeks(current = 150, previous = 0)))
        assertNull(loadIncrease(weeks(150, 100).take(2)))
    }

    @Test fun intensityAndSuggestedRecovery() {
        assertEquals(67, intensityPercent(128, 190))
        assertNull(intensityPercent(null, 190))
        assertNull(intensityPercent(128, null))
        assertNull(intensityPercent(128, 0))
        assertNull(suggestedRecoveryHours(59))
        assertEquals(72, suggestedRecoveryHours(60))
        assertEquals(72, suggestedRecoveryHours(74))
        assertEquals(96, suggestedRecoveryHours(75))
    }

    private fun at(date: String): Long = LocalDate.parse(date).atTime(12, 0).atZone(ZoneOffset.UTC).toInstant().toEpochMilli()
}

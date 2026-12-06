package com.sonnik.topower.ui

import com.sonnik.topower.data.AppSettings
import com.sonnik.topower.data.HealthDayEntity
import com.sonnik.topower.data.Repository
import com.sonnik.topower.data.toEntity
import com.sonnik.topower.domain.resampleHeartRate
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.exp
import kotlin.math.roundToInt

/**
 * Данные, которые в приложении появляются после синхронизации с Garmin: две недели ночей
 * с дневными показателями, зоны пульса у тренировок с часами и кривая пульса текущей
 * тренировки. Сидируются только кадрами с данными Garmin, чтобы остальные скриншоты не менялись.
 */
suspend fun seedGarminData(repo: Repository, settings: AppSettings) {
    val dao = repo.dao
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    // (часы сна, пульс покоя) — от более ранних ночей к сегодняшней.
    val nights = listOf(
        7.6 to 55, 6.9 to 54, 8.1 to 53, 7.4 to 55, 5.8 to 57, 7.9 to 54, 8.3 to 52,
        7.2 to 54, 6.6 to 56, 7.8 to 53, 8.0 to 52, 7.1 to 54, 6.4 to 55, 7.7 to 53,
    )
    dao.upsertHealthDays(
        nights.mapIndexed { i, (hours, rhr) ->
            val date = today.minusDays((nights.size - 1 - i).toLong())
            val sleep = (hours * 3600).roundToInt()
            val wake = date.atTime(7, 5).atZone(zone).toInstant().toEpochMilli()
            HealthDayEntity(
                date = date.toString(),
                sleepStartAt = wake - sleep * 60_000L - 20 * 60_000L,
                sleepEndAt = wake,
                sleepSec = sleep,
                deepSec = sleep * 22 / 100,
                lightSec = sleep * 55 / 100,
                remSec = sleep * 15 / 100,
                awakeSec = sleep * 8 / 100,
                sleepScore = (hours * 11).roundToInt() + 5,
                restingHr = rhr,
                avgStress = 24 + (i * 3) % 14,
                bodyBatteryMax = 86 + (i * 5) % 9,
                bodyBatteryEnd = 28 + (i * 7) % 15,
                hrv = 41 + (i * 3) % 8,
                hrvStatus = "BALANCED",
                steps = 6400 + i * 317,
                activeKcal = 310 + i * 9,
            )
        },
    )

    // Текущая тренировка: связана с активностью на часах, у неё есть кривая пульса.
    settings.setMaxHeartRate(190)
    val workout = dao.allWorkouts().first { it.finishedAt == null }
    dao.upsertWorkout(
        workout.copy(
            maxHeartRate = 172,
            avgHeartRate = 128,
            watchDurationSec = 1500,
            calories = 412,
            hrZones = "480,720,600,300,0",
        ),
    )
    // Прошлые тренировки с часами — с зонами пульса, как после привязки к активностям.
    dao.allWorkouts().filter { it.finishedAt != null && it.avgHeartRate != null }.forEachIndexed { i, w ->
        dao.upsertWorkout(w.copy(hrZones = listOf(600 + i * 180, 900 + i * 240, 420 + i * 300, 120 + i * 60, 0).joinToString(",")))
    }
    val items = dao.getWorkoutExercises(workout.id)
    // Подтягиваниям срок восстановления не задан — подсказка по пульсу предлагает его продлить.
    dao.setRecoveryHours(items.first { it.position == 1 }.id, null, System.currentTimeMillis())
    val exerciseIds = items.map { it.id }
    val lastSet = dao.allSets().filter { it.workoutExerciseId in exerciseIds && !it.isWarmup }.maxOf { it.createdAt }

    // Разминка и пять подходов с отдыхом; последние два сохранены только что — по ним видно восстановление.
    val min = 60_000L
    val bumps = listOf(
        workout.startedAt + 1 * min + 30_000 to 128,
        workout.startedAt + 3 * min + 30_000 to 150,
        workout.startedAt + 6 * min to 158,
        workout.startedAt + 8 * min + 30_000 to 152,
        workout.startedAt + 11 * min to 162,
        workout.startedAt + 13 * min + 30_000 to 156,
        workout.startedAt + 16 * min to 165,
        lastSet - 100_000 to 160,
        lastSet - 10_000 to 168,
    )
    val base = 92
    val samples = ArrayList<Pair<Long, Int>>()
    var t = workout.startedAt - min
    while (t <= lastSet + 4 * min) {
        // Подъём за 40 секунд до пика, спад — экспонентой.
        val rise = bumps.maxOf { (peakAt, peak) ->
            when {
                t in peakAt - 40_000..peakAt -> (peak - base) * (t - (peakAt - 40_000)) / 40_000.0
                t > peakAt -> (peak - base) * exp(-(t - peakAt) / 45_000.0)
                else -> 0.0
            }
        }
        val noise = ((t / 1000) * 7 % 5 - 2).toInt()
        samples += t to (base + rise + noise).roundToInt()
        t += 1000
    }
    dao.upsertHrCurve(resampleHeartRate(samples)!!.toEntity(workout.id))
}

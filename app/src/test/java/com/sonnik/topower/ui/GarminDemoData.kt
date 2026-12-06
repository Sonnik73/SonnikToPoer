package com.sonnik.topower.ui

import com.sonnik.topower.data.AppSettings
import com.sonnik.topower.data.CURVE_DAY_BATTERY
import com.sonnik.topower.data.CURVE_DAY_HR
import com.sonnik.topower.data.HealthDayEntity
import com.sonnik.topower.data.Repository
import com.sonnik.topower.data.WatchActivityEntity
import com.sonnik.topower.data.toDayCurve
import com.sonnik.topower.data.toEntity
import com.sonnik.topower.domain.resampleHeartRate
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.exp
import kotlin.math.roundToInt

/**
 * Данные, которые в приложении появляются после синхронизации с Garmin: две недели ночей
 * с дневными показателями, за последние сутки — все показатели дня, кривые пульса и Body Battery
 * за день и активности часов; зоны пульса у тренировок с часами и кривая пульса текущей
 * тренировки. Сидируются только кадрами с данными Garmin, чтобы остальные скриншоты не менялись.
 */
suspend fun seedGarminData(repo: Repository, settings: AppSettings) {
    val dao = repo.dao
    val min = 60_000L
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
            val night = HealthDayEntity(
                date = date.toString(),
                sleepStartAt = wake - sleep * 1000L - 20 * min,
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
            when (i) {
                // Последние сутки — со всеми показателями дня; вес — с умных весов вчера.
                nights.lastIndex -> night.copy(
                    stepGoal = 10_000, distanceM = 6123, floorsUp = 6, floorsDown = 4,
                    restingKcal = 1880, totalKcal = 2300, moderateMin = 22, vigorousMin = 5,
                    sedentaryMin = 540, activeMin = 190, highlyActiveMin = 20,
                    minHr = 48, maxHr = 171, hrvWeek = 40, hrvBalancedLow = 35, hrvBalancedHigh = 48,
                    maxStress = 58, stressQualifier = "BALANCED", restStressMin = 420, highStressMin = 30,
                    bodyBatteryMin = 15, bodyBatteryLatest = 31, bodyBatteryAtWake = 93, bodyBatteryCharged = 78, bodyBatteryDrained = 140,
                    spo2Avg = 97, spo2Min = 94, respirationAvg = 15, respirationMin = 12, respirationMax = 19,
                    waterMl = 1400, waterGoalMl = 2500,
                    awakeCount = 3, sleepHr = 52, sleepStress = 12, sleepSpo2 = 96, sleepSpo2Min = 91, sleepRespiration = 14, sleepNeedMin = 450,
                    sleepScores = """{"overall":84,"deepSleep":90,"lightSleep":78,"remSleep":86,"restfulness":80,"mysteryKey":70}""",
                    fitnessAge = 35.0, fitnessAgeGoal = 28.0, fitnessAgeChrono = 40,
                )
                nights.lastIndex - 1 -> night.copy(weightKg = 82.4, bmi = 24.9, bodyFatPct = 18.4, muscleKg = 55.2)
                else -> night
            }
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
            garminActivityId = 12345678901L,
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

    // Активности часов за сегодня: утренняя прогулка и запись текущей тренировки.
    val dayStart = today.atStartOfDay(zone).toInstant().toEpochMilli()
    dao.upsertWatchActivities(
        listOf(
            WatchActivityEntity(
                id = 555001, startAt = dayStart + 8 * 60 * min + 25 * min, typeKey = "walking",
                elapsedSec = 2680, movingSec = 2590, distanceM = 3160, calories = 210, avgHr = 98, maxHr = 124,
                avgSpeedMps = 1.22, steps = 4180, hrZones = "900,1100,680,0,0",
            ),
            WatchActivityEntity(
                id = 12345678901, startAt = workout.startedAt, typeKey = "strength_training",
                elapsedSec = 1500, calories = 412, avgHr = 128, maxHr = 172, hrZones = "480,720,600,300,0",
            ),
        ),
    )

    // Пульс за сегодня по минутам: ночь 54–58, прогулка — подъём, тренировка — как в её кривой,
    // иначе день 72–80; с 14:00 до 17:00 часов не было — в графике останется разрыв.
    val workoutMinutes = samples.groupBy { it.first / min }.mapValues { (_, list) -> list.map { it.second }.average().roundToInt() }
    val dayHeartRate = ArrayList<Pair<Long, Int>>()
    for (step in 0 until 24 * 60) {
        val h = step / 60
        val bpm = workoutMinutes[(dayStart + step * min) / min] ?: when {
            h in 14..16 -> 0
            h < 7 -> 54 + step % 5
            h == 8 && step % 60 >= 25 || h == 9 && step % 60 < 10 -> 96 + step % 7 * 4
            else -> 72 + (step / 10) % 9
        }
        if (bpm > 0) dayHeartRate += dayStart + step * min to bpm
    }
    dao.upsertDayCurves(
        listOf(resampleHeartRate(dayHeartRate, stepMs = 60_000, maxGapMs = 5 * min)!!.toDayCurve(today, CURVE_DAY_HR)),
    )

    // Body Battery за сегодня по 5 минут — ломаная по ключевым точкам: зарядка ночью, расход днём.
    val lastMinute = ((lastSet - dayStart) / min).toInt().coerceIn(0, 24 * 60 - 1)
    val keys = listOf(0 to 40, 420 to 93, 480 to 90, 600 to 82, lastMinute - 22 to 66, lastMinute to 50, 1080 to 45, 1320 to 38, 1439 to 34)
        .sortedBy { it.first }
    val battery = ArrayList<Pair<Long, Int>>()
    for (step in 0 until 24 * 60 step 5) {
        if (step / 60 in 14..16) continue // часов не было
        val index = keys.indexOfLast { it.first <= step }.coerceAtMost(keys.lastIndex - 1)
        val (from, fromLevel) = keys[index]
        val (to, toLevel) = keys[index + 1]
        val level = fromLevel + (toLevel - fromLevel) * (step - from) / (to - from).coerceAtLeast(1)
        battery += dayStart + step * min to level
    }
    val batteryLevels = battery.map { (time, level) -> time to level + 1 }
    dao.upsertDayCurves(
        listOf(resampleHeartRate(batteryLevels, stepMs = 5 * 60_000, maxGapMs = 20 * min)!!.toDayCurve(today, CURVE_DAY_BATTERY)),
    )
}

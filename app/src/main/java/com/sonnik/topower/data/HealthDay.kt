package com.sonnik.topower.data

import com.sonnik.topower.domain.HrSeries
import java.time.LocalDate
import java.util.Base64

/**
 * Есть ли в сутках хоть одно измерение. День без часов приходит пустым или с одними целями
 * (шагов 0, цель 10 000) — такие дни не сохраняются и не показываются.
 */
val HealthDayEntity.hasData: Boolean
    get() = listOf<Any?>(
        sleepStartAt, sleepEndAt, sleepSec, deepSec, lightSec, remSec, awakeSec, napSec, sleepScore, sleepScores,
        awakeCount, sleepHr, sleepStress, sleepSpo2, sleepSpo2Min, sleepRespiration, sleepNeedMin,
        restingHr, minHr, maxHr, hrv, hrvWeek, hrvBalancedLow, hrvBalancedHigh, hrvStatus,
        avgStress, maxStress, stressQualifier, restStressMin, highStressMin,
        bodyBatteryMax, bodyBatteryEnd, bodyBatteryMin, bodyBatteryLatest, bodyBatteryAtWake, bodyBatteryCharged,
        bodyBatteryDrained, steps, distanceM, floorsUp, floorsDown, moderateMin, vigorousMin, sedentaryMin, activeMin,
        highlyActiveMin, activeKcal, restingKcal, totalKcal, spo2Avg, spo2Min, respirationAvg, respirationMin,
        respirationMax, waterMl, weightKg, bmi, bodyFatPct, muscleKg, fitnessAge, fitnessAgeGoal,
    ).any { value ->
        when (value) {
            null -> false
            is Number -> value.toDouble() != 0.0
            is String -> value.isNotBlank()
            else -> true
        }
    }

/**
 * Чего в этих сутках нет, берётся из [other]: показатели приходят несколькими ответами и
 * с опозданием, поэтому пустое поле нового ответа не должно затирать уже сохранённое.
 */
fun HealthDayEntity.fillFrom(other: HealthDayEntity?): HealthDayEntity = if (other == null) this else copy(
    sleepStartAt = sleepStartAt ?: other.sleepStartAt,
    sleepEndAt = sleepEndAt ?: other.sleepEndAt,
    sleepSec = sleepSec ?: other.sleepSec,
    deepSec = deepSec ?: other.deepSec,
    lightSec = lightSec ?: other.lightSec,
    remSec = remSec ?: other.remSec,
    awakeSec = awakeSec ?: other.awakeSec,
    napSec = napSec ?: other.napSec,
    sleepScore = sleepScore ?: other.sleepScore,
    sleepScores = sleepScores ?: other.sleepScores,
    awakeCount = awakeCount ?: other.awakeCount,
    sleepHr = sleepHr ?: other.sleepHr,
    sleepStress = sleepStress ?: other.sleepStress,
    sleepSpo2 = sleepSpo2 ?: other.sleepSpo2,
    sleepSpo2Min = sleepSpo2Min ?: other.sleepSpo2Min,
    sleepRespiration = sleepRespiration ?: other.sleepRespiration,
    sleepNeedMin = sleepNeedMin ?: other.sleepNeedMin,
    restingHr = restingHr ?: other.restingHr,
    minHr = minHr ?: other.minHr,
    maxHr = maxHr ?: other.maxHr,
    hrv = hrv ?: other.hrv,
    hrvWeek = hrvWeek ?: other.hrvWeek,
    hrvBalancedLow = hrvBalancedLow ?: other.hrvBalancedLow,
    hrvBalancedHigh = hrvBalancedHigh ?: other.hrvBalancedHigh,
    hrvStatus = hrvStatus ?: other.hrvStatus,
    avgStress = avgStress ?: other.avgStress,
    maxStress = maxStress ?: other.maxStress,
    stressQualifier = stressQualifier ?: other.stressQualifier,
    restStressMin = restStressMin ?: other.restStressMin,
    highStressMin = highStressMin ?: other.highStressMin,
    bodyBatteryMax = bodyBatteryMax ?: other.bodyBatteryMax,
    bodyBatteryEnd = bodyBatteryEnd ?: other.bodyBatteryEnd,
    bodyBatteryMin = bodyBatteryMin ?: other.bodyBatteryMin,
    bodyBatteryLatest = bodyBatteryLatest ?: other.bodyBatteryLatest,
    bodyBatteryAtWake = bodyBatteryAtWake ?: other.bodyBatteryAtWake,
    bodyBatteryCharged = bodyBatteryCharged ?: other.bodyBatteryCharged,
    bodyBatteryDrained = bodyBatteryDrained ?: other.bodyBatteryDrained,
    steps = steps ?: other.steps,
    stepGoal = stepGoal ?: other.stepGoal,
    distanceM = distanceM ?: other.distanceM,
    floorsUp = floorsUp ?: other.floorsUp,
    floorsDown = floorsDown ?: other.floorsDown,
    moderateMin = moderateMin ?: other.moderateMin,
    vigorousMin = vigorousMin ?: other.vigorousMin,
    sedentaryMin = sedentaryMin ?: other.sedentaryMin,
    activeMin = activeMin ?: other.activeMin,
    highlyActiveMin = highlyActiveMin ?: other.highlyActiveMin,
    activeKcal = activeKcal ?: other.activeKcal,
    restingKcal = restingKcal ?: other.restingKcal,
    totalKcal = totalKcal ?: other.totalKcal,
    spo2Avg = spo2Avg ?: other.spo2Avg,
    spo2Min = spo2Min ?: other.spo2Min,
    respirationAvg = respirationAvg ?: other.respirationAvg,
    respirationMin = respirationMin ?: other.respirationMin,
    respirationMax = respirationMax ?: other.respirationMax,
    waterMl = waterMl ?: other.waterMl,
    waterGoalMl = waterGoalMl ?: other.waterGoalMl,
    weightKg = weightKg ?: other.weightKg,
    bmi = bmi ?: other.bmi,
    bodyFatPct = bodyFatPct ?: other.bodyFatPct,
    muscleKg = muscleKg ?: other.muscleKg,
    fitnessAge = fitnessAge ?: other.fitnessAge,
    fitnessAgeGoal = fitnessAgeGoal ?: other.fitnessAgeGoal,
    fitnessAgeChrono = fitnessAgeChrono ?: other.fitnessAgeChrono,
)

fun HrSeries.toDayCurve(date: LocalDate, kind: Int): DayCurveEntity =
    DayCurveEntity(date.toString(), kind, startAt, stepMs, Base64.getEncoder().encodeToString(bpm))

fun DayCurveEntity.toSeries(): HrSeries = HrSeries(startAt, stepMs, Base64.getDecoder().decode(points))

/** Отсчётов в кривой нет совсем — часы в этот день не носили. */
val DayCurveEntity.isEmpty: Boolean get() = points.isEmpty()

/**
 * Уровень Body Battery в момент [timeMs]. Ноль в кривой означает «нет отсчёта», поэтому
 * уровень хранится на единицу больше настоящего.
 */
fun DayCurveEntity.batteryAt(timeMs: Long): Int? = toSeries().at(timeMs)?.minus(1)

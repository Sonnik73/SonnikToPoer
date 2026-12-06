package com.sonnik.topower.data

import com.sonnik.topower.domain.HrSeries
import java.util.Base64

/** Кривая пульса в виде, удобном для расчётов: байты пульса хранятся в Base64. */
fun HrCurveEntity.toSeries(): HrSeries = HrSeries(startAt, stepMs, Base64.getDecoder().decode(bpm))

fun HrSeries.toEntity(workoutId: String): HrCurveEntity =
    HrCurveEntity(workoutId = workoutId, startAt = startAt, stepMs = stepMs, bpm = Base64.getEncoder().encodeToString(bpm))

/** Привязанная тренировка с пульсом, для которой кривой ещё нет. */
data class GarminCurveRef(val workoutId: String, val activityId: Long)

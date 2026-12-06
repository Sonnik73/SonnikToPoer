package com.sonnik.topower.domain

import com.sonnik.topower.garmin.GarminActivity
import kotlin.math.abs
import kotlin.math.min

/** Тренировка приложения на шкале времени: от начала до последнего подхода (или завершения). */
data class WorkoutWindow(val workoutId: String, val start: Long, val end: Long)

private const val MINUTE_MS = 60_000L

/** Насколько тренировка и активность могут начинаться и заканчиваться вразнобой. */
const val MATCH_PADDING_MS = 5 * MINUTE_MS

/** Тренировка без подходов: активности с началом не дальше этого считаются той же. */
const val MATCH_NEAR_MS = 15 * MINUTE_MS

/** Доля пересечения с более короткой из двух, начиная с которой это одна и та же тренировка. */
const val MATCH_MIN_OVERLAP = 0.5

/** Пересечения, различающиеся меньше чем на столько, считаются ничьёй — не угадываем. */
const val MATCH_TIE = 0.05

/**
 * Какие тренировки приложения каким активностям Garmin соответствуют. Начало на часах и в
 * приложении нажимают в разный момент, поэтому сравнивается пересечение по времени: подходит
 * активность, которая покрывает не меньше [MATCH_MIN_OVERLAP] более короткой из двух (плюс
 * [MATCH_PADDING_MS] с каждой стороны тренировки). Каждая активность и каждая тренировка
 * используются один раз, при ничьей пара остаётся непривязанной. Активности, внесённые в
 * Garmin Connect вручную, не считаются — у них нет записанных показателей.
 */
fun matchWorkoutsToActivities(
    workouts: List<WorkoutWindow>,
    activities: List<GarminActivity>,
): List<Pair<WorkoutWindow, GarminActivity>> {
    val acts = activities.filter { !it.manual && it.elapsedSec > 0.0 }
    data class Candidate(val workout: Int, val activity: Int, val score: Double)

    val candidates = buildList {
        workouts.forEachIndexed { wi, w ->
            val length = w.end - w.start
            acts.forEachIndexed { ai, a ->
                val aEnd = a.start + (a.elapsedSec * 1000).toLong()
                val score = if (length <= 0L) {
                    // Без подходов у тренировки нет длительности — сравниваем только начало.
                    if (abs(a.start - w.start) <= MATCH_NEAR_MS) 1.0 else 0.0
                } else {
                    val overlap = min(w.end + MATCH_PADDING_MS, aEnd) - maxOf(w.start - MATCH_PADDING_MS, a.start)
                    if (overlap <= 0L) 0.0 else overlap.toDouble() / min(length, aEnd - a.start).coerceAtLeast(1L)
                }
                if (score >= MATCH_MIN_OVERLAP) add(Candidate(wi, ai, score))
            }
        }
    }.sortedWith(compareByDescending<Candidate> { it.score }.thenBy { it.workout }.thenBy { it.activity })

    val usedWorkouts = HashSet<Int>()
    val usedActivities = HashSet<Int>()
    val out = ArrayList<Pair<WorkoutWindow, GarminActivity>>()
    var i = 0
    while (i < candidates.size) {
        val c = candidates[i]
        if (c.workout in usedWorkouts || c.activity in usedActivities) {
            i++
            continue
        }
        // Почти такое же пересечение у другой активности этой тренировки или другой тренировки
        // этой активности: обе претендуют, и сказать, какая верная, нельзя.
        val tie = candidates.subList(i + 1, candidates.size)
            .takeWhile { it.score >= c.score - MATCH_TIE }
            .any { (it.workout !in usedWorkouts && it.workout == c.workout) || (it.activity !in usedActivities && it.activity == c.activity) }
        usedWorkouts += c.workout
        usedActivities += c.activity
        if (!tie) out += workouts[c.workout] to acts[c.activity]
        i++
    }
    return out
}

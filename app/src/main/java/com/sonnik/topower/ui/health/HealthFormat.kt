package com.sonnik.topower.ui.health

import androidx.annotation.StringRes
import com.sonnik.topower.R
import com.sonnik.topower.domain.HrSeries
import com.sonnik.topower.ui.common.ChartPoint
import org.json.JSONObject

/** Вид активности часов по ключу Garmin (running, strength_training…); null — вид незнаком. */
@StringRes
fun activityTypeLabel(typeKey: String): Int? {
    val key = typeKey.lowercase()
    return when {
        "strength" in key || "weight" in key -> R.string.activity_strength
        "run" in key -> R.string.activity_running
        "walk" in key -> R.string.activity_walking
        "hik" in key -> R.string.activity_hiking
        "cycl" in key || "bik" in key || "ride" in key -> R.string.activity_cycling
        "swim" in key -> R.string.activity_swimming
        "hiit" in key -> R.string.activity_hiit
        "yoga" in key -> R.string.activity_yoga
        "pilates" in key -> R.string.activity_pilates
        "row" in key -> R.string.activity_rowing
        "respirat" in key || "breath" in key -> R.string.activity_breathing
        "cardio" in key || "elliptical" in key || "stair" in key -> R.string.activity_cardio
        else -> null
    }
}

/** Каким днём Garmin называет день по стрессу; null — классификации нет. */
@StringRes
fun stressQualifierLabel(qualifier: String): Int? =
    when (qualifier.uppercase().removeSuffix("_AWAKE")) {
        "CALM" -> R.string.health_stress_calm
        "BALANCED" -> R.string.health_stress_balanced
        "STRESSFUL" -> R.string.health_stress_stressful
        "VERY_STRESSFUL" -> R.string.health_stress_very
        else -> null
    }

@StringRes
fun hrvStatusLabel(status: String): Int? =
    when (status.uppercase()) {
        "BALANCED" -> R.string.health_hrv_balanced
        "UNBALANCED" -> R.string.health_hrv_unbalanced
        "LOW" -> R.string.health_hrv_low
        "POOR" -> R.string.health_hrv_poor
        else -> null
    }

/** Составляющая оценки сна из ответа Garmin; null — показывать нечего, подписи к ней нет. */
@StringRes
fun sleepScoreLabel(name: String): Int? = when (name) {
    "overall" -> R.string.sleep_score_overall
    "sleepDuration" -> R.string.sleep_score_duration
    "sleepQuality" -> R.string.sleep_score_quality
    "lightSleep" -> R.string.sleep_score_light
    "deepSleep" -> R.string.sleep_score_deep
    "remSleep" -> R.string.sleep_score_rem
    "awakeCount" -> R.string.sleep_score_awake_count
    "awakeTime" -> R.string.sleep_score_awake_time
    // В разных версиях ответа составляющая называется по-разному.
    "restlessness", "restfulness" -> R.string.sleep_score_restlessness
    "recoveryIndex" -> R.string.sleep_score_recovery
    "combination" -> R.string.sleep_score_combination
    "avgSleepStress" -> R.string.health_sleep_stress
    else -> null
}

/**
 * Оценки сна по составляющим из сохранённого JSON «имя составляющей: балл» — только с известными
 * подписями, общая оценка первой. Битая запись читается как отсутствие оценок.
 */
fun sleepScoreEntries(json: String?): List<Pair<String, Int>> {
    if (json.isNullOrBlank()) return emptyList()
    val scores = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
    val out = ArrayList<Pair<String, Int>>()
    scores.keys().forEach { name -> scores.optInt(name).takeIf { it > 0 }?.let { out += name to it } }
    return out.filter { (name, _) -> sleepScoreLabel(name) != null }.sortedBy { (name, _) -> name != "overall" }
}

/**
 * Точки кривой за день для графика: одно значение на [perPoint] отсчётов (среднее по отсчётам
 * окна). Где отсчётов не было дольше [carry] окон подряд, — разрыв (NaN): часы снимали с руки.
 */
fun HrSeries.dayChartPoints(perPoint: Int, carry: Int = 2): List<ChartPoint> {
    val windows = (bpm.size + perPoint - 1) / perPoint
    if (windows == 0) return emptyList()
    val values = ArrayList<Double>(windows)
    for (window in 0 until windows) {
        val from = window * perPoint
        val samples = (from until minOf(from + perPoint, bpm.size)).map { bpm[it].toInt() and 0xFF }.filter { it > 0 }
        values += if (samples.isEmpty()) Double.NaN else samples.average()
    }
    // Короткий пропуск (одно-два окна) тянем последним значением, чтобы линия оставалась линией.
    var runStart = -1
    for (i in values.indices) {
        if (values[i].isNaN()) {
            if (runStart < 0) runStart = i
        } else if (runStart > 0 && i - runStart <= carry) {
            for (j in runStart until i) values[j] = values[runStart - 1]
            runStart = -1
        } else {
            runStart = -1
        }
    }
    return values.indices.filter { !values[it].isNaN() }.let { drawn ->
        val first = drawn.firstOrNull() ?: return emptyList()
        val last = drawn.last()
        (first..last).map { ChartPoint(startAt + it.toLong() * perPoint * stepMs, values[it]) }
    }
}

package com.sonnik.topower.domain

import com.sonnik.topower.data.HealthDayEntity
import java.time.LocalDate
import kotlin.math.roundToInt

/** Что снизило оценку — для короткого пояснения под баллом. */
enum class ReadinessIssue { SLEEP_SHORT, RHR_HIGH, STRESS_HIGH, HRV_LOW, BATTERY_LOW }

enum class ReadinessFactor { SLEEP, RESTING_HR, STRESS, HRV, BATTERY }

enum class ReadinessVerdict { GOOD, NORMAL, LOW }

/** Готовность организма по суткам: балл и показатели, из которых он сложился. */
data class Readiness(
    /** От 0 до 100. */
    val score: Int,
    /** Единственный фактический вклад в балл. Сырые значения без базы не считаются. */
    val onlyFactor: ReadinessFactor?,
    val sleepSec: Int? = null,
    val deepSec: Int? = null,
    val remSec: Int? = null,
    val restingHr: Int? = null,
    /** На сколько пульс покоя отличается от обычного уровня, уд/мин. */
    val restingHrDelta: Int? = null,
    val avgStress: Int? = null,
    /** Наибольший уровень Body Battery за сутки — обычно утром после сна. */
    val bodyBatteryMax: Int? = null,
    val hrv: Int? = null,
    /** HRV за ночь в процентах от обычного уровня. */
    val hrvPercent: Int? = null,
    val issues: List<ReadinessIssue> = emptyList(),
) {
    val verdict: ReadinessVerdict
        get() = when {
            score >= GOOD_SCORE -> ReadinessVerdict.GOOD
            score >= NORMAL_SCORE -> ReadinessVerdict.NORMAL
            else -> ReadinessVerdict.LOW
        }
}

/** Готовность за конкретные сутки; [date] — «YYYY-MM-DD». */
data class DayReadiness(val date: String, val readiness: Readiness)

const val BASELINE_DAYS = 14
const val GOOD_SCORE = 80
const val NORMAL_SCORE = 60

/** Сон короче этого — фактор риска. */
const val SHORT_SLEEP_SEC = 6 * 3600

/**
 * Оценка суток по тому, что записали часы. Каждый показатель даёт от 0 до 100, итог —
 * средневзвешенное: сон 40 %, пульс покоя против обычного уровня 25 %, стресс 15 %, HRV 10 %,
 * Body Battery 10 %. Чего нет — пропускается; без сна и пульса покоя оценки не будет.
 * [previous] — более ранние сутки, по ним берётся обычный уровень (медиана за [BASELINE_DAYS] дней).
 */
fun readiness(day: HealthDayEntity, previous: List<HealthDayEntity>): Readiness? {
    val sleepSec = day.sleepSec?.takeIf { it > 0 }
    val rhr = day.restingHr?.takeIf { it > 0 }
    val stress = day.avgStress
    val battery = day.bodyBatteryMax
    val hrv = day.hrv?.takeIf { it > 0 }
    if (sleepSec == null && rhr == null) return null

    val recent = previous.sortedBy { it.date }.filter { earlier -> earlier.date.isBaselineDayFor(day.date) }.takeLast(BASELINE_DAYS)
    val rhrBaseline = median(recent.mapNotNull { it.restingHr })
    val hrvBaseline = median(recent.mapNotNull { it.hrv })
    val rhrDelta = if (rhr != null && rhrBaseline != null) (rhr - rhrBaseline).roundToInt() else null
    val hrvPercent = if (hrv != null && hrvBaseline != null && hrvBaseline > 0) (hrv * 100.0 / hrvBaseline).roundToInt() else null

    // Показатель → его вес и оценка.
    val parts = linkedMapOf<ReadinessFactor, Pair<Int, Int>>()
    sleepSec?.let { parts[ReadinessFactor.SLEEP] = 40 to ((it / 3600.0 - 4.0) / 3.5 * 100.0).coerceIn(0.0, 100.0).roundToInt() }
    rhrDelta?.let { parts[ReadinessFactor.RESTING_HR] = 25 to (100 - maxOf(0, it) * 10).coerceIn(0, 100) }
    stress?.let { parts[ReadinessFactor.STRESS] = 15 to (100 - (it - 15) * 80.0 / 35.0).coerceIn(0.0, 100.0).roundToInt() }
    hrvPercent?.let { parts[ReadinessFactor.HRV] = 10 to (20 + (it - 85) * 80.0 / 10.0).coerceIn(0.0, 100.0).roundToInt() }
    battery?.let { parts[ReadinessFactor.BATTERY] = 10 to (20 + (it - 40) * 80.0 / 50.0).coerceIn(0.0, 100.0).roundToInt() }
    // Пульс покоя без истории не с чем сравнить: если другого ничего нет, оценки не будет.
    if (parts.isEmpty()) return null
    val score = parts.values.sumOf { (weight, value) -> weight * value }.toDouble().div(parts.values.sumOf { it.first }).roundToInt().coerceIn(0, 100)

    val issues = buildList {
        if (sleepSec != null && sleepSec < SHORT_SLEEP_SEC) add(ReadinessIssue.SLEEP_SHORT)
        if (rhrDelta != null && rhrDelta >= 3) add(ReadinessIssue.RHR_HIGH)
        if (stress != null && stress >= 40) add(ReadinessIssue.STRESS_HIGH)
        if (hrvPercent != null && hrvPercent <= 90) add(ReadinessIssue.HRV_LOW)
        if (battery != null && battery <= 50) add(ReadinessIssue.BATTERY_LOW)
    }
    return Readiness(
        score = score,
        onlyFactor = parts.keys.singleOrNull(),
        sleepSec = sleepSec,
        deepSec = day.deepSec,
        remSec = day.remSec,
        restingHr = rhr,
        restingHrDelta = rhrDelta,
        avgStress = stress,
        bodyBatteryMax = battery,
        hrv = hrv,
        hrvPercent = hrvPercent,
        issues = issues,
    )
}

/**
 * Готовность по последним суткам, где её можно оценить (есть сон или пульс покоя с историей);
 * null — таких суток нет.
 */
fun latestReadiness(days: List<HealthDayEntity>): DayReadiness? {
    val sorted = days.sortedBy { it.date }
    for (index in sorted.indices.reversed()) {
        readiness(sorted[index], sorted.take(index))?.let { return DayReadiness(sorted[index].date, it) }
    }
    return null
}

private fun median(values: List<Int>): Double? {
    if (values.isEmpty()) return null
    val sorted = values.sorted()
    val mid = sorted.size / 2
    return if (sorted.size % 2 == 1) sorted[mid].toDouble() else (sorted[mid - 1] + sorted[mid]) / 2.0
}

/** Сутки [this] идут раньше [day] не более чем на [BASELINE_DAYS] дней; даты «YYYY-MM-DD». */
private fun String.isBaselineDayFor(day: String): Boolean {
    val self = runCatching { LocalDate.parse(this) }.getOrNull() ?: return false
    val target = runCatching { LocalDate.parse(day) }.getOrNull() ?: return true
    return self.isBefore(target) && !self.isBefore(target.minusDays(BASELINE_DAYS.toLong()))
}

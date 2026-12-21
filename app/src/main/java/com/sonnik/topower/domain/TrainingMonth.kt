package com.sonnik.topower.domain

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** Полный выбранный месяц или текущий по сегодня. Сравнение за тот же отрезок прошлого месяца. */
data class TrainingMonth(
    val month: YearMonth,
    val days: Map<LocalDate, Int>,
    val previousEnd: LocalDate,
    val previousCount: Int,
) {
    val count = days.values.sum()
    val change = count - previousCount
}

fun trainingMonth(dates: List<Long>, month: YearMonth, today: LocalDate, zone: ZoneId): TrainingMonth {
    val through = minOf(month.atEndOfMonth(), today)
    val previous = month.minusMonths(1)
    val previousEnd = if (through == month.atEndOfMonth()) previous.atEndOfMonth() else through.minusMonths(1)
    val first = month.atDay(1)
    val previousFirst = previous.atDay(1)
    val counts = mutableMapOf<LocalDate, Int>()
    var previousCount = 0
    dates.forEach {
        val day = Instant.ofEpochMilli(it).atZone(zone).toLocalDate()
        if (day in first..through) counts[day] = (counts[day] ?: 0) + 1
        if (day in previousFirst..previousEnd) previousCount++
    }
    return TrainingMonth(month, counts, previousEnd, previousCount)
}

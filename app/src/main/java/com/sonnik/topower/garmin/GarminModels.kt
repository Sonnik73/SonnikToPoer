package com.sonnik.topower.garmin

import java.time.LocalDate

/** Активность Garmin (запись на часах) в том виде, в каком она нужна приложению. */
data class GarminActivity(
    val id: Long,
    /** Начало, epoch millis. */
    val start: Long,
    /** Длительность вместе с паузами, секунды. */
    val elapsedSec: Double,
    val avgHr: Int?,
    val maxHr: Int?,
    val calories: Int?,
    /** Ключ вида активности: strength_training, walking, running… */
    val typeKey: String?,
    /** Секунды в зонах пульса 1–5; null — часы зон не считают. */
    val hrZones: List<Int>?,
    /** Внесена руками в Garmin Connect — записанных показателей нет. */
    val manual: Boolean = false,
)

/** Сутки по дневным показателям Garmin. */
data class GarminDay(
    val date: LocalDate,
    val steps: Int?,
    /** Пульс покоя за день. */
    val restingHr: Int?,
    /** Средний стресс за день, 0–100. */
    val avgStress: Int?,
    /** Наибольший уровень Body Battery за день. */
    val bodyBatteryMax: Int?,
    /** Body Battery перед сном. */
    val bodyBatteryEnd: Int?,
    val activeKcal: Int?,
)

/** Сон ночи, закончившейся в этот день. */
data class GarminSleep(
    val date: LocalDate,
    val start: Long?,
    val end: Long?,
    /** Секунды сна без бодрствования. */
    val sleepSec: Int?,
    val deepSec: Int?,
    val lightSec: Int?,
    val remSec: Int?,
    val awakeSec: Int?,
    val napSec: Int?,
    /** Оценка сна 0–100, если Garmin её считает. */
    val score: Int?,
)

data class GarminHrv(
    val date: LocalDate,
    /** Средняя HRV за ночь, мс. */
    val lastNight: Int?,
    /** BALANCED, LOW, POOR, UNBALANCED — по классификации Garmin; null — статуса нет. */
    val status: String?,
)

/** Настройки зон пульса из Garmin Connect. */
data class GarminHrZones(
    val maxHr: Int,
    val restingHr: Int?,
    /** Нижние границы зон 1–5, уд/мин. */
    val zoneFloors: List<Int>,
)

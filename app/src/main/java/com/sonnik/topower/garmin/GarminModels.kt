package com.sonnik.topower.garmin

import com.sonnik.topower.data.WatchActivityEntity
import java.time.LocalDate
import kotlin.math.roundToInt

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
    val name: String? = null,
    /** Длительность в движении, без пауз. */
    val movingSec: Int? = null,
    val distanceM: Int? = null,
    val elevationGainM: Int? = null,
    /** Средняя и максимальная скорость, м/с. */
    val avgSpeedMps: Double? = null,
    val maxSpeedMps: Double? = null,
    val steps: Int? = null,
    /** Аэробный и анаэробный тренировочный эффект и нагрузка по Garmin. */
    val aerobicTe: Double? = null,
    val anaerobicTe: Double? = null,
    val trainingLoad: Double? = null,
    /** Средний стресс за активность и сколько Body Battery она израсходовала. */
    val avgStress: Int? = null,
    val batteryDrained: Int? = null,
) {
    fun toEntity(): WatchActivityEntity = WatchActivityEntity(
        id = id,
        startAt = start,
        typeKey = typeKey ?: "unknown",
        name = name,
        elapsedSec = elapsedSec.takeIf { it > 0.0 }?.roundToInt(),
        movingSec = movingSec,
        distanceM = distanceM,
        calories = calories,
        avgHr = avgHr,
        maxHr = maxHr,
        hrZones = hrZones?.joinToString(","),
        elevationGainM = elevationGainM,
        avgSpeedMps = avgSpeedMps,
        maxSpeedMps = maxSpeedMps,
        steps = steps,
        aerobicTe = aerobicTe,
        anaerobicTe = anaerobicTe,
        trainingLoad = trainingLoad,
        avgStress = avgStress,
        batteryDrained = batteryDrained,
        manual = manual,
    )
}

/** Кривая Body Battery за сутки: epoch millis → уровень 0–100. */
data class GarminBatteryCurve(
    val date: LocalDate,
    val samples: List<Pair<Long, Int>>,
)

/** Настройки зон пульса из Garmin Connect. */
data class GarminHrZones(
    val maxHr: Int,
    val restingHr: Int?,
    /** Нижние границы зон 1–5, уд/мин. */
    val zoneFloors: List<Int>,
)

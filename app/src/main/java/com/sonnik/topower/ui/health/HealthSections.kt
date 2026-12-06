package com.sonnik.topower.ui.health

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import com.sonnik.topower.R
import com.sonnik.topower.data.DayCurveEntity
import com.sonnik.topower.data.HealthDayEntity
import com.sonnik.topower.data.WatchActivityEntity
import com.sonnik.topower.data.isEmpty
import com.sonnik.topower.data.toSeries
import com.sonnik.topower.domain.formatBig
import com.sonnik.topower.domain.formatDuration
import com.sonnik.topower.domain.formatNumber
import com.sonnik.topower.ui.common.AppIcons
import com.sonnik.topower.ui.common.LineChart
import com.sonnik.topower.ui.common.Stat
import com.sonnik.topower.ui.common.StatRow
import com.sonnik.topower.ui.common.formatClock
import com.sonnik.topower.ui.common.formatDateTime
import com.sonnik.topower.ui.common.kg
import com.sonnik.topower.ui.workout.formatHoursMinutes
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

/*
 * Карточки экрана «Показатели за день». В плитках — только короткие значения (ширина плитки —
 * семь-восемь знаков), остальное идёт строками «подпись — значение».
 */

/** Строка «подпись — значение» внутри карточки показателей. */
@Composable
internal fun DetailLine(@StringRes label: Int, value: String) = DetailLine(stringResource(label), value)

@Composable
internal fun DetailLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(value, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End)
    }
}

/** Небольшая серая строка-пояснение внутри карточки. */
@Composable
internal fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** «7 ч 15 мин»; меньше часа — только минуты. */
@Composable
internal fun formatHoursMinutesLong(totalSec: Int): String {
    val hours = totalSec / 3600
    val minutes = totalSec % 3600 / 60
    val h = stringResource(R.string.fmt_hours, hours.toString())
    val m = stringResource(R.string.fmt_minutes, minutes.toString())
    return when {
        hours == 0 -> m
        minutes == 0 -> h
        else -> "$h $m"
    }
}

/** «6,1 км» или «820 м». */
@Composable
internal fun formatDistance(meters: Int): String = distanceText(LocalContext.current, meters)

/** То же вне интерфейса — для виджета «Данные с часов». */
internal fun distanceText(context: Context, meters: Int): String =
    if (meters >= 1000) context.getString(R.string.fmt_km, formatNumber(meters / 1000.0, 1)) else context.getString(R.string.fmt_meters, meters.toString())

/** График кривой за день: время на оси X, разрыв там, где часов не было. */
@Composable
internal fun DayCurve(
    curve: DayCurveEntity?,
    perPoint: Int,
    range: ClosedFloatingPointRange<Double>? = null,
    formatY: @Composable (Double) -> String,
) {
    val points = remember(curve, perPoint) { curve?.takeIf { !it.isEmpty }?.toSeries()?.dayChartPoints(perPoint).orEmpty() }
    if (points.count { !it.isBreak } >= 2) {
        LineChart(
            points,
            formatY = formatY,
            formatX = ::formatClock,
            formatStart = ::formatClock,
            dots = false,
            range = range,
        )
    }
}

/** Активность за день: шаги, дистанция, этажи, калории, минуты интенсивности и время по подвижности. */
@Composable
internal fun ActivitySection(day: HealthDayEntity) {
    val movement = listOfNotNull(
        day.steps?.takeIf { it > 0 }?.let { Stat(stringResource(R.string.health_steps), formatBig(it.toDouble())) },
        day.distanceM?.takeIf { it > 0 }?.let { Stat(stringResource(R.string.health_distance), formatDistance(it)) },
        (day.floorsUp ?: day.floorsDown)?.let {
            Stat(stringResource(R.string.health_floors), stringResource(R.string.health_floors_value, day.floorsUp ?: 0, day.floorsDown ?: 0))
        },
    )
    val energy = listOfNotNull(
        day.activeKcal?.takeIf { it > 0 }?.let { Stat(stringResource(R.string.health_active_kcal), formatBig(it.toDouble()), AppIcons.Flame) },
        day.totalKcal?.takeIf { it > 0 }?.let { Stat(stringResource(R.string.health_total_kcal), formatBig(it.toDouble())) },
        day.restingKcal?.takeIf { it > 0 }?.let { Stat(stringResource(R.string.health_resting_kcal), formatBig(it.toDouble())) },
    )
    if (movement.isNotEmpty()) StatRow(*movement.toTypedArray())
    if (energy.isNotEmpty()) StatRow(*energy.toTypedArray())
    // Цель — с процентом выполнения: «10 000 · 105 %».
    val goal = day.stepGoal?.takeIf { it > 0 }
    if (goal != null && day.steps != null) {
        DetailLine(R.string.health_step_goal, stringResource(R.string.health_step_goal_done, formatBig(goal.toDouble()), (day.steps!! * 100.0 / goal).roundToInt()))
    }
    (day.moderateMin ?: day.vigorousMin)?.let {
        DetailLine(R.string.health_intensity, stringResource(R.string.health_intensity_value, day.moderateMin ?: 0, day.vigorousMin ?: 0))
    }
    if (day.sedentaryMin != null || day.activeMin != null || day.highlyActiveMin != null) {
        Note(
            stringResource(
                R.string.health_mobility,
                formatHoursMinutesLong((day.sedentaryMin ?: 0) * 60),
                formatHoursMinutesLong((day.activeMin ?: 0) * 60),
                formatHoursMinutesLong((day.highlyActiveMin ?: 0) * 60),
            ),
        )
    }
}

/** Пульс за день: покой, минимум и максимум и кривая по минутам. */
@Composable
internal fun HeartSection(day: HealthDayEntity, curve: DayCurveEntity?) {
    val tiles = listOfNotNull(
        day.restingHr?.takeIf { it > 0 }?.let { Stat(stringResource(R.string.health_rhr), it.toString(), Icons.Filled.Favorite) },
        day.minHr?.takeIf { it > 0 }?.let { Stat(stringResource(R.string.health_min_hr), it.toString()) },
        day.maxHr?.takeIf { it > 0 }?.let { Stat(stringResource(R.string.health_max_hr), it.toString()) },
    )
    if (tiles.isNotEmpty()) StatRow(*tiles.toTypedArray())
    DayCurve(curve, perPoint = 5) { it.roundToInt().toString() }
}

/** Body Battery за день: максимум и минимум, сколько зарядилось и израсходовалось, кривая по шкале 0–100. */
@Composable
internal fun BatterySection(day: HealthDayEntity, curve: DayCurveEntity?) {
    DayCurve(curve, perPoint = 3, range = 0.0..100.0) { it.roundToInt().toString() }
    if (day.bodyBatteryMax != null && day.bodyBatteryMin != null) {
        Note(stringResource(R.string.health_battery_high_low, day.bodyBatteryMax!!, day.bodyBatteryMin!!))
    }
    if (day.bodyBatteryCharged != null && day.bodyBatteryDrained != null) {
        Note(stringResource(R.string.health_battery_flow, day.bodyBatteryCharged!!, day.bodyBatteryDrained!!))
    }
    day.bodyBatteryAtWake?.let { DetailLine(R.string.health_battery_at_wake_label, it.toString()) }
    (day.bodyBatteryLatest ?: day.bodyBatteryEnd)?.let {
        DetailLine(if (day.bodyBatteryLatest != null) R.string.health_battery_latest else R.string.health_battery_end, it.toString())
    }
}

/** Сон: длительность, оценка, стадии, время в постели, показатели во сне и оценки по составляющим. */
@Composable
internal fun SleepSection(day: HealthDayEntity) {
    val tiles = listOfNotNull(
        day.sleepSec?.takeIf { it > 0 }?.let { Stat(stringResource(R.string.health_sleep), formatHoursMinutes(it)) },
        day.sleepScore?.takeIf { it > 0 }?.let { Stat(stringResource(R.string.health_score), it.toString()) },
        day.deepSec?.takeIf { it > 0 }?.let { Stat(stringResource(R.string.health_deep), formatHoursMinutes(it)) },
    )
    if (tiles.isNotEmpty()) StatRow(*tiles.toTypedArray())
    val start = day.sleepStartAt
    val end = day.sleepEndAt
    if (start != null && end != null) {
        val zone = ZoneId.systemDefault()
        val sameDay = Instant.ofEpochMilli(start).atZone(zone).toLocalDate() == Instant.ofEpochMilli(end).atZone(zone).toLocalDate()
        DetailLine(
            R.string.health_in_bed,
            stringResource(R.string.health_time_range, formatDateTime(start), if (sameDay) formatClock(end) else formatDateTime(end)),
        )
    }
    day.lightSec?.let { DetailLine(R.string.health_light, formatHoursMinutesLong(it)) }
    day.remSec?.let { DetailLine(R.string.health_rem, formatHoursMinutesLong(it)) }
    day.awakeSec?.let { DetailLine(R.string.health_awake, formatHoursMinutesLong(it)) }
    day.awakeCount?.let { DetailLine(R.string.health_awake_count, it.toString()) }
    day.napSec?.takeIf { it > 0 }?.let { Note(stringResource(R.string.health_nap, formatHoursMinutesLong(it))) }
    day.sleepHr?.let { DetailLine(R.string.health_sleep_hr, stringResource(R.string.hr_bpm_value, it)) }
    day.sleepStress?.let { DetailLine(R.string.health_sleep_stress, it.toString()) }
    day.sleepSpo2?.let { DetailLine(R.string.health_sleep_spo2, "$it %") }
    day.sleepRespiration?.let { DetailLine(R.string.health_sleep_respiration, it.toString()) }
    day.sleepNeedMin?.takeIf { it > 0 }?.let { Note(stringResource(R.string.health_sleep_need, formatHoursMinutesLong(it * 60))) }
    val scores = remember(day.sleepScores) { sleepScoreEntries(day.sleepScores) }
    if (scores.isNotEmpty()) {
        Note(stringResource(R.string.health_sleep_scores))
        scores.forEach { (name, value) -> DetailLine(sleepScoreLabel(name)!!, value.toString()) }
    }
}

/** HRV за ночь и за неделю, обычный диапазон; стресс средний, максимум и время отдыха. */
@Composable
internal fun HrvStressSection(day: HealthDayEntity) {
    day.hrv?.takeIf { it > 0 }?.let {
        val status = day.hrvStatus?.let(::hrvStatusLabel)?.let { stringResource(it) }
        DetailLine(R.string.health_hrv, stringResource(R.string.health_ms, it) + (status?.let { s -> " · $s" } ?: ""))
    }
    day.hrvWeek?.let { DetailLine(R.string.health_hrv_week, stringResource(R.string.health_ms, it)) }
    if (day.hrvBalancedLow != null && day.hrvBalancedHigh != null) {
        DetailLine(R.string.health_hrv_range, day.hrvBalancedLow.toString() + "–" + stringResource(R.string.health_ms, day.hrvBalancedHigh!!))
    }
    day.avgStress?.let {
        val qualifier = day.stressQualifier?.let(::stressQualifierLabel)?.let { stringResource(it) }
        DetailLine(R.string.health_stress, it.toString() + (qualifier?.let { q -> " · $q" } ?: ""))
    }
    day.maxStress?.let { DetailLine(R.string.health_max_stress, it.toString()) }
    day.restStressMin?.let { DetailLine(R.string.health_rest_time, formatHoursMinutesLong(it * 60)) }
    day.highStressMin?.let { DetailLine(R.string.health_high_stress_time, formatHoursMinutesLong(it * 60)) }
}

/** Кислород в крови, дыхание и вода за день. */
@Composable
internal fun VitalsSection(day: HealthDayEntity) {
    val tiles = listOfNotNull(
        day.spo2Avg?.takeIf { it > 0 }?.let { Stat(stringResource(R.string.health_spo2), it.toString()) },
        day.respirationAvg?.takeIf { it > 0 }?.let { Stat(stringResource(R.string.health_respiration), formatNumber(it.toDouble(), 1)) },
    )
    if (tiles.isNotEmpty()) StatRow(*tiles.toTypedArray())
    day.spo2Min?.takeIf { it > 0 }?.let { DetailLine(R.string.health_spo2_low, "$it %") }
    if (day.respirationMin != null || day.respirationMax != null) {
        DetailLine(
            R.string.health_respiration_line,
            stringResource(R.string.health_respiration_value, formatNumber((day.respirationAvg ?: 0).toDouble(), 1), day.respirationMin ?: 0, day.respirationMax ?: 0),
        )
    }
    day.waterMl?.let {
        val drunk = stringResource(R.string.fmt_liters, formatNumber(it / 1000.0, 1))
        val goal = day.waterGoalMl?.takeIf { g -> g > 0 }
        DetailLine(
            R.string.health_water,
            if (goal != null) stringResource(R.string.health_water_of, drunk, stringResource(R.string.fmt_liters, formatNumber(goal / 1000.0, 1))) else drunk,
        )
    }
}

/** Вес и состав тела с умных весов. */
@Composable
internal fun WeightSection(day: HealthDayEntity) {
    val tiles = listOfNotNull(
        day.weightKg?.let { Stat(stringResource(R.string.health_weight), kg(it), AppIcons.Weight) },
        day.bmi?.let { Stat(stringResource(R.string.health_bmi), formatNumber(it, 1)) },
        day.bodyFatPct?.let { Stat(stringResource(R.string.health_body_fat), formatNumber(it, 1)) },
    )
    if (tiles.isNotEmpty()) StatRow(*tiles.toTypedArray())
    day.muscleKg?.let { DetailLine(R.string.health_muscle, kg(it)) }
}

/** Фитнес-возраст по Garmin: текущий, достижимый и паспортный. */
@Composable
internal fun FitnessAgeSection(day: HealthDayEntity) {
    DetailLine(R.string.health_fitness_age, formatNumber(day.fitnessAge!!, 0))
    day.fitnessAgeGoal?.let { DetailLine(R.string.health_age_goal, formatNumber(it, 0)) }
    day.fitnessAgeChrono?.let { DetailLine(R.string.health_age_actual, it.toString()) }
}

/** Активности часов за день; привязанная к тренировке приложения открывает её. */
@Composable
internal fun ActivityList(activities: List<WatchActivityEntity>, workoutIds: Map<Long, String>, openWorkout: (String) -> Unit) {
    activities.forEach { activity ->
        val workoutId = workoutIds[activity.id]
        val parts = listOfNotNull(
            activity.elapsedSec?.takeIf { it > 0 }?.let { formatDuration(it) },
            activity.distanceM?.takeIf { it > 0 }?.let { formatDistance(it) },
            activity.calories?.takeIf { it > 0 }?.let { stringResource(R.string.watch_calories_short, it) },
            if (activity.avgHr != null || activity.maxHr != null) {
                stringResource(R.string.health_activity_hr, activity.avgHr ?: 0, activity.maxHr ?: 0)
            } else {
                null
            },
            activity.elevationGainM?.takeIf { it > 0 }?.let { stringResource(R.string.health_activity_elevation, it) },
            if (activity.manual) stringResource(R.string.health_activity_manual) else null,
        )
        Column(
            Modifier
                .fillMaxWidth()
                .then(if (workoutId != null) Modifier.clickable { openWorkout(workoutId) } else Modifier),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val type = activityTypeLabel(activity.typeKey)?.let { stringResource(it) }
                Text(
                    activity.name?.takeIf { it.isNotBlank() } ?: type ?: stringResource(R.string.health_activity_fallback),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    formatClock(activity.startAt),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (workoutId != null) {
                Text(
                    stringResource(R.string.health_activity_open_workout),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (parts.isNotEmpty()) Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

package com.sonnik.topower.ui.health

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonnik.topower.R
import com.sonnik.topower.data.CURVE_DAY_BATTERY
import com.sonnik.topower.data.CURVE_DAY_HR
import com.sonnik.topower.data.HealthDayEntity
import com.sonnik.topower.data.isEmpty
import com.sonnik.topower.domain.readiness
import com.sonnik.topower.ui.LocalRepository
import com.sonnik.topower.ui.common.EmptyState
import com.sonnik.topower.ui.common.ScreenScaffold
import com.sonnik.topower.ui.common.SectionCard
import com.sonnik.topower.ui.common.formatDate
import com.sonnik.topower.ui.common.CardGap
import com.sonnik.topower.ui.common.CardHeading
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * «Показатели за день»: всё, что часы записали за выбранные сутки — готовность, активность,
 * пульс и Body Battery за день, сон, HRV и стресс, кислород, дыхание, вода, вес, фитнес-возраст
 * и активности часов. «‹ ›» перелистывают дни, за которые есть хоть что-то. Разделы без
 * данных за этот день скрыты.
 */
@Composable
fun HealthScreen(date: String, onBack: () -> Unit, openWorkout: (String) -> Unit) {
    val repo = LocalRepository.current
    val days by remember { repo.dao.observeHealthDays() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val activities by remember { repo.dao.observeWatchActivities() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val workouts by remember { repo.dao.observeWorkouts() }.collectAsStateWithLifecycle(initialValue = emptyList())
    var selected by rememberSaveable { mutableStateOf(date) }
    val zone = ZoneId.systemDefault()
    fun localDate(millis: Long) = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate().toString()

    val available = remember(days, activities) {
        (days.map { it.date } + activities.map { localDate(it.startAt) }).filter { dayMillis(it, zone) != null }.distinct().sorted()
    }
    val current = selected.takeIf { it in available } ?: available.lastOrNull() ?: date
    // Дня без сводки не бывает почти никогда; если активности пришли раньше сводки — все разделы, кроме списка, пусты.
    val day = days.firstOrNull { it.date == current } ?: HealthDayEntity(date = current)
    val heart by remember(current) { repo.dao.observeDayCurve(current, CURVE_DAY_HR) }.collectAsStateWithLifecycle(initialValue = null)
    val battery by remember(current) { repo.dao.observeDayCurve(current, CURVE_DAY_BATTERY) }.collectAsStateWithLifecycle(initialValue = null)
    val dayActivities = remember(activities, current) { activities.filter { localDate(it.startAt) == current } }
    val workoutIds = remember(workouts) { workouts.mapNotNull { w -> w.garminActivityId?.let { it to w.id } }.toMap() }
    val readiness = remember(day, days) { readiness(day, days.filter { d -> d.date < day.date }) }

    ScreenScaffold(title = stringResource(R.string.health_day_title), onBack = onBack) { padding ->
        if (available.isEmpty()) {
            EmptyState(stringResource(R.string.health_no_data), Modifier.padding(padding))
            return@ScreenScaffold
        }
        val index = available.indexOf(current)
        LazyColumn(
            Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(CardGap),
        ) {
            item {
                DaySwitcher(
                    date = current,
                    hasPrevious = index > 0,
                    hasNext = index in 0 until available.lastIndex,
                    onPrevious = { selected = available[index - 1] },
                    onNext = { selected = available[index + 1] },
                )
            }
            readiness?.let { r -> section(R.string.health_readiness) { ReadinessDetails(r, current) } }
            if (hasAny(day.steps, day.distanceM, day.floorsUp, day.floorsDown, day.activeKcal, day.totalKcal, day.restingKcal, day.moderateMin, day.vigorousMin, day.sedentaryMin, day.activeMin, day.highlyActiveMin)) {
                section(R.string.health_section_activity) { ActivitySection(day) }
            }
            if (hasAny(day.restingHr, day.minHr, day.maxHr) || heart?.isEmpty == false) {
                section(R.string.health_section_heart) { HeartSection(day, heart) }
            }
            if (hasAny(day.bodyBatteryMax, day.bodyBatteryEnd, day.bodyBatteryMin, day.bodyBatteryLatest, day.bodyBatteryAtWake, day.bodyBatteryCharged, day.bodyBatteryDrained) ||
                battery?.isEmpty == false
            ) {
                section(R.string.health_battery_day) { BatterySection(day, battery) }
            }
            if (hasAny(day.sleepSec, day.sleepStartAt, day.sleepEndAt, day.napSec, day.sleepScore, day.sleepScores, day.awakeCount, day.sleepHr, day.sleepStress, day.sleepSpo2, day.sleepRespiration, day.sleepNeedMin)) {
                section(R.string.health_section_sleep) { SleepSection(day) }
            }
            if (hasAny(day.hrv, day.hrvWeek, day.hrvBalancedLow, day.hrvBalancedHigh, day.hrvStatus, day.avgStress, day.maxStress, day.stressQualifier, day.restStressMin, day.highStressMin)) {
                section(R.string.health_hrv_stress) { HrvStressSection(day) }
            }
            if (hasAny(day.spo2Avg, day.spo2Min, day.respirationAvg, day.respirationMin, day.respirationMax, day.waterMl)) {
                section(R.string.health_section_vitals) { VitalsSection(day) }
            }
            if (hasAny(day.weightKg, day.bmi, day.bodyFatPct, day.muscleKg)) {
                section(R.string.health_weight) { WeightSection(day) }
            }
            day.fitnessAge?.let {
                section(R.string.health_section_age) { FitnessAgeSection(day) }
            }
            if (dayActivities.isNotEmpty()) {
                section(R.string.health_section_activities) { ActivityList(dayActivities, workoutIds, openWorkout) }
            }
        }
    }
}

/** Есть ли хоть одно значение из перечисленных. */
private fun hasAny(vararg values: Any?): Boolean = values.any { it != null }

/** Заголовок и данные прокручиваются вместе. */
private fun LazyListScope.section(@StringRes title: Int, content: @Composable ColumnScope.() -> Unit) {
    item {
        SectionCard {
            CardHeading(stringResource(title))
            content()
        }
    }
}

/** Дата дня и кнопки «‹ ›» по дням, в которые часы что-то записали. */
@Composable
private fun DaySwitcher(date: String, hasPrevious: Boolean, hasNext: Boolean, onPrevious: () -> Unit, onNext: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onPrevious, enabled = hasPrevious) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = stringResource(R.string.health_prev_day))
        }
        Text(
            dayTitle(date),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onNext, enabled = hasNext) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = stringResource(R.string.health_next_day))
        }
    }
}

/** «Сегодня, 6 дек.», «Вчера, 5 дек.» или просто дата. */
@Composable
private fun dayTitle(date: String): String {
    val zone = ZoneId.systemDefault()
    val millis = dayMillis(date, zone) ?: return date
    val label = formatDate(millis)
    val day = LocalDate.parse(date)
    val today = LocalDate.now(zone)
    return when (day) {
        today -> stringResource(R.string.health_today) + ", " + label
        today.minusDays(1) -> stringResource(R.string.health_yesterday) + ", " + label
        else -> label
    }
}

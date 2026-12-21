package com.sonnik.topower.ui.health

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.sonnik.topower.R
import com.sonnik.topower.data.HealthDayEntity
import com.sonnik.topower.domain.formatBig
import com.sonnik.topower.domain.formatNumber
import com.sonnik.topower.ui.common.*
import com.sonnik.topower.ui.stats.ComparisonHint
import com.sonnik.topower.ui.workout.formatHoursMinutes
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class DailyMetric(
    val label: Int, val title: Int, val value: (HealthDayEntity) -> Int?,
) {
    SLEEP(R.string.health_avg_sleep, R.string.health_sleep_chart, { it.sleepSec?.takeIf { n -> n > 0 } }),
    HEART(R.string.health_rhr, R.string.health_rhr_chart, { it.restingHr?.takeIf { n -> n > 0 } }),
    STEPS(R.string.health_avg_steps, R.string.health_steps_chart, { it.steps?.takeIf { n -> n > 0 } }),
    HRV(R.string.health_hrv, R.string.health_hrv_chart, { it.hrv?.takeIf { n -> n > 0 } }),
    STRESS(R.string.health_stress, R.string.health_stress_chart, { it.avgStress }),
    BATTERY(R.string.health_body_battery, R.string.health_battery_chart, { it.bodyBatteryMax });

    @Composable
    fun average(mean: Double): String = when (this) {
        SLEEP -> formatHoursMinutes(mean.roundToInt())
        STEPS -> formatBig(mean)
        else -> mean.roundToInt().toString()
    }

    fun delta(mean: Double, previous: List<HealthDayEntity>): StatDelta? {
        if (this != HEART && this != STEPS) return null
        val before = previous.mapNotNull(value)
        if (before.isEmpty()) return null
        val diff = mean.roundToInt() - before.average().roundToInt()
        if (diff == 0) return null
        val amount = if (this == STEPS) formatBig(abs(diff).toDouble()) else abs(diff).toString()
        return StatDelta((if (diff > 0) "+" else "−") + amount, if (this == HEART) diff < 0 else diff > 0)
    }
}

/** Показатель с одним наблюдением участвует в сводке, графику нужны минимум две точки. */
fun LazyListScope.healthStats(current: List<HealthDayEntity>, previous: List<HealthDayEntity>): Boolean {
    val series = DailyMetric.entries.associateWith { metric -> current.mapNotNull(metric.value) }
        .filterValues { it.isNotEmpty() }
    if (series.isEmpty()) return false
    item("daily-trends") {
        var selected by rememberSaveable { mutableStateOf<DailyMetric?>(null) }
        val charts = series.filterValues { it.size >= 2 }.keys
        val active = selected?.takeIf { it in charts } ?: charts.firstOrNull()
        SectionCard {
            CardHeading(stringResource(R.string.health_section))
            Text(stringResource(if (charts.size > 1) R.string.stats_choose_chart else R.string.stats_averages),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val tiles = series.map { (metric, values) ->
                val mean = values.average()
                Stat(stringResource(metric.label), metric.average(mean), delta = metric.delta(mean, previous),
                    selected = metric == active && charts.size > 1,
                    select = if (metric in charts && charts.size > 1) ({ selected = metric }) else null)
            }
            Column(Modifier.selectableGroup()) {
                // Четыре показателя раскладываем поровну, без одинокой ячейки.
                tiles.chunked(if (tiles.size == 4) 2 else 3).forEach { StatRow(*it.toTypedArray()) }
            }
            if (tiles.any { it.delta != null }) ComparisonHint()
            if (active != null) {
                val zone = ZoneId.systemDefault()
                val points = remember(active, current, zone) {
                    current.mapNotNull { day ->
                        val time = dayMillis(day.date, zone) ?: return@mapNotNull null
                        val value = active.value(day) ?: return@mapNotNull null
                        ChartPoint(time, if (active == DailyMetric.SLEEP) value / 3600.0 else value.toDouble())
                    }.sortedBy { it.x }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(stringResource(active.title), style = MaterialTheme.typography.titleSmall)
                LineChart(points, formatY = {
                    when (active) {
                        DailyMetric.SLEEP -> formatNumber(it, 1)
                        DailyMetric.STEPS -> formatBig(it)
                        else -> formatNumber(it)
                    }
                })
            }
        }
    }
    return true
}

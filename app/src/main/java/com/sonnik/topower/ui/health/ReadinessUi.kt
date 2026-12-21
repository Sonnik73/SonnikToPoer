package com.sonnik.topower.ui.health

import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonnik.topower.R
import com.sonnik.topower.data.HealthDayEntity
import com.sonnik.topower.domain.Readiness
import com.sonnik.topower.domain.ReadinessIssue
import com.sonnik.topower.domain.ReadinessVerdict
import com.sonnik.topower.domain.formatBig
import com.sonnik.topower.domain.formatNumber
import com.sonnik.topower.domain.readiness
import com.sonnik.topower.ui.LocalAppSettings
import com.sonnik.topower.ui.common.formatDateTime
import com.sonnik.topower.ui.muscles.rememberNow
import com.sonnik.topower.domain.ReadinessFactor
import java.time.Instant
import com.sonnik.topower.ui.common.ChartPoint
import com.sonnik.topower.ui.common.LineChart
import com.sonnik.topower.ui.common.SectionCard
import com.sonnik.topower.ui.common.SectionTitle
import com.sonnik.topower.ui.common.Stat
import com.sonnik.topower.ui.common.StatDelta
import com.sonnik.topower.ui.common.StatRow
import com.sonnik.topower.ui.common.formatDate
import com.sonnik.topower.ui.muscles.recoveryColor
import com.sonnik.topower.ui.workout.formatHoursMinutes
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Карточка «Готовность» на главной — по последним суткам, в которые часы записали хоть что-то:
 * балл (если по ним он складывается), сон, пульс покоя, стресс и шаги. Нажатие открывает
 * экран показателей за этот день.
 */
@Composable
fun ReadinessCard(days: List<HealthDayEntity>, onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    val advice by LocalAppSettings.current.readinessAdvice.collectAsStateWithLifecycle()
    val day = days.maxByOrNull { it.date } ?: return
    val r = remember(days) { readiness(day, days.filter { it.date < day.date }) }
    val today = isToday(day.date)
    val color = r?.takeIf { today }?.let { recoveryColor(it.score / 100f) } ?: MaterialTheme.colorScheme.onSurfaceVariant

    SectionCard(modifier.clickable { onOpen(day.date) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val title = when {
                    r == null -> R.string.health_day_title
                    today -> R.string.health_readiness
                    else -> R.string.health_last_readiness
                }
                Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
                val date = dayMillis(day.date, ZoneId.systemDefault())?.let { formatDate(it) } ?: day.date
                Text(date, style = MaterialTheme.typography.labelLarge)
                r?.let { readinessLabel(it, today, advice) }?.let {
                    Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = color)
                }
                val parts = listOfNotNull(
                    day.sleepSec?.takeIf { it > 0 }?.let { stringResource(R.string.health_sleep) + " " + formatHoursMinutes(it) },
                    day.restingHr?.takeIf { it > 0 }?.let { stringResource(R.string.health_rhr) + " " + it },
                    day.avgStress?.let { stringResource(R.string.health_stress) + " " + it },
                    day.steps?.takeIf { it > 0 }?.let { stringResource(R.string.health_steps) + " " + formatBig(it.toDouble()) },
                )
                if (parts.isNotEmpty()) Text(
                    parts.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (day.updatedAt > 0) Text(
                    stringResource(R.string.health_updated, formatDateTime(day.updatedAt)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (r != null) {
                Text(
                    r.score.toString(),
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = color,
                )
            }
        }
    }
}

/** Оценка готовности за сутки: балл, из каких показателей она сложилась и что её снизило. */
@Composable
fun ReadinessDetails(r: Readiness, date: String) {
    val settings = LocalAppSettings.current
    val advice by settings.readinessAdvice.collectAsStateWithLifecycle()
    val today = isToday(date)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            r.score.toString(),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.SemiBold,
            color = recoveryColor(r.score / 100f),
        )
        readinessLabel(r, today, advice)?.let {
            Text(
                stringResource(it),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
    }
    r.sleepSec?.let { DetailLine(stringResource(R.string.health_sleep), formatHoursMinutesLong(it)) }
    r.deepSec?.let { DetailLine(stringResource(R.string.health_deep), formatHoursMinutesLong(it)) }
    r.remSec?.let { DetailLine(stringResource(R.string.health_rem), formatHoursMinutesLong(it)) }
    r.restingHr?.let {
        DetailLine(
            stringResource(R.string.health_rhr),
            it.toString() + usual(r.restingHrDelta, R.string.health_above_usual, R.string.health_below_usual),
        )
    }
    r.avgStress?.let { DetailLine(stringResource(R.string.health_stress), it.toString()) }
    r.bodyBatteryMax?.let { DetailLine(stringResource(R.string.health_body_battery), it.toString()) }
    r.hrv?.let {
        DetailLine(
            stringResource(R.string.health_hrv),
            stringResource(R.string.health_ms, it) +
                usual(r.hrvPercent?.let { p -> p - 100 }, R.string.health_hrv_above, R.string.health_hrv_below),
        )
    }
    r.issues.forEach { issue ->
        Text("• " + stringResource(issueLabel(issue)), style = MaterialTheme.typography.bodyMedium)
    }
    Text(
        stringResource(R.string.health_formula),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(
        Modifier.fillMaxWidth().toggleable(advice, role = Role.Switch, onValueChange = settings::setReadinessAdvice),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.health_advice), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = advice, onCheckedChange = null)
    }
}

@Composable
private fun isToday(date: String): Boolean =
    date == Instant.ofEpochMilli(rememberNow()).atZone(ZoneId.systemDefault()).toLocalDate().toString()

/** Вчерашние данные и отдельный показатель не дают совета на сегодня. */
internal fun readinessLabel(r: Readiness, today: Boolean, advice: Boolean): Int? = when (r.onlyFactor) {
    ReadinessFactor.SLEEP -> R.string.health_only_sleep
    ReadinessFactor.RESTING_HR -> R.string.health_only_rhr
    ReadinessFactor.STRESS -> R.string.health_only_stress
    ReadinessFactor.HRV -> R.string.health_only_hrv
    ReadinessFactor.BATTERY -> R.string.health_only_battery
    null -> if (today && advice) verdictLabel(r.verdict) else null
}

/** « · на 5 выше обычного», когда отличие от обычного уровня есть. */
@Composable
private fun usual(delta: Int?, above: Int, below: Int): String {
    if (delta == null || delta == 0) return ""
    return " · " + stringResource(if (delta > 0) above else below, abs(delta))
}

internal fun verdictLabel(verdict: ReadinessVerdict): Int = when (verdict) {
    ReadinessVerdict.GOOD -> R.string.health_verdict_good
    ReadinessVerdict.NORMAL -> R.string.health_verdict_normal
    ReadinessVerdict.LOW -> R.string.health_verdict_low
}

private fun issueLabel(issue: ReadinessIssue): Int = when (issue) {
    ReadinessIssue.SLEEP_SHORT -> R.string.health_issue_sleep_short
    ReadinessIssue.RHR_HIGH -> R.string.health_issue_rhr_high
    ReadinessIssue.STRESS_HIGH -> R.string.health_issue_stress_high
    ReadinessIssue.HRV_LOW -> R.string.health_issue_hrv_low
    ReadinessIssue.BATTERY_LOW -> R.string.health_issue_battery_low
}

/** Начало суток «YYYY-MM-DD» в местном времени; null — дата записана неправильно. */
fun dayMillis(date: String, zone: ZoneId): Long? =
    runCatching { LocalDate.parse(date).atStartOfDay(zone).toInstant().toEpochMilli() }.getOrNull()

/** Сутки с [fromMs] (включительно) до [untilMs] (не включая) по их дате. */
fun healthDaysFrom(days: List<HealthDayEntity>, fromMs: Long, untilMs: Long, zone: ZoneId): List<HealthDayEntity> =
    days.filter { day -> dayMillis(day.date, zone)?.let { it >= fromMs && it < untilMs } == true }

/**
 * Раздел «Сон и восстановление» в статистике за период: плитки и графики по дневным показателям
 * с часов. Ничего не добавляет, если синхронизация таких данных не приносила.
 */
fun LazyListScope.healthStats(current: List<HealthDayEntity>, previous: List<HealthDayEntity>) {
    val nights = current.filter { (it.sleepSec ?: 0) > 0 }
    val pulses = current.mapNotNull { it.restingHr?.takeIf { it > 0 } }
    val steps = current.mapNotNull { it.steps?.takeIf { it > 0 } }
    val hrvs = current.mapNotNull { it.hrv?.takeIf { it > 0 } }
    val stresses = current.mapNotNull { it.avgStress }
    val batteries = current.mapNotNull { it.bodyBatteryMax }
    if (nights.isEmpty() && pulses.isEmpty() && steps.isEmpty() && hrvs.isEmpty() && stresses.isEmpty() && batteries.isEmpty()) return
    val zone = ZoneId.systemDefault()
    fun day(day: HealthDayEntity, value: Double) = ChartPoint(dayMillis(day.date, zone) ?: 0L, value)

    item { SectionTitle(stringResource(R.string.health_section)) }
    item {
        // Пульс покоя выше, чем в прошлом периоде, — хуже, поэтому рост показан красным.
        val beforePulse = previous.mapNotNull { it.restingHr?.takeIf { it > 0 } }
        val pulseDelta = if (pulses.isEmpty() || beforePulse.isEmpty()) {
            null
        } else {
            pulses.average().roundToInt() - beforePulse.average().roundToInt()
        }
        val beforeSteps = previous.mapNotNull { it.steps?.takeIf { it > 0 } }
        val stepsDelta = if (steps.isEmpty() || beforeSteps.isEmpty()) {
            null
        } else {
            steps.average().roundToInt() - beforeSteps.average().roundToInt()
        }
        StatRow(
            Stat(
                stringResource(R.string.health_avg_sleep),
                if (nights.isEmpty()) "—" else formatHoursMinutesLong(nights.map { it.sleepSec!! }.average().roundToInt()),
            ),
            Stat(
                stringResource(R.string.health_rhr),
                if (pulses.isEmpty()) "—" else pulses.average().roundToInt().toString(),
                Icons.Filled.Favorite,
                pulseDelta?.takeIf { it != 0 }?.let { StatDelta((if (it > 0) "+" else "−") + abs(it), up = it < 0) },
            ),
            Stat(
                stringResource(R.string.health_avg_steps),
                if (steps.isEmpty()) "—" else formatBig(steps.average()),
                null,
                stepsDelta?.takeIf { it != 0 }?.let { StatDelta((if (it > 0) "+" else "−") + formatBig(abs(it).toDouble()), up = it > 0) },
            ),
        )
    }
    if (hrvs.isNotEmpty() || stresses.isNotEmpty() || batteries.isNotEmpty()) {
        item {
            StatRow(
                Stat(
                    stringResource(R.string.health_hrv),
                    if (hrvs.isEmpty()) "—" else hrvs.average().roundToInt().toString(),
                ),
                Stat(
                    stringResource(R.string.health_stress),
                    if (stresses.isEmpty()) "—" else stresses.average().roundToInt().toString(),
                ),
                Stat(
                    stringResource(R.string.health_body_battery),
                    if (batteries.isEmpty()) "—" else batteries.average().roundToInt().toString(),
                ),
            )
        }
    }
    /** График по дням: не меньше двух точек. */
    fun chart(title: Int, points: List<ChartPoint>, formatY: (Double) -> String = { formatNumber(it) }) {
        if (points.size < 2) return
        item {
            SectionCard {
                Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
                LineChart(points, formatY = { formatY(it) })
            }
        }
    }
    chart(R.string.health_sleep_chart, nights.map { day(it, it.sleepSec!!.toDouble() / 3600.0) }) { formatNumber(it, 1) }
    chart(R.string.health_rhr_chart, current.mapNotNull { d -> d.restingHr?.takeIf { it > 0 }?.let { day(d, it.toDouble()) } })
    chart(R.string.health_steps_chart, current.mapNotNull { d -> d.steps?.takeIf { it > 0 }?.let { day(d, it.toDouble()) } }) { formatBig(it) }
    chart(R.string.health_hrv_chart, current.mapNotNull { d -> d.hrv?.takeIf { it > 0 }?.let { day(d, it.toDouble()) } })
    chart(R.string.health_stress_chart, current.mapNotNull { d -> d.avgStress?.let { day(d, it.toDouble()) } })
    chart(
        R.string.health_battery_chart,
        current.mapNotNull { d -> d.bodyBatteryMax?.let { day(d, it.toDouble()) } },
    )
}

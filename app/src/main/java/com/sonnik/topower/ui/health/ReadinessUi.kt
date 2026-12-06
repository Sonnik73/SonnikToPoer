package com.sonnik.topower.ui.health

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonnik.topower.R
import com.sonnik.topower.data.HealthDayEntity
import com.sonnik.topower.domain.DayReadiness
import com.sonnik.topower.domain.ReadinessIssue
import com.sonnik.topower.domain.ReadinessVerdict
import com.sonnik.topower.domain.formatNumber
import com.sonnik.topower.domain.latestReadiness
import com.sonnik.topower.ui.LocalRepository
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
 * Карточка «Готовность» на главной: балл по последним суткам, в которые часы записали сон или
 * пульс покоя. Нажатие раскрывает показатели и объясняет, как сложилась оценка.
 */
@Composable
fun ReadinessCard(modifier: Modifier = Modifier) {
    val repo = LocalRepository.current
    val days by remember { repo.dao.observeHealthDays() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val latest = remember(days) { latestReadiness(days) } ?: return
    var details by rememberSaveable { mutableStateOf(false) }
    val r = latest.readiness
    val color = recoveryColor(r.score / 100f)

    SectionCard(modifier.clickable { details = true }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.health_readiness), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(verdictLabel(r.verdict)),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = color,
                )
                val parts = listOfNotNull(
                    r.sleepSec?.let { stringResource(R.string.health_sleep) + " " + formatHoursMinutes(it) },
                    r.restingHr?.let { stringResource(R.string.health_rhr) + " " + it },
                    r.avgStress?.let { stringResource(R.string.health_stress) + " " + it },
                )
                Text(
                    parts.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                r.score.toString(),
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.SemiBold,
                color = color,
            )
        }
    }

    if (details) ReadinessDialog(latest, onDismiss = { details = false })
}

@Composable
private fun ReadinessDialog(day: DayReadiness, onDismiss: () -> Unit) {
    val r = day.readiness
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.health_readiness_for, dayLabel(day.date))) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        r.score.toString(),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = recoveryColor(r.score / 100f),
                    )
                    Text(
                        stringResource(verdictLabel(r.verdict)),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(start = 12.dp),
                    )
                }
                r.sleepSec?.let { DetailLine(stringResource(R.string.health_sleep), formatHoursMinutes(it)) }
                r.deepSec?.let { DetailLine(stringResource(R.string.health_deep), formatHoursMinutes(it)) }
                r.remSec?.let { DetailLine(stringResource(R.string.health_rem), formatHoursMinutes(it)) }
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
                if (r.issues.isEmpty()) {
                    Text(
                        stringResource(R.string.health_all_normal),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    r.issues.forEach { issue ->
                        Text("• " + stringResource(issueLabel(issue)), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Text(
                    stringResource(R.string.health_formula),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ok)) } },
    )
}

@Composable
private fun DetailLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

/** « · на 5 выше обычного», когда отличие от обычного уровня есть. */
@Composable
private fun usual(delta: Int?, above: Int, below: Int): String {
    if (delta == null || delta == 0) return ""
    return " · " + stringResource(if (delta > 0) above else below, abs(delta))
}

@Composable
private fun dayLabel(date: String): String =
    dayMillis(date, ZoneId.systemDefault())?.let { formatDate(it) } ?: date

private fun verdictLabel(verdict: ReadinessVerdict): Int = when (verdict) {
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
private fun dayMillis(date: String, zone: ZoneId): Long? =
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
    val stresses = current.mapNotNull { it.avgStress }
    val batteries = current.mapNotNull { it.bodyBatteryMax }
    if (nights.isEmpty() && pulses.isEmpty()) return
    val zone = ZoneId.systemDefault()

    item { SectionTitle(stringResource(R.string.health_section)) }
    item {
        // Пульс покоя выше, чем в прошлом периоде, — хуже, поэтому рост показан красным.
        val before = previous.mapNotNull { it.restingHr?.takeIf { it > 0 } }
        val pulseDelta = if (pulses.isEmpty() || before.isEmpty()) {
            null
        } else {
            pulses.average().roundToInt() - before.average().roundToInt()
        }
        StatRow(
            Stat(
                stringResource(R.string.health_avg_sleep),
                if (nights.isEmpty()) "—" else formatHoursMinutes(nights.map { it.sleepSec!! }.average().roundToInt()),
            ),
            Stat(
                stringResource(R.string.health_rhr),
                if (pulses.isEmpty()) "—" else pulses.average().roundToInt().toString(),
                Icons.Filled.Favorite,
                pulseDelta?.takeIf { it != 0 }?.let { StatDelta((if (it > 0) "+" else "−") + abs(it), up = it < 0) },
            ),
            Stat(
                stringResource(if (stresses.isNotEmpty()) R.string.health_stress else R.string.health_body_battery),
                when {
                    stresses.isNotEmpty() -> stresses.average().roundToInt().toString()
                    batteries.isNotEmpty() -> batteries.average().roundToInt().toString()
                    else -> "—"
                },
            ),
        )
    }
    if (nights.size >= 2) {
        item {
            SectionCard {
                Text(stringResource(R.string.health_sleep_chart), style = MaterialTheme.typography.titleSmall)
                LineChart(
                    points = nights.map { ChartPoint(dayMillis(it.date, zone) ?: 0L, it.sleepSec!!.toDouble() / 3600.0) },
                    formatY = { formatNumber(it, 1) },
                )
            }
        }
    }
    if (pulses.size >= 2) {
        item {
            SectionCard {
                Text(stringResource(R.string.health_rhr_chart), style = MaterialTheme.typography.titleSmall)
                LineChart(
                    points = current.mapNotNull { day ->
                        day.restingHr?.takeIf { it > 0 }?.let { ChartPoint(dayMillis(day.date, zone) ?: 0L, it.toDouble()) }
                    },
                    formatY = { it.roundToInt().toString() },
                )
            }
        }
    }
}

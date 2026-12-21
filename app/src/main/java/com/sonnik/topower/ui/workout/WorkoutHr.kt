package com.sonnik.topower.ui.workout

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.sonnik.topower.R
import com.sonnik.topower.data.HR_ZONE_COUNT
import com.sonnik.topower.data.WorkoutEntity
import com.sonnik.topower.data.WorkoutExerciseFull
import com.sonnik.topower.domain.HrSeries
import com.sonnik.topower.domain.hrRecovery
import com.sonnik.topower.domain.intensityPercent
import com.sonnik.topower.domain.medianOf
import com.sonnik.topower.domain.suggestedRecoveryHours
import com.sonnik.topower.ui.common.AppIcons
import com.sonnik.topower.ui.common.BarChart
import com.sonnik.topower.ui.common.ChartPoint
import com.sonnik.topower.ui.common.LineChart
import com.sonnik.topower.ui.common.SectionCard
import com.sonnik.topower.ui.common.Stat
import com.sonnik.topower.ui.common.StatRow
import com.sonnik.topower.ui.common.formatClock
import com.sonnik.topower.ui.common.formatClockSeconds
import com.sonnik.topower.ui.common.CardHeading
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Столько точек у графика пульса: минута записи на точку у часовой тренировки. */
private const val CHART_POINTS = 60.0

/**
 * Пульс тренировки по секундам: график, доля от максимума, время в зонах и снижение пульса
 * после подходов. Если тренировка по пульсу тяжёлая, а у [unrated] упражнений не задан срок
 * восстановления, подсказывает продлить его — кнопкой [onApplyRecovery].
 */
@Composable
fun WorkoutHrBlock(
    workout: WorkoutEntity,
    curve: HrSeries,
    /** Моменты сохранения рабочих подходов. */
    setTimes: List<Long>,
    maxHr: Int?,
    unrated: List<WorkoutExerciseFull>,
    onApplyRecovery: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    SectionCard(modifier) {
        CardHeading(stringResource(R.string.hr_chart_title))
        val points = remember(curve) {
            val perPoint = ceil(curve.durationMs / 1000.0 / CHART_POINTS).toInt().coerceAtLeast(1)
            curve.chartPoints(perPoint).map { ChartPoint(it.first, it.second.toDouble()) }
        }
        LineChart(
            points = points,
            formatY = { stringResource(R.string.hr_bpm_value, it.roundToInt()) },
            formatX = ::formatClockSeconds,
            formatStart = ::formatClock,
            dots = false,
        )

        // Средний пульс берётся из сводки тренировки; кривой — если сводки нет.
        val intensity = intensityPercent(workout.avgHeartRate ?: curve.average(), maxHr)
        val recovery = medianOf(hrRecovery(curve, setTimes).map { it.drop })
        if (intensity != null || recovery != null) {
            StatRow(
                *listOfNotNull(
                    intensity?.let { Stat(stringResource(R.string.hr_intensity), stringResource(R.string.hr_percent_value, it), Icons.Filled.Favorite) },
                    recovery?.let { Stat(stringResource(R.string.hr_recovery), stringResource(R.string.hr_drop_value, it), AppIcons.Clock) },
                ).toTypedArray(),
            )
        }
        if (maxHr != null && maxHr > 0) {
            Text(stringResource(R.string.hr_zones), style = MaterialTheme.typography.labelLarge)
            BarChart(
                values = curve.zoneSeconds(maxHr).map { it / 60 },
                barLabels = (1..HR_ZONE_COUNT).map { stringResource(R.string.hr_zone_short, it) },
            )
        }

        val suggested = intensity?.let { it to suggestedRecoveryHours(it) }
        val hours = suggested?.second
        if (hours != null && unrated.isNotEmpty()) {
            Text(
                stringResource(R.string.hr_recovery_hint, suggested.first),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = { onApplyRecovery(hours) }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.hr_recovery_apply, hours))
            }
        }
    }
}

package com.sonnik.topower.ui.stats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonnik.topower.R
import com.sonnik.topower.data.GoalEntity
import com.sonnik.topower.domain.Metric
import com.sonnik.topower.domain.StatsPeriod
import com.sonnik.topower.domain.computeExerciseStats
import com.sonnik.topower.domain.formatNumber
import com.sonnik.topower.ui.LocalRepository
import com.sonnik.topower.ui.common.AppIcons
import com.sonnik.topower.ui.common.CardGap
import com.sonnik.topower.ui.common.CardHeading
import com.sonnik.topower.ui.common.ChartPoint
import com.sonnik.topower.ui.common.ChoiceStrip
import com.sonnik.topower.ui.common.DetailRow
import com.sonnik.topower.ui.common.EmptyState
import com.sonnik.topower.ui.common.LineChart
import com.sonnik.topower.ui.common.ScreenScaffold
import com.sonnik.topower.ui.common.SectionCard
import com.sonnik.topower.ui.common.Stat
import com.sonnik.topower.ui.common.StatRow
import com.sonnik.topower.ui.common.formatDate
import java.time.LocalDate
import java.time.ZoneId

@Composable
fun ExerciseStatsScreen(exerciseId: String, onBack: () -> Unit, initialPeriod: StatsPeriod = StatsPeriod.ALL) {
    val repo = LocalRepository.current
    val exercise by remember(exerciseId) { repo.dao.observeExercise(exerciseId) }
        .collectAsStateWithLifecycle(initialValue = null)
    val sets by remember(exerciseId) { repo.dao.observeSetsForExercise(exerciseId) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    var selectedMetric by rememberSaveable { mutableStateOf<Metric?>(null) }
    var period by rememberSaveable(exerciseId) { mutableStateOf(initialPeriod) }

    ScreenScaffold(title = exercise?.name ?: stringResource(R.string.statistics), onBack = onBack) { padding ->
        val ex = exercise ?: return@ScreenScaffold
        if (sets.isEmpty()) {
            EmptyState(stringResource(R.string.no_stats), Modifier.padding(padding))
            return@ScreenScaffold
        }
        val zone = ZoneId.systemDefault()
        val start = period.start(LocalDate.now(zone), zone) ?: Long.MIN_VALUE
        val stats = remember(sets, ex, start) {
            computeExerciseStats(sets.filter { it.workoutDate >= start }.map { it.toRecord() }, ex.config())
        }
        if (stats == null) {
            Column(Modifier.padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(CardGap)) {
                PeriodChips(period, onSelect = { period = it })
                Text(stringResource(R.string.no_data_in_period), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@ScreenScaffold
        }
        val summary = stats.metrics.firstOrNull { it.metric == selectedMetric } ?: stats.metrics.firstOrNull()

        LazyColumn(
            Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(CardGap),
        ) {
            item { PeriodChips(period, onSelect = { period = it }) }
            item {
                SectionCard {
                    CardHeading(stringResource(R.string.period, formatDate(stats.firstDate), formatDate(stats.lastDate)),
                        icon = AppIcons.Dumbbell)
                    StatRow(
                        Stat(stringResource(R.string.stat_workouts), stats.workoutCount.toString()),
                        Stat(stringResource(R.string.stat_sets), stats.setCount.toString()),
                    )
                }
            }

            if (summary != null) {
                item {
                    SectionCard {
                        CardHeading(stringResource(R.string.progress_title))
                        ChoiceStrip(
                            labels = stats.metrics.map { metricLabel(it.metric) },
                            selected = stats.metrics.indexOf(summary),
                            onSelect = { selectedMetric = stats.metrics[it].metric },
                        )
                        StatRow(
                            Stat(stringResource(R.string.stat_start), formatMetric(summary.metric, summary.first.value)),
                            Stat(stringResource(R.string.stat_max), formatMetric(summary.metric, summary.best.value)),
                            Stat(stringResource(R.string.stat_last), formatMetric(summary.metric, summary.last.value)),
                        )
                        if (summary.metric == Metric.E1RM) {
                            Text(stringResource(R.string.metric_e1rm_hint), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        val gain = formatMetric(summary.metric, summary.gain)
                        val percent = summary.gainPercent?.let { " (+${formatNumber(it, 1)}%)" }.orEmpty()
                        DetailRow(stringResource(R.string.stat_gain), "+" + gain + percent)
                        DetailRow(stringResource(R.string.stat_best_date), formatDate(summary.best.date))
                        LineChart(
                            points = summary.series.map { ChartPoint(it.date, it.value) },
                            formatY = { formatMetric(summary.metric, it) },
                        )
                        GoalControl(
                            key = GoalEntity.exerciseKey(exerciseId, summary.metric),
                            title = if (summary.metric == Metric.TIME) stringResource(R.string.goal_seconds)
                                else metricLabel(summary.metric),
                            current = summary.last.value, exerciseId = exerciseId,
                            integer = summary.metric == Metric.REPS || summary.metric == Metric.TIME,
                            format = { formatMetric(summary.metric, it) },
                        )
                    }
                }
            }

            stats.bestSet?.let { best ->
                item {
                    SectionCard {
                        CardHeading(stringResource(R.string.best_set))
                        Text(formatRecord(best, ex), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            formatDate(best.date),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item {
                SectionCard {
                    CardHeading(stringResource(R.string.first_workout))
                    Text(
                        formatDate(stats.firstDate),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    stats.firstSessionSets.forEachIndexed { i, record ->
                        Text("${i + 1}. " + formatRecord(record, ex))
                    }
                }
            }

            if (stats.metrics.any { it.metric == Metric.E1RM }) {
                item {
                    Text(
                        stringResource(R.string.e1rm_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

package com.sonnik.topower.ui.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonnik.topower.R
import com.sonnik.topower.data.exerciseKey
import com.sonnik.topower.ui.exercises.matchesName
import com.sonnik.topower.data.BodyWeightPoint
import com.sonnik.topower.data.ExerciseEntity
import com.sonnik.topower.data.GoalEntity
import com.sonnik.topower.data.WorkoutEntity
import com.sonnik.topower.domain.BucketUnit
import com.sonnik.topower.domain.CountBucket
import com.sonnik.topower.domain.OverallStats
import com.sonnik.topower.domain.StatsPeriod
import com.sonnik.topower.domain.WeekLoad
import com.sonnik.topower.domain.activityBuckets
import com.sonnik.topower.domain.computeOverallStats
import com.sonnik.topower.domain.formatBig
import com.sonnik.topower.domain.formatDuration
import com.sonnik.topower.domain.formatNumber
import com.sonnik.topower.domain.loadIncrease
import com.sonnik.topower.domain.weeklyLoad
import com.sonnik.topower.ui.LocalRepository
import com.sonnik.topower.ui.common.*
import com.sonnik.topower.ui.health.healthDaysFrom
import com.sonnik.topower.ui.health.healthStats
import com.sonnik.topower.ui.share.ShareResultsButton
import com.sonnik.topower.ui.workout.formatHoursMinutes
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun StatsScreen(openExercise: (String, StatsPeriod) -> Unit) {
    val repo = LocalRepository.current
    val dates by remember { repo.dao.observeWorkoutDates() }.collectAsStateWithLifecycle(initialValue = null)
    val sets by remember { repo.dao.observeCompletedSets() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val bodyWeights by remember { repo.dao.observeBodyWeights() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val workouts by remember { repo.dao.observeCompletedWorkouts() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val exercises by remember { repo.dao.observeExercises(includeArchived = true) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val healthDays by remember { repo.dao.observeHealthDays() }.collectAsStateWithLifecycle(initialValue = emptyList())
    var period by rememberSaveable { mutableStateOf(StatsPeriod.ALL) }

    var section by rememberSaveable { mutableStateOf(StatsSection.OVERVIEW) }
    var query by rememberSaveable { mutableStateOf("") }
    val sections = rememberSaveableStateHolder()

    ScreenScaffold(
        title = stringResource(R.string.nav_stats),
        showSettings = true,
        actions = { ShareResultsButton(dates.orEmpty(), sets, workouts, exercises) },
    ) { padding ->
        val workoutDates = dates ?: return@ScreenScaffold
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        // Всё считаем только за выбранный период; конечные периоды ещё и сравниваются с предыдущим таким же.
        val start = period.start(today, zone) ?: Long.MIN_VALUE
        val periodDates = remember(workoutDates, start) { workoutDates.filter { it >= start } }
        val periodSets = remember(sets, start) { sets.filter { it.workoutDate >= start } }
        val periodWorkouts = remember(workouts, start) { workouts.filter { it.startedAt >= start } }
        val periodWeights = remember(bodyWeights, start) { bodyWeights.filter { it.startedAt >= start } }
        val inPeriod = remember(periodDates, periodSets, today, zone) {
            computeOverallStats(periodDates, periodSets.map { it.toRecord() }, today, zone)
        }
        // Прошлый период того же размера: неделя — предыдущие 7 дней, год — предыдущий год.
        val prevStart = period.days?.let { today.minusDays(2 * it - 1).atStartOfDay(zone).toInstant().toEpochMilli() }
        val prevStats = remember(workoutDates, sets, prevStart, start, today, zone) {
            if (prevStart == null) null
            else computeOverallStats(
                workoutDates.filter { it in prevStart until start },
                sets.filter { it.workoutDate in prevStart until start }.map { it.toRecord() },
                today, zone,
            )
        }
        // Калории за прошлый период — из карточек тренировок (часы), для дельты плитки ккал.
        val prevWorkoutCalories = prevStart?.let { ps ->
            val c = workouts.filter { it.startedAt in ps until start }.mapNotNull { it.calories }
            if (c.isEmpty()) null else c.sum().toDouble()
        }
        // Темп: тренировок в неделю. Для «всего времени» — от первой тренировки.
        val weeks = period.days?.let { it / 7.0 } ?: run {
            val firstDay = workoutDates.minOrNull()?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() } ?: today
            maxOf(1.0, (today.toEpochDay() - firstDay.toEpochDay() + 1) / 7.0)
        }
        val (bucketUnit, buckets) = remember(workoutDates, period, today, zone) { activityBuckets(workoutDates, period, today, zone) }
        // Нагрузка по пульсу за последние 12 недель: тренировки с зонами и активности часов,
        // которые приносит синхронизация с Garmin.
        val watchActivities by remember { repo.dao.observeWatchActivities() }.collectAsStateWithLifecycle(initialValue = emptyList())
        val hrWeeks = remember(workouts, watchActivities, today, zone) { weeklyLoad(workouts, watchActivities, today, zone) }
        val workoutsPerExercise = remember(periodSets) {
            periodSets.filter { !it.set.isWarmup }.groupBy { it.exerciseId }.mapValues { (_, v) -> v.map { it.workoutId }.distinct().size }
        }
        // Чаще выполняемые — выше; при равенстве — по алфавиту.
        val exercisesWithData = remember(exercises, workoutsPerExercise) {
            exercises.filter { it.id in workoutsPerExercise }
                .sortedWith(compareByDescending<ExerciseEntity> { workoutsPerExercise[it.id] }.thenBy { it.name.lowercase() })
        }
        val days = remember(healthDays, start, zone) { healthDaysFrom(healthDays, start, Long.MAX_VALUE, zone) }
        val hasLoad = hrWeeks.any { it.points > 0 }
        val hasHealth = healthDays.isNotEmpty() || hasLoad || workouts.any { it.hasWatchSummary() }
        if (workoutDates.isEmpty() && !hasHealth) {
            EmptyState(stringResource(R.string.no_stats), Modifier.padding(padding))
            return@ScreenScaffold
        }
        val visible = StatsSection.entries.filter { it != StatsSection.HEALTH || hasHealth }
        val page = when {
            workoutDates.isEmpty() -> StatsSection.HEALTH
            section in visible -> section
            else -> StatsSection.OVERVIEW
        }
        val dayFormat = remember { DateTimeFormatter.ofPattern("dd.MM") }
        val monthFormat = remember { DateTimeFormatter.ofPattern("LLL yyyy", Locale.getDefault()) }

        Column(Modifier.fillMaxSize().padding(padding)) {
            if (workoutDates.isNotEmpty()) StatsTabs(visible, page) { section = it }
            // Каждая вкладка сохраняет своё положение при переходе к упражнению и обратно.
            sections.SaveableStateProvider(page.name) {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(CardGap),
                ) {
                    item("period") { PeriodChips(period, onSelect = { period = it }) }
                    when (page) {
                        StatsSection.OVERVIEW -> {
                            if (periodDates.isEmpty()) {
                                item { SectionCard { Text(stringResource(R.string.no_data_in_period)) } }
                            } else {
                                item {
                                    TrainingSummary(inPeriod, prevStats, weeks, period.start(today, zone) ?: workoutDates.min(),
                                        today.atStartOfDay(zone).toInstant().toEpochMilli())
                                }
                                item {
                                    ActivityChart(bucketUnit, buckets, if (bucketUnit == BucketUnit.MONTH) monthFormat else dayFormat)
                                }
                            }
                            if (periodWeights.isNotEmpty()) item { BodyWeightTrend(periodWeights) }
                        }
                        StatsSection.EXERCISES -> exerciseLinks(
                            exercisesWithData, workoutsPerExercise, query,
                            onQuery = { query = it },
                            onOpen = { openExercise(it, period) },
                        )
                        StatsSection.HEALTH -> {
                            val hasWatch = periodWorkouts.any { it.hasWatchSummary() }
                            val hasDaily = healthStats(days, prevStart?.let { healthDaysFrom(healthDays, it, start, zone) }.orEmpty())
                            if (hasWatch) item { WatchSummary(periodWorkouts, prevWorkoutCalories) }
                            if (!hasWatch && !hasDaily && !hasLoad) item { SectionCard { Text(stringResource(R.string.stats_no_health)) } }
                            // Предупреждение сравнивает две полные недели независимо от фильтра.
                            if (hasLoad) item { PulseLoad(hrWeeks, dayFormat) }
                        }
                    }
                }
            }
        }
    }
}

private enum class StatsSection(val title: Int) {
    OVERVIEW(R.string.stats_tab_overview), EXERCISES(R.string.by_exercise), HEALTH(R.string.stats_tab_health)
}

@Composable
private fun StatsTabs(visible: List<StatsSection>, selected: StatsSection, select: (StatsSection) -> Unit) {
    val colors = MaterialTheme.colorScheme
    // Вкладки остаются поверх графиков, в том числе при программной отрисовке.
    Row(
        Modifier.fillMaxWidth().zIndex(1f).background(colors.background)
            .padding(horizontal = 16.dp).selectableGroup().height(IntrinsicSize.Min),
    ) {
        visible.forEach { tab ->
            val active = tab == selected
            Box(Modifier.weight(if (tab == StatsSection.EXERCISES) 1.5f else 1f)
                .fillMaxHeight().selectable(active, role = Role.Tab) { select(tab) }
                .heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(tab.title), style = MaterialTheme.typography.titleSmall,
                    textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 10.dp),
                    color = if (active) colors.primary else colors.onSurfaceVariant)
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(if (active) 3.dp else 1.dp)
                    .background(if (active) colors.primary else colors.outlineVariant))
            }
        }
    }
}

private fun WorkoutEntity.hasWatchSummary() = calories != null || watchDurationSec != null || maxHeartRate != null

private fun LazyListScope.exerciseLinks(
    exercises: List<ExerciseEntity>,
    counts: Map<String, Int>,
    query: String,
    onQuery: (String) -> Unit,
    onOpen: (String) -> Unit,
) {
    if (exercises.isEmpty()) {
        item { SectionCard { Text(stringResource(R.string.stats_no_sets)) } }
        return
    }
    item("search") {
        OutlinedTextField(
            value = query, onValueChange = onQuery, singleLine = true,
            modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
            placeholder = { Text(stringResource(R.string.stats_search)) },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = if (query.isEmpty()) null else {
                {
                    IconButton(onClick = { onQuery("") }) {
                        Icon(Icons.Filled.Clear, stringResource(R.string.exercise_filter_reset))
                    }
                }
            },
        )
    }
    val term = exerciseKey(query)
    val matches = exercises.filter { it.matchesName(term) }
    if (matches.isEmpty()) item { Text(stringResource(R.string.exercise_filter_nothing)) }
    items(matches, key = { "exercise-${it.id}" }) { exercise ->
        SectionCard(Modifier.clickable { onOpen(exercise.id) }) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(exercise.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(R.string.stat_workouts) + ": " + counts.getValue(exercise.id),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun ActivityChart(unit: BucketUnit, buckets: List<CountBucket>, date: DateTimeFormatter) {
    SectionCard {
        val title = when (unit) {
            BucketUnit.DAY -> R.string.workouts_per_day
            BucketUnit.WEEK -> R.string.workouts_per_week
            BucketUnit.MONTH -> R.string.workouts_per_month
        }
        CardHeading(stringResource(title))
        BarChart(values = buckets.map { it.count }, barLabels = buckets.map { it.start.format(date) })
    }
}

@Composable
private fun BodyWeightTrend(weights: List<BodyWeightPoint>) {
    SectionCard {
        val title = stringResource(R.string.body_weight_chart)
        CardHeading(title)
        LineChart(points = weights.map { ChartPoint(it.startedAt, it.bodyWeight) }, formatY = { kg(it) })
        GoalControl(key = GoalEntity.BODY, title = title, current = weights.last().bodyWeight, format = { kg(it) })
    }
}

private fun countDelta(current: Int, previous: Int?): StatDelta? {
    val d = current - (previous ?: return null)
    if (d == 0) return null
    return StatDelta((if (d > 0) "+" else "−") + kotlin.math.abs(d), d > 0)
}

private fun percentDelta(current: Double, previous: Double?): StatDelta? {
    if (previous == null || previous <= 0.0) return null
    val p = (current - previous) / previous * 100.0
    if (kotlin.math.abs(p) < 0.5) return null
    return StatDelta((if (p > 0) "+" else "−") + formatNumber(kotlin.math.abs(p), 0) + " %", p > 0)
}

@Composable
private fun TrainingSummary(stats: OverallStats, previous: OverallStats?, weeks: Double, from: Long, until: Long) {
    SectionCard {
        CardHeading(stringResource(R.string.stats_overview), icon = AppIcons.Dumbbell)
        val metrics = listOf(
            Stat(stringResource(R.string.stat_total_workouts), stats.totalWorkouts.toString(),
                delta = countDelta(stats.totalWorkouts, previous?.totalWorkouts)),
            Stat(stringResource(R.string.stat_total_sets), formatBig(stats.totalSets.toDouble()),
                delta = countDelta(stats.totalSets, previous?.totalSets)),
            Stat(stringResource(R.string.stat_tonnage), formatBig(stats.totalTonnage),
                delta = percentDelta(stats.totalTonnage, previous?.totalTonnage)),
        )
        StatRow(*metrics.toTypedArray())
        if (metrics.any { it.delta != null }) ComparisonHint()
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        DetailRow(stringResource(R.string.period, formatDate(from), formatDate(until)),
            formatNumber(stats.totalWorkouts / weeks, 1) + " " + stringResource(R.string.stat_avg_per_week).lowercase(), Icons.Filled.DateRange)
        if (stats.totalDurationSec > 0) DetailRow(stringResource(R.string.stat_duration), formatDuration(stats.totalDurationSec.toInt()), AppIcons.Clock)
        if (stats.totalDistanceKm > 0) DetailRow(stringResource(R.string.stat_distance), formatNumber(stats.totalDistanceKm), Icons.Filled.Place)
    }
}

@Composable
internal fun ComparisonHint() {
    Text(stringResource(R.string.stats_compare), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun WatchSummary(workouts: List<WorkoutEntity>, previousCalories: Double?) {
    val calories = workouts.mapNotNull { it.calories }
    val durations = workouts.mapNotNull { it.watchDurationSec }
    val peaks = workouts.mapNotNull { it.maxHeartRate }
    val change = if (calories.isEmpty()) null else percentDelta(calories.sum().toDouble(), previousCalories)
    SectionCard {
        CardHeading(stringResource(R.string.stat_watch_data), icon = Icons.Filled.Favorite)
        val metrics = buildList {
            if (calories.isNotEmpty()) add(Stat(stringResource(R.string.stat_calories), formatBig(calories.sum().toDouble()), AppIcons.Flame, change))
            if (durations.isNotEmpty()) add(Stat(stringResource(R.string.stat_avg_duration), formatHoursMinutes(durations.average().toInt()), AppIcons.Clock))
            if (peaks.isNotEmpty()) add(Stat(stringResource(R.string.stat_avg_max_hr), peaks.average().toInt().toString(), Icons.Filled.Favorite))
        }
        StatRow(*metrics.toTypedArray())
        if (change != null) ComparisonHint()
    }
}

@Composable
private fun PulseLoad(weeks: List<WeekLoad>, date: DateTimeFormatter) {
    SectionCard {
        CardHeading(stringResource(R.string.stat_hr_load))
        Text(stringResource(R.string.stats_twelve_weeks), style = MaterialTheme.typography.bodyMedium)
        BarChart(values = weeks.map { it.points }, barLabels = weeks.map { it.weekStart.format(date) })
        loadIncrease(weeks)?.let { percent ->
            Text(stringResource(R.string.stat_hr_load_warning, percent), color = MaterialTheme.colorScheme.error)
        }
        Text(stringResource(R.string.hr_load_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

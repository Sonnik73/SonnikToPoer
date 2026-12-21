package com.sonnik.topower.ui.history

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import com.sonnik.topower.ui.common.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.runtime.saveable.rememberSaveable
import com.sonnik.topower.domain.trainingMonth
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonnik.topower.R
import com.sonnik.topower.data.WorkoutSummary
import com.sonnik.topower.domain.formatNumber
import com.sonnik.topower.ui.LocalRepository
import com.sonnik.topower.ui.common.AppIcons
import com.sonnik.topower.ui.common.EmptyState
import com.sonnik.topower.ui.common.ScreenScaffold
import com.sonnik.topower.ui.common.formatDayDateTime
import com.sonnik.topower.ui.workout.watchSummary
import java.text.SimpleDateFormat
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
fun HistoryScreen(openWorkout: (String) -> Unit) {
    val repo = LocalRepository.current
    val scope = rememberCoroutineScope()
    val workouts by remember { repo.dao.observeWorkoutSummaries() }.collectAsStateWithLifecycle(initialValue = null)
    // Повторное нажатие, пока тренировка создаётся, ничего не делает.
    var repeating by remember { mutableStateOf(false) }
    val repeat: (WorkoutSummary) -> Unit = { summary ->
        if (!repeating && summary.workout.finishedAt != null) {
            repeating = true
            scope.launch {
                try { openWorkout(repo.repeatWorkout(summary.workout.id)) } finally { repeating = false }
            }
        }
    }

    val historyScroll = rememberLazyListState()
    val calendarScroll = rememberLazyListState()
    var calendar by rememberSaveable { mutableStateOf(false) }
    var month by rememberSaveable { mutableStateOf(YearMonth.now()) }
    var selected by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    ScreenScaffold(
        title = stringResource(R.string.nav_history), showSettings = true,
        actions = {
            IconButton(onClick = { calendar = !calendar; selected = null }) {
                if (calendar) Icon(Icons.AutoMirrored.Filled.List, stringResource(R.string.calendar_list))
                else Icon(Icons.Filled.DateRange, stringResource(R.string.calendar_toggle))
            }
        },
    ) { padding ->
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val completed = if (calendar) {
            val rows by remember { repo.dao.observeCompletedWorkouts() }.collectAsStateWithLifecycle(null)
            rows ?: return@ScreenScaffold
        } else emptyList()
        val data = remember(completed, month, today, zone) { trainingMonth(completed.map { it.startedAt }, month, today, zone) }
        val list = remember(calendar, workouts, completed, data, selected, zone) {
            if (!calendar) workouts else {
                val ids = completed.mapTo(HashSet()) { it.id }
                workouts?.filter { summary ->
                    val day = Instant.ofEpochMilli(summary.workout.startedAt).atZone(zone).toLocalDate()
                    summary.workout.id in ids && day in data.days && (selected == null || selected == day)
                }
            }
        }
        when {
            list == null -> Unit
            list.isEmpty() && !calendar -> EmptyState(stringResource(R.string.history_empty), Modifier.padding(padding))
            else -> LazyColumn(
                Modifier
                    .fillMaxSize()
                    .padding(padding),
                state = if (calendar) calendarScroll else historyScroll,
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (calendar) {
                    item(key = "calendar") {
                        TrainingCalendar(
                            data, selected, change = { month = it; selected = null }, select = { selected = it },
                        )
                    }
                    if (list.isEmpty()) item { Text(stringResource(R.string.no_data_in_period)) }
                }
                // Заголовки месяцев между карточками: месяц меняется — шапка «Ноябрь 2025».
                val monthFormat = SimpleDateFormat("LLLL yyyy", Locale.getDefault())
                var lastMonth: String? = null
                list.forEach { summary ->
                    val month = monthFormat.format(summary.workout.startedAt).replaceFirstChar { it.uppercase() }
                    if (!calendar && month != lastMonth) {
                        lastMonth = month
                        item(key = "month-$month") {
                            Text(
                                month,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                    }
                    item(key = summary.workout.id) {
                        WorkoutCard(summary, onOpen = { openWorkout(summary.workout.id) }, onRepeat = { repeat(summary) })
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkoutCard(summary: WorkoutSummary, onOpen: () -> Unit, onRepeat: () -> Unit) {
    val w = summary.workout
    Card(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    formatDayDateTime(w.startedAt),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (w.finishedAt == null) {
                    Text(stringResource(R.string.in_progress), color = MaterialTheme.colorScheme.primary)
                } else {
                    // Компактнее стандартной кнопки-иконки 48dp: та перетягивала внимание с даты.
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onRepeat),
                    ) {
                        Icon(
                            AppIcons.Repeat,
                            contentDescription = stringResource(R.string.repeat_workout),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            val details = listOfNotNull(
                w.bodyWeight?.let { stringResource(R.string.body_weight_short, formatNumber(it)) },
                stringResource(R.string.exercises_and_sets, summary.exerciseCount, summary.setCount),
            ).joinToString(" · ")
            Text(details, style = MaterialTheme.typography.bodyMedium)
            watchSummary(w)?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            summary.exerciseNames?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (w.note.isNotBlank()) {
                Text(w.note, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

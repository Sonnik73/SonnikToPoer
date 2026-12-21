@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.sonnik.topower.ui.workout

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sonnik.topower.R
import com.sonnik.topower.data.ActiveWorkout
import com.sonnik.topower.data.STARTER_EXERCISES
import com.sonnik.topower.data.TemplateSummary
import com.sonnik.topower.domain.weekStart
import com.sonnik.topower.domain.weekStreak
import com.sonnik.topower.ui.common.SectionCard
import com.sonnik.topower.ui.common.formatDateTime
import com.sonnik.topower.ui.common.CardHeading
import com.sonnik.topower.ui.muscles.rememberNow
import com.sonnik.topower.ui.theme.isAppInDarkTheme
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

@Composable
internal fun WorkoutHeader(
    dates: List<Long>,
    current: ActiveWorkout?,
    onStart: () -> Unit,
    onContinue: () -> Unit,
    onDiscard: () -> Unit,
    onPlan: () -> Unit,
    onRestore: () -> Unit,
) {
    val first = current == null && dates.isEmpty()
    val now = rememberNow()
    val zone = ZoneId.systemDefault()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val days = dates.map { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
    val thisWeek = days.count { weekStart(it) == weekStart(today) }
    val count = pluralStringResource(R.plurals.home_week_workouts, thisWeek, thisWeek)
    val dark = isAppInDarkTheme
    val scheme = MaterialTheme.colorScheme
    val base = if (dark) scheme.primaryContainer else scheme.primary
    val content = if (dark) scheme.onPrimaryContainer else scheme.onPrimary
    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)
            .background(Brush.linearGradient(listOf(base, lerp(base, Color.Black, 0.3f))))
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (!first) {
            val label = if (current != null) R.string.active_workouts else R.string.home_week_title
            Text(stringResource(label), style = MaterialTheme.typography.labelLarge, color = content.copy(alpha = 0.85f))
        }
        val title = when {
            current != null -> current.exerciseName ?: stringResource(R.string.new_session)
            first -> stringResource(R.string.first_workout_title)
            else -> count
        }
        Text(
            title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
            color = content, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        val detail = when {
            current != null -> sessionDetails(current)
            first -> stringResource(R.string.first_workout_hint)
            else -> {
                val streak = weekStreak(dates, today, zone)
                val ago = ChronoUnit.DAYS.between(days.max(), today).coerceAtLeast(0)
                listOfNotNull(
                    if (streak >= 2) stringResource(R.string.home_streak, streak) else null,
                    when (ago) {
                        0L -> stringResource(R.string.home_last_today)
                        1L -> stringResource(R.string.home_last_yesterday)
                        else -> stringResource(R.string.home_last_days, ago)
                    },
                ).joinToString(" · ")
            }
        }
        Text(detail, style = MaterialTheme.typography.bodyMedium, color = content.copy(alpha = 0.9f))
        Button(
            onClick = if (current == null) onStart else onContinue,
            colors = ButtonDefaults.buttonColors(containerColor = content, contentColor = base),
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        ) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(if (current != null) R.string.continue_workout else R.string.start_workout_title))
        }
        if (first) {
            FilledTonalButton(onClick = onPlan, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.starter_plan))
            }
            TextButton(onClick = onRestore, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.drive_restore), color = content)
            }
        }
        if (current != null) {
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = if (current.canDiscard) Arrangement.SpaceBetween else Arrangement.Center,
            ) {
                TextButton(onClick = onStart) { Text(stringResource(R.string.start_another), color = content) }
                if (current.canDiscard) {
                    TextButton(onClick = onDiscard) { Text(stringResource(R.string.discard_draft), color = content) }
                }
            }
        }
    }
    if (current != null && dates.isNotEmpty()) {
        Text(
            stringResource(R.string.home_week_title) + " · " + count,
            style = MaterialTheme.typography.labelLarge,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, top = 8.dp),
        )
    }
}

@Composable
private fun sessionDetails(session: ActiveWorkout): String =
    formatDateTime(session.startedAt) + " · " + stringResource(R.string.sets_count, session.setCount)

@Composable
internal fun OtherWorkout(workout: ActiveWorkout, onContinue: () -> Unit, onDiscard: () -> Unit) {
    SectionCard {
        CardHeading(workout.exerciseName ?: stringResource(R.string.new_session))
        Text(sessionDetails(workout), style = MaterialTheme.typography.bodyMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = onContinue) { Text(stringResource(R.string.continue_workout)) }
            if (workout.canDiscard) {
                TextButton(onClick = onDiscard) { Text(stringResource(R.string.discard_draft)) }
            }
        }
    }
}

/** До выбора плана ничего не записываем в дневник или справочник. */
@Composable
internal fun StarterDialog(
    templates: List<TemplateSummary>,
    russian: Boolean,
    onChoose: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (templates.isEmpty()) R.string.starter_name else R.string.templates_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (templates.isEmpty()) {
                    Text(stringResource(R.string.starter_hint))
                    STARTER_EXERCISES.forEachIndexed { index, exercise ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text((index + 1).toString(), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(12.dp))
                            Text(if (russian) exercise.nameRu else exercise.nameEn)
                        }
                    }
                } else {
                    templates.forEach { plan ->
                        TextButton(onClick = { onChoose(plan.template.id) }, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.fillMaxWidth()) {
                                Text(plan.template.name, style = MaterialTheme.typography.titleMedium)
                                plan.exerciseNames?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (templates.isEmpty()) {
                TextButton(onClick = { onChoose(null) }) { Text(stringResource(R.string.start)) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

package com.sonnik.topower.ui.history

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sonnik.topower.R
import com.sonnik.topower.data.GoalEntity
import com.sonnik.topower.domain.TrainingMonth
import com.sonnik.topower.ui.common.SectionCard
import com.sonnik.topower.ui.stats.GoalControl
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

@Composable
internal fun TrainingCalendar(
    data: TrainingMonth,
    highlighted: LocalDate?,
    change: (YearMonth) -> Unit,
    select: (LocalDate?) -> Unit,
) {
    val month = data.month
    val current = YearMonth.now()
    val locale = Locale.getDefault()
    val title = month.format(DateTimeFormatter.ofPattern("LLLL yyyy", locale)).replaceFirstChar { it.uppercase() }
    val prefix = month.atDay(1).dayOfWeek.value - 1
    val colors = MaterialTheme.colorScheme
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { change(month.minusMonths(1)) }) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.month_previous))
            }
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            IconButton(enabled = month < current, onClick = { change(month.plusMonths(1)) }) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.month_next))
            }
        }
        Row {
            DayOfWeek.entries.forEach { day ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(day.getDisplayName(TextStyle.SHORT, locale), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        val dateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale)
        for (week in 0 until (prefix + month.lengthOfMonth() + 6) / 7) {
            Row {
                repeat(7) { column ->
                    val n = week * 7 + column - prefix + 1
                    if (n !in 1..month.lengthOfMonth()) {
                        Spacer(Modifier.weight(1f))
                    } else {
                        val day = month.atDay(n)
                        val count = data.days[day] ?: 0
                        val chosen = day == highlighted
                        val description = stringResource(R.string.calendar_day, day.format(dateFormat), count)
                        val background = when {
                            chosen -> colors.primary
                            count > 1 -> colors.tertiaryContainer
                            count == 1 -> colors.primaryContainer
                            else -> colors.surface
                        }
                        val ink = when {
                            chosen -> colors.onPrimary
                            count > 1 -> colors.onTertiaryContainer
                            count == 1 -> colors.onPrimaryContainer
                            else -> colors.onSurfaceVariant
                        }
                        Box(
                            Modifier.weight(1f).heightIn(min = 44.dp).clip(CircleShape).background(background)
                                .semantics { contentDescription = description; selected = chosen }
                                .then(if (count > 0) Modifier.clickable { select(if (chosen) null else day) } else Modifier),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(n.toString(), color = ink, fontWeight = if (count > 0) FontWeight.Bold else FontWeight.Normal)
                                if (count > 0) Text("•".repeat(count.coerceAtMost(3)), color = ink, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
        Text(stringResource(R.string.month_total, data.count, data.days.size), style = MaterialTheme.typography.titleSmall)
        val prev = data.previousEnd.format(DateTimeFormatter.ofPattern("d MMMM", locale))
        val diff = if (data.change > 0) "+${data.change}" else data.change.toString()
        Text(stringResource(R.string.month_comparison, prev, data.previousCount, diff), style = MaterialTheme.typography.bodyMedium)
        if (month == current) GoalControl(
            key = GoalEntity.MONTH, title = stringResource(R.string.goal_month),
            current = data.count.toDouble(), integer = true, format = { it.toInt().toString() },
        )
        if (highlighted != null) {
            TextButton(onClick = { select(null) }) { Text(stringResource(R.string.month_show_all)) }
        } else if (month < current) {
            TextButton(onClick = { change(current) }) { Text(stringResource(R.string.month_today)) }
        }
    }
}

@file:OptIn(ExperimentalLayoutApi::class)

package com.sonnik.topower.ui.stats

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sonnik.topower.R
import com.sonnik.topower.domain.StatsPeriod

/** Выбор периода статистики: неделя, месяц, 90 дней, год или всё время. */
@Composable
fun PeriodChips(selected: StatsPeriod, onSelect: (StatsPeriod) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    FlowRow(
        modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        StatsPeriod.entries.forEach { period ->
            val active = period == selected
            Surface(
                selected = active,
                onClick = { onSelect(period) },
                shape = MaterialTheme.shapes.small,
                color = if (active) colors.primary else colors.surfaceContainerHigh,
                contentColor = if (active) colors.onPrimary else colors.onSurfaceVariant,
                modifier = Modifier.weight(1f).sizeIn(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                Box(Modifier.padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
                    Text(stringResource(periodLabel(period)), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

private fun periodLabel(period: StatsPeriod): Int = when (period) {
    StatsPeriod.WEEK -> R.string.period_week
    StatsPeriod.MONTH -> R.string.period_month
    StatsPeriod.NINETY -> R.string.period_ninety
    StatsPeriod.YEAR -> R.string.period_year
    StatsPeriod.ALL -> R.string.period_all
}

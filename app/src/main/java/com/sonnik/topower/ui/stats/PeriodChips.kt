package com.sonnik.topower.ui.stats

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.sonnik.topower.R
import com.sonnik.topower.domain.StatsPeriod
import com.sonnik.topower.ui.common.ChoiceStrip

@Composable
fun PeriodChips(selected: StatsPeriod, onSelect: (StatsPeriod) -> Unit, modifier: Modifier = Modifier) {
    ChoiceStrip(StatsPeriod.entries.map { stringResource(periodLabel(it)) }, selected.ordinal,
        { onSelect(StatsPeriod.entries[it]) }, modifier)
}

private fun periodLabel(period: StatsPeriod): Int = when (period) {
    StatsPeriod.WEEK -> R.string.period_week
    StatsPeriod.MONTH -> R.string.period_month
    StatsPeriod.NINETY -> R.string.period_ninety
    StatsPeriod.YEAR -> R.string.period_year
    StatsPeriod.ALL -> R.string.period_all
}

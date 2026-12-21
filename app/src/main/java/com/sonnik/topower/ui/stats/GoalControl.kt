package com.sonnik.topower.ui.stats

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonnik.topower.R
import com.sonnik.topower.data.GoalEntity
import com.sonnik.topower.domain.formatNumber
import com.sonnik.topower.domain.parseDecimal
import com.sonnik.topower.ui.LocalRepository
import com.sonnik.topower.ui.common.NumberField

@Composable
internal fun GoalControl(
    key: String,
    title: String,
    current: Double,
    exerciseId: String? = null,
    integer: Boolean = false,
    format: @Composable (Double) -> String,
) {
    val repo = LocalRepository.current
    val existing by remember(key) { repo.dao.observeGoal(key) }.collectAsStateWithLifecycle(null)
    var editing by rememberSaveable(key) { mutableStateOf(false) }
    val monthly = key == GoalEntity.MONTH
    val goal = existing?.takeIf { it.name == key }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (goal != null) {
            val label = if (goal.achieved(current)) R.string.goal_done else R.string.goal_progress
            Text(stringResource(label, title, format(current), format(goal.target)), style = MaterialTheme.typography.titleSmall)
            LinearProgressIndicator(progress = { goal.progress(current) }, modifier = Modifier.fillMaxWidth())
            if (!monthly) Text(stringResource(R.string.goal_baseline, format(goal.baseline)), style = MaterialTheme.typography.bodySmall)
        }
        TextButton(onClick = { editing = true }) {
            Text(stringResource(if (goal == null) R.string.goal_set else R.string.goal_edit, title))
        }
    }
    if (!editing) return
    var value by rememberSaveable(key) { mutableStateOf(goal?.let { formatNumber(it.target) }.orEmpty()) }
    val target = parseDecimal(value)
    val next = target?.let { GoalEntity(key, if (monthly) 0.0 else current, it, exerciseId) }?.takeIf { it.isValid() }
    Dialog(
        onDismissRequest = { editing = false },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(Modifier.fillMaxSize()) {
            Column(
                Modifier.safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(title, style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(R.string.goal_current, format(current)))
                NumberField(value, { value = it }, stringResource(R.string.goal_target), Modifier.fillMaxWidth(), decimal = !integer)
                Text(stringResource(when {
                    exerciseId != null -> R.string.goal_exercise_hint
                    monthly -> R.string.goal_month_hint
                    else -> R.string.goal_body_hint
                }), style = MaterialTheme.typography.bodyMedium)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { editing = false }) { Text(stringResource(R.string.cancel)) }
                    Button(
                        enabled = next != null && target != goal?.target,
                        onClick = {
                            if (next != null) {
                                repo.launch { dao.upsertGoal(next) }
                                editing = false
                            }
                        },
                    ) { Text(stringResource(R.string.save)) }
                }
                if (goal != null) TextButton(onClick = {
                    repo.launch { dao.deleteGoal(key) }
                    editing = false
                }) { Text(stringResource(R.string.goal_delete), color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

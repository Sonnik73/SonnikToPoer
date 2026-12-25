package com.sonnik.topower.ui.inventory

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.sonnik.topower.R
import com.sonnik.topower.data.EquipmentEntity
import com.sonnik.topower.data.EquipmentType
import com.sonnik.topower.data.GYM_ITEMS
import com.sonnik.topower.data.missingGymItems
import com.sonnik.topower.domain.formatNumber
import com.sonnik.topower.ui.LocalRepository
import com.sonnik.topower.ui.common.SectionTitle
import com.sonnik.topower.ui.exercises.CheckRow

@Composable
internal fun GymInventoryDialog(items: List<EquipmentEntity>, onDismiss: () -> Unit) {
    val repo = LocalRepository.current
    val missing = remember(items) { missingGymItems(items) }
    var skipped by rememberSaveable { mutableStateOf(listOf<Int>()) }
    val selected = missing.filter { GYM_ITEMS.indexOf(it) !in skipped }
    AlertDialog(
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.padding(16.dp).fillMaxWidth(),
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.my_gym)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(if (missing.isEmpty()) R.string.gym_ready else R.string.gym_choose))
                missing.groupBy {
                    when {
                        it.type.isHandle || it.type == EquipmentType.HIGH_PULLEY -> R.string.gym_pulley
                        it.type.hasNoLoad -> R.string.gym_supports
                        else -> R.string.gym_free_weights
                    }
                }.forEach { (title, group) ->
                    SectionTitle(stringResource(title), Modifier.padding(top = 12.dp))
                    group.forEach { item ->
                        val index = GYM_ITEMS.indexOf(item)
                        val plural = item.type == EquipmentType.PLATE || item.type == EquipmentType.DUMBBELL
                        val label = equipmentTypeLabel(item.type, plural)
                        val detail = when {
                            item.weight != null -> stringResource(R.string.fmt_kg, formatNumber(item.weight))
                            item.type.allowsManualWeight -> stringResource(R.string.manual_load)
                            else -> null
                        }
                        CheckRow(
                            checked = index !in skipped,
                            text = if (detail == null) label else "$label · $detail",
                            onChange = { skipped = if (it) skipped - index else skipped + index },
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (missing.isEmpty()) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
            } else {
                TextButton(
                    enabled = selected.isNotEmpty(),
                    onClick = {
                        repo.launch { addGymEquipment(selected) }
                        onDismiss()
                    },
                ) { Text(stringResource(R.string.add_selected, selected.size)) }
            }
        },
        dismissButton = {
            if (missing.isNotEmpty()) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}

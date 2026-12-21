package com.sonnik.topower.ui.muscles

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sonnik.topower.R
import com.sonnik.topower.domain.Muscle

/** Подробная карта использует тот же выбор мышцы, цвета и счётчики, что карточка тренировки. */
@Composable
internal fun MuscleMapDialog(
    volumeMode: Boolean,
    selected: Muscle?,
    colorOf: (Muscle) -> Color,
    onSelect: (Muscle?) -> Unit,
    dismiss: () -> Unit,
    details: @Composable (Muscle) -> Unit,
) {
    var back by rememberSaveable { mutableStateOf(selected in BACK_MUSCLES && selected !in FRONT_MUSCLES) }
    val female = LocalFemaleBody.current
    val zoom = remember(back) { BodyZoom() }
    val colors = MaterialTheme.colorScheme
    val controls: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(if (volumeMode) R.string.muscles_mode_volume else R.string.muscles_mode_recovery),
                style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f),
            )
            IconButton(onClick = dismiss) {
                Icon(Icons.Filled.Close, stringResource(R.string.close))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                Modifier.weight(1f).clip(CircleShape).background(colors.surfaceContainerHigh)
                    .padding(4.dp).selectableGroup(),
            ) {
                listOf(false, true).forEach { rear ->
                    val active = back == rear
                    Box(
                        Modifier.weight(1f).clip(CircleShape)
                            .background(if (active) colors.primary else Color.Transparent)
                            .selectable(selected = active, role = Role.Tab) {
                                back = rear
                                if (selected !in (if (rear) BACK_MUSCLES else FRONT_MUSCLES)) onSelect(null)
                            }
                            .heightIn(min = 44.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            stringResource(if (rear) R.string.muscles_back else R.string.muscles_front),
                            color = if (active) colors.onPrimary else colors.onSurfaceVariant,
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
            val enlarged = zoom.scale > 1f
            val label = stringResource(if (enlarged) R.string.map_reset else R.string.map_zoom)
            FilledTonalButton(
                onClick = { zoom.toggle(zoomFocus(back, female, selected)) },
                modifier = Modifier.semantics { contentDescription = label }.heightIn(min = 48.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
            ) { Text(if (enlarged) "1×" else "2×") }
        }
    }

    val figure: @Composable (Modifier) -> Unit = { modifier ->
        BodyFigure(
            back, colorOf, colors.surfaceVariant, colors.surface, modifier,
            selected = selected, selectedColor = colors.onSurface,
            onTap = { onSelect(if (selected == it) null else it) }, zoom = zoom,
        )
    }

    val info: @Composable () -> Unit = {
        Surface(color = colors.surfaceContainer, shape = MaterialTheme.shapes.large) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (selected == null) {
                    Text(stringResource(R.string.muscles_tap_hint), style = MaterialTheme.typography.titleSmall)
                    Text(
                        stringResource(R.string.map_gestures),
                        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 6.dp),
                    )
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.size(12.dp).background(colorOf(selected), CircleShape))
                        details(selected)
                    }
                    MuscleInfoButton(selected)
                }
            }
        }
    }
    Dialog(
        onDismissRequest = dismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize()) {
            BoxWithConstraints(Modifier.safeDrawingPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
                if (maxWidth > maxHeight) {
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        figure(Modifier.weight(1f).fillMaxHeight())
                        Column(
                            Modifier.weight(1f).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) { controls(); info() }
                    }
                } else {
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        controls()
                        figure(Modifier.weight(1f).fillMaxWidth())
                        info()
                    }
                }
            }
        }
    }
}

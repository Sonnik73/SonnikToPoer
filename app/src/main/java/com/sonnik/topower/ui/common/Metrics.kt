package com.sonnik.topower.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** Знак отражает направление, цвет — благоприятно ли изменение для этого показателя. */
data class StatDelta(val text: String, val favorable: Boolean)

data class Stat(
    val label: String,
    val value: String,
    val icon: ImageVector? = null,
    val delta: StatDelta? = null,
    val selected: Boolean = false,
    val select: (() -> Unit)? = null,
)

@Composable
private fun Delta(delta: StatDelta) {
    val colors = MaterialTheme.colorScheme
    Text(delta.text, style = MaterialTheme.typography.labelMedium,
        color = if (delta.favorable) colors.tertiary else colors.error)
}

/** Одна поверхность на группу. Длинные числа и крупный шрифт переключают весь ряд на список. */
@Composable
fun StatRow(vararg tiles: Stat) {
    if (tiles.isEmpty()) return
    val style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum")
    val caption = MaterialTheme.typography.bodySmall
    val colors = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val shape = MaterialTheme.shapes.small
        val width = with(LocalDensity.current) {
            (constraints.maxWidth - (tiles.size - 1) * 1.dp.roundToPx()) / tiles.size - 8.dp.roundToPx()
        }
        val stacked = tiles.size == 1 || tiles.any { tile ->
            measurer.measure(tile.value, style).size.width > width ||
                tile.label.split(' ').any { measurer.measure(it, caption).size.width > width }
        }
        fun choice(tile: Stat): Modifier {
            val select = tile.select ?: return Modifier.semantics(mergeDescendants = true) {}
            return Modifier.clip(shape)
                .then(if (tile.selected) Modifier.background(colors.primaryContainer) else Modifier)
                .selectable(tile.selected, role = Role.Tab, onClick = select)
                .heightIn(min = 48.dp)
                .then(if (stacked) Modifier.padding(horizontal = 8.dp) else Modifier)
        }
        if (stacked) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                tiles.forEach { tile ->
                    Row(Modifier.fillMaxWidth().then(choice(tile)).padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        tile.icon?.let { Icon(it, null, Modifier.size(18.dp), tint = colors.primary) }
                        DetailRow(tile.label, tile.value) { tile.delta?.let { Delta(it) } }
                    }
                }
            }
        } else {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                tiles.forEachIndexed { index, tile ->
                    if (index > 0) VerticalDivider(Modifier.padding(vertical = 6.dp), color = colors.outlineVariant)
                    Column(
                        Modifier.weight(1f).fillMaxHeight().then(choice(tile)).padding(horizontal = 4.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(tile.value, style = style, color = if (tile.selected) colors.onPrimaryContainer else colors.primary)
                        Text(tile.label, style = caption, textAlign = TextAlign.Center,
                            color = if (tile.selected) colors.onPrimaryContainer else colors.onSurfaceVariant)
                        tile.delta?.let { Delta(it) }
                    }
                }
            }
        }
    }
}

@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.sonnik.topower.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

val CardGap = 12.dp

@Composable
fun CardHeading(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    Row(modifier.semantics(mergeDescendants = true) { heading() },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        }
        Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    }
}

/** Сегменты одной группы. При крупном шрифте варианты переносятся целиком. */
@Composable
fun ChoiceStrip(labels: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.labelLarge
    val measurer = rememberTextMeasurer()
    val gap = 2.dp
    BoxWithConstraints(
        modifier.fillMaxWidth().selectableGroup().clip(MaterialTheme.shapes.medium)
            .background(colors.primary.copy(alpha = 0.075f)).padding(4.dp),
    ) {
        // Учитываем ширину каждой подписи. Например, «Год» может уступить место «90 дней».
        val density = LocalDensity.current
        val widths = with(density) {
            labels.map { label ->
                maxOf(48.dp.roundToPx(), measurer.measure(label, style).size.width + 8.dp.roundToPx())
            }
        }
        val gapPx = with(density) { gap.roundToPx() }
        val rowWidth = constraints.maxWidth
        val columns = (labels.size downTo 2).firstOrNull { count ->
            // Не оставляем одинокую кнопку, если можно сделать две полные строки.
            val balanced = count <= 2 || labels.size % count != 1
            balanced && widths.chunked(count).all { it.sum() + (it.size - 1) * gapPx <= rowWidth }
        } ?: 1
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            labels.indices.chunked(columns).forEach { indices ->
                val available = rowWidth - (indices.size - 1) * gapPx
                val equal = indices.maxOf { widths[it] } * indices.size <= available
                val extra = (available - indices.sumOf { widths[it] }).coerceAtLeast(0) / indices.size
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    indices.forEach { index ->
                        val active = index == selected
                        Box(
                            Modifier.weight(if (equal) 1f else (widths[index] + extra).toFloat())
                                .fillMaxHeight().clip(RoundedCornerShape(14.dp))
                                .then(if (active) Modifier.background(colors.primary) else Modifier)
                                .selectable(active, role = Role.Tab) { onSelect(index) }
                                .heightIn(min = 48.dp).padding(horizontal = 3.dp, vertical = 4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                labels[index], style = style, textAlign = TextAlign.Center,
                                color = if (active) colors.onPrimary else colors.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Элементы одной секции образуют общую карточку даже в ленивом списке. */
@Composable
fun GroupRow(index: Int, count: Int, content: @Composable () -> Unit) {
    val top = if (index == 0) 18.dp else 0.dp
    val bottom = if (index == count - 1) 18.dp else 0.dp
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(top, top, bottom, bottom),
        color = MaterialTheme.colorScheme.surfaceContainerHighest) {
        Column {
            if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
            content()
        }
    }
}

/** Пары остаются в одной строке, пока помещаются оба текста с зазором. */
@Composable
fun DetailRow(label: String, value: String, icon: ImageVector? = null, supporting: (@Composable () -> Unit)? = null) {
    FlowRow(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(Modifier.padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(value, style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"))
            supporting?.invoke()
        }
    }
}

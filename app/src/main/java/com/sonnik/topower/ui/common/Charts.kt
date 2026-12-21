package com.sonnik.topower.ui.common

import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.sonnik.topower.R
import kotlin.math.abs

/** Позволяет читать график по точкам без точного нажатия и пропускает разрывы. */
@Composable
private fun Modifier.chartNavigation(
    indices: List<Int>,
    selected: Int?,
    label: (Int) -> String,
    select: (Int) -> Unit,
): Modifier {
    val index = selected?.let { indices.indexOf(it) }?.takeIf { it >= 0 } ?: indices.lastIndex
    val current = stringResource(R.string.chart_value, index + 1, indices.size, label(indices[index]))
    val previous = stringResource(R.string.chart_previous)
    val next = stringResource(R.string.chart_next)
    val title = stringResource(R.string.chart_description)
    return semantics {
        contentDescription = title
        stateDescription = current
        customActions = buildList {
            if (index > 0) add(CustomAccessibilityAction(previous) { select(indices[index - 1]); true })
            if (index < indices.lastIndex) add(CustomAccessibilityAction(next) { select(indices[index + 1]); true })
        }
    }
}

/** Точка графика; [y] = NaN — разрыв линии (отсчётов не было). */
data class ChartPoint(val x: Long, val y: Double) {
    val isBreak: Boolean get() = y.isNaN()
}

/** Зазор между подписями значений, чтобы они не слипались. */
private val LabelGap = 6.dp

/**
 * Подписи значений над точками без наложения: сначала [priority] (выбранная, последняя, максимальная),
 * затем остальные слева направо — каждая, если не задевает уже поставленные.
 * [anchors] — точки, над которыми стоит подпись; возвращает индексы и прямоугольники подписей.
 */
private fun DrawScope.placeLabels(
    layouts: List<TextLayoutResult>,
    anchors: List<Offset>,
    priority: List<Int>,
    top: Float,
): List<Pair<Int, Rect>> {
    val gap = LabelGap.toPx()
    val placed = mutableListOf<Pair<Int, Rect>>()
    (priority + anchors.indices).distinct().forEach { i ->
        val labelSize = layouts[i].size
        val left = (anchors[i].x - labelSize.width / 2f).coerceIn(0f, (size.width - labelSize.width).coerceAtLeast(0f))
        var y = anchors[i].y - gap - labelSize.height
        if (y < top) y = anchors[i].y + gap // нет места сверху — под точкой
        val rect = Rect(left, y, left + labelSize.width, y + labelSize.height)
        val inflated = rect.inflate(gap / 2)
        if (placed.none { it.second.overlaps(inflated) }) placed += i to rect
    }
    return placed
}

private fun DrawScope.drawValueLabels(
    measurer: TextMeasurer,
    labels: List<String>,
    anchors: List<Offset>,
    priority: List<Int>,
    selected: Int?,
    style: TextStyle,
    color: Color,
    selectedColor: Color,
) {
    val layouts = labels.mapIndexed { i, text ->
        val isSelected = i == selected
        measurer.measure(
            text,
            style.copy(color = if (isSelected) selectedColor else color, fontWeight = if (isSelected) FontWeight.Bold else null),
        )
    }
    placeLabels(layouts, anchors, priority, top = 0f).forEach { (i, rect) -> drawText(layouts[i], topLeft = rect.topLeft) }
}

private fun nearestIndex(x: Float, xs: List<Float>): Int = xs.indices.minBy { abs(xs[it] - x) }

/** Строка над графиком: значение и дата выбранной точки. Подсказка видна только до первого касания. */
@Composable
private fun SelectionLine(text: String?, showHint: Boolean) {
    Text(
        text ?: stringResource(R.string.chart_tap_hint).takeIf { showHint }.orEmpty(),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = if (text != null) FontWeight.SemiBold else FontWeight.Normal,
        color = if (text != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * Линейный график: точки по порядку, ось Y от минимума до максимума. Над точками — значения
 * (сколько помещается без наложения), нажатие или проведение пальцем выбирает точку.
 * [formatX] и [formatStart] — подписи времени (выбранной точки и по краям); по умолчанию даты.
 * У плотных графиков ([dots] = false) кружком отмечается только выбранная точка.
 * Точки с разрывом (NaN) линию прерывают; [range] закрепляет шкалу Y, если реальные значения уже.
 */
@Composable
fun LineChart(
    points: List<ChartPoint>,
    formatY: @Composable (Double) -> String,
    modifier: Modifier = Modifier,
    formatX: (Long) -> String = ::formatDate,
    formatStart: (Long) -> String = ::formatShortDate,
    dots: Boolean = true,
    range: ClosedFloatingPointRange<Double>? = null,
) {
    val drawn = points.filterNot { it.isBreak }
    if (drawn.size < 2) {
        Text(
            stringResource(R.string.not_enough_data),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    val lineColor = MaterialTheme.colorScheme.primary
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val labels = points.map { if (it.isBreak) "" else formatY(it.y) }
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall
    var selected by remember(points) { mutableStateOf<Int?>(null) }
    // Подсказка «нажмите на график» показывается только до первого касания, потом строку занимает значение.
    var touched by remember(points) { mutableStateOf(false) }
    val minY = minOf(range?.start ?: Double.MAX_VALUE, drawn.minOf { it.y })
    val maxY = maxOf(range?.endInclusive ?: -Double.MAX_VALUE, drawn.maxOf { it.y })
    val span = (maxY - minY).takeIf { it > 0.0 } ?: 1.0
    val maxIndex = points.indexOf(drawn.maxBy { it.y })
    val lastIndex = points.indexOf(drawn.last())

    Column(modifier.fillMaxWidth()) {
        SelectionLine(selected?.let { labels[it] + " · " + formatX(points[it].x) }, showHint = !touched)
        // Разрыв не выбирается: берётся ближайшая к пальцу точка со значением.
        fun pick(x: Float, xs: List<Float>): Int? {
            val index = nearestIndex(x, xs)
            if (!points[index].isBreak) return index
            return points.indices.filterNot { points[it].isBreak }.minByOrNull { abs(xs[it] - x) }
        }
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(190.dp)
                .chartNavigation(
                    points.indices.filterNot { points[it].isBreak }, selected,
                    { formatX(points[it].x) + " · " + labels[it] },
                ) { touched = true; selected = it }
                .pointerInput(points) {
                    val xs = pointXs(points.size, size.width.toFloat(), 8.dp.toPx())
                    detectTapGestures {
                        touched = true
                        selected = pick(it.x, xs)
                    }
                }
                .pointerInput(points) {
                    val xs = pointXs(points.size, size.width.toFloat(), 8.dp.toPx())
                    detectHorizontalDragGestures { change, _ ->
                        touched = true
                        selected = pick(change.position.x, xs)
                    }
                }
        ) {
            val pad = 8.dp.toPx()
            val top = 22.dp.toPx() // место под подписи над верхней точкой
            val h = size.height - top - pad
            drawLine(gridColor, Offset(0f, top), Offset(size.width, top))
            drawLine(gridColor, Offset(0f, top + h), Offset(size.width, top + h))
            val xs = pointXs(points.size, size.width, pad)
            val offsets = points.mapIndexed { i, p -> Offset(xs[i], top + h * (1f - ((p.y - minY) / span).toFloat())) }
            selected?.let { s ->
                drawLine(gridColor, Offset(offsets[s].x, top), Offset(offsets[s].x, top + h), strokeWidth = 2.dp.toPx())
            }
            // Линия и мягкая заливка под ней идут от точки до точки, а после разрыва начинаются заново.
            val line = Path()
            val area = Path()
            var runStart = -1
            fun endRun(end: Int) {
                if (runStart >= 0 && end > runStart) {
                    line.moveTo(offsets[runStart].x, offsets[runStart].y)
                    area.moveTo(offsets[runStart].x, offsets[runStart].y)
                    for (i in runStart..end) {
                        line.lineTo(offsets[i].x, offsets[i].y)
                        area.lineTo(offsets[i].x, offsets[i].y)
                    }
                    area.lineTo(offsets[end].x, top + h)
                    area.lineTo(offsets[runStart].x, top + h)
                    area.close()
                }
                runStart = -1
            }
            points.indices.forEach { i -> if (points[i].isBreak) endRun(i - 1) else if (runStart < 0) runStart = i }
            endRun(points.lastIndex)
            drawPath(area, Brush.verticalGradient(listOf(lineColor.copy(alpha = 0.22f), lineColor.copy(alpha = 0f)), top, top + h))
            drawPath(line, lineColor, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            offsets.forEachIndexed { i, o ->
                if ((dots || i == selected) && !points[i].isBreak) {
                    drawCircle(lineColor, radius = (if (i == selected) 6 else 4).dp.toPx(), center = o)
                }
            }
            // Подписи только у ключевых точек — последней, максимальной и выбранной нажатием:
            // подпись у каждой точки при ровном ходе сливается в «12 кг 12 кг 12 кг».
            val labeled = listOfNotNull(selected, lastIndex, maxIndex).distinct()
            val keyLayouts = labeled.map { i ->
                measurer.measure(
                    labels[i],
                    labelStyle.copy(
                        color = if (i == selected) lineColor else labelColor,
                        fontWeight = if (i == selected) FontWeight.Bold else null,
                    ),
                )
            }
            placeLabels(keyLayouts, labeled.map { offsets[it] }, labeled.indices.toList(), top = 0f)
                .forEach { (j, rect) -> drawText(keyLayouts[j], topLeft = rect.topLeft) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatStart(drawn.first().x), style = MaterialTheme.typography.labelSmall)
            Text(formatStart(drawn.last().x), style = MaterialTheme.typography.labelSmall)
        }
    }
}

/** Координаты X точек: равномерно по ширине с отступом [pad] по краям. */
private fun pointXs(count: Int, width: Float, pad: Float): List<Float> =
    List(count) { pad + (width - 2 * pad) * it / (count - 1) }

/**
 * Столбчатая диаграмма целых значений: над столбцами — числа (кроме нулей), под первым и последним —
 * подписи. Нажатие на столбец показывает его значение и подпись из [barLabels].
 */
@Composable
fun BarChart(
    values: List<Int>,
    barLabels: List<String>,
    modifier: Modifier = Modifier,
) {
    if (values.isEmpty()) return
    val barColor = MaterialTheme.colorScheme.tertiary
    val selectedColor = MaterialTheme.colorScheme.primary
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall
    val maxValue = values.max().coerceAtLeast(1)
    var selected by remember(values) { mutableStateOf<Int?>(null) }
    var touched by remember(values) { mutableStateOf(false) }
    Column(modifier.fillMaxWidth()) {
        SelectionLine(selected?.let { values[it].toString() + " · " + barLabels[it] }, showHint = !touched)
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(130.dp)
                .chartNavigation(values.indices.toList(), selected, { barLabels[it] + " · " + values[it] }) {
                    touched = true
                    selected = it
                }
                .pointerInput(values) {
                    detectTapGestures { o ->
                        touched = true
                        selected = (o.x / (size.width.toFloat() / values.size)).toInt().coerceIn(0, values.lastIndex)
                    }
                }
        ) {
            val top = 24.dp.toPx() // место под подпись над самым высоким столбцом
            val slot = size.width / values.size
            val barWidth = slot * 0.6f
            val anchors = values.mapIndexed { i, v ->
                val barHeight = (size.height - top) * v / maxValue
                val color = if (i == selected) selectedColor else barColor
                drawRoundRect(
                    brush = Brush.verticalGradient(listOf(color, color.copy(alpha = 0.6f)), size.height - barHeight, size.height),
                    topLeft = Offset(slot * i + (slot - barWidth) / 2, size.height - barHeight),
                    size = Size(barWidth, barHeight),
                    cornerRadius = CornerRadius(minOf(6.dp.toPx(), barHeight / 2)),
                )
                Offset(slot * i + slot / 2, size.height - barHeight)
            }
            // Нули не подписываем: на пустых неделях подпись только мешает.
            val shown = values.indices.filter { values[it] > 0 || it == selected }
            drawValueLabels(
                measurer,
                labels = shown.map { values[it].toString() },
                anchors = shown.map { anchors[it] },
                priority = listOfNotNull(selected?.let { shown.indexOf(it) }),
                selected = selected?.let { shown.indexOf(it) },
                style = labelStyle,
                color = labelColor,
                selectedColor = selectedColor,
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(barLabels.first(), style = MaterialTheme.typography.labelSmall)
            Text(barLabels.last(), style = MaterialTheme.typography.labelSmall)
        }
    }
}

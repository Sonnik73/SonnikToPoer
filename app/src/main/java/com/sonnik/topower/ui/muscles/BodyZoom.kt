package com.sonnik.topower.ui.muscles

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import com.sonnik.topower.domain.Muscle

/** Свободные поля вокруг фигуры тоже доступны для жестов в полноэкранном режиме. */
internal class FigureViewport(width: Float, height: Float) {
    val unit = minOf(width / 100f, height / 200f)
    val origin = Offset((width - unit * 100f) / 2f, (height - unit * 200f) / 2f)

    fun position(pixel: Offset): Offset = (pixel - origin) / unit
}

/** Масштаб и смещение в координатах схемы, независимо от плотности экрана. */
internal class BodyZoom {
    var scale by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set

    fun original(point: Offset): Offset = (point - offset) / scale

    private fun update(value: Float, shift: Offset) {
        scale = value
        offset = Offset(
            shift.x.coerceIn(100f * (1f - scale), 0f),
            shift.y.coerceIn(200f * (1f - scale), 0f),
        )
    }

    /** Точка между пальцами остаётся под ними и при одновременном сдвиге. */
    fun transform(center: Offset, pan: Offset, factor: Float) {
        val next = (scale * factor).coerceIn(1f, 3f)
        update(next, center + pan - original(center) * next)
    }

    fun toggle(point: Offset = Offset(50f, 55f)) {
        if (scale > 1f) update(1f, Offset.Zero)
        else update(2f, Offset(50f, 100f) - point * 2f)
    }
}

internal fun Modifier.figureInput(
    back: Boolean,
    female: Boolean,
    zoom: BodyZoom?,
    select: (Muscle) -> Unit,
): Modifier {
    val gestures = if (zoom == null) this else pointerInput(zoom) {
        detectTransformGestures { center, pan, factor, _ ->
            val viewport = FigureViewport(size.width.toFloat(), size.height.toFloat())
            zoom.transform(viewport.position(center), pan / viewport.unit, factor)
        }
    }
    return gestures.pointerInput(back, female, zoom) {
        fun position(point: Offset) = FigureViewport(size.width.toFloat(), size.height.toFloat()).position(point)
        detectTapGestures(
            onDoubleTap = zoom?.let { viewport ->
                { point -> viewport.toggle(position(point)) }
            },
            onTap = { point ->
                val local = position(point)
                val target = zoom?.original(local) ?: local
                // Попадание точно в контур приоритетно. Узкие разделители тоже принимают нажатия.
                val found = muscleAt(back, target.x, target.y, female) ?: listOf(
                    Offset(-.7f, 0f), Offset(.7f, 0f), Offset(0f, -.7f), Offset(0f, .7f),
                ).firstNotNullOfOrNull { d -> muscleAt(back, target.x + d.x, target.y + d.y, female) }
                found?.let(select)
            },
        )
    }
}

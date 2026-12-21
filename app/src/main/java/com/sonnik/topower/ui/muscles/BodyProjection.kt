package com.sonnik.topower.ui.muscles

import android.graphics.PointF
import com.sonnik.topower.data.MeasurementPart
import kotlin.math.abs

/** Отношения обхватов к исходной фигуре в карточке «Было / стало». */
data class BodyShape(
    val biceps: Float = 1f,
    val forearm: Float = 1f,
    val chest: Float = 1f,
    val waist: Float = 1f,
    val hips: Float = 1f,
    val thigh: Float = 1f,
    val calf: Float = 1f,
)

private fun interpolate(table: List<Pair<Float, Float>>, y: Float): Float {
    if (y <= table.first().first) return table.first().second
    if (y >= table.last().first) return table.last().second
    val i = table.indexOfFirst { it.first >= y }
    val (y0, v0) = table[i - 1]
    val (y1, v1) = table[i]
    return v0 + (v1 - v0) * (y - y0) / (y1 - y0)
}

private val femaleWidth = listOf(
    0f to .94f, 20f to .94f, 27f to .87f, 52f to .88f, 70f to .83f, 76f to .86f,
    90f to 1.06f, 101f to 1.12f, 112f to 1.1f, 132f to 1.02f, 155f to .96f, 200f to .94f,
)
private val armAxis = listOf(
    28f to 28f, 40f to 25f, 52f to 23.6f, 64f to 21.3f,
    72f to 18.8f, 82f to 15.5f, 92f to 13.1f, 112f to 10f,
)
private val legAxis = listOf(96f to 40.5f, 120f to 40.2f, 145f to 40f, 163f to 38.5f, 190f to 37.2f)

/** Единая система координат для мышц, силуэта и линий замеров. У каждой фигуры свои пропорции. */
internal class Projection(val female: Boolean, private val shape: BodyShape? = null) {
    private val arm = shape?.run {
        listOf(35f to 1f, 48f to biceps, 56f to biceps, 64f to (biceps + forearm) / 2,
            71f to forearm, 82f to forearm, 92f to 1f)
    }
    private val leg = shape?.run {
        listOf(100f to hips, 112f to thigh, 132f to thigh, 146f to (thigh + calf) / 2,
            157f to calf, 171f to calf, 186f to 1f)
    }
    private val trunk = shape?.run {
        listOf(22f to 1f, 34f to chest, 51f to chest, 70f to waist, 77f to waist, 94f to hips)
    }

    fun pt(x: Number, y: Number): PointF {
        val px = x.toFloat()
        val py = y.toFloat()
        val distance = abs(px - 50f)
        val isArm = py in 28f..112f && distance > if (py < 88f) 19.5f else 25f
        val ratio = when {
            !female -> 1f
            isArm -> .87f
            else -> interpolate(femaleWidth, py)
        }
        val scaled = when {
            shape == null || distance == 0f -> distance
            isArm -> {
                val k = interpolate(arm!!, py)
                val center = 50f - interpolate(armAxis, py)
                // Сдвинуть плечо вместе с грудью, оставить место для увеличения руки.
                // У кисти влияние ширины плеч меньше, иначе пальцы выходят за край схемы.
                val shoulder = 19f - 11f * ((py - 53f) / 38f).coerceIn(0f, 1f)
                center + (distance - center) * k + (shape.chest - 1f) * shoulder + maxOf(0f, k - 1f) * 6.5f
            }
            py >= 100f -> {
                val k = interpolate(leg!!, py)
                val center = 50f - interpolate(legAxis, py)
                center * maxOf(shape.hips, k) + (distance - center) * k
            }
            else -> distance * interpolate(trunk!!, py)
        }
        return PointF(50f + (if (px < 50f) -scaled else scaled) * ratio, py)
    }
}

fun measurementLine(part: MeasurementPart, female: Boolean, shape: BodyShape? = null): Pair<PointF, PointF> =
    with(Projection(female, shape)) {
        when (part) {
            MeasurementPart.BICEPS -> pt(17.6, 53) to pt(29.6, 53)
            MeasurementPart.FOREARM -> pt(13.6, 71) to pt(24.4, 71)
            MeasurementPart.CHEST -> pt(30.8, 43) to pt(69.2, 43)
            MeasurementPart.WAIST -> pt(36, 74) to pt(64, 74)
            MeasurementPart.HIPS -> pt(32, 97) to pt(68, 97)
            MeasurementPart.THIGH -> pt(31, 117) to pt(49.2, 117)
            MeasurementPart.CALF -> pt(32.4, 161) to pt(45, 161)
        }
    }

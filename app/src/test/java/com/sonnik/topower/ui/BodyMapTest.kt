package com.sonnik.topower.ui

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sonnik.topower.data.MeasurementPart
import com.sonnik.topower.domain.Muscle
import com.sonnik.topower.ui.muscles.BACK_MUSCLES
import com.sonnik.topower.ui.muscles.BodyShape
import com.sonnik.topower.ui.muscles.BodyZoom
import com.sonnik.topower.ui.muscles.FRONT_MUSCLES
import com.sonnik.topower.ui.muscles.FigureViewport
import com.sonnik.topower.ui.muscles.Projection
import com.sonnik.topower.ui.muscles.measurementLine
import com.sonnik.topower.ui.muscles.muscleAt
import com.sonnik.topower.ui.muscles.renderBodyBitmap
import com.sonnik.topower.ui.muscles.zoomFocus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class BodyMapTest {
    @Test fun tapFindsMuscle() {
        assertEquals(Muscle.CHEST, muscleAt(back = false, x = 43f, y = 42f))
        assertEquals(Muscle.CHEST, muscleAt(back = false, x = 57f, y = 42f))
        assertEquals(Muscle.ABS, muscleAt(back = false, x = 47f, y = 65f))
        assertEquals(Muscle.QUADS, muscleAt(back = false, x = 37f, y = 125f))
        assertEquals(Muscle.LOWER_BACK, muscleAt(back = true, x = 48f, y = 80f))
        assertEquals(Muscle.HAMSTRINGS, muscleAt(back = true, x = 38f, y = 134f))
        assertEquals(Muscle.CALVES, muscleAt(back = true, x = 39f, y = 164f))
    }

    /** Одна и та же схема должна оставаться разборчивой на виджете и при увеличении. */
    @Test fun detailedFigures() {
        for (female in listOf(false, true)) {
            val bitmap = renderBodyBitmap(
                colorOf = { muscle ->
                    when (muscle) {
                        Muscle.CHEST, Muscle.REAR_DELTS, Muscle.BICEPS, Muscle.LATS -> 0xFFE53935.toInt()
                        Muscle.QUADS, Muscle.GLUTES -> 0xFFFB8C00.toInt()
                        Muscle.ABS, Muscle.TRICEPS -> 0xFF43A047.toInt()
                        else -> if (female) 0xFF566477.toInt() else 0xFFBCC7D4.toInt()
                    }
                },
                bodyColor = if (female) 0xFF333D4C.toInt() else 0xFFE4EAF0.toInt(),
                gapColor = if (female) 0xFF1E2835.toInt() else 0xFFFFFFFF.toInt(),
                height = 1000, female = female,
            )
            val name = if (female) "anatomy-female" else "anatomy-male"
            if (System.getenv("SCREENSHOTS") == "1") {
                File("build/screenshots").apply { mkdirs() }.resolve("$name.png").outputStream().use {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
            }
            assertEquals(0, bitmap.getPixel(0, 0))
            assertTrue(bitmap.getPixel(250, 210) != 0)
        }
    }

    @Test fun widgetBitmapHasBothFigures() {
        val bitmap = renderBodyBitmap(
            colorOf = { if (it == Muscle.CHEST || it == Muscle.LATS) 0xFFE53935.toInt() else 0xFFC3C9D1.toInt() },
            bodyColor = 0xFFE4E7EB.toInt(),
            gapColor = 0xFFFFFFFF.toInt(),
            height = 360,
        )
        assertEquals(360, bitmap.height)
        assertTrue(bitmap.width > 360)
        // Грудь спереди (x≈43, y≈42) и широчайшие сзади (x≈40, y≈55 правее на ширину фигуры) — красные.
        val s = 360 / 200f
        fun isRed(color: Int) = (color shr 16 and 0xFF) > 170 && (color shr 8 and 0xFF) < 110
        assertTrue(isRed(bitmap.getPixel((43 * s).toInt(), (42 * s).toInt())))
        assertTrue(isRed(bitmap.getPixel(((112 + 40) * s).toInt(), (55 * s).toInt())))
        // Силуэт залит и сзади: голень без мышц — цвет тела (с лёгким градиентом света), а не пустота.
        fun isBody(color: Int) = color ushr 24 == 0xFF &&
            listOf(16, 8, 0).all { shift -> kotlin.math.abs((color shr shift and 0xFF) - (0xFFE4E7EB.toInt() shr shift and 0xFF)) <= 24 }
        assertTrue(isBody(bitmap.getPixel(((112 + 40) * s).toInt(), (185 * s).toInt())))
        assertTrue(isBody(bitmap.getPixel((40 * s).toInt(), (185 * s).toInt())))
        File("build/screenshots").apply { mkdirs() }.resolve("14-widget-body.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test fun femaleFigureHasSameMuscles() {
        assertEquals(Muscle.CHEST, muscleAt(back = false, x = 43f, y = 44f, female = true))
        assertEquals(Muscle.ABS, muscleAt(back = false, x = 47.5f, y = 65f, female = true))
        assertEquals(Muscle.GLUTES, muscleAt(back = true, x = 40f, y = 102f, female = true))
        val bitmap = renderBodyBitmap(
            colorOf = { if (it == Muscle.GLUTES) 0xFFE53935.toInt() else 0xFFC3C9D1.toInt() },
            bodyColor = 0xFFE4E7EB.toInt(),
            gapColor = 0xFFFFFFFF.toInt(),
            height = 360,
            female = true,
        )
        File("build/screenshots").apply { mkdirs() }.resolve("35-widget-body-female.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    /** Обхваты меняют ширину своего места: рука толще, талия уже, середина тела на месте. */
    @Test fun shapeChangesGirths() {
        val shape = BodyShape(biceps = 1.2f, waist = 0.9f, thigh = 1.1f)
        fun width(part: MeasurementPart, s: BodyShape?, female: Boolean = false) =
            measurementLine(part, female, s).let { (a, b) -> b.x - a.x }
        assertTrue(width(MeasurementPart.BICEPS, shape) > width(MeasurementPart.BICEPS, null) * 1.15f)
        assertTrue(width(MeasurementPart.WAIST, shape) < width(MeasurementPart.WAIST, null) * 0.95f)
        assertTrue(width(MeasurementPart.THIGH, shape) > width(MeasurementPart.THIGH, null) * 1.05f)
        assertEquals(width(MeasurementPart.CHEST, null), width(MeasurementPart.CHEST, shape), 1e-3f)
        assertTrue(width(MeasurementPart.BICEPS, shape, female = true) > width(MeasurementPart.BICEPS, null, female = true) * 1.15f)
        // Талия сужается симметрично относительно середины тела.
        val (a, c) = measurementLine(MeasurementPart.WAIST, false, shape)
        assertEquals(50f, (a.x + c.x) / 2, 1e-3f)
    }

    /** Бедро выросло без ягодиц, бицепс — без груди: нога не заходит за середину тела, рука — на корпус. */
    @Test fun thickLimbsDoNotOverlapBody() {
        val shape = BodyShape(biceps = 1.5f, thigh = 1.5f)
        for (female in listOf(false, true)) {
            val (_, thighInner) = measurementLine(MeasurementPart.THIGH, female, shape)
            assertTrue("thigh $female: ${thighInner.x}", thighInner.x <= 50f)
            val (_, armInner) = measurementLine(MeasurementPart.BICEPS, female, shape)
            val (_, armInnerBefore) = measurementLine(MeasurementPart.BICEPS, female, null)
            assertTrue("arm $female: ${armInner.x}", armInner.x <= armInnerBefore.x + 0.01f)
        }
    }

    @Test fun everyMuscleCanBeSelectedOnBothFiguresAndBothSides() {
        assertEquals(Muscle.entries.toSet(), FRONT_MUSCLES + BACK_MUSCLES)
        for (female in listOf(false, true)) {
            val projection = Projection(female)
            for (back in listOf(false, true)) {
                val hit = mutableSetOf<Muscle>()
                val expected = if (back) BACK_MUSCLES else FRONT_MUSCLES
                for (y in 22..180) for (x in 12..49) {
                    val point = projection.pt(x, y)
                    val left = muscleAt(back, point.x, point.y, female) ?: continue
                    if (left in hit) continue
                    if (muscleAt(back, 100f - point.x, point.y, female) == left) hit += left
                }
                assertEquals("female=$female back=$back", expected, hit)
            }
        }
    }

    @Test fun zoomKeepsFocusClampsPanningAndResets() {
        val zoom = BodyZoom()
        val point = Offset(43f, 62f)
        zoom.toggle(point)
        assertEquals(point, zoom.original(Offset(50f, 100f)))
        zoom.transform(Offset(50f, 100f), Offset(5f, 10f), 1.5f)
        assertEquals(point, zoom.original(Offset(55f, 110f)))
        zoom.transform(Offset.Zero, Offset(-1000f, 1000f), 10f)
        assertEquals(Offset(-200f, 0f), zoom.offset)
        zoom.toggle()
        assertEquals(point, zoom.original(point))
        // Верхний край остаётся у границы окна, когда точка слишком близка к нему.
        val nearTop = Offset(43f, 42f)
        zoom.toggle(nearTop)
        assertEquals(nearTop, zoom.original(Offset(50f, 84f)))
    }

    @Test fun zoomFocusAndScreenMargins() {
        for (female in listOf(false, true)) {
            val zoom = BodyZoom()
            zoom.toggle(zoomFocus(true, female, Muscle.CALVES))
            assertTrue(zoom.original(Offset(50f, 100f)).y > 140f)
            assertTrue(zoomFocus(false, female, Muscle.FOREARMS).x < 31f)
        }
        assertEquals(Offset(43f, 42f), FigureViewport(360f, 600f).position(Offset(159f, 126f)))
        assertEquals(Offset(43f, 42f), FigureViewport(300f, 800f).position(Offset(129f, 226f)))
    }

    @Test fun handsFitLargestMeasurementScale() {
        val shape = BodyShape(chest = 1.5f, biceps = 1.5f, forearm = 1.5f)
        for (female in listOf(false, true)) {
            val projection = Projection(female, shape)
            assertTrue(projection.pt(5.2, 100.6).x > 0f)
            assertTrue(projection.pt(13, 77).x > 0f)
        }
    }

    @Test fun tapOutsideMuscles() {
        assertNull(muscleAt(back = false, x = 5f, y = 5f))
        assertNull(muscleAt(back = true, x = 50f, y = 13f))
    }
}

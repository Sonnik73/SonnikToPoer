package com.sonnik.topower.ui.muscles

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Region
import android.graphics.Shader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.sonnik.topower.R
import com.sonnik.topower.data.MeasurementPart
import com.sonnik.topower.domain.Muscle
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import android.graphics.Path as APath

private typealias Pt = PointF

private fun mirror(points: List<Pt>): List<Pt> = points.map { PointF(100f - it.x, it.y) }

/** Натяжение сплайна: 0 — ломаная, 0.5 — плавно. */
private const val TENSION = 0.39f
private const val SAMPLES_PER_SEGMENT = 8

/** Контрольные точки кубического участка p1→p2 сплайна Катмулла–Рома. */
private fun controls(p0: Pt, p1: Pt, p2: Pt, p3: Pt) = Pair(
    PointF(p1.x + (p2.x - p0.x) * TENSION / 3, p1.y + (p2.y - p0.y) * TENSION / 3),
    PointF(p2.x - (p3.x - p1.x) * TENSION / 3, p2.y - (p3.y - p1.y) * TENSION / 3),
)

/** Замкнутый сплайн через все точки. */
private fun APath.spline(points: List<Pt>) {
    val n = points.size
    moveTo(points[0].x, points[0].y)
    for (i in 0 until n) {
        val p1 = points[i]
        val p2 = points[(i + 1) % n]
        val (c1, c2) = controls(points[(i - 1 + n) % n], p1, p2, points[(i + 2) % n])
        cubicTo(c1.x, c1.y, c2.x, c2.y, p2.x, p2.y)
    }
    close()
}

/** Открытый сплайн (складки, сухожильные линии): крайние точки повторяются. */
private fun APath.openSpline(points: List<Pt>) {
    val p = listOf(points.first()) + points + listOf(points.last())
    moveTo(points[0].x, points[0].y)
    for (i in 1 until p.size - 2) {
        val (c1, c2) = controls(p[i - 1], p[i], p[i + 1], p[i + 2])
        cubicTo(c1.x, c1.y, c2.x, c2.y, p[i + 1].x, p[i + 1].y)
    }
}

/** Точки замкнутого сплайна (те же кривые, что рисует [spline]) — для построения волокон. */
private fun splineSamples(points: List<Pt>): List<Pt> {
    val n = points.size
    val out = ArrayList<Pt>(n * SAMPLES_PER_SEGMENT)
    for (i in 0 until n) {
        val p1 = points[i]
        val p2 = points[(i + 1) % n]
        val (c1, c2) = controls(points[(i - 1 + n) % n], p1, p2, points[(i + 2) % n])
        for (s in 0 until SAMPLES_PER_SEGMENT) {
            val t = s.toFloat() / SAMPLES_PER_SEGMENT
            val u = 1 - t
            out += PointF(
                u * u * u * p1.x + 3 * u * u * t * c1.x + 3 * u * t * t * c2.x + t * t * t * p2.x,
                u * u * u * p1.y + 3 * u * u * t * c1.y + 3 * u * t * t * c2.y + t * t * t * p2.y,
            )
        }
    }
    return out
}

/** Ломаная из [n] точек, равномерно распределённых по длине [chain]. */
private fun resample(chain: List<Pt>, n: Int): List<Pt> {
    if (chain.size < 2) return List(n) { chain.first() }
    val dist = FloatArray(chain.size)
    for (i in 1 until chain.size) dist[i] = dist[i - 1] + hypot(chain[i].x - chain[i - 1].x, chain[i].y - chain[i - 1].y)
    val total = dist.last()
    var j = 0
    return List(n) { i ->
        val d = total * i / (n - 1)
        while (j < chain.size - 2 && dist[j + 1] < d) j++
        val seg = (dist[j + 1] - dist[j]).coerceAtLeast(1e-6f)
        val k = ((d - dist[j]) / seg).coerceIn(0f, 1f)
        PointF(chain[j].x + (chain[j + 1].x - chain[j].x) * k, chain[j].y + (chain[j + 1].y - chain[j].y) * k)
    }
}

/** Шаг между волокнами в единицах схемы. */
private const val FIBER_STEP = 1.27f
private const val FIBER_POINTS = 24
private const val FAN_START = 0.055f

/**
 * Волокна вдоль оси под углом [deg]: контур делится на две стороны между крайними по оси точками,
 * волокна — промежуточные линии между сторонами, поэтому повторяют изгиб мышцы.
 */
private fun longFibers(outline: List<Pt>, deg: Float): APath {
    val rad = Math.toRadians(deg.toDouble())
    val ax = cos(rad).toFloat()
    val ay = sin(rad).toFloat()
    val proj = outline.map { it.x * ax + it.y * ay }
    val i0 = proj.indices.minBy { proj[it] }
    val i1 = proj.indices.maxBy { proj[it] }
    val n = outline.size
    val sideA = resample(List((i1 - i0 + n) % n + 1) { outline[(i0 + it) % n] }, FIBER_POINTS)
    val sideB = resample(List((i0 - i1 + n) % n + 1) { outline[(i0 - it + n) % n] }, FIBER_POINTS)
    val width = sideA.indices.maxOf { hypot(sideA[it].x - sideB[it].x, sideA[it].y - sideB[it].y) }
    val count = max(2, (width / FIBER_STEP).toInt())
    return APath().apply {
        for (f in 1 until count) {
            val t = f.toFloat() / count
            sideA.indices.forEach { k ->
                val x = sideA[k].x + (sideB[k].x - sideA[k].x) * t
                val y = sideA[k].y + (sideB[k].y - sideA[k].y) * t
                if (k == 0) moveTo(x, y) else lineTo(x, y)
            }
        }
    }
}

/** Волокна веером из точки прикрепления [focus] к краю мышцы (грудь, дельты, широчайшие, ягодицы). */
private fun fanFibers(outline: List<Pt>, focus: Pt): APath {
    val length = outline.indices.sumOf { i ->
        val a = outline[i]
        val b = outline[(i + 1) % outline.size]
        hypot(a.x - b.x, a.y - b.y).toDouble()
    }.toFloat()
    val edge = resample(outline + outline.first(), max(8, (length / FIBER_STEP).toInt()))
    return APath().apply {
        // Линии начинаются чуть дальше точки схождения — иначе там сливаются в тёмное пятно.
        edge.forEach { p ->
            moveTo(focus.x + (p.x - focus.x) * FAN_START, focus.y + (p.y - focus.y) * FAN_START)
            val mx = (focus.x + p.x) * .5f
            val my = (focus.y + p.y) * .5f
            quadTo(mx + (p.x - focus.x) * .07f, my - kotlin.math.abs(p.x - focus.x) * .11f, p.x, p.y)
        }
    }
}

/** Храним геометрию в координатах фигуры. Масштаб для Region повышает точность на узких пучках. */
private const val HIT_SCALE = 10

private fun APath.hitArea(): Region {
    val enlarged = APath()
    transform(Matrix().apply { setScale(HIT_SCALE.toFloat(), HIT_SCALE.toFloat()) }, enlarged)
    return Region().apply { setPath(enlarged, Region(0, 0, 100 * HIT_SCALE, 200 * HIT_SCALE)) }
}

internal class MuscleShape(val path: APath, val fibers: APath, val bounds: RectF, focus: Pt?) {
    // Волокна сходят на нет у сухожилия, где расстояние между ними меньше толщины линии.
    val fanLight = focus?.let {
        RadialGradient(
            it.x, it.y, max(bounds.width(), bounds.height()) * .52f,
            intArrayOf(0x00FFFFFF, 0x11FFFFFF, 0x42FFFFFF),
            floatArrayOf(0f, .34f, 1f), Shader.TileMode.CLAMP,
        )
    }
    val area by lazy { path.hitArea() }

    // Эллиптический свет повторяет пропорции пучка, в том числе у длинных мышц ног.
    val light = RadialGradient(
        0f, 0f, 1f,
        intArrayOf(0x54FFFFFF, 0x17FFFFFF, 0x000D2541, 0x42091F39),
        floatArrayOf(0f, .43f, .62f, 1f), Shader.TileMode.CLAMP,
    ).apply {
        setLocalMatrix(Matrix().apply {
            setScale(bounds.width() * .68f, bounds.height() * .78f)
            postTranslate(bounds.left + bounds.width() * .39f, bounds.top + bounds.height() * .34f)
        })
    }
}

private fun shape(points: List<Pt>, fiberDeg: Float, focus: Pt?): MuscleShape {
    val path = APath().apply { spline(points) }
    @Suppress("DEPRECATION")
    val bounds = RectF().also { path.computeBounds(it, true) }
    val outline = splineSamples(points)
    val fibers = if (focus == null) longFibers(outline, fiberDeg) else fanFibers(outline, focus)
    return MuscleShape(path, fibers, bounds, focus)
}

/** Все контуры, включая декоративные детали, преобразуются вместе при смене силуэта. */
internal class FigureBuilder(private val projection: Projection) {
    val female get() = projection.female
    val muscles = linkedMapOf<Muscle, MutableList<MuscleShape>>()
    val silhouette = APath()
    val bodyArea by lazy { silhouette.hitArea() }
    val hairline = APath()
    val tendons = APath()
    val shadows = APath()
    val creases = APath()
    val highlights = APath()

    private fun points(xy: Array<out Number>) =
        List(xy.size / 2) { i -> projection.pt(xy[2 * i], xy[2 * i + 1]) }

    private fun symmetric(xy: Array<out Number>): APath {
        val side = points(xy)
        return APath().apply { spline(side + mirror(side).asReversed().drop(1).dropLast(1)) }
    }

    private fun APath.join(part: APath) {
        if (isEmpty) set(part) else op(part, APath.Op.UNION)
    }

    fun trunk(vararg xy: Number) = silhouette.join(symmetric(xy))
    fun hair(vararg xy: Number) = hairline.join(symmetric(xy))

    fun limb(vararg xy: Number) {
        val side = points(xy)
        silhouette.join(APath().apply { spline(side) })
        silhouette.join(APath().apply { spline(mirror(side)) })
    }

    private fun add(group: Muscle, angle: Float, xy: Array<out Number>, focus: Pt?) {
        val side = points(xy)
        val shapes = muscles.getOrPut(group) { mutableListOf() }
        shapes += shape(side, angle, focus)
        shapes += shape(mirror(side), 180f - angle, focus?.let { PointF(100f - it.x, it.y) })
    }

    fun muscle(group: Muscle, angle: Int, vararg xy: Number) = add(group, angle.toFloat(), xy, null)
    fun fan(group: Muscle, x: Number, y: Number, vararg xy: Number) = add(group, 0f, xy, projection.pt(x, y))

    private fun APath.pair(xy: Array<out Number>) {
        val side = points(xy)
        spline(side)
        spline(mirror(side).asReversed())
    }
    fun tendon(vararg xy: Number) = tendons.pair(xy)
    fun shade(vararg xy: Number) = shadows.pair(xy)
    fun glint(vararg xy: Number) {
        val side = points(xy)
        highlights.openSpline(side)
        highlights.openSpline(mirror(side))
    }
    fun crease(vararg xy: Number, mirror: Boolean = true) {
        val side = points(xy)
        creases.openSpline(side)
        if (mirror) creases.openSpline(side.map { PointF(100f - it.x, it.y) })
    }
}

private fun buildFigure(back: Boolean, female: Boolean, shape: BodyShape? = null) =
    FigureBuilder(Projection(female, shape)).apply { anatomy(back) }

private val FRONT by lazy { buildFigure(false, false) }
private val BACK by lazy { buildFigure(true, false) }
private val FRONT_F by lazy { buildFigure(false, true) }
private val BACK_F by lazy { buildFigure(true, true) }

private val shapedCache = object : LinkedHashMap<Pair<BodyShape, Boolean>, FigureBuilder>(8, .75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<BodyShape, Boolean>, FigureBuilder>?) =
        size > 4
}

private fun figureOf(back: Boolean, female: Boolean, shape: BodyShape? = null) = when {
    !back && shape != null && shape != BodyShape() -> synchronized(shapedCache) {
        shapedCache.getOrPut(shape to female) { buildFigure(false, female, shape) }
    }
    female && back -> BACK_F
    female -> FRONT_F
    back -> BACK
    else -> FRONT
}

val FRONT_MUSCLES: Set<Muscle> get() = FRONT.muscles.keys
val BACK_MUSCLES: Set<Muscle> get() = BACK.muscles.keys

/** При увеличении показываем обе стороны тела, а для руки приближаем один пучок целиком. */
internal fun zoomFocus(back: Boolean, female: Boolean, muscle: Muscle?): Offset {
    val bounds = figureOf(back, female).muscles[muscle]
        ?.filter { it.bounds.centerX() <= 50f }
        ?.maxByOrNull { it.bounds.width() * it.bounds.height() }?.bounds
        ?: return Offset(50f, 55f)
    val x = if (bounds.centerX() < 31f) bounds.centerX() else 50f
    return Offset(x, bounds.centerY().coerceIn(55f, 145f))
}

/** Проверяем в обратном порядке отрисовки, чтобы мышца на переднем плане получала нажатие. */
fun muscleAt(back: Boolean, x: Float, y: Float, female: Boolean = false): Muscle? {
    if (x !in 0f..100f || y !in 0f..200f) return null
    val figure = figureOf(back, female)
    val px = (x * HIT_SCALE).toInt()
    val py = (y * HIT_SCALE).toInt()
    if (!figure.bodyArea.contains(px, py)) return null
    return figure.muscles.entries.reversed().firstOrNull { (_, parts) ->
        parts.any { it.bounds.contains(x, y) && it.area.contains(px, py) }
    }?.key
}

private fun strokePaint(color: Int, width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.STROKE
    strokeWidth = width
    strokeCap = Paint.Cap.ROUND
    strokeJoin = Paint.Join.ROUND
    this.color = color
}

/** Общий рисунок для Compose, замеров, карточки недели и виджета. */
private fun Canvas.drawFigure(
    back: Boolean,
    colorOf: (Muscle) -> Int,
    bodyColor: Int,
    gapColor: Int,
    selected: Muscle?,
    selectedColor: Int,
    female: Boolean = false,
    shape: BodyShape? = null,
) {
    val figure = figureOf(back, female, shape)
    val base = Color(bodyColor)
    val dark = base.luminance() < .32f
    val ink = if (dark) Color(0xFFB4C7E0) else Color(0xFF334861)
    val outline = lerp(base, ink, .42f).toArgb()
    val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    val line = strokePaint(outline, .66f)
    drawPath(figure.silhouette, line)
    fill.shader = LinearGradient(
        0f, 0f, 0f, 200f,
        lerp(base, Color.White, .12f).toArgb(),
        lerp(base, Color(0xFF364D66), .07f).toArgb(),
        Shader.TileMode.CLAMP,
    )
    drawPath(figure.silhouette, fill)
    fill.shader = null
    if (female) {
        fill.color = lerp(base, Color(0xFF394155), .72f).toArgb()
        drawPath(figure.hairline, fill)
        drawPath(figure.hairline, line)
    }
    save()
    clipPath(figure.silhouette)
    fill.color = lerp(base, Color.White, if (dark) .20f else .62f).toArgb()
    drawPath(figure.tendons, fill)

    val groove = strokePaint(gapColor, .5f)
    val edge = strokePaint(0x240A233E, 1.15f)
    val fiber = strokePaint(0x24091F35, .19f)
    val fan = strokePaint(Color.White.toArgb(), .2f)
    val shine = strokePaint(0x30FFFFFF, .16f)
    figure.muscles.forEach { (muscle, parts) ->
        val color = colorOf(muscle)
        parts.forEach { part ->
            fill.color = color
            drawPath(part.path, fill)
            fill.shader = part.light
            drawPath(part.path, fill)
            fill.shader = null
            save()
            clipPath(part.path)
            drawPath(part.path, edge)
            if (part.fanLight == null) {
                drawPath(part.fibers, fiber)
                translate(-.19f, -.13f)
                drawPath(part.fibers, shine)
            } else {
                fan.shader = part.fanLight
                drawPath(part.fibers, fan)
            }
            restore()
            drawPath(part.path, groove)
        }
    }
    restore()
    fill.color = 0x280F273F
    drawPath(figure.shadows, fill)
    drawPath(figure.creases, strokePaint(if (dark) 0x80526580.toInt() else 0x66405974, .38f))
    drawPath(figure.highlights, strokePaint(0x77FFFFFF, .4f))

    // Светлая прослойка отделяет контур даже от близкого по тону цвета нагрузки.
    selected?.let { muscle ->
        val halo = strokePaint(gapColor, 1.38f)
        val accent = strokePaint(selectedColor, .65f)
        val parts = figure.muscles[muscle].orEmpty()
        parts.forEach { drawPath(it.path, halo) }
        parts.forEach { drawPath(it.path, accent) }
    }
}

/** Фигура спереди на холсте 100×200 (масштаб задаёт вызывающий) — для схемы замеров; [shape] — обхваты. */
fun Canvas.drawBodyFront(colorOf: (Muscle) -> Int, bodyColor: Int, gapColor: Int, female: Boolean, shape: BodyShape? = null) =
    drawFigure(
        back = false, colorOf = colorOf, bodyColor = bodyColor, gapColor = gapColor,
        selected = null, selectedColor = 0, female = female, shape = shape,
    )

/** Женский силуэт на схемах — по настройке «Схема мышц». */
val LocalFemaleBody = staticCompositionLocalOf { false }

/**
 * Тело спереди ([back] = false) или сзади с мышцами, окрашенными через [colorOf].
 * [bodyColor] — силуэт, [gapColor] — тонкие промежутки между мышцами (цвет фона карточки).
 * [selected] обводится [selectedColor]; [onTap] — нажатие на мышцу.
 */
@Composable
internal fun BodyFigure(
    back: Boolean,
    colorOf: (Muscle) -> Color,
    bodyColor: Color,
    gapColor: Color,
    modifier: Modifier = Modifier,
    selected: Muscle? = null,
    selectedColor: Color = Color.Black,
    onTap: ((Muscle) -> Unit)? = null,
    female: Boolean = LocalFemaleBody.current,
    zoom: BodyZoom? = null,
) {
    val latestTap by rememberUpdatedState(onTap)
    val input = if (onTap == null) Modifier else {
        val label = stringResource(if (back) R.string.muscles_back else R.string.muscles_front)
        val visible = if (back) BACK_MUSCLES else FRONT_MUSCLES
        val current = selected?.takeIf { it in visible }?.let { muscleName(it) }
        val actions = Muscle.displayOrder.filter { it in visible }.map { muscle ->
            CustomAccessibilityAction(muscleName(muscle)) { latestTap?.invoke(muscle); true }
        }
        Modifier.figureInput(back, female, zoom) { latestTap?.invoke(it) }.semantics {
            contentDescription = label
            if (current != null) stateDescription = current
            customActions = actions
        }
    }
    val frame = if (zoom == null) modifier.aspectRatio(.5f) else modifier
    Canvas(frame.clipToBounds().then(input)) {
        val viewport = FigureViewport(size.width, size.height)
        drawIntoCanvas { c ->
            val canvas = c.nativeCanvas
            canvas.save()
            canvas.translate(viewport.origin.x, viewport.origin.y)
            canvas.scale(viewport.unit, viewport.unit)
            if (zoom != null) {
                canvas.translate(zoom.offset.x, zoom.offset.y)
                canvas.scale(zoom.scale, zoom.scale)
            }
            canvas.drawFigure(
                back = back,
                colorOf = { colorOf(it).toArgb() },
                bodyColor = bodyColor.toArgb(),
                gapColor = gapColor.toArgb(),
                selected = selected,
                selectedColor = selectedColor.toArgb(),
                female = female,
            )
            canvas.restore()
        }
    }
}

/**
 * Тело спереди и сзади рядом одной картинкой — для виджета (там нет Compose).
 * [colorOf] — цвет мышцы (ARGB), [height] — высота картинки в пикселях.
 */
fun renderBodyBitmap(
    colorOf: (Muscle) -> Int,
    bodyColor: Int,
    gapColor: Int,
    height: Int,
    female: Boolean = false,
): android.graphics.Bitmap {
    val scale = height / 200f
    val gap = 12f
    val bitmap = android.graphics.Bitmap.createBitmap(((200 + gap) * scale).toInt(), height, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    listOf(false, true).forEachIndexed { i, back ->
        canvas.save()
        canvas.translate(i * (100 + gap) * scale, 0f)
        canvas.scale(scale, scale)
        canvas.drawFigure(back, colorOf, bodyColor, gapColor, selected = null, selectedColor = 0, female = female)
        canvas.restore()
    }
    return bitmap
}

package com.sonnik.topower.domain

import com.sonnik.topower.data.HR_ZONE_COUNT
import com.sonnik.topower.data.WatchActivityEntity
import com.sonnik.topower.data.WorkoutEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

/** Шаг сетки кривой пульса: одна секунда. */
const val HR_STEP_MS = 1000

/** Разрыв между отсчётами больше этого — пульс считается неизвестным, а не «тем же». */
const val HR_MAX_GAP_MS = 15_000L

/** Потолок длины кривой: сутки посекундно. Тренировка длиннее — значит, файл испорчен. */
const val MAX_SERIES_POINTS = 86_400

/**
 * Пульс тренировки на ровной сетке: [bpm][i] — пульс в момент `startAt + i × stepMs`,
 * 0 — отсчёта не было. Часы пишут отсчёты то чаще, то реже, поэтому кривая приводится к сетке.
 */
class HrSeries(val startAt: Long, val stepMs: Int, val bpm: ByteArray) {
    val durationMs: Long
        get() = bpm.size.toLong() * stepMs

    fun at(timeMs: Long): Int? {
        val index = ((timeMs - startAt) / stepMs).toInt()
        val value = bpm.getOrNull(index)?.toInt()?.and(0xFF) ?: return null
        return value.takeIf { it > 0 }
    }

    /** Значимые отсчёты; байт читается как беззнаковый, иначе пульс от 128 выглядел бы отрицательным. */
    private fun samples(): List<Int> = bpm.map { it.toInt() and 0xFF }.filter { it > 0 }

    fun average(): Int? = samples().takeIf { it.isNotEmpty() }?.let { it.average().roundToInt() }

    fun maximum(): Int? = samples().maxOrNull()

    /** Секунды в зонах 1–5 по доле от максимума — зоны Garmin по умолчанию: 60, 70, 80, 90 %. */
    fun zoneSeconds(maxHr: Int): IntArray {
        val zones = DoubleArray(HR_ZONE_COUNT)
        if (maxHr <= 0) return IntArray(HR_ZONE_COUNT)
        val seconds = stepMs / 1000.0
        for (value in samples()) {
            val percent = value * 100.0 / maxHr
            val zone = when {
                percent >= 90 -> 4
                percent >= 80 -> 3
                percent >= 70 -> 2
                percent >= 60 -> 1
                else -> 0
            }
            zones[zone] += seconds
        }
        return zones.map { it.roundToInt() }.toIntArray()
    }

    /**
     * Точка для графика на каждые [perPoint] отсчётов: среднее по отсчётам окна, где пульс был.
     * Кривая тренировки — тысячи точек, рисовать и выбирать их все незачем.
     */
    fun chartPoints(perPoint: Int): List<Pair<Long, Int>> {
        if (perPoint <= 1) {
            return bpm.indices.mapNotNull { i -> (bpm[i].toInt() and 0xFF).takeIf { it > 0 }?.let { startAt + i.toLong() * stepMs to it } }
        }
        val out = ArrayList<Pair<Long, Int>>()
        var last: Int? = null
        for (from in bpm.indices step perPoint) {
            val window = (from until minOf(from + perPoint, bpm.size)).map { bpm[it].toInt() and 0xFF }.filter { it > 0 }
            // Разрыв: тянем последний известный пульс, чтобы линия оставалась линией.
            val value = if (window.isEmpty()) last ?: continue else window.average().roundToInt()
            last = value
            out += startAt + from.toLong() * stepMs to value
        }
        return out
    }
}

/** Отсчёты часов приводятся к ровной сетке: между отсчётами держится предыдущее значение. */
fun resampleHeartRate(
    samples: List<Pair<Long, Int>>,
    stepMs: Int = HR_STEP_MS,
    maxGapMs: Long = HR_MAX_GAP_MS,
): HrSeries? {
    val sorted = samples.filter { it.second > 0 }.sortedBy { it.first }
    if (sorted.isEmpty()) return null
    val start = sorted.first().first
    val count = ((sorted.last().first - start) / stepMs).toInt() + 1
    // Отсчёты приходят из скачанного файла: испорченная метка времени не должна просить гигабайты.
    if (count > MAX_SERIES_POINTS) return null
    val bpm = ByteArray(count)
    var lastValue = 0
    var lastTime = Long.MIN_VALUE / 4
    var next = 0
    for (grid in 0 until count) {
        val time = start + grid.toLong() * stepMs
        while (next < sorted.size && sorted[next].first <= time) {
            lastValue = sorted[next].second
            lastTime = sorted[next].first
            next++
        }
        if (time - lastTime <= maxGapMs) bpm[grid] = lastValue.toByte()
    }
    return HrSeries(start, stepMs, bpm)
}

/** Восстановление пульса после подхода: пик вокруг его сохранения и пульс через минуту. */
data class HrRecovery(val peak: Int, val after: Int) {
    /** На сколько упал пульс. */
    val drop: Int
        get() = peak - after
}

/**
 * Восстановление пульса по каждому подходу. [setTimes] — моменты сохранения подходов: подход
 * заносят позже, чем он закончен, поэтому пик ищется за две минуты до сохранения и чуть после;
 * затем берётся пульс через [windowSec]. Подходы, около которых отсчётов не было, пропускаются.
 */
fun hrRecovery(series: HrSeries, setTimes: List<Long>, windowSec: Int = 60): List<HrRecovery> =
    setTimes.sorted().mapNotNull { time ->
        val peak = (-120..15).mapNotNull { series.at(time + it * 1000L) }.maxOrNull() ?: return@mapNotNull null
        val after = (windowSec - 5..windowSec + 5).mapNotNull { series.at(time + it * 1000L) }.minOrNull() ?: return@mapNotNull null
        HrRecovery(peak, after)
    }

/** Середина значений; null — значений нет. */
fun medianOf(values: List<Int>): Int? {
    if (values.isEmpty()) return null
    val sorted = values.sorted()
    val mid = sorted.size / 2
    return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2
}

/** Зонная нагрузка Эдвардса: минуты в зоне × номер зоны (1–5). */
fun zoneLoad(zoneSeconds: List<Int>): Int =
    zoneSeconds.take(HR_ZONE_COUNT).mapIndexed { i, seconds -> seconds / 60.0 * (i + 1) }.sum().roundToInt()

data class WeekLoad(val weekStart: LocalDate, val points: Int)

/**
 * Недельная нагрузка по пульсу — ровно [weeks] недель, последняя текущая. Считаются тренировки
 * с зонами пульса и активности часов ([activities]), у которых есть зоны: привязанная к тренировке
 * активность уже входит в неё, внесённая руками пульса не имеет.
 */
fun weeklyLoad(
    workouts: List<WorkoutEntity>,
    activities: List<WatchActivityEntity>,
    today: LocalDate,
    zone: ZoneId,
    weeks: Int = 12,
): List<WeekLoad> {
    val thisWeek = weekStart(today)
    val byWeek = HashMap<LocalDate, Int>()
    fun add(startAt: Long, zones: List<Int>) {
        val week = weekStart(Instant.ofEpochMilli(startAt).atZone(zone).toLocalDate())
        byWeek[week] = (byWeek[week] ?: 0) + zoneLoad(zones)
    }
    workouts.forEach { workout -> workout.hrZoneSeconds?.let { add(workout.startedAt, it) } }
    val linked = workouts.mapNotNull { it.garminActivityId }.toSet()
    activities.filter { it.id !in linked && !it.manual }.forEach { activity ->
        activity.hrZoneSeconds?.let { add(activity.startAt, it) }
    }
    return (weeks - 1 downTo 0).map { back ->
        val start = thisWeek.minusWeeks(back.toLong())
        WeekLoad(start, byWeek[start] ?: 0)
    }
}

/** На сколько процентов последняя полная неделя тяжелее предыдущей, если тяжелее больше чем на треть. */
fun loadIncrease(weeks: List<WeekLoad>): Int? {
    if (weeks.size < 3) return null
    val current = weeks[weeks.size - 2].points
    val previous = weeks[weeks.size - 3].points
    if (previous <= 0 || current <= previous * 1.3) return null
    return ((current - previous) * 100.0 / previous).roundToInt()
}

/** Доля среднего пульса тренировки от максимума, %; null — максимума или пульса нет. */
fun intensityPercent(avgHr: Int?, maxHr: Int?): Int? =
    if (avgHr == null || avgHr <= 0 || maxHr == null || maxHr <= 0) null else (avgHr * 100.0 / maxHr).roundToInt()

/**
 * Срок восстановления мышц по интенсивности тренировки. До 60 % от максимума хватает обычных
 * 48 часов; дальше — как «Тяжело» и «На пределе» в вопросе о нагрузке.
 */
fun suggestedRecoveryHours(intensityPercent: Int): Int? = when {
    intensityPercent >= 75 -> 96
    intensityPercent >= 60 -> 72
    else -> null
}

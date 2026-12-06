package com.sonnik.topower.garmin

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset

/**
 * Разбор ответов Garmin Connect Personal API — org.json, как и остальные сетевые ответы
 * приложения. Чистые функции: проверяются на примерах ответов. Незнакомые и отсутствующие
 * поля не мешают — у часов разных моделей набор показателей отличается.
 */
object GarminJson {
    private const val ZONE_COUNT = 5

    fun activities(json: String): List<GarminActivity> = objects(JSONArray(json)).mapNotNull(::activity)

    private fun activity(o: JSONObject): GarminActivity? {
        val id = o.optLong("activityId", 0L)
        if (id == 0L) return null
        val start = o.optLong("beginTimestamp", 0L).takeIf { it > 0L }
            ?: garminTime(o.optString("startTimeGMT")) ?: return null
        val elapsed = o.optDouble("elapsedDuration", 0.0).takeIf { it > 0.0 }
            ?: o.optDouble("duration", 0.0)
        val zones = (1..ZONE_COUNT).map { z -> o.optDouble("hrTimeInZone_$z", Double.NaN) }
        return GarminActivity(
            id = id,
            start = start,
            elapsedSec = elapsed,
            avgHr = bpm(o, "averageHR"),
            maxHr = bpm(o, "maxHR"),
            calories = o.optDouble("calories", Double.NaN).takeIf { !it.isNaN() && it >= 0.0 }?.toInt(),
            typeKey = o.optJSONObject("activityType")?.optString("typeKey")?.takeIf { it.isNotBlank() },
            hrZones = zones.takeIf { values -> values.all { !it.isNaN() } }?.map { it.toInt() },
            manual = o.optBoolean("isManualActivity", false) || o.optBoolean("manualActivity", false),
        )
    }

    /** Ответ dailysummaries: {data: […]} — по записи на сутки. */
    fun days(json: String): List<GarminDay> = objects(JSONObject(json).optJSONArray("data")).mapNotNull { o ->
        GarminDay(
            date = date(o.optString("calendarDate")) ?: return@mapNotNull null,
            steps = o.optJSONObject("movement")?.optJSONObject("steps")?.let { int(it, "value") },
            restingHr = o.optJSONObject("heartRate")?.let { int(it, "restingValue") },
            avgStress = o.optJSONObject("stress")?.let { int(it, "avgLevel") },
            bodyBatteryMax = o.optJSONObject("bodyBattery")?.let { int(it, "maxValue") },
            bodyBatteryEnd = o.optJSONObject("bodyBattery")?.let { int(it, "endOfDayValue") },
            activeKcal = o.optJSONObject("calories")?.let { int(it, "burnedActive") },
        )
    }

    fun sleep(json: String): List<GarminSleep> = objects(JSONArray(json)).mapNotNull { o ->
        val day = date(o.optString("calendarDate")) ?: return@mapNotNull null
        val sleepSec = int(o, "sleepTimeSeconds")
        val napSec = int(o, "napTimeSeconds")
        // Пустая запись — часов не было на руке.
        if ((sleepSec ?: 0) <= 0 && (napSec ?: 0) <= 0) return@mapNotNull null
        GarminSleep(
            date = day,
            start = garminTime(o.optString("sleepStartTimestampGMT")),
            end = garminTime(o.optString("sleepEndTimestampGMT")),
            sleepSec = sleepSec?.takeIf { it > 0 },
            deepSec = int(o, "deepSleepSeconds"),
            lightSec = int(o, "lightSleepSeconds"),
            remSec = int(o, "remSleepSeconds"),
            awakeSec = int(o, "awakeSleepSeconds"),
            napSec = napSec,
            score = o.optJSONObject("sleepScores")?.optJSONObject("overall")?.let { int(it, "value") },
        )
    }

    /** Ответ hrv/daily: {hrvSummaries: […]} — по записи на сутки. */
    fun hrv(json: String): List<GarminHrv> = objects(JSONObject(json).optJSONArray("hrvSummaries")).mapNotNull { o ->
        GarminHrv(
            date = date(o.optString("calendarDate")) ?: return@mapNotNull null,
            lastNight = int(o, "lastNightAvg"),
            status = o.optString("status").takeIf { it.isNotBlank() && it != "NONE" },
        )
    }

    /** Настройки зон: запись вида спорта DEFAULT, иначе первая. */
    fun hrZones(json: String): GarminHrZones? = objects(JSONArray(json)).let { all ->
        val o = all.firstOrNull { it.optString("sport") == "DEFAULT" } ?: all.firstOrNull() ?: return null
        val floors = (1..ZONE_COUNT).mapNotNull { int(o, "zone${it}Floor") }
        val maxHr = int(o, "maxHeartRateUsed")?.takeIf { it > 0 }
            ?: floors.lastOrNull()?.let { it * 100 / 90 }
            ?: return null
        GarminHrZones(maxHr = maxHr, restingHr = int(o, "restingHeartRateUsed")?.takeIf { it > 0 }, zoneFloors = floors)
    }

    private fun objects(array: JSONArray?): List<JSONObject> =
        array?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()

    /** Целое поле; null, если его нет или оно null — ноль здесь настоящее значение. */
    private fun int(o: JSONObject, name: String): Int? = if (!o.has(name) || o.isNull(name)) null else o.optInt(name)

    /** Пульс: ноль и пропуски означают «не измерен». */
    private fun bpm(o: JSONObject, name: String): Int? = o.optDouble(name, Double.NaN).takeIf { !it.isNaN() && it > 0.0 }?.toInt()

    private fun date(text: String): LocalDate? = runCatching { LocalDate.parse(text.trim()) }.getOrNull()

    /**
     * Время из ответа Garmin: epoch millis числом или строкой, «2026-12-05 22:13:00», ISO с зоной
     * или ISO без зоны — такая запись считается UTC (поля с суффиксом GMT).
     */
    fun garminTime(text: String): Long? {
        val s = text.trim()
        if (s.isEmpty() || s == "null") return null
        s.toLongOrNull()?.let { return it }
        runCatching { OffsetDateTime.parse(s) }.getOrNull()?.let { return it.toInstant().toEpochMilli() }
        runCatching { LocalDateTime.parse(s) }.getOrNull()?.let { return it.toInstant(ZoneOffset.UTC).toEpochMilli() }
        runCatching { LocalDateTime.parse(s.replace(' ', 'T')) }.getOrNull()
            ?.let { return it.toInstant(ZoneOffset.UTC).toEpochMilli() }
        return null
    }
}

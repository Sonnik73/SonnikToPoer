package com.sonnik.topower.garmin

import com.sonnik.topower.data.HealthDayEntity
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import kotlin.math.roundToInt

/**
 * Разбор ответов Garmin Connect Personal API — org.json, как и остальные сетевые ответы
 * приложения. Чистые функции: проверяются на примерах ответов. Незнакомые и отсутствующие
 * поля не мешают — у часов разных моделей набор показателей отличается.
 */
object GarminJson {
    private const val ZONE_COUNT = 5

    /** С такого числа метка времени — эпоха, а не секунды от начала отчётного окна. */
    private const val EPOCH_SECONDS_MIN = 100_000_000L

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
            calories = nonNegative(o, "calories")?.toInt(),
            typeKey = o.optJSONObject("activityType")?.optString("typeKey")?.takeIf { it.isNotBlank() },
            hrZones = zones.takeIf { values -> values.all { !it.isNaN() } }?.map { it.toInt() },
            manual = o.optBoolean("isManualActivity", false) || o.optBoolean("manualActivity", false),
            name = o.optString("activityName").takeIf { it.isNotBlank() },
            movingSec = nonNegative(o, "movingDuration")?.takeIf { it > 0.0 }?.roundToInt(),
            distanceM = nonNegative(o, "distance")?.roundToInt(),
            elevationGainM = nonNegative(o, "elevationGain")?.roundToInt(),
            avgSpeedMps = nonNegative(o, "averageSpeed"),
            maxSpeedMps = nonNegative(o, "maxSpeed"),
            steps = int(o, "steps")?.takeIf { it > 0 },
            aerobicTe = nonNegative(o, "aerobicTrainingEffect")?.takeIf { it > 0.0 },
            anaerobicTe = nonNegative(o, "anaerobicTrainingEffect")?.takeIf { it > 0.0 },
            trainingLoad = nonNegative(o, "activityTrainingLoad")?.takeIf { it > 0.0 },
            avgStress = nonNegative(o, "avgStress")?.roundToInt(),
            batteryDrained = int(o, "differenceBodyBattery"),
        )
    }

    /** Ответ dailysummaries: {data: […]} — по записи на сутки. */
    fun days(json: String): List<HealthDayEntity> = objects(JSONObject(json).optJSONArray("data")).mapNotNull { o ->
        HealthDayEntity(
            date = day(o.optString("calendarDate")) ?: return@mapNotNull null,
            steps = group(o, "movement", "steps") { int(it, "value") },
            stepGoal = group(o, "movement", "steps") { int(it, "goal") },
            distanceM = group(o, "movement", "steps") { nonNegative(it, "distanceInMeters")?.roundToInt() },
            floorsUp = group(o, "movement", "floorsAscended") { int(it, "value") },
            floorsDown = group(o, "movement", "floorsDescended") { int(it, "value") },
            activeKcal = group(o, "calories") { int(it, "burnedActive") },
            restingKcal = group(o, "calories") { int(it, "burnedResting") },
            totalKcal = group(o, "calories") { int(it, "burnedTotal") },
            restingHr = group(o, "heartRate") { int(it, "restingValue") },
            minHr = group(o, "heartRate") { int(it, "minValue") },
            maxHr = group(o, "heartRate") { int(it, "maxValue") },
            moderateMin = group(o, "intensityMinutes") { int(it, "moderate") },
            vigorousMin = group(o, "intensityMinutes") { int(it, "vigorous") },
            avgStress = group(o, "stress") { int(it, "avgLevel") },
            maxStress = group(o, "stress") { int(it, "maxLevel") },
            stressQualifier = group(o, "stress") { text(it, "qualifier")?.takeIf { q -> q != "UNKNOWN" } },
            restStressMin = group(o, "stress") { minutes(it, "restDurationInMillis", 1) },
            highStressMin = group(o, "stress") { minutes(it, "highStressDurationInMillis", 1) },
            bodyBatteryMax = group(o, "bodyBattery") { int(it, "maxValue") },
            bodyBatteryEnd = group(o, "bodyBattery") { int(it, "endOfDayValue") },
            bodyBatteryMin = group(o, "bodyBattery") { int(it, "minValue") },
            bodyBatteryLatest = group(o, "bodyBattery") { int(it, "latestValue") },
            bodyBatteryCharged = group(o, "bodyBattery") { int(it, "chargedValue") },
            bodyBatteryDrained = group(o, "bodyBattery") { int(it, "drainedValue") },
            respirationAvg = group(o, "respiration") { int(it, "avgValue") },
            respirationMin = group(o, "respiration") { int(it, "minValue") },
            respirationMax = group(o, "respiration") { int(it, "maxValue") },
            spo2Avg = group(o, "pulseOx") { int(it, "avgValue") },
            spo2Min = group(o, "pulseOx") { int(it, "minValue") },
            waterMl = group(o, "hydration") { int(it, "consumedInFractionalMl") },
            waterGoalMl = group(o, "hydration") { int(it, "goalInMl") },
        )
    }

    /** Сон ночи, закончившейся в этот день; пустая запись — часов не было на руке. */
    fun sleep(json: String): List<HealthDayEntity> = objects(JSONArray(json)).mapNotNull { o ->
        val sleepSec = int(o, "sleepTimeSeconds")
        val napSec = int(o, "napTimeSeconds")
        if ((sleepSec ?: 0) <= 0 && (napSec ?: 0) <= 0) return@mapNotNull null
        HealthDayEntity(
            date = day(o.optString("calendarDate")) ?: return@mapNotNull null,
            sleepStartAt = garminTime(o.optString("sleepStartTimestampGMT")),
            sleepEndAt = garminTime(o.optString("sleepEndTimestampGMT")),
            sleepSec = sleepSec?.takeIf { it > 0 },
            deepSec = int(o, "deepSleepSeconds"),
            lightSec = int(o, "lightSleepSeconds"),
            remSec = int(o, "remSleepSeconds"),
            awakeSec = int(o, "awakeSleepSeconds"),
            napSec = napSec,
            sleepScore = o.optJSONObject("sleepScores")?.optJSONObject("overall")?.let { int(it, "value") },
            sleepScores = sleepScores(o.optJSONObject("sleepScores")),
            awakeCount = int(o, "awakeCount"),
            sleepHr = bpm(o, "avgHeartRate"),
            sleepStress = nonNegative(o, "avgSleepStress")?.roundToInt(),
            sleepSpo2 = nonNegative(o, "averageSpO2Value")?.roundToInt(),
            sleepSpo2Min = int(o, "lowestSpO2Value"),
            sleepRespiration = nonNegative(o, "averageRespirationValue")?.roundToInt(),
            sleepNeedMin = o.optJSONObject("sleepNeed")?.let { int(it, "actual") },
        )
    }

    /** Ответ hrv/daily: {hrvSummaries: […]} — по записи на сутки. */
    fun hrv(json: String): List<HealthDayEntity> = objects(JSONObject(json).optJSONArray("hrvSummaries")).mapNotNull { o ->
        val baseline = o.optJSONObject("baseline")
        HealthDayEntity(
            date = day(o.optString("calendarDate")) ?: return@mapNotNull null,
            hrv = int(o, "lastNightAvg")?.takeIf { it > 0 },
            hrvWeek = int(o, "weeklyAvg")?.takeIf { it > 0 },
            hrvBalancedLow = baseline?.let { int(it, "balancedLow") },
            hrvBalancedHigh = baseline?.let { int(it, "balancedUpper") },
            hrvStatus = o.optString("status").takeIf { it.isNotBlank() && it != "NONE" && it != "INVALID" },
        )
    }

    /** Оценки сна по составляющим — «имя: балл»; какие именно составляющие, у разных часов свой набор. */
    private fun sleepScores(scores: JSONObject?): String? {
        if (scores == null) return null
        val out = JSONObject()
        scores.keys().forEach { name -> scores.optJSONObject(name)?.let { int(it, "value") }?.let { out.put(name, it) } }
        return out.takeIf { it.length() > 0 }?.toString()
    }

    /** Ответ usersummary/daily за одну дату: время по подвижности и Body Battery на момент пробуждения. */
    fun dayDetail(json: String): HealthDayEntity? {
        val o = JSONObject(json)
        return HealthDayEntity(
            date = day(o.optString("calendarDate")) ?: return null,
            sedentaryMin = minutes(o, "sedentarySeconds", 1000),
            activeMin = minutes(o, "activeSeconds", 1000),
            highlyActiveMin = minutes(o, "highlyActiveSeconds", 1000),
            bodyBatteryAtWake = int(o, "bodyBatteryAtWakeTime"),
        )
    }

    /** Ответ weight/range: по записи на сутки с последним взвешиванием. */
    fun weight(json: String): List<HealthDayEntity> =
        objects(JSONObject(json).optJSONArray("dailyWeightSummaries")).mapNotNull { o ->
            val w = o.optJSONObject("latestWeight") ?: return@mapNotNull null
            HealthDayEntity(
                date = day(o.optString("summaryDate")) ?: return@mapNotNull null,
                weightKg = positive(w, "weight"),
                bmi = positive(w, "bmi"),
                bodyFatPct = positive(w, "bodyFat"),
                muscleKg = positive(w, "muscleMass"),
            )
        }

    /**
     * Ответ fitnessage на дату; null — Garmin возраст не считает. По документации это массив
     * с одной записью, настоящий сервер отдаёт саму запись — понимаем и то, и другое.
     */
    fun fitnessAge(json: String, date: LocalDate): HealthDayEntity? {
        val text = json.trim()
        val o = if (text.startsWith("[")) objects(JSONArray(text)).firstOrNull() else runCatching { JSONObject(text) }.getOrNull()
        o ?: return null
        val reason = o.optString("invalidReason")
        if (reason.isNotBlank() && reason != "NONE") return null
        return HealthDayEntity(
            date = date.toString(),
            fitnessAge = positive(o, "fitnessAge") ?: return null,
            fitnessAgeGoal = positive(o, "achievableFitnessAge"),
            fitnessAgeChrono = int(o, "chronologicalAge"),
        )
    }

    /** Ответ dailyHeartRate за сутки: отсчёты «время, пульс» по возрастанию времени. */
    fun dayHeartRate(json: String): List<Pair<Long, Int>> {
        val o = JSONObject(json)
        val columns = columns(o.optJSONArray("heartRateValueDescriptors"), "index", "key")
        val timeAt = columns["timestamp"] ?: 0
        val hrAt = columns["heartrate"] ?: 1
        return rows(o.optJSONArray("heartRateValues")).mapNotNull { row ->
            val time = epochMillis(number(row.opt(timeAt)) ?: return@mapNotNull null) ?: return@mapNotNull null
            val hr = number(row.opt(hrAt))?.takeIf { it > 0.0 && it < 300.0 }?.roundToInt() ?: return@mapNotNull null
            time to hr
        }.sortedBy { it.first }
    }

    /** Ответ bodyBattery/reports/daily: по записи на сутки с отсчётами «время, уровень». */
    fun bodyBattery(json: String): List<GarminBatteryCurve> = objects(JSONArray(json)).mapNotNull { o ->
        val columns = columns(o.optJSONArray("bodyBatteryValueDescriptorDTOList"), "bodyBatteryValueDescriptorIndex", "bodyBatteryValueDescriptorKey")
        val timeAt = columns["timestamp"] ?: 0
        val levelAt = columns["bodyBatteryLevel"] ?: 1
        val windowStart = garminTime(o.optString("startTimestampGMT")) ?: 0L
        GarminBatteryCurve(
            date = localDate(o.optString("date")) ?: return@mapNotNull null,
            samples = rows(o.optJSONArray("bodyBatteryValuesArray")).mapNotNull { row ->
                val raw = number(row.opt(timeAt)) ?: return@mapNotNull null
                // Малые числа — секунды от начала отчётного окна; без него время не восстановить.
                if (raw < EPOCH_SECONDS_MIN && windowStart == 0L) return@mapNotNull null
                val level = number(row.opt(levelAt))?.takeIf { it in 0.0..100.0 }?.roundToInt() ?: return@mapNotNull null
                sampleTime(raw, windowStart) to level
            }.sortedBy { it.first },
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

    /** Срок из ответа «слишком много запросов»: поле retryInSeconds (секунды); null — Garmin его не назвал. */
    fun retrySeconds(text: String): Long? =
        runCatching { JSONObject(text).optLong("retryInSeconds") }.getOrNull()?.takeIf { it > 0L }

    private fun objects(array: JSONArray?): List<JSONObject> =
        array?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()

    /** Строки «массива массивов», которым Garmin отдаёт отсчёты. */
    private fun rows(array: JSONArray?): List<JSONArray> =
        array?.let { a -> (0 until a.length()).mapNotNull { a.optJSONArray(it) } }.orEmpty()

    /** Номера колонок отсчётов по их описанию: «имя колонки» → индекс. */
    private fun columns(descriptors: JSONArray?, indexKey: String, nameKey: String): Map<String, Int> =
        objects(descriptors).mapNotNull { d -> int(d, indexKey)?.let { d.optString(nameKey) to it } }.toMap()

    /**
     * Время отсчёта, epoch millis: Garmin пишет эпоху то секундами, то миллисекундами.
     * null — число слишком мало, чтобы быть эпохой.
     */
    fun epochMillis(raw: Double): Long? = when {
        raw >= 1e11 -> raw.toLong()
        raw >= EPOCH_SECONDS_MIN -> (raw * 1000).toLong()
        else -> null
    }

    /** Время отсчёта Body Battery: эпоха либо секунды от начала отчётного окна. */
    private fun sampleTime(raw: Double, windowStart: Long): Long = epochMillis(raw) ?: (windowStart + raw * 1000).toLong()

    /** Вложенная группа ответа и одно её поле. */
    private inline fun <T> group(o: JSONObject, vararg path: String, read: (JSONObject) -> T): T? {
        var current: JSONObject? = o
        path.forEach { key -> current = current?.optJSONObject(key) }
        return current?.let(read)
    }

    /** Целое поле; null, если его нет или оно null — ноль здесь настоящее значение. */
    private fun int(o: JSONObject, name: String): Int? = if (!o.has(name) || o.isNull(name)) null else o.optInt(name)

    private fun text(o: JSONObject, name: String): String? = o.optString(name).takeIf { it.isNotBlank() }

    /** Число не меньше нуля; null — поля нет или оно null. */
    private fun nonNegative(o: JSONObject, name: String): Double? =
        o.optDouble(name, Double.NaN).takeIf { !it.isNaN() && it >= 0.0 }

    private fun positive(o: JSONObject, name: String): Double? = nonNegative(o, name)?.takeIf { it > 0.0 }

    /** Длительность в миллисекундах — минутами, округлённо. */
    private fun minutes(o: JSONObject, name: String, unitMs: Int): Int? =
        int(o, name)?.let { (it.toDouble() * unitMs / 60_000.0).roundToInt() }

    /** Число из элемента массива отсчётов: приходит и числом, и строкой. */
    private fun number(value: Any?): Double? = when (value) {
        is Number -> value.toDouble()
        is String -> value.trim().toDoubleOrNull()
        else -> null
    }

    /** Пульс: ноль и пропуски означают «не измерен». */
    private fun bpm(o: JSONObject, name: String): Int? = positive(o, name)?.takeIf { it < 300.0 }?.roundToInt()

    private fun day(text: String): String? = localDate(text)?.toString()

    private fun localDate(text: String): LocalDate? = runCatching { LocalDate.parse(text.trim()) }.getOrNull()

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

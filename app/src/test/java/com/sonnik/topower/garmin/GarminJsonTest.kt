package com.sonnik.topower.garmin

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sonnik.topower.data.hasData
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneOffset

/** Разбор ответов Personal API на примерах из документации Garmin. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class GarminJsonTest {
    @Test fun activitiesReadSummaryAndZones() {
        val json = """
            [
              {"activityId": 12345678901, "activityName": "Силовая тренировка", "activityType": {"typeId": 213, "typeKey": "strength_training", "parentTypeId": 29},
               "startTimeGMT": "2026-12-04 17:58:12", "beginTimestamp": 1796407092000,
               "duration": 3612.0, "elapsedDuration": 3900.0, "movingDuration": 3500.0, "distance": 1200.0, "elevationGain": 12.5,
               "averageSpeed": 0.34, "maxSpeed": 1.2, "steps": 410,
               "calories": 431.0, "averageHR": 128.0, "maxHR": 165.0,
               "aerobicTrainingEffect": 2.3, "anaerobicTrainingEffect": 1.1, "activityTrainingLoad": 120.0,
               "avgStress": 40.0, "differenceBodyBattery": -18,
               "hrTimeInZone_1": 602.0, "hrTimeInZone_2": 1203.0, "hrTimeInZone_3": 901.0, "hrTimeInZone_4": 300.0, "hrTimeInZone_5": 6.0,
               "totalSets": 12, "isManualActivity": false},
              {"activityId": 99, "activityType": {"typeKey": "walking"}, "startTimeGMT": "2026-12-03 08:00:00", "elapsedDuration": 1800.0,
               "averageHR": null, "maxHR": null, "calories": null, "isManualActivity": true}
            ]
        """.trimIndent()
        val acts = GarminJson.activities(json)
        assertEquals(2, acts.size)
        val a = acts[0]
        assertEquals(12345678901L, a.id)
        assertEquals(1796407092000L, a.start)
        assertEquals(3900.0, a.elapsedSec, 1e-9)
        assertEquals(128, a.avgHr)
        assertEquals(165, a.maxHr)
        assertEquals(431, a.calories)
        assertEquals("strength_training", a.typeKey)
        assertEquals(listOf(602, 1203, 901, 300, 6), a.hrZones)
        assertFalse(a.manual)
        // Всё остальное, что часы записали об активности.
        assertEquals("Силовая тренировка", a.name)
        assertEquals(3500, a.movingSec)
        assertEquals(1200, a.distanceM)
        assertEquals(13, a.elevationGainM)
        assertEquals(0.34, a.avgSpeedMps!!, 1e-12)
        assertEquals(1.2, a.maxSpeedMps!!, 1e-12)
        assertEquals(410, a.steps)
        assertEquals(2.3, a.aerobicTe!!, 1e-12)
        assertEquals(1.1, a.anaerobicTe!!, 1e-12)
        assertEquals(120.0, a.trainingLoad!!, 1e-12)
        assertEquals(40, a.avgStress)
        assertEquals(-18, a.batteryDrained)

        val stored = a.toEntity()
        assertEquals("602,1203,901,300,6", stored.hrZones)
        assertEquals(listOf(602, 1203, 901, 300, 6), stored.hrZoneSeconds)
        assertEquals(3900, stored.elapsedSec)
        assertNull(acts[1].avgHr)
        assertNull(acts[1].calories)
        assertNull(acts[1].hrZones)
        assertNull(acts[1].movingSec)
        assertEquals(true, acts[1].manual)
    }

    /** Без beginTimestamp начало читается из времени по Гринвичу. */
    @Test fun activityStartFallsBackToGmtString() {
        val acts = GarminJson.activities("""[{"activityId": 5, "startTimeGMT": "2026-12-04 17:58:12", "elapsedDuration": 60.0}]""")
        assertEquals(acts[0].start, LocalDate.parse("2026-12-04").atTime(17, 58, 12).atZone(ZoneOffset.UTC).toInstant().toEpochMilli())
    }

    /** Суточная сводка: все группы ответа — по своим полям суток. */
    @Test fun daysReadAllGroups() {
        val json = """
            {"data": [
              {"calendarDate": "2026-12-04", "includesWellnessData": true,
               "movement": {"steps": {"value": 8123, "goal": 10000, "distanceInMeters": 6123.0},
                            "floorsAscended": {"value": 6, "goal": 10, "distanceInMeters": 16.5}, "floorsDescended": {"value": 4}},
               "calories": {"burnedResting": 1880, "burnedActive": 420, "burnedTotal": 2300},
               "heartRate": {"minValue": 48, "maxValue": 171, "restingValue": 54, "alertCount": 0},
               "intensityMinutes": {"goal": 150, "moderate": 22, "vigorous": 5},
               "stress": {"avgLevel": 27, "maxLevel": 85, "qualifier": "balanced",
                          "restDurationInMillis": 25200000, "highStressDurationInMillis": 1800000},
               "bodyBattery": {"minValue": 15, "maxValue": 93, "endOfDayValue": 31, "chargedValue": 78, "drainedValue": 140, "latestValue": 31},
               "hydration": {"goalInMl": 2500, "consumedInFractionalMl": 1400.0},
               "respiration": {"avgValue": 15, "maxValue": 19, "minValue": 12},
               "pulseOx": {"avgValue": 97, "minValue": 94}},
              {"calendarDate": "2026-12-03", "includesWellnessData": false, "movement": {"steps": {"value": 0, "goal": 10000}}}
            ]}
        """.trimIndent()
        val days = GarminJson.days(json)
        assertEquals(2, days.size)
        val d = days[0]
        assertEquals("2026-12-04", d.date)
        assertEquals(8123, d.steps)
        assertEquals(10000, d.stepGoal)
        assertEquals(6123, d.distanceM)
        assertEquals(6, d.floorsUp)
        assertEquals(4, d.floorsDown)
        assertEquals(420, d.activeKcal)
        assertEquals(1880, d.restingKcal)
        assertEquals(2300, d.totalKcal)
        assertEquals(54, d.restingHr)
        assertEquals(48, d.minHr)
        assertEquals(171, d.maxHr)
        assertEquals(22, d.moderateMin)
        assertEquals(5, d.vigorousMin)
        assertEquals(27, d.avgStress)
        assertEquals(85, d.maxStress)
        assertEquals("balanced", d.stressQualifier)
        assertEquals(420, d.restStressMin)
        assertEquals(30, d.highStressMin)
        assertEquals(93, d.bodyBatteryMax)
        assertEquals(31, d.bodyBatteryEnd)
        assertEquals(15, d.bodyBatteryMin)
        assertEquals(31, d.bodyBatteryLatest)
        assertEquals(78, d.bodyBatteryCharged)
        assertEquals(140, d.bodyBatteryDrained)
        assertEquals(15, d.respirationAvg)
        assertEquals(12, d.respirationMin)
        assertEquals(19, d.respirationMax)
        assertEquals(97, d.spo2Avg)
        assertEquals(94, d.spo2Min)
        assertEquals(1400, d.waterMl)
        assertEquals(2500, d.waterGoalMl)
        assertNull(d.sleepSec)
        assertTrue(d.hasData)

        // День без часов: одни цели, измерений нет — такие сутки не сохраняются.
        assertEquals(0, days[1].steps)
        assertEquals(10000, days[1].stepGoal)
        assertNull(days[1].restingHr)
        assertFalse(days[1].hasData)
    }

    @Test fun sleepSkipsEmptyNights() {
        val json = """
            [
              {"calendarDate": "2026-12-04", "sleepTimeSeconds": 26100, "napTimeSeconds": 0,
               "sleepStartTimestampGMT": "2026-12-03T23:10:00.0", "sleepEndTimestampGMT": 1799506260000,
               "deepSleepSeconds": 5400, "lightSleepSeconds": 14400, "remSleepSeconds": 6300, "awakeSleepSeconds": 1500,
               "sleepScores": {"overall": {"value": 84}}},
              {"calendarDate": "2026-12-03", "sleepTimeSeconds": 0, "napTimeSeconds": 0, "deepSleepSeconds": 0}
            ]
        """.trimIndent()
        val nights = GarminJson.sleep(json)
        assertEquals(1, nights.size)
        val n = nights[0]
        assertEquals("2026-12-04", n.date)
        assertEquals(26100, n.sleepSec)
        assertEquals(5400, n.deepSec)
        assertEquals(6300, n.remSec)
        assertEquals(84, n.sleepScore)
        assertEquals(1799506260000L, n.sleepEndAt)
        assertEquals(
            LocalDate.parse("2026-12-03").atTime(23, 10).atZone(ZoneOffset.UTC).toInstant().toEpochMilli(),
            n.sleepStartAt,
        )
    }

    /** Кроме длительностей стадий — пробуждения, пульс, стресс, кислород и дыхание во сне и оценки по составляющим. */
    @Test fun sleepReadsDetailsAndScores() {
        val json = """
            [{"calendarDate": "2026-12-04", "sleepTimeSeconds": 26100,
              "awakeCount": 2, "avgHeartRate": 52.0, "avgSleepStress": 18.0,
              "averageSpO2Value": 96.0, "lowestSpO2Value": 91, "averageRespirationValue": 14.2,
              "sleepNeed": {"baseline": 450, "actual": 468},
              "sleepScores": {"overall": {"value": 84, "qualifierKey": "GOOD"}, "restfulness": {"value": 80},
                              "deepSleep": {"value": 90, "idealStartInSeconds": 3600.0}, "remSleep": {"qualifierKey": "FAIR"}}}]
        """.trimIndent()
        val n = GarminJson.sleep(json).single()
        assertEquals(2, n.awakeCount)
        assertEquals(52, n.sleepHr)
        assertEquals(18, n.sleepStress)
        assertEquals(96, n.sleepSpo2)
        assertEquals(91, n.sleepSpo2Min)
        assertEquals(14, n.sleepRespiration)
        assertEquals(468, n.sleepNeedMin)
        assertEquals(84, n.sleepScore)
        // Оценки — картой «имя: балл»; без балла составляющая пропускается.
        val scores = JSONObject(n.sleepScores!!)
        assertEquals(3, scores.length())
        assertEquals(84, scores.getInt("overall"))
        assertEquals(80, scores.getInt("restfulness"))
        assertEquals(90, scores.getInt("deepSleep"))
    }

    @Test fun hrvReadsSummaries() {
        val json = """{"userProfilePk": 1, "hrvSummaries": [
            {"calendarDate": "2026-12-04", "weeklyAvg": 40, "lastNightAvg": 41, "baseline": {"lowUpper": 30, "balancedLow": 35, "balancedUpper": 48}, "status": "BALANCED"},
            {"calendarDate": "2026-12-03", "weeklyAvg": 40, "lastNightAvg": 38, "status": "NONE"}]}"""
        val hrv = GarminJson.hrv(json)
        assertEquals("2026-12-04", hrv[0].date)
        assertEquals(41, hrv[0].hrv)
        assertEquals(40, hrv[0].hrvWeek)
        assertEquals(35, hrv[0].hrvBalancedLow)
        assertEquals(48, hrv[0].hrvBalancedHigh)
        assertEquals("BALANCED", hrv[0].hrvStatus)
        assertEquals(38, hrv[1].hrv)
        assertEquals(40, hrv[1].hrvWeek)
        assertNull(hrv[1].hrvStatus)
        assertNull(hrv[1].hrvBalancedLow)
    }

    @Test fun dayDetailReadsMobility() {
        val detail = GarminJson.dayDetail(
            """{"calendarDate": "2026-12-04", "userProfileId": 1, "sedentarySeconds": 36000, "activeSeconds": 7200,
                "highlyActiveSeconds": 1800, "sleepingSeconds": 25200, "bodyBatteryAtWakeTime": 78, "includesWellnessData": true}""",
        )!!
        assertEquals("2026-12-04", detail.date)
        assertEquals(600, detail.sedentaryMin)
        assertEquals(120, detail.activeMin)
        assertEquals(30, detail.highlyActiveMin)
        assertEquals(78, detail.bodyBatteryAtWake)
        assertNull(detail.steps)
        assertNull(GarminJson.dayDetail("""{"userProfileId": 1}"""))
    }

    @Test fun weightReadsLatestOfDay() {
        val json = """{"dailyWeightSummaries": [
            {"summaryDate": "2026-12-04", "numOfWeightEntries": 2, "minWeight": 82.5, "maxWeight": 82.7,
             "latestWeight": {"weight": 82.4, "bmi": 24.1, "bodyFat": 17.5, "muscleMass": 60, "timestampGMT": 1796500000000}},
            {"summaryDate": "2026-12-03", "numOfWeightEntries": 1, "latestWeight": null}],
            "totalAverage": {"weight": 82.4}}"""
        val days = GarminJson.weight(json)
        val d = days.single()
        assertEquals("2026-12-04", d.date)
        assertEquals(82.4, d.weightKg!!, 1e-12)
        assertEquals(24.1, d.bmi!!, 1e-12)
        assertEquals(17.5, d.bodyFatPct!!, 1e-12)
        assertEquals(60.0, d.muscleKg!!, 1e-12)
    }

    @Test fun fitnessAgeNeedsNoInvalidReason() {
        val date = LocalDate.parse("2026-12-04")
        val age = GarminJson.fitnessAge(
            """[{"chronologicalAge": 40, "fitnessAge": 34.5, "achievableFitnessAge": 28.0, "previousFitnessAge": 35.0, "lastUpdated": "2026-11-01"}]""",
            date,
        )!!
        assertEquals("2026-12-04", age.date)
        assertEquals(34.5, age.fitnessAge!!, 1e-12)
        assertEquals(28.0, age.fitnessAgeGoal!!, 1e-12)
        assertEquals(40, age.fitnessAgeChrono)
        assertNull(GarminJson.fitnessAge("""[{"chronologicalAge": 12, "invalidReason": "USER_UNDER_AGE"}]""", date))
        assertNull(GarminJson.fitnessAge("[]", date))
    }

    /**
     * По документации fitnessage — массив с одной записью, а настоящий сервер (vívomove Trend)
     * отдаёт саму запись: понимаем и то, и другое — как в ответе с часов пользователя.
     */
    @Test fun fitnessAgeReadsObjectAndArray() {
        val date = LocalDate.parse("2026-12-04")
        val record =
            """{"chronologicalAge":30,"fitnessAge":29.680232844773393,"achievableFitnessAge":22.714230001974546,"previousFitnessAge":30.00905900043918,"components":{"fig":"value"}}"""
        val single = GarminJson.fitnessAge(record, date)!!
        assertEquals(30, single.fitnessAgeChrono)
        assertEquals(29.680232844773393, single.fitnessAge!!, 1e-12)
        assertEquals(22.714230001974546, single.fitnessAgeGoal!!, 1e-12)
        // Тот же ответ массивом — как в документации.
        val wrapped = GarminJson.fitnessAge("[$record]", date)!!
        assertEquals("2026-12-04", wrapped.date)
        assertEquals(single.fitnessAge!!, wrapped.fitnessAge!!, 1e-12)
        assertEquals(single.fitnessAgeGoal!!, wrapped.fitnessAgeGoal!!, 1e-12)
        assertNull(GarminJson.fitnessAge("""{"chronologicalAge":30}""", date))
    }

    /** Срок из ответа «слишком много запросов»: Garmin называет его не всегда, -1 — «неизвестно». */
    @Test fun retrySecondsReadsAdvisedDelay() {
        assertEquals(900L, GarminJson.retrySeconds("""{"retryInSeconds":900}"""))
        assertNull(GarminJson.retrySeconds("""{"count":244,"limit":100,"retryInSeconds":-1}"""))
        assertNull(GarminJson.retrySeconds("""{"count":6589,"limit":100,"retryInSeconds":-1,"rateLimitMetaData":1}"""))
        assertNull(GarminJson.retrySeconds("too many requests"))
    }

    /** Пульс за сутки: пары «эпоха секундами, пульс»; колонки берутся из описания, порядок — по времени. */
    @Test fun dayHeartRateReadsSamples() {
        val json = """
            {"userProfilePK": 1, "restingHeartRate": 54, "maxHeartRate": 171,
             "heartRateValueDescriptors": [{"index": 0, "key": "timestamp"}, {"index": 1, "key": "heartrate"}],
             "heartRateValues": [[1796381040, 60], [1796380800, 58], [1796380920, "61"], [1000, 70], [1796381100, 0]]}
        """.trimIndent()
        assertEquals(
            listOf(1796380800000L to 58, 1796380920000L to 61, 1796381040000L to 60),
            GarminJson.dayHeartRate(json),
        )
        assertEquals(1796380800000L, GarminJson.epochMillis(1796380800.0))
        assertEquals(1796380800000L, GarminJson.epochMillis(1.7963808e12))
        assertNull(GarminJson.epochMillis(900.0))
    }

    /** Body Battery: время отсчёта — либо эпоха, либо секунды от начала отчётного окна. */
    @Test fun bodyBatteryReadsCurves() {
        val start = LocalDate.parse("2026-12-03").atTime(21, 0).atZone(ZoneOffset.UTC).toInstant().toEpochMilli()
        val json = """
            [
              {"date": "2026-12-04", "charged": 72, "drained": 60, "startTimestampGMT": "2026-12-03T21:00:00.0",
               "bodyBatteryValueDescriptorDTOList": [
                 {"bodyBatteryValueDescriptorIndex": 0, "bodyBatteryValueDescriptorKey": "timestamp"},
                 {"bodyBatteryValueDescriptorIndex": 1, "bodyBatteryValueDescriptorKey": "bodyBatteryLevel"}],
               "bodyBatteryValuesArray": [[1800, 56, 0, 1.1], [0, 55, 0, 1.1], [900, 57, 0, 1.1]]},
              {"date": "2026-12-05", "startTimestampGMT": "2026-12-04T21:00:00.0",
               "bodyBatteryValuesArray": [[1796466000, 40], [1796466900, 44]]},
              {"date": "2026-12-06", "bodyBatteryValuesArray": [[0, 50], [900, 52]]}
            ]
        """.trimIndent()
        val curves = GarminJson.bodyBattery(json)
        assertEquals(3, curves.size)
        assertEquals(listOf(start to 55, start + 900_000L to 57, start + 1_800_000L to 56), curves[0].samples)
        assertEquals(listOf(1796466000000L to 40, 1796466900000L to 44), curves[1].samples)
        // Относительное время без начала окна не привязать к шкале — кривая пропускается.
        assertTrue(curves[2].samples.isEmpty())
    }

    /** Настройки зон — для вида спорта DEFAULT; нет — первая запись. */
    @Test fun hrZonesPreferDefaultSport() {
        val json = """
            [
              {"sport": "RUNNING", "trainingMethod": "HR_MAX", "maxHeartRateUsed": 195, "zone1Floor": 98, "zone2Floor": 117, "zone3Floor": 137, "zone4Floor": 156, "zone5Floor": 176},
              {"sport": "DEFAULT", "trainingMethod": "HR_MAX", "maxHeartRateUsed": 190, "restingHeartRateUsed": 55,
               "zone1Floor": 95, "zone2Floor": 114, "zone3Floor": 133, "zone4Floor": 152, "zone5Floor": 171}
            ]
        """.trimIndent()
        val zones = GarminJson.hrZones(json)!!
        assertEquals(190, zones.maxHr)
        assertEquals(55, zones.restingHr)
        assertEquals(listOf(95, 114, 133, 152, 171), zones.zoneFloors)
        assertNull(GarminJson.hrZones("[]"))
    }

    @Test fun timeFormats() {
        assertEquals(1796407092000L, GarminJson.garminTime("1796407092000"))
        assertEquals(1796407092000L, GarminJson.garminTime("2026-12-04T17:58:12Z"))
        assertEquals(1796407092000L, GarminJson.garminTime("2026-12-04T20:58:12+03:00"))
        assertEquals(1796407092000L, GarminJson.garminTime("2026-12-04 17:58:12"))
        assertEquals(1796407092000L, GarminJson.garminTime("2026-12-04T17:58:12.000"))
        assertNull(GarminJson.garminTime(""))
        assertNull(GarminJson.garminTime("null"))
        assertNull(GarminJson.garminTime("yesterday"))
    }
}

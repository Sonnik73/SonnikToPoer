package com.sonnik.topower.garmin

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate

/** Разбор ответов Personal API на примерах из документации Garmin. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class GarminJsonTest {
    @Test fun activitiesReadSummaryAndZones() {
        val json = """
            [
              {"activityId": 12345678901, "activityName": "Силовая тренировка", "activityType": {"typeId": 213, "typeKey": "strength_training", "parentTypeId": 29},
               "startTimeGMT": "2026-12-04 17:58:12", "beginTimestamp": 1796407092000,
               "duration": 3612.0, "elapsedDuration": 3900.0, "distance": 0.0,
               "calories": 431.0, "averageHR": 128.0, "maxHR": 165.0,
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
        assertNull(acts[1].avgHr)
        assertNull(acts[1].calories)
        assertNull(acts[1].hrZones)
        assertEquals(true, acts[1].manual)
    }

    /** Без beginTimestamp начало читается из времени по Гринвичу. */
    @Test fun activityStartFallsBackToGmtString() {
        val acts = GarminJson.activities("""[{"activityId": 5, "startTimeGMT": "2026-12-04 17:58:12", "elapsedDuration": 60.0}]""")
        assertEquals(acts[0].start, LocalDate.parse("2026-12-04").atTime(17, 58, 12).atZone(java.time.ZoneOffset.UTC).toInstant().toEpochMilli())
    }

    @Test fun daysReadNestedGroups() {
        val json = """
            {"data": [
              {"calendarDate": "2026-12-04", "includesWellnessData": true,
               "movement": {"steps": {"value": 8123, "goal": 10000}},
               "calories": {"burnedActive": 420, "burnedTotal": 2300},
               "heartRate": {"minValue": 48, "maxValue": 171, "restingValue": 54},
               "stress": {"avgLevel": 27, "maxLevel": 85, "qualifier": "balanced"},
               "bodyBattery": {"minValue": 15, "maxValue": 93, "endOfDayValue": 31}},
              {"calendarDate": "2026-12-03", "includesWellnessData": false, "movement": {"steps": {"value": 0}}}
            ]}
        """.trimIndent()
        val days = GarminJson.days(json)
        assertEquals(2, days.size)
        val d = days[0]
        assertEquals(LocalDate.parse("2026-12-04"), d.date)
        assertEquals(8123, d.steps)
        assertEquals(54, d.restingHr)
        assertEquals(27, d.avgStress)
        assertEquals(93, d.bodyBatteryMax)
        assertEquals(31, d.bodyBatteryEnd)
        assertEquals(420, d.activeKcal)
        assertEquals(0, days[1].steps)
        assertNull(days[1].restingHr)
        assertNull(days[1].avgStress)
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
        assertEquals(LocalDate.parse("2026-12-04"), n.date)
        assertEquals(26100, n.sleepSec)
        assertEquals(5400, n.deepSec)
        assertEquals(6300, n.remSec)
        assertEquals(84, n.score)
        assertEquals(1799506260000L, n.end)
        assertEquals(
            LocalDate.parse("2026-12-03").atTime(23, 10).atZone(java.time.ZoneOffset.UTC).toInstant().toEpochMilli(),
            n.start,
        )
    }

    @Test fun hrvReadsSummaries() {
        val json = """{"userProfilePk": 1, "hrvSummaries": [
            {"calendarDate": "2026-12-04", "weeklyAvg": 40, "lastNightAvg": 41, "status": "BALANCED"},
            {"calendarDate": "2026-12-03", "weeklyAvg": 40, "lastNightAvg": 38, "status": "NONE"}]}"""
        val hrv = GarminJson.hrv(json)
        assertEquals(41, hrv[0].lastNight)
        assertEquals("BALANCED", hrv[0].status)
        assertNull(hrv[1].status)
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

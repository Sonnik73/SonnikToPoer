package com.sonnik.topower.ui

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sonnik.topower.R
import com.sonnik.topower.domain.HrSeries
import com.sonnik.topower.ui.health.activityTypeLabel
import com.sonnik.topower.ui.health.dayChartPoints
import com.sonnik.topower.ui.health.hrvStatusLabel
import com.sonnik.topower.ui.health.sleepScoreEntries
import com.sonnik.topower.ui.health.stressQualifierLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Подписи к данным Garmin, у которых свой набор английских ключей и классификаций. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class HealthFormatTest {
    @Test fun activityTypesAreRecognizedByFamily() {
        assertEquals(R.string.activity_strength, activityTypeLabel("strength_training"))
        assertEquals(R.string.activity_strength, activityTypeLabel("functional_strength_training"))
        assertEquals(R.string.activity_running, activityTypeLabel("running"))
        assertEquals(R.string.activity_running, activityTypeLabel("trail_running"))
        assertEquals(R.string.activity_running, activityTypeLabel("Treadmill_Running"))
        assertEquals(R.string.activity_walking, activityTypeLabel("casual_walking"))
        assertEquals(R.string.activity_hiking, activityTypeLabel("hiking"))
        assertEquals(R.string.activity_cycling, activityTypeLabel("indoor_cycling"))
        assertEquals(R.string.activity_cycling, activityTypeLabel("mountain_biking"))
        assertEquals(R.string.activity_swimming, activityTypeLabel("lap_swimming"))
        assertEquals(R.string.activity_rowing, activityTypeLabel("indoor_rowing"))
        assertEquals(R.string.activity_breathing, activityTypeLabel("respiratory_training"))
        assertEquals(R.string.activity_cardio, activityTypeLabel("cardio_training"))
        assertNull(activityTypeLabel("zumba"))
    }

    @Test fun stressAndHrvLabelsFollowGarminClassifications() {
        assertEquals(R.string.health_stress_calm, stressQualifierLabel("CALM"))
        assertEquals(R.string.health_stress_calm, stressQualifierLabel("calm_awake"))
        assertEquals(R.string.health_stress_balanced, stressQualifierLabel("BALANCED"))
        assertEquals(R.string.health_stress_stressful, stressQualifierLabel("STRESSFUL_AWAKE"))
        assertEquals(R.string.health_stress_very, stressQualifierLabel("VERY_STRESSFUL"))
        assertNull(stressQualifierLabel("UNKNOWN"))
        assertEquals(R.string.health_hrv_balanced, hrvStatusLabel("BALANCED"))
        assertEquals(R.string.health_hrv_unbalanced, hrvStatusLabel("UNBALANCED"))
        assertEquals(R.string.health_hrv_low, hrvStatusLabel("LOW"))
        assertEquals(R.string.health_hrv_poor, hrvStatusLabel("poor"))
        assertNull(hrvStatusLabel("NONE"))
    }

    /** Показываются только составляющие с известными подписями, общая оценка — первой. */
    @Test fun sleepScoresKeepKnownComponentsOverallFirst() {
        val entries = sleepScoreEntries("""{"deepSleep":90,"overall":84,"mysteryKey":70,"remSleep":0,"restfulness":80}""")
        assertEquals(listOf("overall" to 84, "deepSleep" to 90, "restfulness" to 80), entries)
        assertTrue(sleepScoreEntries(null).isEmpty())
        assertTrue(sleepScoreEntries("not json").isEmpty())
    }

    /** Кривая за день: по окну — среднее; где часов не было дольше двух окон — разрыв. */
    @Test fun dayChartPointsBreakWhereTheWatchWasOff() {
        val series = series(empty = 10..24)
        val points = series.dayChartPoints(perPoint = 5)
        assertEquals(6, points.size)
        assertEquals(62.0, points[0].y, 1e-9)
        assertEquals(67.0, points[1].y, 1e-9)
        assertTrue(points[2].isBreak)
        assertTrue(points[3].isBreak)
        assertTrue(points[4].isBreak)
        assertEquals(87.0, points[5].y, 1e-9)
        assertEquals(1_000_000L + 5 * 60_000L, points[1].x)
    }

    /** Короткий пропуск тянется последним значением, чтобы линия оставалась линией. */
    @Test fun shortGapsAreCarriedOver() {
        val points = series(empty = 10..14).dayChartPoints(perPoint = 5)
        assertEquals(listOf(62.0, 67.0, 67.0, 77.0, 82.0, 87.0), points.map { it.y })
    }

    /** Пока часов не было, до и после — в график не попадает. */
    @Test fun edgesWithoutSamplesAreTrimmed() {
        val points = series(empty = 0..9).dayChartPoints(perPoint = 5)
        assertEquals(4, points.size)
        assertEquals(1_000_000L + 10 * 60_000L, points.first().x)
        assertEquals(87.0, points.last().y, 1e-9)
    }

    /** 30 минутных отсчётов с пульсом 60–89; минуты из [empty] — без отсчётов. */
    private fun series(empty: IntRange) = HrSeries(
        startAt = 1_000_000L,
        stepMs = 60_000,
        bpm = ByteArray(30) { if (it in empty) 0 else (60 + it).toByte() },
    )
}

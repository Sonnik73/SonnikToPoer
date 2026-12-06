package com.sonnik.topower.domain

import com.sonnik.topower.garmin.GarminActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Сопоставление тренировок приложения и активностей Garmin — по пересечению времени. */
class GarminMatchTest {
    private val min = 60_000L
    private val base = 1_700_000_000_000L

    private fun workout(id: String, startMin: Long, lengthMin: Long) =
        WorkoutWindow(id, base + startMin * min, base + (startMin + lengthMin) * min)

    private fun activity(id: Long, startMin: Long, lengthMin: Long, manual: Boolean = false) =
        GarminActivity(id, base + startMin * min, lengthMin * 60.0, 120, 150, 300, "strength_training", null, manual)

    private fun links(workouts: List<WorkoutWindow>, activities: List<GarminActivity>): List<Pair<String, Long>> =
        matchWorkoutsToActivities(workouts, activities).map { it.first.workoutId to it.second.id }

    /** Часы и приложение запущены вразнобой: считается пересечение, а не совпадение начала. */
    @Test fun linksByOverlap() {
        assertEquals(
            listOf("w" to 1L),
            links(listOf(workout("w", startMin = 10, lengthMin = 60)), listOf(activity(1, startMin = 7, lengthMin = 70))),
        )
    }

    @Test fun farApartIsNotLinked() {
        assertTrue(links(listOf(workout("w", 10, 60)), listOf(activity(1, 100, 60))).isEmpty())
    }

    /** Часы включили только на конец тренировки: меньше половины — не считается. */
    @Test fun weakOverlapIsNotLinked() {
        assertTrue(links(listOf(workout("w", 10, 60)), listOf(activity(1, 60, 60))).isEmpty())
    }

    /** Внесённая в Garmin Connect руками активность показателей не несёт. */
    @Test fun manualActivityIsNotLinked() {
        assertTrue(links(listOf(workout("w", 10, 60)), listOf(activity(1, 10, 60, manual = true))).isEmpty())
    }

    /** Две тренировки претендуют на одну активность — достаётся той, что совпадает лучше. */
    @Test fun bestMatchWins() {
        val w1 = workout("w1", startMin = 10, lengthMin = 40)
        val w2 = workout("w2", startMin = 25, lengthMin = 70)
        assertEquals(listOf("w2" to 1L), links(listOf(w1, w2), listOf(activity(1, startMin = 20, lengthMin = 80))))
    }

    /** Почти одинаковое пересечение у двух активностей — не угадываем, какая из них верная. */
    @Test fun tieIsSkipped() {
        val w = workout("w", startMin = 10, lengthMin = 60)
        assertEquals(emptyList<Pair<String, Long>>(), links(listOf(w), listOf(activity(1, 9, 66), activity(2, 11, 79))))
    }

    /** Без подходов у тренировки нет длительности — сравнивается только время начала. */
    @Test fun workoutWithoutSetsMatchesByStartTime() {
        val w = workout("w", startMin = 10, lengthMin = 0)
        assertEquals(listOf("w" to 1L), links(listOf(w), listOf(activity(1, startMin = 22, lengthMin = 50))))
        assertTrue(links(listOf(w), listOf(activity(1, startMin = 30, lengthMin = 50))).isEmpty())
    }

    @Test fun separateWorkoutsLinkSeparately() {
        val workouts = listOf(workout("morning", startMin = 10, lengthMin = 60), workout("evening", startMin = 600, lengthMin = 60))
        val activities = listOf(activity(1, startMin = 8, lengthMin = 65), activity(2, startMin = 602, lengthMin = 63))
        assertEquals(listOf("morning" to 1L, "evening" to 2L), links(workouts, activities))
    }
}

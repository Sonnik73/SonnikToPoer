package com.sonnik.topower.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sonnik.topower.garmin.GarminActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class WorkoutDataTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        repo = Repository(db, CoroutineScope(Dispatchers.Unconfined))
    }

    @After fun tearDown() = db.close()

    @Test fun goalsTravelWithBackupAndDeleteWithExercise() = runBlocking {
        val exercise = ExerciseEntity(name = "Жим")
        val key = GoalEntity.exerciseKey(exercise.id, com.sonnik.topower.domain.Metric.WEIGHT)
        val goal = GoalEntity(key, 70.0, 80.0, exercise.id)
        val dao = db.dao()
        repo.saveExercise(exercise)
        dao.upsertGoal(goal)
        val json = repo.exportBackup()
        dao.deleteExercise(exercise.id)
        assertTrue(dao.allGoals().isEmpty())
        repo.importBackup(json)
        assertEquals(goal, dao.observeGoal(key).first())
        val broken = BackupFile(goals = listOf(goal))
        assertTrue(runCatching { repo.importBackup(BackupCodec.encode(broken)) }.exceptionOrNull() is InvalidBackupException)
        assertEquals(goal, dao.allGoals().single())
        repo.importBackup(BackupCodec.encode(BackupFile()))
        assertTrue(dao.allGoals().isEmpty())
    }

    @Test fun goalsTrackIncreaseAndDecrease() {
        val body = GoalEntity(GoalEntity.BODY, 80.0, 74.0)
        assertTrue(body.isValid())
        assertEquals(0.5f, body.progress(77.0))
        assertEquals(0f, body.progress(81.0))
        assertTrue(body.achieved(73.0))
        val month = GoalEntity(GoalEntity.MONTH, 0.0, 6.0)
        assertEquals(1f, month.progress(7.0))
        assertTrue(month.achieved(6.0))
        assertTrue(!month.copy(target = 2.5).isValid())
        assertTrue(!body.copy(target = Double.NaN).isValid())
        assertTrue(!body.copy(target = 80.0).isValid())
        assertTrue(!body.copy(name = "other").isValid())
    }

    /** Каждое поле пишется отдельно: заметка, вес, часы и завершение не затирают друг друга. */
    @Test fun workoutFieldsDoNotOverwriteEachOther() = runBlocking {
        val id = repo.startWorkout(null)
        repo.setWorkoutBodyWeight(id, 80.5)
        repo.setWorkoutNote(id, "Хорошо пошло")
        repo.setWorkoutWatch(id, maxHr = 160, avgHr = 120, durationSec = 3600, calories = 500)
        repo.finishWorkout(id)

        val w = db.dao().getWorkout(id)!!
        assertEquals(80.5, w.bodyWeight!!, 1e-9)
        assertEquals("Хорошо пошло", w.note)
        assertEquals(160, w.maxHeartRate)
        assertEquals(120, w.avgHeartRate)
        assertEquals(3600, w.watchDurationSec)
        assertEquals(500, w.calories)
        assertNotNull(w.finishedAt)

        repo.resumeWorkout(id)
        val resumed = db.dao().getWorkout(id)!!
        assertNull(resumed.finishedAt)
        assertEquals("Хорошо пошло", resumed.note)
    }

    /** Привязка к Garmin заполняет данные с часов, только если они ещё не внесены вручную. */
    @Test fun garminLinkFillsOnlyEmptyWatchData() = runBlocking {
        val manual = repo.startWorkout(null)
        val auto = repo.startWorkout(null)
        repo.setWorkoutWatch(manual, maxHr = 170, avgHr = 130, durationSec = 3000, calories = 400)
        val activity = GarminActivity(77, 1_000L, 3661.4, 128, 165, 430, "strength_training", listOf(600, 1200, 900, 300, 0))

        repo.linkGarminActivity(manual, activity)
        repo.linkGarminActivity(auto, activity)

        val m = db.dao().getWorkout(manual)!!
        assertEquals(170, m.maxHeartRate)
        assertEquals(3000, m.watchDurationSec)
        assertEquals(77L, m.garminActivityId)
        val a = db.dao().getWorkout(auto)!!
        assertEquals(165, a.maxHeartRate)
        assertEquals(128, a.avgHeartRate)
        assertEquals(3661, a.watchDurationSec)
        assertEquals(430, a.calories)
        assertEquals(listOf(600, 1200, 900, 300, 0), a.hrZoneSeconds)
        // Без записи зон у активности колонка остаётся пустой.
        repo.linkGarminActivity(manual, activity.copy(hrZones = null))
        assertNull(db.dao().getWorkout(manual)!!.hrZones)
    }

    /** Завершение — временем последнего подхода: забытая или открытая заново тренировка не «закончена только что». */
    @Test fun finishUsesLastSetTime() = runBlocking {
        val exercise = ExerciseEntity(name = "Жим")
        db.dao().insertExercises(listOf(exercise))
        val week = 7 * 86_400_000L
        val start = System.currentTimeMillis() - week
        val old = WorkoutEntity(startedAt = start)
        db.dao().upsertWorkout(old)
        repo.addExercisesToWorkout(old.id, listOf(exercise.id))
        val item = db.dao().getWorkoutExercises(old.id).single()
        db.dao().upsertSet(SetEntity(workoutExerciseId = item.id, position = 0, reps = 8, createdAt = start + 600_000))
        db.dao().upsertSet(SetEntity(workoutExerciseId = item.id, position = 1, reps = 8, createdAt = start + 1_800_000))

        repo.finishWorkout(old.id)
        assertEquals(start + 1_800_000, db.dao().getWorkout(old.id)!!.finishedAt)
        // «Продолжить» и снова «Завершить» без новых подходов — время то же.
        repo.resumeWorkout(old.id)
        repo.finishWorkout(old.id)
        assertEquals(start + 1_800_000, db.dao().getWorkout(old.id)!!.finishedAt)

        // Без подходов — текущее время.
        val empty = repo.startWorkout(null)
        val before = System.currentTimeMillis()
        repo.finishWorkout(empty)
        assertTrue(db.dao().getWorkout(empty)!!.finishedAt!! >= before)
    }

    /** В истории упражнения перечислены в порядке тренировки, а не добавления. */
    @Test fun historyNamesFollowWorkoutOrder() = runBlocking {
        val a = ExerciseEntity(name = "Жим")
        val b = ExerciseEntity(name = "Тяга")
        db.dao().insertExercises(listOf(a, b))
        val id = repo.startWorkout(null)
        repo.addExercisesToWorkout(id, listOf(a.id, b.id))
        val first = db.dao().getWorkoutExercises(id).first()
        repo.moveWorkoutExercise(id, first.id, 1)
        assertEquals("Тяга, Жим", db.dao().observeWorkoutSummaries().first().single().exerciseNames)
    }

    private suspend fun workoutWithSets(warmups: Int, working: Int): String {
        val exercise = ExerciseEntity(name = "Жим")
        db.dao().insertExercises(listOf(exercise))
        val id = repo.startWorkout(null)
        repo.addExercisesToWorkout(id, listOf(exercise.id))
        val item = db.dao().getWorkoutExercises(id).single()
        repeat(warmups) { repo.saveSet(SetEntity(workoutExerciseId = item.id, position = -1, reps = 12, isWarmup = true)) }
        repeat(working) { repo.saveSet(SetEntity(workoutExerciseId = item.id, position = -1, reps = 8)) }
        return id
    }

    @Test fun starterPlanReusesExercisesAndLogsNoSetsBeforeEntry() = runBlocking {
        val plank = ExerciseEntity(name = "Plank", trackTime = true, trackReps = false, note = "keep")
        val dao = db.dao()
        dao.insertExercises(listOf(plank))
        val id = repo.startStarterWorkout("Без инвентаря", russian = true)
        val items = dao.getWorkoutExercises(id)
        assertEquals(3, items.size)
        assertEquals(plank.id, items.last().exerciseId)
        assertEquals(plank, dao.allExercises().single { it.id == plank.id })
        assertTrue(items.all { it.plannedSets == 3 })
        assertEquals(items.map { it.exerciseId }, dao.getTemplateExercises(dao.allTemplates().single().id).map { it.exerciseId })
        val current = dao.observeActiveWorkouts().first().single()
        assertEquals("Приседания без веса", current.exerciseName)
        assertEquals(0, current.setCount)
        assertEquals(0, dao.discardEmptyWorkout(id))
    }

    @Test fun resumeFollowsLastSetAcrossWorkoutsAndIncludesWarmups() = runBlocking {
        val dao = db.dao()
        val id = repo.startStarterWorkout("Home", russian = false)
        val items = dao.getWorkoutExercises(id)
        val next = repo.startWorkout(null)
        val later = now() + 5000
        repo.saveSet(SetEntity(workoutExerciseId = items[1].id, createdAt = later, position = -1, isWarmup = true))
        repo.saveSet(SetEntity(workoutExerciseId = items[0].id, createdAt = later - 1, position = -1))
        val sessions = dao.observeActiveWorkouts().first()
        assertEquals(listOf(id, next), sessions.map { it.id })
        assertEquals("Push-ups", sessions[0].exerciseName)
        assertEquals(2, sessions[0].setCount)
        assertTrue(!sessions[0].canDiscard)
        assertTrue(sessions[1].canDiscard)
        assertTrue(dao.observeWorkoutDates().first().isEmpty())
    }

    @Test fun discardRechecksAnEmptySessionAtConfirmation() = runBlocking {
        val dao = db.dao()
        val empty = repo.startWorkout(null)
        assertEquals(1, dao.discardEmptyWorkout(empty))
        assertNull(dao.getWorkout(empty))
        val edited = repo.startWorkout(null)
        assertTrue(dao.observeActiveWorkouts().first().single().canDiscard)
        repo.setWorkoutNote(edited, "Не потерять")
        assertEquals(0, dao.discardEmptyWorkout(edited))
        assertEquals("Не потерять", dao.getWorkout(edited)!!.note)
        val completed = repo.startWorkout(null)
        repo.finishWorkout(completed)
        assertEquals(0, dao.discardEmptyWorkout(completed))
        val watch = repo.startWorkout(null)
        repo.setWorkoutWatch(watch, null, null, 300, null)
        assertEquals(0, dao.discardEmptyWorkout(watch))
        val weight = repo.startWorkout(null)
        repo.setWorkoutBodyWeight(weight, 80.0)
        assertEquals(0, dao.discardEmptyWorkout(weight))
    }

    @Test fun exerciseStatsFollowCompletionAndResume() = runBlocking {
        val id = workoutWithSets(warmups = 0, working = 2)
        val dao = db.dao()
        val exercise = dao.getWorkoutExercises(id).single().exerciseId
        val stats = dao.observeSetsForExercise(exercise)
        assertTrue(stats.first().isEmpty())
        assertEquals(2, dao.setsForExercise(exercise).size) // Живые подсказки работают в тренировке.
        repo.finishWorkout(id)
        assertEquals(dao.observeCompletedSets().first().map { it.set.id }.toSet(), stats.first().map { it.set.id }.toSet())
        assertEquals(2, stats.first().size)
        repo.resumeWorkout(id)
        assertTrue(stats.first().isEmpty())
    }

    @Test fun onlyCompletedSessionsWithSetsOrWatchDataCount() = runBlocking {
        val dao = db.dao()
        val empty = repo.startWorkout(null)
        assertTrue(dao.observeWorkoutDates().first().isEmpty())
        repo.finishWorkout(empty)
        val id = workoutWithSets(warmups = 0, working = 2)
        assertTrue(dao.observeWorkoutDates().first().isEmpty())
        assertTrue(dao.observeCompletedSets().first().isEmpty())
        assertNull(dao.lastWorkoutStart())
        assertEquals(id, dao.observeActiveWorkouts().first().single().id)

        repo.finishWorkout(id)
        assertEquals(listOf(dao.getWorkout(id)!!.startedAt), dao.observeWorkoutDates().first())
        assertEquals(2, dao.observeCompletedSets().first().size)
        val watch = repo.startWorkout(null)
        repo.setWorkoutWatch(watch, null, null, 300, null)
        repo.finishWorkout(watch)
        assertEquals(2, dao.observeWorkoutDates().first().size)
        assertEquals(setOf(id, watch), dao.observeCompletedWorkouts().first().map { it.id }.toSet())
        repo.resumeWorkout(id)
        assertEquals(watch, dao.observeCompletedWorkouts().first().single().id)
        assertEquals(3, dao.allWorkouts().size)
    }

    /** Разминка не попадает в план шаблона: 1 разминочный + 3 рабочих = план 3. */
    @Test fun templateFromWorkoutCountsOnlyWorkingSets() = runBlocking {
        val workoutId = workoutWithSets(warmups = 1, working = 3)
        val templateId = repo.saveWorkoutAsTemplate(workoutId, "Верх")
        assertEquals(3, db.dao().getTemplateExercises(templateId).single().plannedSets)
    }

    /** В истории число подходов — рабочие, как и везде. */
    @Test fun historyCountsOnlyWorkingSets() = runBlocking {
        workoutWithSets(warmups = 2, working = 3)
        assertEquals(3, db.dao().observeWorkoutSummaries().first().single().setCount)
    }
}

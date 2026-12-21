package com.sonnik.topower.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class BackupSafetyTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val file = context.noBackupFilesDir.resolve("undo-test.json")
    private val point = RestorePoint(file)
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        repo = Repository(db, CoroutineScope(Dispatchers.Unconfined), restorePoint = point)
    }

    @After fun tearDown() {
        db.close()
        file.delete()
    }

    @Test fun failedWatchErasureRollsBackAndDoesNotReplaceUndo() = runBlocking {
        repo.startWorkout(null)
        repo.importBackup(BackupCodec.encode(BackupFile()))
        val undo = point.read()
        val id = repo.startWorkout(null)
        repo.setWorkoutNote(id, "Keep")
        repo.saveHealthDays(listOf(HealthDayEntity("2026-01-03", steps = 800)))
        repo.saveWatchActivities(listOf(WatchActivityEntity(123, 12345, "running")))
        val before = BackupCodec.decode(repo.exportBackup())
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER stop_delete BEFORE DELETE ON watch_activities BEGIN SELECT RAISE(ABORT, 'test'); END",
        )
        assertTrue(runCatching { repo.eraseWatchData(true) }.isFailure)
        val after = BackupCodec.decode(repo.exportBackup())
        assertEquals(before.copy(exportedAt = after.exportedAt), after)
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER stop_delete")
        repo.eraseWatchData(true)
        val exported = BackupCodec.decode(repo.exportBackup())
        assertTrue(exported.healthDays.isEmpty())
        assertTrue(exported.watchActivities.isEmpty())
        assertEquals("Keep", exported.workouts.single().note)
        assertEquals(undo, point.read())
    }

    @Test fun invalidInputNeverReplacesTheDiaryOrTheUndoCopy() = runBlocking {
        val previousId = repo.startWorkout(null)
        repo.importBackup(BackupCodec.encode(BackupFile()))
        val id = repo.startWorkout(null)
        val workout = WorkoutEntity()
        val invalid = listOf(
            "{}", """{"unrelated":true}""", """{"app":"SonnikToPower","formatVersion":2}""",
            BackupCodec.encode(BackupFile(app = "Other")),
            BackupCodec.encode(BackupFile(formatVersion = 0)),
            BackupCodec.encode(BackupFile(formatVersion = 3)),
            BackupCodec.encode(BackupFile(workouts = listOf(workout, workout))),
            BackupCodec.encode(BackupFile(sets = listOf(SetEntity(workoutExerciseId = "missing", position = 0)))),
            BackupCodec.encode(BackupFile(healthDays = listOf(HealthDayEntity(date = "bad date")))),
        )
        invalid.forEach { text ->
            assertTrue(runCatching { repo.importBackup(text) }.exceptionOrNull() is InvalidBackupException)
            assertEquals(id, db.dao().allWorkouts().single().id)
            assertTrue(point.available.value)
            assertEquals(previousId, point.read().workouts.single().id)
        }
    }

    @Test fun restoreOldFormatAndUndoEvenAfterRestart() = runBlocking {
        val id = repo.startWorkout(null)
        repo.saveMeasurements(mapOf(MeasurementPart.WAIST to 80.0), 123)
        val goal = GoalEntity(GoalEntity.MONTH, 0.0, 8.0)
        db.dao().upsertGoal(goal)
        val old = """{"app":"SonnikToPower","formatVersion":1,"exportedAt":1000,
            "exercises":[{"id":"a","name":"Приседания"}],"workouts":[],"workoutExercises":[],
            "sets":[],"templates":[],"templateExercises":[]}"""
        repo.importBackup(old)
        assertTrue(point.available.value)
        assertEquals(BackupCounts(0, 0), db.dao().backupCounts())
        val reopened = RestorePoint(file)
        assertTrue(reopened.available.value)
        val previous = reopened.read()
        assertEquals(1, previous.measurements.size)
        repo.importBackup(previous)
        assertEquals(id, db.dao().allWorkouts().single().id)
        assertEquals(BackupCounts(1, 1, 1), db.dao().backupCounts())
        assertEquals(goal, db.dao().allGoals().single())
        assertEquals("Приседания", point.read().exercises.single().name)
        point.delete()
        assertFalse(point.available.value)
        assertFalse(file.exists())
    }

    @Test fun failedUndoWriteRollsBackAllTables() = runBlocking {
        val id = repo.startWorkout(null)
        val badPath = file.resolve("no-parent.json")
        val unsafe = Repository(db, CoroutineScope(Dispatchers.Unconfined), restorePoint = RestorePoint(badPath))
        val error = runCatching { unsafe.importBackup(BackupCodec.encode(BackupFile())) }.exceptionOrNull()
        assertTrue(error is IOException)
        assertEquals(id, db.dao().allWorkouts().single().id)
    }
}

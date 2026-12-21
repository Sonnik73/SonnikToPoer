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
        assertEquals(BackupCounts(1, 1), db.dao().backupCounts())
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

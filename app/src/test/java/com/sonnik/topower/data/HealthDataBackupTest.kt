package com.sonnik.topower.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sonnik.topower.domain.resampleHeartRate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Данные, полученные с часов Garmin, проходят через резервную копию вместе с тренировками. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class HealthDataBackupTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        repo = Repository(db, CoroutineScope(Dispatchers.Unconfined))
    }

    @After fun tearDown() = db.close()

    @Test fun garminDataSurviveBackup() = runBlocking {
        val start = 1_790_000_000_000L
        val workout = WorkoutEntity(startedAt = start, garminActivityId = 42L, hrZones = "600,1200,900,300,0")
        db.dao().upsertWorkout(workout)
        repo.saveHrCurve(workout.id, resampleHeartRate(listOf(start to 120, start + 1000 to 125))!!)
        repo.saveHealthDays(listOf(HealthDayEntity(date = "2026-12-05", sleepSec = 26_100, restingHr = 54, steps = 8000)), time = 1_000)

        val json = repo.exportBackup()
        db.dao().clearHrCurves()
        db.dao().clearHealthDays()
        repo.importBackup(json)

        val restored = db.dao().getWorkout(workout.id)!!
        assertEquals(42L, restored.garminActivityId)
        assertEquals(listOf(600, 1200, 900, 300, 0), restored.hrZoneSeconds)
        assertEquals(125, db.dao().observeHrCurve(workout.id).first()!!.toSeries().at(start + 1000))
        val day = db.dao().healthDaysBetween("2026-12-01", "2026-12-31").single()
        assertEquals(26_100, day.sleepSec)
        assertEquals(54, day.restingHr)
        assertEquals(8000, day.steps)

        // Копия старой версии без данных с часов восстанавливается и заменяет имеющиеся.
        repo.importBackup("""{"app":"SonnikToPower","formatVersion":2}""")
        assertTrue(db.dao().allHealthDays().isEmpty())
        assertTrue(db.dao().allHrCurves().isEmpty())
    }
}

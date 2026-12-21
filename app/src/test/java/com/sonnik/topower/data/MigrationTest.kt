package com.sonnik.topower.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.lang.reflect.Modifier

/** Проверяет, что обновление приложения не теряет записанные тренировки. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class MigrationTest {
    private val dbName = "migration-test.db"
    private val context: Context = ApplicationProvider.getApplicationContext()

    /** Создаёт базу старой версии по экспортированной схеме Room (app/schemas). */
    private fun createDatabase(version: Int): SQLiteDatabase {
        val schema = File("schemas/com.sonnik.topower.data.AppDatabase/$version.json").readText()
        val database = Json.parseToJsonElement(schema).jsonObject["database"]!!.jsonObject
        val db = context.openOrCreateDatabase(dbName, Context.MODE_PRIVATE, null)
        database["entities"]!!.jsonArray.forEach { entity ->
            val table = entity.jsonObject["tableName"]!!.jsonPrimitive.content
            fun sql(raw: String) = db.execSQL(raw.replace("\${TABLE_NAME}", table))
            sql(entity.jsonObject["createSql"]!!.jsonPrimitive.content)
            entity.jsonObject["indices"]?.jsonArray?.forEach { sql(it.jsonObject["createSql"]!!.jsonPrimitive.content) }
        }
        db.version = version
        return db
    }

    @Test fun migrate10To11PreservesDiaryAndAddsGoals() {
        createDatabase(10).use {
            it.execSQL("INSERT INTO workouts (id, startedAt, finishedAt, note, updatedAt) VALUES ('w1', 1, 2, 'old', 2)")
        }
        val db = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(*MIGRATIONS).allowMainThreadQueries().build()
        try {
            runBlocking {
                val dao = db.dao()
                assertEquals("old", dao.allWorkouts().single().note)
                assertTrue(dao.allGoals().isEmpty())
                val goal = GoalEntity(GoalEntity.MONTH, 0.0, 10.0)
                dao.upsertGoal(goal)
                assertEquals(goal, dao.allGoals().single())
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun migrate8To9AddsGarminData() {
        createDatabase(8).apply {
            execSQL(
                "INSERT INTO workouts (id, startedAt, finishedAt, bodyWeight, note, updatedAt, maxHeartRate, avgHeartRate, watchDurationSec, calories) " +
                    "VALUES ('w1', 1000, 2000, 80.5, '', 1, 150, 120, 3600, 400)"
            )
            close()
        }
        val db = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(*MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            runBlocking {
                val w = db.dao().allWorkouts().single()
                assertEquals(80.5, w.bodyWeight!!, 1e-9)
                assertEquals(150, w.maxHeartRate)
                assertEquals(3600, w.watchDurationSec)
                assertNull(w.garminActivityId)
                assertNull(w.hrZones)
                assertEquals(0, db.dao().allHrCurves().size)
                assertEquals(0, db.dao().allHealthDays().size)

                db.dao().linkGarminActivity("w1", 42, "600,1200,900,300,0", null, null, null, null, 2)
                db.dao().upsertHrCurve(HrCurveEntity(workoutId = "w1", startAt = 1000, stepMs = 1000, bpm = "AQI="))
                db.dao().upsertHealthDays(listOf(HealthDayEntity(date = "2026-12-05", sleepSec = 28800)))

                val linked = db.dao().allWorkouts().single()
                assertEquals(42L, linked.garminActivityId)
                assertEquals(listOf(600, 1200, 900, 300, 0), linked.hrZoneSeconds)
                assertEquals(1000L, db.dao().allHrCurves().single().startAt)
                assertEquals(28800, db.dao().allHealthDays().single().sleepSec)
            }
        } finally {
            db.close()
        }
    }

    /** v10: у дня появляются новые показатели, активности часов и кривые за день; записанное не трогается. */
    @Test
    fun migrate9To10AddsAllWatchData() {
        createDatabase(9).apply {
            execSQL("INSERT INTO health_days (date, sleepSec, restingHr, steps, activeKcal, updatedAt) VALUES ('2026-12-05', 26100, 54, 8123, 420, 1)")
            close()
        }
        val db = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(*MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            runBlocking {
                val day = db.dao().allHealthDays().single()
                assertEquals(26100, day.sleepSec)
                assertEquals(8123, day.steps)
                assertEquals(1L, day.updatedAt)
                // Новые колонки на месте и пусты.
                assertNull(day.sleepScores)
                assertNull(day.hrvWeek)
                assertNull(day.weightKg)
                assertNull(day.fitnessAgeChrono)

                db.dao().upsertHealthDays(listOf(day.copy(hrvWeek = 48, weightKg = 82.4, stressQualifier = "calm")))
                val updated = db.dao().healthDay("2026-12-05")!!
                assertEquals(48, updated.hrvWeek)
                assertEquals(82.4, updated.weightKg!!, 1e-12)
                assertEquals("calm", updated.stressQualifier)
                assertEquals(8123, updated.steps)

                db.dao().upsertWatchActivities(listOf(WatchActivityEntity(id = 555, startAt = 1000, typeKey = "walking", name = "Прогулка", distanceM = 3200)))
                assertEquals(listOf("walking"), db.dao().allWatchActivities().map { it.typeKey })

                val curve = DayCurveEntity(date = "2026-12-05", kind = CURVE_DAY_HR, startAt = 1000, stepMs = 60_000, points = "AQI=", updatedAt = 5)
                db.dao().upsertDayCurves(listOf(curve))
                assertEquals(5L, db.dao().dayCurves(CURVE_DAY_HR).single().updatedAt)
                assertTrue(db.dao().dayCurves(CURVE_DAY_BATTERY).isEmpty())
            }
        } finally {
            db.close()
        }
    }

    /** Список колонок миграции — в точности новые поля дня: иначе часть показателей тихо не сохранялась бы. */
    @Test
    fun healthDayExtraColumnsMatchEntity() {
        val schema9 = Json.parseToJsonElement(File("schemas/com.sonnik.topower.data.AppDatabase/9.json").readText())
            .jsonObject["database"]!!.jsonObject
        val oldColumns = schema9["entities"]!!.jsonArray
            .map { it.jsonObject }
            .single { it["tableName"]!!.jsonPrimitive.content == "health_days" }["fields"]!!.jsonArray
            .map { it.jsonObject["columnName"]!!.jsonPrimitive.content }
            .toSet()
        val entity = HealthDayEntity::class.java
        val newFields = entity.declaredFields.filter { !Modifier.isStatic(it.modifiers) }.map { it.name }.toSet() - oldColumns
        assertEquals(newFields, HEALTH_DAY_EXTRA_COLUMNS.map { it.substringBefore(' ') }.toSet())

        HEALTH_DAY_EXTRA_COLUMNS.forEach { column ->
            val name = column.substringBefore(' ')
            val fieldType = entity.getDeclaredField(name).type.name
            val type = when (fieldType) {
                "java.lang.Integer", "java.lang.Long" -> "INTEGER"
                "java.lang.Double" -> "REAL"
                "java.lang.String" -> "TEXT"
                else -> throw AssertionError("Неизвестный тип поля $name: $fieldType")
            }
            assertEquals(name, type, column.substringAfter(' '))
        }
    }

    @Test
    fun migrate7To8AddsMeasurements() {
        createDatabase(7).apply {
            execSQL("INSERT INTO workouts (id, startedAt, finishedAt, bodyWeight, note, updatedAt) VALUES ('w1', 1000, 2000, 80.5, '', 1)")
            close()
        }
        val db = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(*MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            runBlocking {
                assertEquals(80.5, db.dao().allWorkouts().single().bodyWeight!!, 1e-9)
                assertEquals(0, db.dao().allMeasurements().size)
                db.dao().insertMeasurements(listOf(MeasurementEntity(takenAt = 5, part = "WAIST", valueCm = 82.0)))
                assertEquals(82.0, db.dao().allMeasurements().single().valueCm, 1e-9)
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun migrate6To7AddsTechnique() {
        createDatabase(6).apply {
            val cols = "id, name, category, note, trackReps, trackWeight, trackTime, trackDistance, useBodyWeight, archived, createdAt, updatedAt, bandAssist, muscles, repMin, repMax"
            execSQL("INSERT INTO exercises ($cols) VALUES ('e1', 'Планка', '', 'моя заметка', 0, 0, 1, 0, 1, 0, 1, 1, 0, 'ABS', NULL, NULL)")
            close()
        }
        val db = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(*MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            runBlocking {
                val e = db.dao().allExercises().single()
                assertEquals("моя заметка", e.note)
                assertEquals("", e.technique)
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun migrate5To6AddsRepRange() {
        createDatabase(5).apply {
            val cols = "id, name, category, note, trackReps, trackWeight, trackTime, trackDistance, useBodyWeight, archived, createdAt, updatedAt, bandAssist, muscles"
            execSQL("INSERT INTO exercises ($cols) VALUES ('e1', 'Жим', '', '', 1, 1, 0, 0, 0, 0, 1, 1, 0, 'CHEST')")
            close()
        }
        val db = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(*MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            runBlocking {
                val e = db.dao().allExercises().single()
                assertEquals("CHEST", e.muscles)
                assertNull(e.repMin)
                assertNull(e.repMax)
                db.dao().upsertExercise(e.copy(repMin = 8, repMax = 12))
                assertEquals(12, db.dao().allExercises().single().repMax)
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun migrate4To5AssignsMusclesByName() {
        createDatabase(4).apply {
            val cols = "id, name, category, note, trackReps, trackWeight, trackTime, trackDistance, useBodyWeight, archived, createdAt, updatedAt, bandAssist"
            execSQL("INSERT INTO exercises ($cols) VALUES ('e1', 'Подтягивания узким обратным хватом', '', '', 1, 1, 0, 0, 1, 0, 1, 1, 0)")
            execSQL("INSERT INTO exercises ($cols) VALUES ('e2', 'Резинка на трицепс из за спины', '', '', 1, 1, 0, 0, 0, 0, 1, 1, 0)")
            execSQL("INSERT INTO exercises ($cols) VALUES ('e3', 'Моё упражнение', '', '', 1, 1, 0, 0, 0, 0, 1, 1, 0)")
            close()
        }
        val db = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(*MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            runBlocking {
                val byId = db.dao().allExercises().associateBy { it.id }
                assertEquals("LATS,BICEPS,BRACHIALIS,TERES_MAJOR", byId.getValue("e1").muscles)
                assertEquals("TRICEPS", byId.getValue("e2").muscles)
                assertEquals("", byId.getValue("e3").muscles)
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun migrate3To4AddsWatchData() {
        createDatabase(3).apply {
            execSQL("INSERT INTO workouts (id, startedAt, finishedAt, bodyWeight, note, updatedAt) VALUES ('w1', 1, 2, 80.0, '', 1)")
            close()
        }
        val db = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(*MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            runBlocking {
                val workout = db.dao().allWorkouts().single()
                assertEquals(80.0, workout.bodyWeight!!, 1e-9)
                assertNull(workout.maxHeartRate)
                assertFalse(workout.hasWatchData)
                db.dao().upsertWorkout(workout.copy(maxHeartRate = 165, watchDurationSec = 4320, calories = 540))
                val updated = db.dao().allWorkouts().single()
                assertEquals(165, updated.maxHeartRate)
                assertEquals(540, updated.calories)
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun migrate2To3AddsRestTime() {
        createDatabase(2).apply {
            execSQL(
                "INSERT INTO exercises (id, name, category, note, trackReps, trackWeight, trackTime, trackDistance, " +
                    "useBodyWeight, archived, createdAt, updatedAt, equipmentType, bandAssist) " +
                    "VALUES ('e1', 'Подтягивания', '', '', 1, 0, 0, 0, 1, 0, 1, 1, 'BAND', 1)"
            )
            close()
        }
        val db = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(*MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            runBlocking {
                val exercise = db.dao().allExercises().single()
                assertEquals("BAND", exercise.equipmentType)
                assertNull(exercise.restSec)
                db.dao().setExerciseRest("e1", 120, 2)
                assertEquals(120, db.dao().allExercises().single().restSec)
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun migrate1To2KeepsData() {
        createDatabase(1).apply {
            execSQL(
                "INSERT INTO exercises (id, name, category, note, trackReps, trackWeight, trackTime, trackDistance, " +
                    "useBodyWeight, archived, createdAt, updatedAt) VALUES ('e1', 'Жим', '', '', 1, 1, 0, 0, 0, 0, 1, 1)"
            )
            execSQL("INSERT INTO workouts (id, startedAt, finishedAt, bodyWeight, note, updatedAt) VALUES ('w1', 1, NULL, 80.0, '', 1)")
            execSQL(
                "INSERT INTO workout_exercises (id, workoutId, exerciseId, position, plannedSets, updatedAt) " +
                    "VALUES ('we1', 'w1', 'e1', 0, 3, 1)"
            )
            execSQL(
                "INSERT INTO sets (id, workoutExerciseId, position, reps, weight, durationSec, distanceKm, isWarmup, " +
                    "createdAt, updatedAt) VALUES ('s1', 'we1', 0, 10, 60.0, NULL, NULL, 0, 1, 1)"
            )
            close()
        }

        // Открываем базу так же, как приложение: Room проверит, что схема после миграции совпадает с кодом.
        val db = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(*MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            runBlocking {
                val dao = db.dao()
                val exercise = dao.allExercises().single()
                assertEquals("Жим", exercise.name)
                assertNull(exercise.equipmentType)
                assertFalse(exercise.bandAssist)

                val set = dao.allSets().single()
                assertEquals(60.0, set.weight!!, 1e-9)
                assertEquals(10, set.reps)
                assertFalse(set.pair)
                assertNull(set.equipmentId)

                dao.insertEquipment(listOf(EquipmentEntity(type = EquipmentType.BAND.name, minResistance = 7.0, maxResistance = 16.0)))
                assertEquals(1, dao.allEquipment().size)
            }
        } finally {
            db.close()
        }
    }
}

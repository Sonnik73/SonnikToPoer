package com.sonnik.topower.data

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sonnik.topower.domain.Muscle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class)
class ExercisePackTest {
    @Test fun everyMuscleHasAtLeastThreeExercises() {
        Muscle.entries.forEach { m ->
            val count = DEFAULT_ALL.count { m in it.muscles }
            assertTrue("$m: $count", count >= 3)
        }
    }

    @Test fun namesAreUniqueAndRangesValid() {
        val all = DEFAULT_ALL
        assertEquals(all.size, all.map { it.nameRu.lowercase() }.toSet().size)
        assertEquals(all.size, all.map { it.nameEn.lowercase() }.toSet().size)
        (EXERCISE_PACK_2 + EXERCISE_PACK_4 + EXERCISE_PACK_5 + EXERCISE_PACK_6 + EXERCISE_PACK_7).forEach { e ->
            e.reps?.let { assertTrue(e.nameRu, it.first in 1..it.last) }
            assertTrue(e.nameRu, e.trackReps == (e.reps != null))
        }
    }

    @Test fun gymPackHasTechniqueTargetsAndUniqueNamesInBothLanguages() {
        assertEquals(177, DEFAULT_ALL.size)
        assertEquals(2, EXERCISE_PACK_7.size)
        assertEquals(32, EXERCISE_PACK_6.size)
        assertEquals(60, EXERCISE_PACK_5.size)
        assertEquals(
            mapOf(EquipmentType.MACHINE to 30, EquipmentType.CABLE to 14, EquipmentType.SMITH to 6,
                EquipmentType.ASSISTED to 2, EquipmentType.BARBELL to 8),
            EXERCISE_PACK_5.groupingBy { it.equipmentType }.eachCount(),
        )
        DEFAULT_ALL.forEach { e ->
            e.searchNames.forEach { assertEquals(it, e, standardExercise(it)) }
        }
        EXERCISE_PACK_5.forEach { e ->
            assertTrue(e.nameRu, e.trackWeight && e.trackReps && e.muscles.isNotEmpty())
            assertEquals(e.equipmentType == EquipmentType.ASSISTED, e.useBodyWeight)
            assertEquals(e.toEntity(true).technique, techniqueFor(e.nameEn, true))
            assertEquals(e.toEntity(false).technique, techniqueFor(e.nameRu, false))
            assertTrue(e.nameRu, TECHNIQUE.getValue(e.nameRu).toList().all { text ->
                text.lines().all { it.startsWith("• ") && it.length > 10 }
            })
        }
    }

    @Test fun gymUpgradePreservesCustomExercisesAndDoesNotUndoDeletions() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        try {
            val settings = AppSettings(context)
            settings.defaultsSeeded = true
            settings.exercisePack = 4
            val repo = Repository(db, CoroutineScope(Dispatchers.Unconfined), settings)
            val personal = listOf(
                ExerciseEntity(name = " ЖИМ   ногами в тренажере ", muscles = "QUADS", technique = "Моя техника"),
                ExerciseEntity(name = "Assisted PULL UP", archived = true),
                ExerciseEntity(name = "Пек-дек", restSec = 90),
            )
            val dao = db.dao()
            dao.insertExercises(personal)
            val workout = WorkoutEntity(startedAt = 1234L)
            dao.upsertWorkout(workout)
            val item = WorkoutExerciseEntity(workoutId = workout.id, exerciseId = personal.first().id, position = 0)
            dao.upsertWorkoutExercise(item)
            val set = SetEntity(workoutExerciseId = item.id, position = 0, reps = 8, weight = 90.0)
            dao.upsertSet(set)
            val old = repo.exportBackup()
            repo.seedDefaultsIfNeeded(settings, russian = false)
            assertEquals(60 + EXERCISE_PACK_6.size + EXERCISE_PACK_7.size, dao.exerciseCount())
            assertTrue(dao.allExercises().containsAll(personal))
            assertTrue(dao.allExercises().any { it.name == "Barbell curl" })
            repo.importBackup(old)
            assertEquals(60 + EXERCISE_PACK_6.size + EXERCISE_PACK_7.size, dao.exerciseCount())
            assertTrue(dao.allExercises().containsAll(personal))
            assertEquals(listOf(item), dao.allWorkoutExercises())
            assertEquals(listOf(set), dao.allSets())
            val deleted = dao.allExercises().first { it.equipmentType == "SMITH" }
            repo.deleteOrArchiveExercise(deleted)
            repo.seedDefaultsIfNeeded(settings, russian = true)
            repo.importBackup(repo.exportBackup())
            assertEquals(7, settings.exercisePack)
            assertEquals(59 + EXERCISE_PACK_6.size + EXERCISE_PACK_7.size, dao.exerciseCount())
            assertTrue(dao.allExercises().none { it.name == deleted.name })
        } finally {
            db.close()
        }
    }

    @Test fun packIsAddedOnceWithoutDuplicates() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        try {
            val repo = Repository(db, CoroutineScope(Dispatchers.Unconfined))
            val settings = AppSettings(context)
            // Уже установленное приложение: свои упражнения, одно совпадает с набором.
            settings.defaultsSeeded = true
            db.dao().insertExercises(listOf(ExerciseEntity(name = "Моё"), ExerciseEntity(name = "Жим гантелей лёжа")))
            repo.seedDefaultsIfNeeded(settings, russian = true)
            repo.seedDefaultsIfNeeded(settings, russian = true)
            val names = db.dao().allExercises().map { it.name }
            assertEquals(2 + EXERCISE_PACK_2.size - 1 + EXERCISE_PACK_4.size + EXERCISE_PACK_5.size + EXERCISE_PACK_6.size + EXERCISE_PACK_7.size, names.size)
            assertEquals(1, names.count { it == "Жим гантелей лёжа" })
            assertEquals(12, db.dao().allExercises().first { it.name == "Махи гантелями в стороны" }.repMin)
        } finally {
            db.close()
        }
    }

    @Test fun generatedTemplateTargetsRestedMuscles() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        try {
            val repo = Repository(db, CoroutineScope(Dispatchers.Unconfined))
            val dao = db.dao()
            dao.insertExercises(EXERCISE_PACK_2.map { it.toEntity(russian = true) })
            // Вчера — грудь и трицепс: их упражнения в подборку попасть не должны.
            val bench = dao.allExercises().first { it.name == "Жим гантелей лёжа" }
            val now = System.currentTimeMillis()
            val w = WorkoutEntity(startedAt = now - 20 * 3_600_000L, finishedAt = now - 19 * 3_600_000L)
            dao.upsertWorkout(w)
            val item = WorkoutExerciseEntity(workoutId = w.id, exerciseId = bench.id, position = 0, recoveryHours = 72)
            dao.upsertWorkoutExercise(item)
            dao.upsertSet(SetEntity(workoutExerciseId = item.id, position = 0, reps = 10, weight = 12.0))

            val id = repo.generateTemplate(now) { "Подбор: " + it.joinToString() }!!
            val picked = dao.getTemplateExercises(id).map { te -> dao.allExercises().first { it.id == te.exerciseId } }
            assertTrue(picked.size in 4..6)
            picked.forEach { e ->
                val muscles = Muscle.parse(e.muscles)
                assertTrue(e.name, Muscle.CHEST !in muscles && Muscle.TRICEPS !in muscles && Muscle.FRONT_DELTS !in muscles)
            }
        } finally {
            db.close()
        }
    }

    @Test fun everyDefaultExerciseHasTechnique() {
        DEFAULT_ALL.forEach { e ->
            val (ru, en) = TECHNIQUE[e.nameRu] ?: error("нет техники: ${e.nameRu}")
            assertTrue(e.nameRu, ru.lines().size == 3 && en.lines().size == 3)
            assertEquals(ru, e.toEntity(russian = true).technique)
            assertEquals(en, e.toEntity(russian = false).technique)
        }
        assertEquals(TECHNIQUE.keys, DEFAULT_ALL.map { it.nameRu }.toSet())
    }

    @Test fun techniqueFoundByAnyName() {
        val ru = TECHNIQUE.getValue("Резинка на трицепс из-за спины").first
        assertEquals(ru, techniqueFor("Резинка на трицепс из за спины", russian = true))
        assertEquals(TECHNIQUE.getValue("Планка").second, techniqueFor("Plank", russian = false))
        assertEquals(TECHNIQUE.getValue("Планка").first, techniqueFor(" планка ", russian = true))
        assertEquals(null, techniqueFor("Моё упражнение", russian = true))
    }

    @Test fun existingExercisesGetTechniqueOnce() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        try {
            val repo = Repository(db, CoroutineScope(Dispatchers.Unconfined))
            val settings = AppSettings(context)
            settings.defaultsSeeded = true
            settings.exercisePack = 2
            db.dao().insertExercises(
                listOf(
                    ExerciseEntity(name = "Планка"),
                    ExerciseEntity(name = "Пресс с роликом", technique = "Моя техника"),
                    ExerciseEntity(name = "Моё"),
                )
            )
            repo.seedDefaultsIfNeeded(settings, russian = true)
            val byName = db.dao().allExercises().associateBy { it.name }
            assertEquals(TECHNIQUE.getValue("Планка").first, byName.getValue("Планка").technique)
            assertEquals("Моя техника", byName.getValue("Пресс с роликом").technique)
            assertEquals("", byName.getValue("Моё").technique)
            assertEquals(7, settings.exercisePack)
        } finally {
            db.close()
        }
    }

    @Test fun pack4UpgradesUntouchedMusclesOnly() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        try {
            val repo = Repository(db, CoroutineScope(Dispatchers.Unconfined))
            val settings = AppSettings(context)
            settings.defaultsSeeded = true
            settings.exercisePack = 3
            db.dao().insertExercises(
                listOf(
                    ExerciseEntity(name = "Молотки с гантелями", muscles = "BICEPS,FOREARMS"),
                    ExerciseEntity(name = "Подтягивания прямым широким хватом", muscles = "LATS,BICEPS"),
                    ExerciseEntity(name = "Австралийские подтягивания", muscles = "LATS"),
                )
            )
            repo.seedDefaultsIfNeeded(settings, russian = true)
            val byName = db.dao().allExercises().groupBy { it.name }
            assertEquals("BICEPS,BRACHIALIS,BRACHIORADIALIS", byName.getValue("Молотки с гантелями").single().muscles)
            assertEquals(MUSCLE_UPGRADES_1_31.size, 17)
            // Мышцы изменены пользователем — не трогаем.
            assertEquals("LATS,BICEPS", byName.getValue("Подтягивания прямым широким хватом").single().muscles)
            // Уже есть с таким названием — не дублируем.
            assertEquals(1, byName.getValue("Австралийские подтягивания").size)
            assertEquals("TIBIALIS", byName.getValue("Подъёмы носков стоя у стены").single().muscles)
            assertEquals(7, settings.exercisePack)
        } finally {
            db.close()
        }
    }

    /** Копия из старой версии: после восстановления добавляются наборы и мышцы, которых в ней не было. */
    @Test fun oldBackupGetsNewPacksAfterRestore() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        try {
            val settings = AppSettings(context)
            settings.defaultsSeeded = true
            settings.exercisePack = 4
            val repo = Repository(db, CoroutineScope(Dispatchers.Unconfined), settings)
            val old = BackupCodec.encode(
                BackupFile(exercises = listOf(ExerciseEntity(name = "Молотки с гантелями", muscles = "BICEPS,FOREARMS"), ExerciseEntity(name = "Моё")))
            )
            repo.importBackup(old)
            val byName = db.dao().allExercises().associateBy { it.name }
            assertEquals("BICEPS,BRACHIALIS,BRACHIORADIALIS", byName.getValue("Молотки с гантелями").muscles)
            // Название — на языке телефона (в тестах он может быть любым).
            val added = EXERCISE_PACK_4.first { it.nameRu == "Подъёмы носков стоя у стены" }
            val addedName = listOf(added.nameRu, added.nameEn).first { it in byName }
            assertTrue("Моё" in byName)
            assertEquals(7, settings.exercisePack)

            // Новая копия помнит уровень набора: удалённое пользователем упражнение не возвращается.
            repo.deleteOrArchiveExercise(byName.getValue(addedName))
            val fresh = repo.exportBackup()
            repo.importBackup(fresh)
            assertTrue(db.dao().allExercises().none { it.name == addedName })
        } finally {
            db.close()
        }
    }

    @Test fun packLevelIsInferredFromOldBackup() {
        assertEquals(1, inferExercisePack(listOf(ExerciseEntity(name = "Моё"))))
        assertEquals(3, inferExercisePack(listOf(ExerciseEntity(name = "Моё", technique = "Так"))))
        assertEquals(4, inferExercisePack(listOf(ExerciseEntity(name = EXERCISE_PACK_4.first().nameRu))))
    }
}

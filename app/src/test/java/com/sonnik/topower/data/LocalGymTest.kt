package com.sonnik.topower.data

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sonnik.topower.data.EquipmentType.*
import com.sonnik.topower.ui.exercises.ToolFilter
import com.sonnik.topower.ui.exercises.filterExercises
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class)
class LocalGymTest {
    private val types = GYM_ITEMS.map { it.type }.toSet()

    @Test fun allNewExercisesMatchTheGymAndHaveInstructionsInBothLanguages() {
        for (ru in listOf(true, false)) {
            val exercises = DEFAULT_ALL.map { it.toEntity(ru) }
            val gym = ToolFilter.available(exercises, types).first()
            assertEquals("MY_GYM", gym.key)
            EXERCISE_PACK_6.forEach { definition ->
                val e = definition.toEntity(ru)
                assertTrue(e.name, gym.matches(e))
                assertEquals(e.name, 3, e.technique.lines().count { it.startsWith("• ") })
                assertTrue(e.name, e.muscles.isNotBlank() && e.repMin != null && e.repMax != null)
                assertEquals(e.name, definition.equipmentType!!.isBodySupport, e.useBodyWeight)
            }
            assertTrue(exercises.filter(gym::matches).none { it.equipmentType in listOf("SMITH", "MACHINE", "ASSISTED") })
            fun search(query: String) = filterExercises(exercises, query, null, gym) { it.name }
            assertEquals(6, search("мешок").size)
            assertEquals(3, search("пресс на брусьях").size)
            for ((q, type) in listOf("веревка с шариками" to ROPE, "кривой гриф" to CURVED_HANDLE,
                "прямая перекладина" to STRAIGHT_HANDLE, "скамья" to BENCH, "турник" to PULL_UP_BAR)) {
                val matches = search(q)
                assertTrue(q, matches.isNotEmpty() && matches.all { type in it.gymTools() })
            }
        }
    }

    @Test fun onlyCompatibleAttachmentsAndSupportsAreOffered() {
        val pull = standardExercise("Lat pulldown")!!.toEntity(true)
        assertFalse(pull.inGym(setOf(HIGH_PULLEY, ROPE)))
        assertFalse(pull.inGym(setOf(STRAIGHT_HANDLE)))
        assertTrue(pull.inGym(setOf(HIGH_PULLEY, CURVED_HANDLE)))
        val items = GYM_ITEMS.map { it.toEntity() }
        assertEquals(setOf(STRAIGHT_HANDLE, CURVED_HANDLE), pull.setEquipment(items).map { it.equipmentType }.toSet())
        val rope = standardExercise("Тяга верхнего блока с канатом")!!.toEntity(false)
        assertEquals(ROPE, rope.setEquipment(items).single().equipmentType)
        assertTrue(rope.setEquipment(items.map { it.copy(archived = true) }).isEmpty())
        val press = standardExercise("Жим гантелей лёжа")!!.toEntity(true)
        assertFalse(press.inGym(setOf(DUMBBELL)))
        assertTrue(press.inGym(setOf(DUMBBELL, BENCH)))
        val chin = standardExercise("Подтягивания узким обратным хватом")!!.toEntity(false)
        assertTrue(chin.inGym(setOf(PULL_UP_BAR)))
        assertFalse(chin.inGym(setOf(DIP_BARS)))
    }

    @Test fun upgradeFrom164KeepsExistingRowsAndOnlyAddsEquipmentOnRequest() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        try {
            val settings = AppSettings(context)
            settings.defaultsSeeded = true
            settings.exercisePack = 5
            val repo = Repository(db, CoroutineScope(Dispatchers.Unconfined), settings)
            val dao = db.dao()
            val old = ExerciseEntity(name = "Kettlebell swing", archived = true, technique = "Мой вариант")
            dao.insertExercises(listOf(old))
            val bell = EquipmentEntity(type = "KETTLEBELL", name = "Моя гиря", weight = 16.0)
            val archived = EquipmentEntity(type = "SANDBAG", weight = 10.0, archived = true)
            dao.insertEquipment(listOf(bell, archived))
            val backup = repo.exportBackup()
            repo.seedDefaultsIfNeeded(settings, russian = true)
            assertEquals(6, settings.exercisePack)
            assertEquals(32, dao.exerciseCount())
            assertTrue(old in dao.allExercises())
            assertEquals(setOf(bell, archived), dao.allEquipment().toSet())
            repo.importBackup(backup)
            assertEquals(32, dao.exerciseCount())
            repo.addGymEquipment(GYM_ITEMS.filter { it.type == SANDBAG })
            assertEquals(11, missingGymItems(dao.allEquipment()).size)
            repeat(2) { repo.addGymEquipment(GYM_ITEMS) }
            val all = dao.allEquipment()
            assertTrue(bell in all && archived in all)
            val active = all.filterNot { it.archived }
            assertEquals(15, active.size)
            assertEquals(listOf(5.0, 10.0, 16.0, 20.0), active.mapNotNull { it.weight }.sorted())
            assertTrue(missingGymItems(all).isEmpty())
            repo.importBackup(repo.exportBackup())
            assertEquals(all.toSet(), dao.allEquipment().toSet())
        } finally {
            db.close()
        }
    }
}

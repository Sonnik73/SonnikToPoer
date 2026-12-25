package com.sonnik.topower.ui

import com.sonnik.topower.data.EXERCISE_PACK_5
import com.sonnik.topower.data.EquipmentType
import com.sonnik.topower.data.GYM_ITEMS
import com.sonnik.topower.data.SetEntity
import com.sonnik.topower.data.standardExercise
import com.sonnik.topower.domain.TargetKind
import com.sonnik.topower.ui.workout.targetFor
import org.junit.Assert.assertEquals
import org.junit.Test

class GymTargetTest {
    private fun next(type: EquipmentType, weight: Double) = EXERCISE_PACK_5.first { it.equipmentType == type }.let {
        val previous = SetEntity(workoutExerciseId = "x", position = 0, reps = it.reps!!.last, weight = weight)
        targetFor(it.toEntity(true), listOf(previous), emptyList())!!
    }

    @Test fun machineTargetsWorkWithoutInventory() {
        listOf(EquipmentType.MACHINE, EquipmentType.CABLE, EquipmentType.SMITH, EquipmentType.BARBELL).forEach {
            val goal = next(it, 40.0)
            assertEquals(TargetKind.MORE_LOAD, goal.target.kind)
            assertEquals(42.5, goal.set.weight!!, 1e-9)
            assertEquals(null, goal.set.equipmentId)
        }
    }

    @Test fun targetsRespectBagSizesAndKeepManualLoadEquipment() {
        val equipment = GYM_ITEMS.map { it.toEntity() }
        fun target(name: String, load: Double, type: EquipmentType) = standardExercise(name)!!.let { e ->
            val item = equipment.single { it.equipmentType == type && (it.weight == null || it.weight == load) }
            val previous = SetEntity(workoutExerciseId = "x", position = 0, reps = e.reps!!.last,
                weight = load, equipmentId = item.id)
            targetFor(e.toEntity(true), listOf(previous), equipment)!!
        }
        for (kg in listOf(5.0, 10.0, 20.0)) {
            val bag = target("Приседания с мешком у груди", kg, EquipmentType.SANDBAG)
            assertEquals(TargetKind.MAKE_HARDER, bag.target.kind)
            assertEquals(kg, bag.set.weight!!, 1e-9)
            assertEquals(equipment.single { it.weight == kg }.id, bag.set.equipmentId)
        }
        val bell = target("Махи гирей двумя руками", 16.0, EquipmentType.KETTLEBELL)
        assertEquals(TargetKind.MAKE_HARDER, bell.target.kind)
        for ((name, type) in listOf("Жим штанги лёжа" to EquipmentType.BARBELL,
            "Lat pulldown" to EquipmentType.CURVED_HANDLE, "Жим гантелей лёжа" to EquipmentType.DUMBBELL)) {
            val next = target(name, 25.0, type)
            assertEquals(27.5, next.set.weight!!, 1e-9)
            assertEquals(equipment.single { it.equipmentType == type }.id, next.set.equipmentId)
        }
    }

    @Test fun assistanceDropsUntilBodyWeight() {
        assertEquals(-17.5, next(EquipmentType.ASSISTED, -20.0).set.weight!!, 1e-9)
        assertEquals(0.0, next(EquipmentType.ASSISTED, -1.0).set.weight!!, 1e-9)
        assertEquals(TargetKind.MAKE_HARDER, next(EquipmentType.ASSISTED, 0.0).target.kind)
    }
}

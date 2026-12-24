package com.sonnik.topower.ui

import com.sonnik.topower.data.EXERCISE_PACK_5
import com.sonnik.topower.data.EquipmentType
import com.sonnik.topower.data.SetEntity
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

    @Test fun assistanceDropsUntilBodyWeight() {
        assertEquals(-17.5, next(EquipmentType.ASSISTED, -20.0).set.weight!!, 1e-9)
        assertEquals(0.0, next(EquipmentType.ASSISTED, -1.0).set.weight!!, 1e-9)
        assertEquals(TargetKind.MAKE_HARDER, next(EquipmentType.ASSISTED, 0.0).target.kind)
    }
}

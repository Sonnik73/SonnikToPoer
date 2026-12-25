package com.sonnik.topower.ui.exercises

import com.sonnik.topower.data.EquipmentType
import com.sonnik.topower.data.ExerciseEntity
import com.sonnik.topower.data.exerciseKey
import com.sonnik.topower.data.gymTools
import com.sonnik.topower.data.inGym
import com.sonnik.topower.data.matchesGymTool
import com.sonnik.topower.data.standardExercise
import com.sonnik.topower.domain.Muscle

/** Крупные части тела для фильтра списка упражнений. */
enum class BodyArea(val muscles: Set<Muscle>) {
    CHEST(setOf(Muscle.CHEST, Muscle.SERRATUS)),
    BACK(setOf(Muscle.LATS, Muscle.TRAPS, Muscle.LOWER_BACK, Muscle.TERES_MAJOR)),
    SHOULDERS(setOf(Muscle.FRONT_DELTS, Muscle.SIDE_DELTS, Muscle.REAR_DELTS, Muscle.INFRASPINATUS)),
    ARMS(setOf(Muscle.BICEPS, Muscle.TRICEPS, Muscle.FOREARMS, Muscle.BRACHIALIS, Muscle.BRACHIORADIALIS)),
    CORE(setOf(Muscle.ABS, Muscle.OBLIQUES)),
    LEGS(setOf(Muscle.QUADS, Muscle.HAMSTRINGS, Muscle.GLUTES, Muscle.ADDUCTORS, Muscle.CALVES, Muscle.TIBIALIS)),
}

/** Выбор одного снаряда, всех доступных в зале упражнений или собственного веса. */
data class ToolFilter(val type: EquipmentType?, val inventory: Set<EquipmentType>? = null) {
    val key: String get() = if (inventory != null) "MY_GYM" else type?.name ?: "BODYWEIGHT"

    fun matches(e: ExerciseEntity): Boolean = when {
        inventory != null -> e.inGym(inventory)
        type == null -> e.useBodyWeight
        else -> type in e.gymTools()
    }

    companion object {
        val BODYWEIGHT = ToolFilter(null)

        fun available(
            exercises: List<ExerciseEntity>,
            inventory: Set<EquipmentType> = emptySet(),
        ): List<ToolFilter> {
            val types = exercises.flatMapTo(mutableSetOf()) { it.gymTools() }
            val (items, machines) = EquipmentType.entries.filter { it in types }.partition { it.usesInventory }
            val (owned, other) = items.partition { it in inventory }
            return buildList {
                if (inventory.isNotEmpty() && exercises.any { it.inGym(inventory) }) add(ToolFilter(null, inventory))
                addAll(machines.map { ToolFilter(it) })
                addAll(owned.map { ToolFilter(it) })
                if (exercises.any { it.useBodyWeight }) add(BODYWEIGHT)
                addAll(other.map { ToolFilter(it) })
            }
        }
    }
}

/** Поиск по обоим языкам и названиям на тренажёрах, в том числе в истории. */
internal fun ExerciseEntity.matchesName(key: String): Boolean =
    key.isEmpty() || exerciseKey(name).contains(key) ||
        standardExercise(name)?.searchNames?.any { key in it } == true

/**
 * Отбор упражнений: [query] ищется в названии и в названиях основных мышц ([muscleName]),
 * [area] — хотя бы одна основная мышца из части тела, [tool] — инвентарь. Пустой фильтр пропускает всё.
 */
fun filterExercises(
    exercises: List<ExerciseEntity>,
    query: String,
    area: BodyArea?,
    tool: ToolFilter?,
    muscleName: (Muscle) -> String,
): List<ExerciseEntity> {
    val q = exerciseKey(query)
    val results = exercises.filter { e ->
        if (tool != null && !tool.matches(e)) return@filter false
        if (area == null && q.isEmpty()) return@filter true
        val muscles = Muscle.parse(e.muscles)
        (area == null || muscles.any { it in area.muscles }) &&
            (e.matchesName(q) || e.matchesGymTool(q) || q in exerciseKey(e.category) || muscles.any { q in exerciseKey(muscleName(it)) })
    }
    // Точное совпадение (включая «leg press») должно идти перед вариантами движения.
    val match = standardExercise(query) ?: return results
    val (exact, variants) = results.partition { standardExercise(it.name) == match }
    return exact + variants
}

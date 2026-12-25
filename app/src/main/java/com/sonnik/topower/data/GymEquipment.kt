package com.sonnik.topower.data

import com.sonnik.topower.data.EquipmentType.*

/** Пустой вес означает ручной ввод в подходе или оборудование без собственной нагрузки. */
data class GymItem(val type: EquipmentType, val weight: Double? = null) {
    fun toEntity() = EquipmentEntity(type = type.name, weight = weight)
}

internal val GYM_ITEMS = listOf(
    GymItem(BARBELL), GymItem(PLATE), GymItem(DUMBBELL), GymItem(KETTLEBELL, 16.0),
    GymItem(SANDBAG, 5.0), GymItem(SANDBAG, 10.0), GymItem(SANDBAG, 20.0),
    GymItem(HIGH_PULLEY), GymItem(ROPE), GymItem(STRAIGHT_HANDLE), GymItem(CURVED_HANDLE),
    GymItem(PULL_UP_BAR), GymItem(DIP_BARS), GymItem(AB_STATION), GymItem(BENCH), GymItem(PREACHER_BENCH),
)

internal fun missingGymItems(existing: List<EquipmentEntity>): List<GymItem> =
    GYM_ITEMS.filterNot { preset ->
        existing.any { !it.archived && it.equipmentType == preset.type &&
            (preset.weight == null || it.weight == preset.weight) }
    }

/** Дополнительные требования привязаны к стандартному упражнению с тем же основным снарядом. */
internal fun ExerciseEntity.gymDefinition(): DefaultExercise? =
    standardExercise(name)?.takeIf { it.equipmentType?.name == equipmentType }

internal fun ExerciseEntity.gymTools(): Set<EquipmentType> {
    val definition = gymDefinition()
    return buildSet {
        EquipmentType.of(equipmentType)?.let { add(it) }
        addAll(definition?.supports.orEmpty())
        if (definition != null && definition.handles.isNotEmpty()) {
            add(HIGH_PULLEY)
            addAll(definition.handles)
        }
    }
}

internal fun ExerciseEntity.inGym(available: Set<EquipmentType>): Boolean {
    val primary = EquipmentType.of(equipmentType)
    val definition = gymDefinition()
    val supports = definition?.supports.orEmpty()
    if (supports.isNotEmpty() && supports.none { it in available }) return false
    return when {
        primary == CABLE -> HIGH_PULLEY in available && definition?.handles?.any { it in available } == true
        primary?.isHandle == true -> primary in available && HIGH_PULLEY in available
        primary == null -> supports.isNotEmpty()
        else -> primary in available
    }
}

/** Насадка сохраняется с подходом, а рабочий вес берётся со шкалы блока. */
internal fun ExerciseEntity.setEquipment(items: List<EquipmentEntity>): List<EquipmentEntity> {
    val handles = gymDefinition()?.handles.orEmpty()
    return items.filter { !it.archived && if (handles.isEmpty()) it.type == equipmentType else it.equipmentType in handles }
}

private val gymKeywords = mapOf(
    SANDBAG to "мешок с ручками|мешки|тренировочный мешок|сэндбэг|сэндбег|сандбэг|пауэрбэг|power bag|sandbag",
    ROPE to "канат|верёвка с шариками|канатная рукоять|rope",
    STRAIGHT_HANDLE to "прямая перекладина|прямой гриф|прямая рукоять|straight bar",
    CURVED_HANDLE to "кривой гриф|изогнутый гриф|изогнутая рукоять|curved bar|angled bar",
    HIGH_PULLEY to "верхний блок|верхнего блока|на верхнем блоке|high pulley",
    AB_STATION to "упор для пресса|подушка для пресса|стойка для пресса|пресс на брусьях|captain's chair",
    BENCH to "скамья|регулируемая скамья|скамейка|bench",
    PREACHER_BENCH to "скамья Скотта|скамейка Скотта|парта Скотта|скамья Скота|preacher bench|Scott bench|preacher curl",
    PULL_UP_BAR to "турник|pull up bar",
    DIP_BARS to "брусья|parallel bars",
    PLATE to "блин|блины|диск|weight plate",
    KETTLEBELL to "гиря|гири|kettlebell",
    BARBELL to "штанга|barbell",
    DUMBBELL to "гантели|dumbbell",
).mapValues { (_, text) -> text.split('|').map(::exerciseKey) }

internal fun ExerciseEntity.matchesGymTool(key: String) =
    gymTools().any { type -> gymKeywords[type]?.any { key in it } == true }

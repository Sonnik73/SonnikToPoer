package com.sonnik.topower.ui.workout

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.sonnik.topower.R
import com.sonnik.topower.data.EquipmentEntity
import com.sonnik.topower.data.EquipmentType
import com.sonnik.topower.data.ExerciseEntity
import com.sonnik.topower.data.SetEntity
import com.sonnik.topower.domain.PlainSet
import com.sonnik.topower.domain.SetTarget
import com.sonnik.topower.domain.TargetKind
import com.sonnik.topower.domain.nextTarget
import com.sonnik.topower.domain.repRange
import com.sonnik.topower.ui.common.formatSet
import com.sonnik.topower.ui.stats.config

/** Цель на сегодня: [set] — подход, которым заполняется форма, [sets] — сколько рабочих подходов было. */
data class TargetUi(val target: SetTarget, val set: SetEntity, val sets: Int)

/** Шаг веса для упражнений без инвентаря. */
private const val WEIGHT_STEP = 2.5

/**
 * Следующая нагрузка после [weight]: ближайший снаряд тяжелее из инвентаря (для резины-помощника —
 * слабее), без инвентаря — +[WEIGHT_STEP] кг. null — тяжелее нечем.
 */
internal fun nextLoad(exercise: ExerciseEntity, weight: Double, equipment: List<EquipmentEntity>): Pair<Double, EquipmentEntity?>? {
    val type = EquipmentType.of(exercise.equipmentType)
    val available = equipment.filter { !it.archived && it.type == exercise.equipmentType }
    val candidates = when {
        type == EquipmentType.ASSISTED ->
            return if (weight < 0.0) (weight + WEIGHT_STEP).coerceAtMost(0.0) to null else null
        type?.usesInventory != true || type.hasNoLoad || (type.allowsManualWeight && available.none { it.weight != null }) ->
            return (weight + WEIGHT_STEP) to null
        type.isBand -> available.mapNotNull { eq ->
            eq.maxResistance?.let { (if (exercise.bandAssist) -it else it) to eq }
        }
        else -> available.mapNotNull { eq -> eq.weight?.let { it to eq } }
    }
    val next = candidates.filter { it.first > weight + 1e-9 }.minByOrNull { it.first } ?: return null
    // В наборе мешков шаг 5 → 10 → 20 кг. Большой скачок оставляем на выбор пользователя.
    if (type == EquipmentType.SANDBAG && weight > 0 && next.first - weight > WEIGHT_STEP) return null
    return next
}

/** Рассчитывает цель по рабочим подходам прошлой тренировки [previous]. */
fun targetFor(exercise: ExerciseEntity, previous: List<SetEntity>, equipment: List<EquipmentEntity>): TargetUi? {
    val working = previous.filter { !it.isWarmup }
    if (working.isEmpty()) return null
    val loads = mutableMapOf<Double, EquipmentEntity?>()
    val target = nextTarget(
        previous = working.map { PlainSet(it.reps, it.weight, it.durationSec, it.distanceKm) },
        cfg = exercise.config(),
        repRange = repRange(exercise.repMin, exercise.repMax),
    ) { w -> nextLoad(exercise, w, equipment)?.let { (weight, eq) -> loads[weight] = eq; weight } } ?: return null

    // Основа — последний подход в рабочем весе: снаряд, пара, резина остаются те же.
    val topWeight = working.mapNotNull { it.weight }.maxOrNull()
    val base = (working.lastOrNull { it.weight == topWeight } ?: working.last()).copy(
        reps = target.reps,
        durationSec = target.durationSec,
        distanceKm = target.distanceKm,
        isWarmup = false,
    )
    val set = if (target.kind == TargetKind.MORE_LOAD) {
        val eq = loads[target.weight]
        when {
            eq == null -> base.copy(
                weight = target.weight,
                equipmentId = equipment.find { it.id == base.equipmentId && !it.archived && it.weight == null &&
                    !it.equipmentType.isBand }?.id,
                equipment2Id = null,
                bandMin = null,
            )
            eq.equipmentType.isBand -> base.copy(
                weight = target.weight,
                equipmentId = eq.id,
                equipment2Id = null,
                bandMin = eq.minResistance ?: 0.0,
            )
            else -> base.copy(weight = target.weight, equipmentId = eq.id, equipment2Id = null, bandMin = null)
        }
    } else {
        base
    }
    return TargetUi(target, set, working.size)
}

/** Строка «Цель: …» под прошлой тренировкой. */
@Composable
fun TargetLine(
    target: TargetUi,
    exercise: ExerciseEntity,
    equipment: Map<String, EquipmentEntity>,
) {
    val sets = formatSet(target.set, exercise, null, equipment) + if (target.sets > 1) " ×${target.sets}" else ""
    val note = when (target.target.kind) {
        TargetKind.MORE_LOAD -> stringResource(
            if (exercise.equipmentType == EquipmentType.ASSISTED.name) R.string.suggest_less_help else R.string.target_more_load
        )
        TargetKind.MAKE_HARDER -> stringResource(R.string.target_harder)
        else -> null
    }
    Text(
        stringResource(R.string.target_line, sets) + (note?.let { " — $it" } ?: ""),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
    )
}

package com.sonnik.topower.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.sonnik.topower.domain.Metric
import kotlinx.serialization.Serializable

/** Цель сравниваем с последним результатом. Начальная точка сохраняется при изменениях дневника. */
@Serializable
@Entity(
    tableName = "goals",
    foreignKeys = [ForeignKey(
        entity = ExerciseEntity::class, parentColumns = ["id"], childColumns = ["exerciseId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("exerciseId")],
)
data class GoalEntity(
    @PrimaryKey val name: String,
    val baseline: Double,
    val target: Double,
    val exerciseId: String? = null,
) {
    fun isValid(): Boolean {
        if (!baseline.isFinite() || !target.isFinite() || target <= 0.0 || baseline == target) return false
        if (exerciseId != null) {
            val metric = Metric.entries.find { name == exerciseKey(exerciseId, it) } ?: return false
            if (metric == Metric.TIME || metric == Metric.REPS) {
                if (target > Int.MAX_VALUE || target % 1.0 != 0.0) return false
            }
            return target > baseline
        }
        return when (name) {
            MONTH -> baseline == 0.0 && target <= Int.MAX_VALUE && target % 1.0 == 0.0
            BODY -> baseline > 0.0
            else -> baseline > 0.0 && MeasurementPart.entries.any { name == measurementKey(it) }
        }
    }

    fun progress(current: Double): Float =
        ((current - baseline) / (target - baseline)).coerceIn(0.0, 1.0).toFloat()

    fun achieved(current: Double): Boolean = if (target > baseline) current >= target else current <= target

    companion object {
        const val MONTH = "workoutsPerMonth"
        const val BODY = "bodyWeight"
        fun exerciseKey(id: String, metric: Metric) = "exercise.${metric.name}.$id"
        fun measurementKey(part: MeasurementPart) = "measurement.${part.name}"
    }
}

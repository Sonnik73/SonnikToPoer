package com.sonnik.topower.data

import kotlinx.serialization.Required
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate

const val BACKUP_APP_ID = "SonnikToPower"
const val BACKUP_FORMAT_VERSION = 2

/** Поля, которые записываются с первой версии, должны присутствовать даже в пустой копии. */
@Serializable
data class BackupFile(
    @Required val app: String = BACKUP_APP_ID,
    @Required val formatVersion: Int = BACKUP_FORMAT_VERSION,
    @Required val exportedAt: Long = now(),
    @Required val exercises: List<ExerciseEntity> = emptyList(),
    @Required val workouts: List<WorkoutEntity> = emptyList(),
    @Required val workoutExercises: List<WorkoutExerciseEntity> = emptyList(),
    @Required val sets: List<SetEntity> = emptyList(),
    @Required val templates: List<TemplateEntity> = emptyList(),
    @Required val templateExercises: List<TemplateExerciseEntity> = emptyList(),
    val equipment: List<EquipmentEntity> = emptyList(),
    /** С 1.38; в копиях старых версий поля нет — замеров просто нет. */
    val measurements: List<MeasurementEntity> = emptyList(),
    /** С 1.43: какие наборы упражнений по умолчанию уже добавлены; null — копия старой версии. */
    val exercisePack: Int? = null,
    /** С 1.52: пульс тренировок по секундам и дневные показатели из Garmin; в старых копиях их нет. */
    val hrCurves: List<HrCurveEntity> = emptyList(),
    val healthDays: List<HealthDayEntity> = emptyList(),
    /** С 1.53: все активности часов и кривые за день — пульс по минутам и Body Battery. */
    val watchActivities: List<WatchActivityEntity> = emptyList(),
    val dayCurves: List<DayCurveEntity> = emptyList(),
    val goals: List<GoalEntity> = emptyList(),
)

class InvalidBackupException(message: String) : Exception(message)

object BackupCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    fun encode(backup: BackupFile): String = json.encodeToString(BackupFile.serializer(), backup)

    fun decode(text: String): BackupFile {
        try {
            val backup = json.decodeFromString(BackupFile.serializer(), text)
            require(backup.app == BACKUP_APP_ID && backup.formatVersion in 1..BACKUP_FORMAT_VERSION)
            backup.checkContents()
            return backup
        } catch (e: IllegalArgumentException) {
            // Сообщение парсера может содержать личные данные из файла.
            throw InvalidBackupException("Invalid or incompatible SonnikToPower backup")
        } catch (e: java.time.format.DateTimeParseException) {
            throw InvalidBackupException("Invalid date in backup")
        }
    }

    /** Проверяем связи и ключи до показа предпросмотра, пока база и файл не затронуты. */
    private fun BackupFile.checkContents() {
        val exerciseIds = exercises.keys { it.id }
        val workoutIds = workouts.keys { it.id }
        val itemIds = workoutExercises.keys { it.id }
        val templateIds = templates.keys { it.id }
        sets.keys { it.id }
        templateExercises.keys { it.id }
        equipment.keys { it.id }
        measurements.keys { it.id }
        goals.keys { it.name }
        require(goals.all { it.isValid() && (it.exerciseId == null || it.exerciseId in exerciseIds) })
        hrCurves.keys { it.workoutId }
        healthDays.keys { it.date }
        watchActivities.keys { it.id }
        dayCurves.keys { it.date to it.kind }

        require(workoutExercises.all { it.workoutId in workoutIds && it.exerciseId in exerciseIds })
        require(sets.all { it.workoutExerciseId in itemIds })
        require(templateExercises.all { it.templateId in templateIds && it.exerciseId in exerciseIds })
        healthDays.forEach { LocalDate.parse(it.date) }
        hrCurves.forEach {
            require(it.workoutId in workoutIds && it.stepMs > 0)
            it.toSeries()
        }
        dayCurves.forEach {
            LocalDate.parse(it.date)
            require(it.stepMs > 0)
            it.toSeries()
        }
    }

    private inline fun <T, K> List<T>.keys(key: (T) -> K): Set<K> =
        mapTo(HashSet(), key).also { require(it.size == size) }
}

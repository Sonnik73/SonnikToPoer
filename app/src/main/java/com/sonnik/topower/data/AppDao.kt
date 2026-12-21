package com.sonnik.topower.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface AppDao {

    @Query("SELECT * FROM goals WHERE name = :name")
    fun observeGoal(name: String): Flow<GoalEntity?>

    @Query("SELECT * FROM goals ORDER BY name")
    suspend fun allGoals(): List<GoalEntity>

    @Upsert
    suspend fun upsertGoal(goal: GoalEntity)

    @Insert
    suspend fun insertGoals(goals: List<GoalEntity>)

    @Query("DELETE FROM goals WHERE name = :name")
    suspend fun deleteGoal(name: String)

    @Query("DELETE FROM goals")
    suspend fun clearGoals()

    // ---- Упражнения ----

    @Query("SELECT * FROM exercises WHERE archived = 0 OR :includeArchived ORDER BY name COLLATE NOCASE")
    fun observeExercises(includeArchived: Boolean): Flow<List<ExerciseEntity>>

    @Query("SELECT * FROM exercises WHERE id = :id")
    fun observeExercise(id: String): Flow<ExerciseEntity?>

    @Upsert
    suspend fun upsertExercise(exercise: ExerciseEntity)

    @Query("DELETE FROM exercises WHERE id = :id")
    suspend fun deleteExercise(id: String)

    @Query(
        """SELECT (SELECT COUNT(*) FROM workout_exercises WHERE exerciseId = :id) +
                  (SELECT COUNT(*) FROM template_exercises WHERE exerciseId = :id)"""
    )
    suspend fun exerciseUsageCount(id: String): Int

    @Query("SELECT DISTINCT category FROM exercises WHERE category != '' ORDER BY category COLLATE NOCASE")
    fun observeCategories(): Flow<List<String>>

    // ---- Инвентарь ----

    @Query("SELECT * FROM equipment WHERE archived = 0 OR :includeArchived ORDER BY type, COALESCE(weight, maxResistance, 0), name COLLATE NOCASE")
    fun observeEquipment(includeArchived: Boolean): Flow<List<EquipmentEntity>>

    @Upsert
    suspend fun upsertEquipment(item: EquipmentEntity)

    @Query("DELETE FROM equipment WHERE id = :id")
    suspend fun deleteEquipment(id: String)

    @Query("SELECT COUNT(*) FROM sets WHERE equipmentId = :id OR equipment2Id = :id")
    suspend fun equipmentUsageCount(id: String): Int

    // ---- Тренировки ----

    @Query(
        """SELECT w.*,
              (SELECT COUNT(*) FROM workout_exercises we WHERE we.workoutId = w.id) AS exerciseCount,
              (SELECT COUNT(*) FROM sets s JOIN workout_exercises we ON s.workoutExerciseId = we.id
                 WHERE we.workoutId = w.id AND s.isWarmup = 0) AS setCount,
              (SELECT GROUP_CONCAT(name, ', ') FROM (SELECT e.name AS name FROM workout_exercises we
                 JOIN exercises e ON e.id = we.exerciseId WHERE we.workoutId = w.id ORDER BY we.position)) AS exerciseNames
           FROM workouts w ORDER BY w.startedAt DESC"""
    )
    fun observeWorkoutSummaries(): Flow<List<WorkoutSummary>>

    /** Последний записанный подход важнее порядка упражнений в плане. */
    @Query(
        """SELECT w.id, w.startedAt,
             (SELECT COUNT(*) FROM sets s JOIN workout_exercises we ON we.id = s.workoutExerciseId
                WHERE we.workoutId = w.id) AS setCount,
             (SELECT e.name FROM workout_exercises we JOIN exercises e ON e.id = we.exerciseId
                LEFT JOIN sets s ON s.workoutExerciseId = we.id
                WHERE we.workoutId = w.id ORDER BY s.createdAt DESC, we.position, s.position DESC LIMIT 1) AS exerciseName,
             """ + EMPTY_DRAFT + """ AS canDiscard
           FROM workouts w WHERE w.finishedAt IS NULL
           ORDER BY MAX(w.updatedAt, COALESCE((SELECT MAX(s.createdAt) FROM sets s
             JOIN workout_exercises we ON we.id = s.workoutExerciseId WHERE we.workoutId = w.id), w.startedAt)) DESC,
             w.startedAt DESC, w.id"""
    )
    fun observeActiveWorkouts(): Flow<List<ActiveWorkout>>

    /** Проверяем ещё раз в момент удаления. За время показа диалога запись могла измениться. */
    @Query("DELETE FROM workouts WHERE id = :id AND id IN (SELECT w.id FROM workouts w WHERE w.id = :id AND " + EMPTY_DRAFT + ")")
    suspend fun discardEmptyWorkout(id: String): Int

    @Query("SELECT * FROM workouts WHERE id = :id")
    fun observeWorkout(id: String): Flow<WorkoutEntity?>

    @Query("SELECT * FROM workouts WHERE id = :id")
    suspend fun getWorkout(id: String): WorkoutEntity?

    @Upsert
    suspend fun upsertWorkout(workout: WorkoutEntity)

    @Query("DELETE FROM workouts WHERE id = :id")
    suspend fun deleteWorkout(id: String)

    // Поля тренировки меняются по одному: правка заметки не должна затирать вес тела, данные часов
    // или завершение, сохранённые чуть раньше из другой копии тренировки.

    @Query("UPDATE workouts SET note = :note, updatedAt = :now WHERE id = :id")
    suspend fun setWorkoutNote(id: String, note: String, now: Long)

    @Query("UPDATE workouts SET bodyWeight = :bodyWeight, updatedAt = :now WHERE id = :id")
    suspend fun setWorkoutBodyWeight(id: String, bodyWeight: Double?, now: Long)

    @Query(
        """UPDATE workouts SET maxHeartRate = :maxHr, avgHeartRate = :avgHr, watchDurationSec = :durationSec,
              calories = :calories, updatedAt = :now WHERE id = :id"""
    )
    suspend fun setWorkoutWatch(id: String, maxHr: Int?, avgHr: Int?, durationSec: Int?, calories: Int?, now: Long)

    @Query("UPDATE workouts SET finishedAt = :finishedAt, updatedAt = :now WHERE id = :id")
    suspend fun setWorkoutFinished(id: String, finishedAt: Long?, now: Long)

    @Query("SELECT bodyWeight FROM workouts WHERE bodyWeight IS NOT NULL ORDER BY startedAt DESC LIMIT 1")
    suspend fun lastBodyWeight(): Double?

    @Query("SELECT w.startedAt, w.bodyWeight FROM workouts w WHERE w.bodyWeight IS NOT NULL AND " + COUNTED_WORKOUT + " ORDER BY w.startedAt")
    fun observeBodyWeights(): Flow<List<BodyWeightPoint>>

    @Transaction
    @Query("SELECT * FROM workout_exercises WHERE workoutId = :workoutId ORDER BY position")
    fun observeWorkoutExercises(workoutId: String): Flow<List<WorkoutExerciseFull>>

    @Query("SELECT * FROM workout_exercises WHERE workoutId = :workoutId ORDER BY position")
    suspend fun getWorkoutExercises(workoutId: String): List<WorkoutExerciseEntity>

    @Upsert
    suspend fun upsertWorkoutExercise(item: WorkoutExerciseEntity)

    @Upsert
    suspend fun upsertWorkoutExercises(items: List<WorkoutExerciseEntity>)

    @Query("DELETE FROM workout_exercises WHERE id = :id")
    suspend fun deleteWorkoutExercise(id: String)

    // ---- Подходы ----

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM sets WHERE workoutExerciseId = :workoutExerciseId")
    suspend fun nextSetPosition(workoutExerciseId: String): Int

    /** Когда в тренировке записан последний подход; null — подходов нет. */
    @Query(
        """SELECT MAX(s.createdAt) FROM sets s JOIN workout_exercises we ON s.workoutExerciseId = we.id
           WHERE we.workoutId = :workoutId"""
    )
    suspend fun lastSetCreatedAt(workoutId: String): Long?

    @Query("SELECT COUNT(*) FROM sets WHERE workoutExerciseId = :workoutExerciseId AND isWarmup = 0")
    suspend fun workingSetCount(workoutExerciseId: String): Int

    @Upsert
    suspend fun upsertSet(set: SetEntity)

    @Delete
    suspend fun deleteSet(set: SetEntity)

    @Query(
        SETS_WITH_CONTEXT + " WHERE e.id = :exerciseId AND w.finishedAt IS NOT NULL ORDER BY w.startedAt, we.position, s.position"
    )
    fun observeSetsForExercise(exerciseId: String): Flow<List<SetWithContext>>

    @Query(
        SETS_WITH_CONTEXT + " WHERE e.id = :exerciseId ORDER BY w.startedAt, we.position, s.position"
    )
    suspend fun setsForExercise(exerciseId: String): List<SetWithContext>

    @Query("UPDATE exercises SET restSec = :restSec, updatedAt = :now WHERE id = :id")
    suspend fun setExerciseRest(id: String, restSec: Int?, now: Long)

    @Query(
        SETS_WITH_CONTEXT +
            " WHERE e.id = :exerciseId AND w.id != :excludeWorkoutId AND w.startedAt < :before" +
            " ORDER BY w.startedAt DESC, we.position, s.position"
    )
    suspend fun previousSetsForExercise(exerciseId: String, excludeWorkoutId: String, before: Long): List<SetWithContext>

    @Query(
        SETS_WITH_CONTEXT + " WHERE w.finishedAt IS NOT NULL ORDER BY w.startedAt"
    )
    fun observeCompletedSets(): Flow<List<SetWithContext>>

    @Query(
        SETS_WITH_CONTEXT + " ORDER BY w.startedAt, we.position, s.position"
    )
    suspend fun allSetsWithContext(): List<SetWithContext>

    @Query("SELECT startedAt, bodyWeight FROM workouts WHERE bodyWeight IS NOT NULL ORDER BY startedAt")
    suspend fun bodyWeights(): List<BodyWeightPoint>

    /** Последнее изменение тренировок, упражнений в них и подходов (удаления сюда не попадают). */
    @Query(
        """SELECT MAX(t) FROM (
              SELECT MAX(updatedAt) AS t FROM workouts
              UNION ALL SELECT MAX(updatedAt) FROM workout_exercises
              UNION ALL SELECT MAX(updatedAt) FROM sets)"""
    )
    suspend fun lastTrainingUpdate(): Long?

    @Query("SELECT w.startedAt FROM workouts w WHERE " + COUNTED_WORKOUT + " ORDER BY w.startedAt")
    fun observeWorkoutDates(): Flow<List<Long>>

    @Query("SELECT w.* FROM workouts w WHERE " + COUNTED_WORKOUT + " ORDER BY w.startedAt")
    fun observeCompletedWorkouts(): Flow<List<WorkoutEntity>>

    @Query("SELECT * FROM workouts ORDER BY startedAt")
    fun observeWorkouts(): Flow<List<WorkoutEntity>>

    /** Упражнения с рабочими подходами и заданными мышцами — для схемы восстановления и объёма. */
    @Query(MUSCLE_WORK)
    fun observeMuscleWork(): Flow<List<MuscleWorkRow>>

    @Query(MUSCLE_WORK)
    suspend fun muscleWork(): List<MuscleWorkRow>

    /** В скольких тренировках было каждое упражнение — для подбора привычных упражнений. */
    @Query("SELECT exerciseId, COUNT(DISTINCT workoutId) AS count FROM workout_exercises GROUP BY exerciseId")
    suspend fun exerciseUsage(): List<ExerciseUsage>

    @Query("SELECT MAX(w.startedAt) FROM workouts w WHERE " + COUNTED_WORKOUT)
    fun observeLastWorkoutStart(): Flow<Long?>

    @Query("SELECT MAX(w.startedAt) FROM workouts w WHERE " + COUNTED_WORKOUT)
    suspend fun lastWorkoutStart(): Long?

    /** Мышцы упражнений каждого шаблона. */
    @Query(
        """SELECT te.templateId AS templateId, e.muscles AS muscles FROM template_exercises te
           JOIN exercises e ON e.id = te.exerciseId WHERE e.muscles != ''"""
    )
    fun observeTemplateMuscles(): Flow<List<TemplateMuscleRow>>

    @Query("UPDATE workout_exercises SET recoveryHours = :hours, updatedAt = :now WHERE id = :id")
    suspend fun setRecoveryHours(id: String, hours: Int?, now: Long)

    @Query("SELECT COUNT(*) FROM exercises")
    suspend fun exerciseCount(): Int

    @Query("SELECT DISTINCT we.exerciseId FROM workout_exercises we JOIN sets s ON s.workoutExerciseId = we.id")
    fun observeExerciseIdsWithSets(): Flow<List<String>>

    // ---- Шаблоны ----

    @Query(
        """SELECT t.*,
              (SELECT COUNT(*) FROM template_exercises te WHERE te.templateId = t.id) AS exerciseCount,
              (SELECT GROUP_CONCAT(name, ', ') FROM (SELECT e.name AS name FROM template_exercises te
                 JOIN exercises e ON e.id = te.exerciseId WHERE te.templateId = t.id ORDER BY te.position)) AS exerciseNames
           FROM templates t ORDER BY t.name COLLATE NOCASE"""
    )
    fun observeTemplateSummaries(): Flow<List<TemplateSummary>>

    @Query("SELECT * FROM templates WHERE id = :id")
    fun observeTemplate(id: String): Flow<TemplateEntity?>

    @Upsert
    suspend fun upsertTemplate(template: TemplateEntity)

    @Query("DELETE FROM templates WHERE id = :id")
    suspend fun deleteTemplate(id: String)

    @Transaction
    @Query("SELECT * FROM template_exercises WHERE templateId = :templateId ORDER BY position")
    fun observeTemplateExercises(templateId: String): Flow<List<TemplateExerciseFull>>

    @Query("SELECT * FROM template_exercises WHERE templateId = :templateId ORDER BY position")
    suspend fun getTemplateExercises(templateId: String): List<TemplateExerciseEntity>

    @Upsert
    suspend fun upsertTemplateExercise(item: TemplateExerciseEntity)

    @Upsert
    suspend fun upsertTemplateExercises(items: List<TemplateExerciseEntity>)

    @Query("DELETE FROM template_exercises WHERE id = :id")
    suspend fun deleteTemplateExercise(id: String)

    // ---- Замеры тела ----

    @Query("SELECT * FROM measurements ORDER BY takenAt")
    fun observeMeasurements(): Flow<List<MeasurementEntity>>

    @Insert suspend fun insertMeasurements(items: List<MeasurementEntity>)

    @Query("DELETE FROM measurements WHERE takenAt = :takenAt")
    suspend fun deleteMeasurementsAt(takenAt: Long)

    // ---- Garmin ----

    /** Завершённые тренировки без привязки к Garmin, от старых к новым. */
    @Query("SELECT * FROM workouts WHERE finishedAt IS NOT NULL AND garminActivityId IS NULL AND startedAt >= :from ORDER BY startedAt")
    suspend fun unlinkedFinishedWorkouts(from: Long): List<WorkoutEntity>

    /** Данные с часов заполняются, только если были пусты: введённое вручную не затирается. */
    @Query(
        """UPDATE workouts SET garminActivityId = :activityId, hrZones = :hrZones,
              maxHeartRate = COALESCE(maxHeartRate, :maxHr), avgHeartRate = COALESCE(avgHeartRate, :avgHr),
              watchDurationSec = COALESCE(watchDurationSec, :durationSec), calories = COALESCE(calories, :calories),
              updatedAt = :now WHERE id = :id"""
    )
    suspend fun linkGarminActivity(
        id: String,
        activityId: Long,
        hrZones: String?,
        maxHr: Int?,
        avgHr: Int?,
        durationSec: Int?,
        calories: Int?,
        now: Long,
    )

    // ---- Пульс по секундам и дневные показатели (Garmin) ----

    @Query("SELECT * FROM hr_curves WHERE workoutId = :workoutId")
    fun observeHrCurve(workoutId: String): Flow<HrCurveEntity?>

    /** Привязанные тренировки с пульсом, для которых кривой ещё нет, — от новых к старым. */
    @Query(
        """SELECT w.id AS workoutId, w.garminActivityId AS activityId FROM workouts w
           LEFT JOIN hr_curves c ON c.workoutId = w.id
           WHERE w.garminActivityId IS NOT NULL AND w.avgHeartRate IS NOT NULL AND c.workoutId IS NULL
             AND w.startedAt >= :from
           ORDER BY w.startedAt DESC"""
    )
    suspend fun workoutsWithoutCurve(from: Long): List<GarminCurveRef>

    @Upsert
    suspend fun upsertHrCurve(curve: HrCurveEntity)

    @Query("SELECT * FROM health_days ORDER BY date")
    fun observeHealthDays(): Flow<List<HealthDayEntity>>

    @Query("SELECT * FROM health_days WHERE date >= :from AND date <= :to")
    suspend fun healthDaysBetween(from: String, to: String): List<HealthDayEntity>

    @Query("SELECT * FROM health_days WHERE date = :date")
    suspend fun healthDay(date: String): HealthDayEntity?

    /** Последние сутки по дате (свежие впереди) — для виджета «Данные с часов». */
    @Query("SELECT * FROM health_days ORDER BY date DESC LIMIT :limit")
    suspend fun lastHealthDays(limit: Int): List<HealthDayEntity>

    @Upsert
    suspend fun upsertHealthDays(items: List<HealthDayEntity>)

    // ---- Активности часов и кривые за день ----

    @Query("SELECT * FROM watch_activities ORDER BY startAt")
    fun observeWatchActivities(): Flow<List<WatchActivityEntity>>

    @Query("SELECT * FROM watch_activities WHERE startAt >= :from AND startAt < :until ORDER BY startAt")
    fun observeWatchActivities(from: Long, until: Long): Flow<List<WatchActivityEntity>>

    @Upsert
    suspend fun upsertWatchActivities(items: List<WatchActivityEntity>)

    @Query("SELECT * FROM day_curves WHERE date = :date AND kind = :kind")
    fun observeDayCurve(date: String, kind: Int): Flow<DayCurveEntity?>

    /** Даты, у которых уже есть кривая вида [kind], со временем получения. */
    @Query("SELECT * FROM day_curves WHERE kind = :kind")
    suspend fun dayCurves(kind: Int): List<DayCurveEntity>

    @Upsert
    suspend fun upsertDayCurves(items: List<DayCurveEntity>)

    // ---- Резервная копия ----

    @Query("SELECT (SELECT COUNT(*) FROM workouts) AS workouts, (SELECT COUNT(*) FROM measurements) AS measurements, (SELECT COUNT(*) FROM goals) AS goals")
    suspend fun backupCounts(): BackupCounts

    @Query("SELECT * FROM exercises") suspend fun allExercises(): List<ExerciseEntity>
    @Query("SELECT * FROM workouts") suspend fun allWorkouts(): List<WorkoutEntity>
    @Query("SELECT * FROM workout_exercises") suspend fun allWorkoutExercises(): List<WorkoutExerciseEntity>
    @Query("SELECT * FROM sets") suspend fun allSets(): List<SetEntity>
    @Query("SELECT * FROM templates") suspend fun allTemplates(): List<TemplateEntity>
    @Query("SELECT * FROM template_exercises") suspend fun allTemplateExercises(): List<TemplateExerciseEntity>
    @Query("SELECT * FROM equipment") suspend fun allEquipment(): List<EquipmentEntity>
    @Query("SELECT * FROM measurements") suspend fun allMeasurements(): List<MeasurementEntity>
    @Query("SELECT * FROM hr_curves") suspend fun allHrCurves(): List<HrCurveEntity>
    @Query("SELECT * FROM health_days") suspend fun allHealthDays(): List<HealthDayEntity>
    @Query("SELECT * FROM watch_activities") suspend fun allWatchActivities(): List<WatchActivityEntity>
    @Query("SELECT * FROM day_curves") suspend fun allDayCurves(): List<DayCurveEntity>

    @Insert suspend fun insertExercises(items: List<ExerciseEntity>)
    @Insert suspend fun insertWorkouts(items: List<WorkoutEntity>)
    @Insert suspend fun insertWorkoutExercises(items: List<WorkoutExerciseEntity>)
    @Insert suspend fun insertSets(items: List<SetEntity>)
    @Insert suspend fun insertTemplates(items: List<TemplateEntity>)
    @Insert suspend fun insertTemplateExercises(items: List<TemplateExerciseEntity>)
    @Insert suspend fun insertEquipment(items: List<EquipmentEntity>)
    @Insert suspend fun insertHrCurves(items: List<HrCurveEntity>)
    @Insert suspend fun insertHealthDays(items: List<HealthDayEntity>)
    @Insert suspend fun insertWatchActivities(items: List<WatchActivityEntity>)
    @Insert suspend fun insertDayCurves(items: List<DayCurveEntity>)

    @Query("DELETE FROM sets") suspend fun clearSets()
    @Query("DELETE FROM workout_exercises") suspend fun clearWorkoutExercises()
    @Query("DELETE FROM workouts") suspend fun clearWorkouts()
    @Query("DELETE FROM template_exercises") suspend fun clearTemplateExercises()
    @Query("DELETE FROM templates") suspend fun clearTemplates()
    @Query("DELETE FROM exercises") suspend fun clearExercises()
    @Query("DELETE FROM equipment") suspend fun clearEquipment()
    @Query("DELETE FROM measurements") suspend fun clearMeasurements()
    @Query("""SELECT (SELECT COUNT(*) FROM health_days) AS days,
        (SELECT COUNT(*) FROM watch_activities) AS activities,
        (SELECT COUNT(*) FROM hr_curves) + (SELECT COUNT(*) FROM day_curves) AS curves""")
    fun observeWatchCounts(): Flow<WatchCounts>

    @Query("""UPDATE workouts SET garminActivityId = NULL, hrZones = NULL, updatedAt = :now
        WHERE garminActivityId IS NOT NULL OR hrZones IS NOT NULL""")
    suspend fun unlinkWatchActivities(now: Long)

    @Query("""UPDATE workouts SET maxHeartRate = NULL, avgHeartRate = NULL, watchDurationSec = NULL,
        calories = NULL, updatedAt = :now WHERE maxHeartRate IS NOT NULL OR avgHeartRate IS NOT NULL
        OR watchDurationSec IS NOT NULL OR calories IS NOT NULL""")
    suspend fun clearWatchSummaries(now: Long)

    @Query("DELETE FROM hr_curves") suspend fun clearHrCurves()
    @Query("DELETE FROM health_days") suspend fun clearHealthDays()
    @Query("DELETE FROM watch_activities") suspend fun clearWatchActivities()
    @Query("DELETE FROM day_curves") suspend fun clearDayCurves()
}

data class ActiveWorkout(
    val id: String,
    val startedAt: Long,
    val setCount: Int,
    val exerciseName: String?,
    val canDiscard: Boolean,
)

/** Не удаляем через быструю отмену упражнения, заметки, записи с часов или введённый вес. */
private const val EMPTY_DRAFT =
    """(w.finishedAt IS NULL AND w.note = '' AND w.bodyWeight IS NULL AND w.garminActivityId IS NULL
       AND w.watchDurationSec IS NULL AND w.calories IS NULL AND w.avgHeartRate IS NULL
       AND w.maxHeartRate IS NULL AND w.hrZones IS NULL
       AND NOT EXISTS (SELECT 1 FROM workout_exercises we WHERE we.workoutId = w.id)
       AND NOT EXISTS (SELECT 1 FROM hr_curves hc WHERE hc.workoutId = w.id))"""

data class WatchCounts(val days: Int, val activities: Int, val curves: Int)

data class BackupCounts(val workouts: Int, val measurements: Int, val goals: Int = 0)

/** Черновики остаются в истории. Завершённое занятие без подходов учитываем по данным часов. */
private const val COUNTED_WORKOUT =
    """w.finishedAt IS NOT NULL AND (
           w.watchDurationSec IS NOT NULL OR w.calories IS NOT NULL OR w.avgHeartRate IS NOT NULL
           OR w.maxHeartRate IS NOT NULL OR w.garminActivityId IS NOT NULL
           OR EXISTS (SELECT 1 FROM workout_exercises item JOIN sets s ON s.workoutExerciseId = item.id
                      WHERE item.workoutId = w.id))"""

/** Подходы вместе с тренировкой и упражнением; условия и порядок добавляет каждый запрос. */
private const val SETS_WITH_CONTEXT =
    """SELECT s.*, w.id AS workoutId, w.startedAt AS workoutDate, w.bodyWeight AS bodyWeight,
              e.id AS exerciseId, e.useBodyWeight AS useBodyWeight
       FROM sets s
       JOIN workout_exercises we ON s.workoutExerciseId = we.id
       JOIN workouts w ON w.id = we.workoutId
       JOIN exercises e ON e.id = we.exerciseId"""

private const val MUSCLE_WORK =
    """SELECT we.workoutId AS workoutId, COALESCE(w.finishedAt, w.startedAt) AS time,
              e.muscles AS muscles, we.recoveryHours AS recoveryHours,
              (SELECT COUNT(*) FROM sets s WHERE s.workoutExerciseId = we.id AND s.isWarmup = 0) AS sets
       FROM workout_exercises we
       JOIN workouts w ON w.id = we.workoutId
       JOIN exercises e ON e.id = we.exerciseId
       WHERE e.muscles != ''
         AND EXISTS (SELECT 1 FROM sets s WHERE s.workoutExerciseId = we.id AND s.isWarmup = 0)"""

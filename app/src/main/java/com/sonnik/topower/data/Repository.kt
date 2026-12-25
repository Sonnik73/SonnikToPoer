package com.sonnik.topower.data

import androidx.room.InvalidationTracker
import androidx.room.withTransaction
import com.sonnik.topower.domain.ExerciseOption
import com.sonnik.topower.domain.Muscle
import com.sonnik.topower.domain.MuscleWork
import com.sonnik.topower.domain.HrSeries
import com.sonnik.topower.domain.WorkoutWindow
import com.sonnik.topower.domain.computeMuscleStatus
import com.sonnik.topower.domain.generateWorkout
import com.sonnik.topower.domain.restedMuscles
import com.sonnik.topower.garmin.GarminActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * Единая точка доступа к данным. Короткие операции записи запускаются в [scope] приложения,
 * чтобы не прерываться при уходе с экрана.
 */
class Repository(
    private val db: AppDatabase,
    private val scope: CoroutineScope,
    /** Настройки приложения: уровень набора упражнений хранится в копии и восстанавливается из неё. */
    private val settings: AppSettings? = null,
    private val restorePoint: RestorePoint? = null,
) {
    val dao: AppDao = db.dao()
    private val seedLock = Mutex()

    fun launch(block: suspend Repository.() -> Unit): Job = scope.launch { block() }

    /** Вызывает [onChange] (в фоновом потоке) после любой записи в тренировки, подходы или упражнения. */
    fun observeTrainingChanges(onChange: () -> Unit) = observe(TRAINING_TABLES, onChange)

    /** То же для шаблонов, инвентаря и данных Garmin: приложениям экосистемы они не видны, но входят в резервную копию. */
    fun observeOtherChanges(onChange: () -> Unit) = observe(OTHER_BACKUP_TABLES, onChange)

    private fun observe(tables: Array<String>, onChange: () -> Unit) {
        db.invalidationTracker.addObserver(
            object : InvalidationTracker.Observer(tables) {
                override fun onInvalidated(tables: Set<String>) = onChange()
            }
        )
    }

    // ---- Упражнения ----

    suspend fun saveExercise(exercise: ExerciseEntity) {
        dao.upsertExercise(exercise.copy(name = exercise.name.trim(), updatedAt = now()))
    }

    suspend fun isExerciseUsed(id: String): Boolean = dao.exerciseUsageCount(id) > 0

    /** Удаляет упражнение, если оно нигде не использовалось, иначе отправляет в архив. */
    suspend fun deleteOrArchiveExercise(exercise: ExerciseEntity): Boolean {
        return if (isExerciseUsed(exercise.id)) {
            dao.upsertExercise(exercise.copy(archived = true, updatedAt = now()))
            false
        } else {
            dao.deleteExercise(exercise.id)
            true
        }
    }

    /** Запоминает время отдыха, выставленное для упражнения во время тренировки. */
    suspend fun setExerciseRest(exerciseId: String, restSec: Int?) = dao.setExerciseRest(exerciseId, restSec, now())

    suspend fun setRecoveryHours(workoutExerciseId: String, hours: Int?) =
        dao.setRecoveryHours(workoutExerciseId, hours, now())

    /** При первом запуске добавляет упражнения по умолчанию (если упражнений ещё нет). */
    suspend fun seedDefaultsIfNeeded(settings: AppSettings, russian: Boolean) = seedLock.withLock {
        if (!settings.defaultsSeeded) {
            if (dao.exerciseCount() == 0) dao.insertExercises(DEFAULT_EXERCISES.map { it.toEntity(russian) })
            settings.defaultsSeeded = true
        }
        // Набор 2 добавляется и новым, и уже установленным приложениям — кроме совпадающих по названию.
        if (settings.exercisePack < 2) {
            val existing = dao.allExercises().map { it.name.trim().lowercase() }.toSet()
            val added = EXERCISE_PACK_2
                .filter { it.nameRu.lowercase() !in existing && it.nameEn.lowercase() !in existing }
                .map { it.toEntity(russian) }
            if (added.isNotEmpty()) dao.insertExercises(added)
            settings.exercisePack = 2
        }
        // Техника выполнения: проставляем упражнениям, совпадающим по названию, если она ещё пустая.
        if (settings.exercisePack < 3) {
            val updated = dao.allExercises().filter { it.technique.isBlank() }.mapNotNull { e ->
                techniqueFor(e.name, russian)?.let { e.copy(technique = it) }
            }
            updated.forEach { dao.upsertExercise(it) }
            settings.exercisePack = 3
        }
        // Набор 4 (1.31): новые мышцы у упражнений по умолчанию — если пользователь мышцы не менял, —
        // и упражнения на турнике и на мелкие мышцы, кроме совпадающих по названию.
        if (settings.exercisePack < 4) {
            val all = dao.allExercises()
            all.forEach { e ->
                val upgrade = MUSCLE_UPGRADES_1_31.firstOrNull { (names, _, _) -> names.any { it.equals(e.name.trim(), ignoreCase = true) } }
                if (upgrade != null && Muscle.parse(e.muscles) == upgrade.second) {
                    dao.upsertExercise(e.copy(muscles = Muscle.format(upgrade.third), updatedAt = now()))
                }
            }
            val existing = all.map { it.name.trim().lowercase() }.toSet()
            val added = EXERCISE_PACK_4
                .filter { it.nameRu.lowercase() !in existing && it.nameEn.lowercase() !in existing }
                .map { it.toEntity(russian) }
            if (added.isNotEmpty()) dao.insertExercises(added)
            settings.exercisePack = 4
        }
        // Учитываем оба языка, названия на тренажёрах и архив. Сохраняем ID и историю.
        val level = settings.exercisePack
        if (level < 7) {
            val existing = dao.allExercises().mapNotNull { standardExercise(it.name) }.toSet()
            val pack = buildList {
                if (level < 5) addAll(EXERCISE_PACK_5)
                if (level < 6) addAll(EXERCISE_PACK_6)
                addAll(EXERCISE_PACK_7)
            }
            val added = pack.filterNot { it in existing }.map { it.toEntity(russian) }
            if (added.isNotEmpty()) dao.insertExercises(added)
            settings.exercisePack = 7
        }
    }

    // ---- Инвентарь ----

    /** Повторное нажатие или параллельное сохранение не создаёт дубликатов. */
    suspend fun addGymEquipment(selected: List<GymItem>) = db.withTransaction {
        val missing = missingGymItems(dao.allEquipment()).intersect(selected.toSet())
        if (missing.isNotEmpty()) dao.insertEquipment(missing.map { it.toEntity() })
    }

    suspend fun saveEquipment(item: EquipmentEntity) {
        dao.upsertEquipment(item.copy(name = item.name.trim(), updatedAt = now()))
    }

    /** Удаляет предмет, если он не встречается в подходах, иначе отправляет в архив. */
    suspend fun deleteOrArchiveEquipment(item: EquipmentEntity): Boolean {
        return if (dao.equipmentUsageCount(item.id) > 0) {
            dao.upsertEquipment(item.copy(archived = true, updatedAt = now()))
            false
        } else {
            dao.deleteEquipment(item.id)
            true
        }
    }

    // ---- Тренировки ----

    /** Создаём план и тренировку вместе. Уже имеющиеся упражнения не переименовываем. */
    suspend fun startStarterWorkout(name: String, russian: Boolean): String = seedLock.withLock {
        db.withTransaction {
            val existing = dao.allExercises().filterNot { it.archived }
            val ids = STARTER_EXERCISES.map { move ->
                existing.firstOrNull {
                    it.name.equals(move.nameRu, ignoreCase = true) || it.name.equals(move.nameEn, ignoreCase = true)
                }?.id ?: move.toEntity(russian).also { dao.upsertExercise(it) }.id
            }
            val templateId = createTemplate(name)
            addExercisesToTemplate(templateId, ids)
            startWorkout(templateId)
        }
    }

    suspend fun startWorkout(templateId: String?): String = db.withTransaction {
        val workout = WorkoutEntity(bodyWeight = dao.lastBodyWeight())
        dao.upsertWorkout(workout)
        if (templateId != null) {
            val items = dao.getTemplateExercises(templateId).mapIndexed { index, te ->
                WorkoutExerciseEntity(
                    workoutId = workout.id,
                    exerciseId = te.exerciseId,
                    position = index,
                    plannedSets = te.plannedSets,
                )
            }
            dao.upsertWorkoutExercises(items)
        }
        workout.id
    }

    /**
     * Новая тренировка с тем же набором упражнений и планом подходов, что и у [workoutId]
     * («Повторить» в истории). Сами подходы не копируются — значения подставятся в окно
     * добавления из прошлой тренировки, а восстановление мышц не сбрасывается.
     */
    suspend fun repeatWorkout(workoutId: String): String = db.withTransaction {
        val workout = WorkoutEntity(bodyWeight = dao.lastBodyWeight())
        dao.upsertWorkout(workout)
        val items = dao.getWorkoutExercises(workoutId).mapIndexed { index, we ->
            WorkoutExerciseEntity(
                workoutId = workout.id,
                exerciseId = we.exerciseId,
                position = index,
                plannedSets = we.plannedSets,
            )
        }
        dao.upsertWorkoutExercises(items)
        workout.id
    }

    suspend fun setWorkoutNote(workoutId: String, note: String) = dao.setWorkoutNote(workoutId, note, now())

    suspend fun setWorkoutBodyWeight(workoutId: String, bodyWeight: Double?) =
        dao.setWorkoutBodyWeight(workoutId, bodyWeight, now())

    suspend fun setWorkoutWatch(workoutId: String, maxHr: Int?, avgHr: Int?, durationSec: Int?, calories: Int?) =
        dao.setWorkoutWatch(workoutId, maxHr, avgHr, durationSec, calories, now())

    /**
     * Завершает тренировку временем последнего подхода, а не моментом нажатия: тренировка, которую
     * забыли завершить или открыли заново через неделю, не считается законченной только что —
     * от этого времени идёт восстановление мышц. Без подходов — текущее время.
     */
    suspend fun finishWorkout(workoutId: String) {
        val t = now()
        val startedAt = dao.getWorkout(workoutId)?.startedAt ?: return
        val finishedAt = (dao.lastSetCreatedAt(workoutId) ?: t).coerceIn(startedAt, maxOf(startedAt, t))
        dao.setWorkoutFinished(workoutId, finishedAt, t)
    }

    suspend fun resumeWorkout(workoutId: String) = dao.setWorkoutFinished(workoutId, null, now())

    suspend fun deleteWorkout(id: String) = dao.deleteWorkout(id)

    suspend fun addExercisesToWorkout(workoutId: String, exerciseIds: List<String>) = db.withTransaction {
        val start = dao.getWorkoutExercises(workoutId).size
        dao.upsertWorkoutExercises(
            exerciseIds.mapIndexed { i, exId ->
                WorkoutExerciseEntity(workoutId = workoutId, exerciseId = exId, position = start + i)
            }
        )
    }

    suspend fun removeWorkoutExercise(workoutId: String, itemId: String) = db.withTransaction {
        dao.deleteWorkoutExercise(itemId)
        val rest = dao.getWorkoutExercises(workoutId)
        dao.upsertWorkoutExercises(rest.mapIndexed { i, it -> it.copy(position = i, updatedAt = now()) })
    }

    suspend fun moveWorkoutExercise(workoutId: String, itemId: String, delta: Int) = db.withTransaction {
        val list = dao.getWorkoutExercises(workoutId).toMutableList()
        val from = list.indexOfFirst { it.id == itemId }
        val to = from + delta
        if (from < 0 || to !in list.indices) return@withTransaction
        list.add(to, list.removeAt(from))
        dao.upsertWorkoutExercises(list.mapIndexed { i, it -> it.copy(position = i, updatedAt = now()) })
    }

    suspend fun saveSet(set: SetEntity) {
        val position = if (set.position < 0) dao.nextSetPosition(set.workoutExerciseId) else set.position
        dao.upsertSet(set.copy(position = position, updatedAt = now()))
    }

    suspend fun deleteSet(set: SetEntity) = dao.deleteSet(set)

    /** Подходы последней прошлой тренировки с этим упражнением (для подсказки и автозаполнения). */
    suspend fun previousSets(exerciseId: String, workout: WorkoutEntity): List<SetEntity> {
        val rows = dao.previousSetsForExercise(exerciseId, workout.id, workout.startedAt)
        val lastWorkoutId = rows.firstOrNull()?.workoutId ?: return emptyList()
        return rows.filter { it.workoutId == lastWorkoutId }.map { it.set }
    }

    // ---- Шаблоны ----

    suspend fun createTemplate(name: String): String {
        val template = TemplateEntity(name = name.trim())
        dao.upsertTemplate(template)
        return template.id
    }

    suspend fun saveTemplate(template: TemplateEntity) {
        dao.upsertTemplate(template.copy(name = template.name.trim(), updatedAt = now()))
    }

    suspend fun deleteTemplate(id: String) = dao.deleteTemplate(id)

    /**
     * Шаблон на самые отдохнувшие мышцы (см. [generateWorkout]); [name] получает нагруженные мышцы
     * от самых отдохнувших. null — подходящих упражнений нет (всё восстанавливается или мышцы не заданы).
     */
    suspend fun generateTemplate(now: Long, name: (List<Muscle>) -> String): String? {
        val statuses = computeMuscleStatus(
            dao.muscleWork().map { MuscleWork(it.workoutId, it.time, Muscle.parse(it.muscles), it.recoveryHours) }
        )
        val usage = dao.exerciseUsage().associate { it.exerciseId to it.count }
        val options = dao.allExercises().filter { !it.archived }
            .map { ExerciseOption(it.id, Muscle.parse(it.muscles), usage[it.id] ?: 0) }
        val picked = generateWorkout(options, statuses, now)
        if (picked.isEmpty()) return null
        val muscles = restedMuscles(statuses, now).filter { m -> picked.any { m in it.muscles } }
        val id = createTemplate(name(muscles))
        addExercisesToTemplate(id, picked.map { it.id })
        return id
    }

    suspend fun addExercisesToTemplate(templateId: String, exerciseIds: List<String>) = db.withTransaction {
        val start = dao.getTemplateExercises(templateId).size
        dao.upsertTemplateExercises(
            exerciseIds.mapIndexed { i, exId ->
                TemplateExerciseEntity(templateId = templateId, exerciseId = exId, position = start + i)
            }
        )
    }

    suspend fun updateTemplateExercise(item: TemplateExerciseEntity) {
        dao.upsertTemplateExercise(item.copy(updatedAt = now()))
    }

    suspend fun removeTemplateExercise(templateId: String, itemId: String) = db.withTransaction {
        dao.deleteTemplateExercise(itemId)
        val rest = dao.getTemplateExercises(templateId)
        dao.upsertTemplateExercises(rest.mapIndexed { i, it -> it.copy(position = i, updatedAt = now()) })
    }

    suspend fun moveTemplateExercise(templateId: String, itemId: String, delta: Int) = db.withTransaction {
        val list = dao.getTemplateExercises(templateId).toMutableList()
        val from = list.indexOfFirst { it.id == itemId }
        val to = from + delta
        if (from < 0 || to !in list.indices) return@withTransaction
        list.add(to, list.removeAt(from))
        dao.upsertTemplateExercises(list.mapIndexed { i, it -> it.copy(position = i, updatedAt = now()) })
    }

    /** Создаёт шаблон из состава тренировки; плановое число подходов = фактическому рабочему (без разминки). */
    suspend fun saveWorkoutAsTemplate(workoutId: String, name: String): String = db.withTransaction {
        val template = TemplateEntity(name = name.trim())
        dao.upsertTemplate(template)
        val items = dao.getWorkoutExercises(workoutId).mapIndexed { i, we ->
            TemplateExerciseEntity(
                templateId = template.id,
                exerciseId = we.exerciseId,
                position = i,
                plannedSets = maxOf(dao.workingSetCount(we.id), we.plannedSets ?: 0, 1),
            )
        }
        dao.upsertTemplateExercises(items)
        template.id
    }

    // ---- Резервная копия ----

    /** Все подходы в CSV, см. [CsvExport]. */
    suspend fun exportCsv(
        header: List<String>,
        decimalComma: Boolean,
        warmupMark: String,
        yesMark: String,
        muscleNames: (String) -> String,
    ): String = db.withTransaction {
        CsvExport.build(
            header = header,
            exercises = dao.allExercises(),
            workouts = dao.allWorkouts(),
            workoutExercises = dao.allWorkoutExercises(),
            sets = dao.allSets(),
            equipment = dao.allEquipment(),
            zone = java.time.ZoneId.systemDefault(),
            decimalComma = decimalComma,
            warmupMark = warmupMark,
            yesMark = yesMark,
            muscleNames = muscleNames,
        )
    }

    suspend fun exportBackup(): String = db.withTransaction {
        BackupCodec.encode(
            BackupFile(
                exercises = dao.allExercises(),
                workouts = dao.allWorkouts(),
                workoutExercises = dao.allWorkoutExercises(),
                sets = dao.allSets(),
                templates = dao.allTemplates(),
                templateExercises = dao.allTemplateExercises(),
                equipment = dao.allEquipment(),
                measurements = dao.allMeasurements(),
                hrCurves = dao.allHrCurves(),
                healthDays = dao.allHealthDays(),
                watchActivities = dao.allWatchActivities(),
                dayCurves = dao.allDayCurves(),
                goals = dao.allGoals(),
                exercisePack = settings?.exercisePack,
            )
        )
    }

    /** Полностью заменяет данные содержимым резервной копии. */
    suspend fun importBackup(text: String) {
        // Разбор большой копии — не в главном потоке, иначе экран замирает.
        importBackup(withContext(Dispatchers.Default) { BackupCodec.decode(text) })
    }

    /** Восстанавливаем именно те данные, которые пользователь проверил в предпросмотре. */
    internal suspend fun importBackup(backup: BackupFile) {
        db.withTransaction {
            val previous = restorePoint?.let { exportBackup() }
            dao.clearGoals()
            dao.clearSets()
            dao.clearWorkoutExercises()
            dao.clearHrCurves()
            dao.clearWorkouts()
            dao.clearTemplateExercises()
            dao.clearTemplates()
            dao.clearExercises()
            dao.clearEquipment()
            dao.clearMeasurements()
            dao.clearHealthDays()
            dao.clearWatchActivities()
            dao.clearDayCurves()
            dao.insertEquipment(backup.equipment)
            dao.insertExercises(backup.exercises)
            dao.insertWorkouts(backup.workouts)
            dao.insertWorkoutExercises(backup.workoutExercises)
            dao.insertSets(backup.sets)
            dao.insertTemplates(backup.templates)
            dao.insertTemplateExercises(backup.templateExercises)
            dao.insertMeasurements(backup.measurements)
            dao.insertHrCurves(backup.hrCurves)
            dao.insertHealthDays(backup.healthDays)
            dao.insertWatchActivities(backup.watchActivities)
            dao.insertDayCurves(backup.dayCurves)
            dao.insertGoals(backup.goals)
            // Пока транзакция не завершена, ошибка записи откатит замену всех таблиц.
            if (previous != null) restorePoint.save(previous)
        }
        // Копия из старой версии: добавляем наборы упражнений и новые мышцы, которых в ней ещё не было.
        settings?.let { s ->
            s.exercisePack = backup.exercisePack ?: inferExercisePack(backup.exercises)
            seedDefaultsIfNeeded(s, russian = java.util.Locale.getDefault().language == "ru")
        }
    }

    // ---- Замеры тела ----

    /** Сохраняет замеры одной датой; пустые поля ([values] без значения) пропускаются. */
    suspend fun saveMeasurements(values: Map<MeasurementPart, Double>, takenAt: Long = now()) {
        dao.insertMeasurements(values.filterValues { it > 0 }.map { (part, cm) -> MeasurementEntity(takenAt = takenAt, part = part.name, valueCm = cm) })
    }

    suspend fun deleteMeasurementsAt(takenAt: Long) = dao.deleteMeasurementsAt(takenAt)

    // ---- Garmin ----

    /** В итогах тренировки автоматические и ручные значения неразличимы. Удаляем их только по выбору пользователя. */
    internal suspend fun eraseWatchData(includeSummaries: Boolean) = db.withTransaction {
        dao.clearHrCurves()
        dao.clearDayCurves()
        dao.clearHealthDays()
        dao.clearWatchActivities()
        val time = now()
        dao.unlinkWatchActivities(time)
        if (includeSummaries) dao.clearWatchSummaries(time)
    }

    /** Завершённые тренировки за последние [days] суток без привязки к Garmin — с их окном на шкале времени. */
    suspend fun workoutsToLink(days: Int, now: Long = now()): List<WorkoutWindow> =
        dao.unlinkedFinishedWorkouts(now - days * DAY_MS).map { w ->
            WorkoutWindow(w.id, w.startedAt, dao.lastSetCreatedAt(w.id) ?: w.finishedAt ?: w.startedAt)
        }

    /** Привязывает тренировку к активности Garmin; данные с часов заполняются, только если были пусты. */
    suspend fun linkGarminActivity(workoutId: String, activity: GarminActivity, time: Long = now()) =
        dao.linkGarminActivity(
            id = workoutId,
            activityId = activity.id,
            hrZones = activity.hrZones?.joinToString(","),
            maxHr = activity.maxHr,
            avgHr = activity.avgHr,
            durationSec = activity.elapsedSec.toInt(),
            calories = activity.calories,
            now = time,
        )

    /** Пульс тренировки по секундам. */
    suspend fun saveHrCurve(workoutId: String, series: HrSeries) = dao.upsertHrCurve(series.toEntity(workoutId))

    /** Привязанные тренировки с пульсом, для которых кривой ещё нет, — за последние [days] суток. */
    suspend fun workoutsWithoutCurve(days: Int, now: Long = now()): List<GarminCurveRef> =
        dao.workoutsWithoutCurve(now - days * DAY_MS)

    suspend fun saveHealthDays(days: List<HealthDayEntity>, time: Long = now()) =
        dao.upsertHealthDays(days.map { it.copy(updatedAt = time) })

    /**
     * Складывает показатели суток, пришедшие разными ответами Garmin: каждый ответ несёт свою
     * группу полей. Чего в ответе нет, остаётся от уже сохранённого дня; день без единого
     * измерения не сохраняется.
     */
    suspend fun mergeHealthDays(parts: List<HealthDayEntity>, time: Long = now()) = db.withTransaction {
        parts.filter { it.hasData }.groupBy { it.date }.forEach { (date, fragments) ->
            val merged = fragments.drop(1).fold(fragments.first().fillFrom(dao.healthDay(date))) { saved, part -> part.fillFrom(saved) }
            dao.upsertHealthDays(listOf(merged.copy(updatedAt = time)))
        }
    }

    suspend fun healthDays(from: LocalDate, to: LocalDate): List<HealthDayEntity> =
        dao.healthDaysBetween(from.toString(), to.toString())

    /** Последние [count] суток с показателями часов, свежие впереди. */
    suspend fun lastHealthDays(count: Int): List<HealthDayEntity> = dao.lastHealthDays(count)

    suspend fun saveWatchActivities(activities: List<WatchActivityEntity>) = dao.upsertWatchActivities(activities)

    suspend fun saveDayCurves(curves: List<DayCurveEntity>, time: Long = now()) =
        dao.upsertDayCurves(curves.map { it.copy(updatedAt = time) })

    suspend fun dayCurves(kind: Int): List<DayCurveEntity> = dao.dayCurves(kind)
}

/**
 * Уровень набора упражнений для копии, где он не записан (до 1.43): по тому, что в ней уже есть.
 * Так удалённые пользователем упражнения набора не возвращаются, если набор в копии был.
 */
internal fun inferExercisePack(exercises: List<ExerciseEntity>): Int {
    val names = exercises.map { it.name.trim().lowercase() }.toSet()
    fun has(pack: List<DefaultExercise>) = pack.any { it.nameRu.lowercase() in names || it.nameEn.lowercase() in names }
    return when {
        has(EXERCISE_PACK_4) -> 4
        exercises.any { it.technique.isNotBlank() } -> 3
        has(EXERCISE_PACK_2) -> 2
        else -> 1
    }
}

private const val DAY_MS = 86_400_000L

/** Таблицы, изменения которых видны приложениям экосистемы. */
private val TRAINING_TABLES = arrayOf("workouts", "workout_exercises", "sets", "exercises", "measurements")

private val OTHER_BACKUP_TABLES = arrayOf(
    "templates", "template_exercises", "equipment", "hr_curves", "health_days", "watch_activities", "day_curves", "goals",
)

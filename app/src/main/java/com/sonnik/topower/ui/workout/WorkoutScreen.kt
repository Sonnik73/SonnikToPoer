package com.sonnik.topower.ui.workout

import android.Manifest
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import com.sonnik.topower.ui.common.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonnik.topower.R
import com.sonnik.topower.Flavor
import com.sonnik.topower.data.EquipmentEntity
import com.sonnik.topower.data.Repository
import com.sonnik.topower.data.SetEntity
import com.sonnik.topower.data.WorkoutEntity
import com.sonnik.topower.data.WorkoutExerciseFull
import com.sonnik.topower.data.toSeries
import com.sonnik.topower.domain.SetRecord
import com.sonnik.topower.domain.formatNumber
import com.sonnik.topower.domain.parseDecimal
import com.sonnik.topower.domain.setScore
import com.sonnik.topower.garmin.GarminWorker
import com.sonnik.topower.timer.RestTimer
import com.sonnik.topower.ui.LocalAppSettings
import com.sonnik.topower.ui.LocalRepository
import com.sonnik.topower.ui.LocalRestTimer
import com.sonnik.topower.ui.common.ConfirmDialog
import com.sonnik.topower.ui.common.NumberField
import com.sonnik.topower.ui.common.ScreenScaffold
import com.sonnik.topower.ui.common.TextInputDialog
import com.sonnik.topower.ui.common.formatDateTime
import com.sonnik.topower.ui.common.formatSet
import com.sonnik.topower.ui.common.CardGap
import com.sonnik.topower.ui.common.CardHeading
import com.sonnik.topower.ui.common.SectionCard
import com.sonnik.topower.ui.exercises.ExercisePickerDialog
import com.sonnik.topower.ui.muscles.RecoveryDialog
import com.sonnik.topower.ui.stats.config

/** Состояние открытого диалога подхода: [set] == null — новый подход. */
private data class SetDialogState(val item: WorkoutExerciseFull, val set: SetEntity?)

@Composable
fun WorkoutScreen(
    workoutId: String,
    onBack: () -> Unit,
    openStats: (String) -> Unit,
) {
    val repo = LocalRepository.current
    val workout by remember(workoutId) { repo.dao.observeWorkout(workoutId) }
        .collectAsStateWithLifecycle(initialValue = null)
    val items by remember(workoutId) { repo.dao.observeWorkoutExercises(workoutId) }
        .collectAsStateWithLifecycle(initialValue = emptyList())

    var finishing by remember { mutableStateOf(false) }

    ScreenScaffold(
        title = stringResource(R.string.workout_title),
        onBack = onBack,
        actions = { workout?.let { WorkoutActions(it, onBack, finishing, { finishing = it }) } },
        bottomBar = { RestTimerBar() },
    ) { padding ->
        workout?.let { w ->
            WorkoutContent(
                workout = w,
                items = items,
                openStats = openStats,
                onFinish = { finishing = true },
                modifier = Modifier.padding(padding),
            )
        }
    }
}

@Composable
private fun WorkoutActions(
    workout: WorkoutEntity,
    onBack: () -> Unit,
    finishing: Boolean,
    setFinishing: (Boolean) -> Unit,
) {
    val repo = LocalRepository.current
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var saveTemplate by remember { mutableStateOf(false) }
    val savedMsg = stringResource(R.string.template_saved)

    val restTimer = LocalRestTimer.current
    Box {
        IconButton(onClick = { menu = true }) {
            Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.more))
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.save_as_template)) },
                onClick = { menu = false; saveTemplate = true },
            )
            if (workout.finishedAt != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.resume_workout)) },
                    onClick = { menu = false; repo.launch { resumeWorkout(workout.id) } },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.delete_workout)) },
                onClick = { menu = false; confirmDelete = true },
            )
        }
    }

    if (confirmDelete) {
        ConfirmDialog(
            title = stringResource(R.string.delete_workout) + "?",
            text = stringResource(R.string.delete_workout_confirm),
            onConfirm = {
                repo.launch { deleteWorkout(workout.id) }
                onBack()
            },
            onDismiss = { confirmDelete = false },
        )
    }
    if (finishing) {
        WatchDataDialog(
            workout = workout,
            finishing = true,
            onSave = { v ->
                restTimer.stop()
                repo.launch { saveWatch(workout.id, v); finishWorkout(workout.id) }
                onBack()
                requestGarminSync(context)
            },
            onSkip = {
                restTimer.stop()
                repo.launch { finishWorkout(workout.id) }
                onBack()
                requestGarminSync(context)
            },
            onDismiss = { setFinishing(false) },
        )
    }
    if (saveTemplate) {
        TextInputDialog(
            title = stringResource(R.string.save_as_template),
            label = stringResource(R.string.template_name),
            onConfirm = { name ->
                repo.launch {
                    saveWorkoutAsTemplate(workout.id, name)
                    Toast.makeText(context, savedMsg, Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { saveTemplate = false },
        )
    }
}

@Composable
private fun WorkoutContent(
    workout: WorkoutEntity,
    items: List<WorkoutExerciseFull>,
    openStats: (String) -> Unit,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val repo = LocalRepository.current
    val latestWorkout by rememberUpdatedState(workout)
    var bodyWeightText by remember(workout.id) { mutableStateOf(workout.bodyWeight?.let(::formatNumber) ?: "") }
    var noteText by remember(workout.id) { mutableStateOf(workout.note) }
    var picking by remember { mutableStateOf(false) }
    var setDialog by remember { mutableStateOf<SetDialogState?>(null) }
    var removing by remember { mutableStateOf<WorkoutExerciseFull?>(null) }
    var editingWatch by remember { mutableStateOf(false) }
    var recoveryFor by remember { mutableStateOf<WorkoutExerciseFull?>(null) }

    val allEquipment by remember { repo.dao.observeEquipment(includeArchived = true) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val equipmentById = allEquipment.associateBy { it.id }
    // Кривая пульса появляется после синхронизации с часами; зоны считаются от максимума пользователя.
    val hrCurve by remember(workout.id) { repo.dao.observeHrCurve(workout.id) }
        .collectAsStateWithLifecycle(initialValue = null)

    val context = LocalContext.current
    val settings = LocalAppSettings.current
    val maxHr by settings.maxHeartRate.collectAsStateWithLifecycle()
    val restTimer = LocalRestTimer.current
    val defaultRest by settings.defaultRestSec.collectAsStateWithLifecycle()
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) restTimer.refreshNotification()
        else Toast.makeText(context, R.string.notifications_needed, Toast.LENGTH_LONG).show()
    }
    val plateauEnabled by settings.plateauEnabled.collectAsStateWithLifecycle()
    val plateauSessions by settings.plateauSessions.collectAsStateWithLifecycle()
    val newRecordMsg = stringResource(R.string.new_record)

    // Рекорд и застой по каждому упражнению; пересчитываются при любом изменении подходов.
    var progress by remember { mutableStateOf<Map<String, ProgressUi>>(emptyMap()) }
    LaunchedEffect(items, workout.startedAt) {
        progress = items.map { it.exercise }.distinctBy { it.id }.associate { exercise ->
            exercise.id to progressFor(repo.dao.setsForExercise(exercise.id), exercise, workout.id, workout.startedAt)
        }
    }

    // Подходы прошлой тренировки по каждому упражнению — для подсказки и автозаполнения.
    var previous by remember { mutableStateOf<Map<String, List<SetEntity>>>(emptyMap()) }
    val exerciseIds = items.map { it.exercise.id }.distinct()
    LaunchedEffect(exerciseIds, workout.startedAt) {
        previous = exerciseIds.associateWith { repo.previousSets(it, latestWorkout) }
    }
    // Цель на сегодня — только для идущей тренировки.
    val targets = if (workout.finishedAt != null) emptyMap() else items.map { it.exercise }.distinctBy { it.id }
        .associate { e -> e.id to targetFor(e, previous[e.id].orEmpty(), allEquipment) }

    // Упражнения, которые пользователь развернул после выполнения плана; остальные выполненные — свёрнуты.
    var expandedDone by rememberSaveable { mutableStateOf(emptyList<String>()) }
    // Упражнения на мышцы без срока восстановления — им его продлевает подсказка по пульсу.
    val unrated = items.filter { it.exercise.muscles.isNotBlank() && it.item.recoveryHours == null }

    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(CardGap),
    ) {
        item {
            SectionCard {
                CardHeading(formatDateTime(workout.startedAt))
                workout.finishedAt?.let {
                    Text(
                        stringResource(R.string.workout_finished_at, formatDateTime(it)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                NumberField(
                    value = bodyWeightText,
                    onValueChange = { text ->
                        bodyWeightText = text
                        repo.launch { setWorkoutBodyWeight(workout.id, parseDecimal(text)?.takeIf { it > 0 }) }
                    },
                    label = stringResource(R.string.body_weight_label),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { editingWatch = true }
                        .heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        watchSummary(workout)?.let { stringResource(R.string.watch_line, it) }
                            ?: stringResource(R.string.watch_line_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        Icons.Filled.Edit,
                        contentDescription = stringResource(R.string.watch_title),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        hrCurve?.let { stored ->
            item {
                val series = remember(stored) { stored.toSeries() }
                WorkoutHrBlock(
                    workout = workout,
                    curve = series,
                    setTimes = items.flatMap { it.sets }.filter { !it.isWarmup }.map { it.createdAt },
                    maxHr = maxHr ?: workout.maxHeartRate,
                    unrated = unrated,
                    onApplyRecovery = { hours ->
                        repo.launch { unrated.forEach { repo.setRecoveryHours(it.item.id, hours) } }
                        Toast.makeText(context, context.getString(R.string.hr_recovery_applied, hours), Toast.LENGTH_SHORT).show()
                    },
                )
            }
        }

        if (items.isEmpty()) {
            item {
                Text(
                    stringResource(R.string.workout_empty_hint),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        items(items, key = { it.item.id }) { entry ->
            val planned = entry.item.plannedSets
            val done = workout.finishedAt == null && planned != null && entry.sets.count { !it.isWarmup } >= planned
            if (done && entry.item.id !in expandedDone) {
                CollapsedExerciseCard(entry) { expandedDone = expandedDone + entry.item.id }
            } else ExerciseCard(
                entry = entry,
                bodyWeight = workout.bodyWeight,
                equipment = equipmentById,
                previous = previous[entry.exercise.id].orEmpty(),
                target = targets[entry.exercise.id],
                progress = progress[entry.exercise.id],
                plateauSessions = if (plateauEnabled) plateauSessions else null,
                isFirst = entry == items.first(),
                isLast = entry == items.last(),
                onCollapse = if (done) {
                    { expandedDone = expandedDone - entry.item.id }
                } else {
                    null
                },
                onAddSet = { setDialog = SetDialogState(entry, null) },
                onEditSet = { setDialog = SetDialogState(entry, it) },
                onMove = { delta -> repo.launch { moveWorkoutExercise(workout.id, entry.item.id, delta) } },
                onRemove = { removing = entry },
                onStats = { openStats(entry.exercise.id) },
                onRecovery = if (entry.exercise.muscles.isNotBlank()) {
                    { recoveryFor = entry }
                } else {
                    null
                },
            )
        }

        item {
            OutlinedButton(onClick = { picking = true }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.add_exercise))
            }
        }

        item {
            OutlinedTextField(
                value = noteText,
                onValueChange = { text ->
                    noteText = text
                    repo.launch { setWorkoutNote(workout.id, text) }
                },
                label = { Text(stringResource(R.string.workout_note)) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (workout.finishedAt == null) {
            item {
                Button(onClick = onFinish, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Check, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.finish_workout_full))
                }
            }
        }
    }

    if (picking) {
        ExercisePickerDialog(
            onDismiss = { picking = false },
            onPicked = { ids -> repo.launch { addExercisesToWorkout(workout.id, ids) } },
        )
    }

    // Страховка: после закрытия окна подхода клавиатура не должна оставаться на экране.
    val keyboard = LocalSoftwareKeyboardController.current
    val setDialogOpen = setDialog != null
    LaunchedEffect(setDialogOpen) { if (!setDialogOpen) keyboard?.hide() }

    setDialog?.let { state ->
        val sorted = state.item.sets.sortedBy { it.position }
        val index = if (state.set == null) sorted.size else sorted.indexOf(state.set)
        val prev = previous[state.item.exercise.id].orEmpty()
        // Новый подход заполняем по прошлому рабочему подходу этой тренировки, по цели на сегодня
        // или по прошлой тренировке.
        val prefill = state.set ?: sorted.lastOrNull { !it.isWarmup } ?: targets[state.item.exercise.id]?.set
            ?: sorted.lastOrNull() ?: prev.getOrNull(index) ?: prev.lastOrNull()
        SetDialog(
            exercise = state.item.exercise,
            setNumber = index + 1,
            isNew = state.set == null,
            prefill = prefill,
            bodyWeight = workout.bodyWeight,
            equipment = allEquipment.filter {
                !it.archived && it.type == state.item.exercise.equipmentType
            },
            onSave = { values ->
                val base = state.set ?: SetEntity(workoutExerciseId = state.item.item.id, position = -1)
                val exercise = state.item.exercise
                if (state.set == null && workout.finishedAt == null) {
                    restTimer.start(exercise.id, exercise.name, exercise.restSec ?: defaultRest)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        !RestTimer.canNotify(context) && !settings.askedForTimerNotifications
                    ) {
                        settings.askedForTimerNotifications = true
                        permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
                val score = setScore(
                    SetRecord(
                        workoutId = workout.id,
                        date = workout.startedAt,
                        bodyWeight = workout.bodyWeight,
                        useBodyWeight = exercise.useBodyWeight,
                        reps = values.reps,
                        weight = values.weight,
                        durationSec = values.durationSec,
                        distanceKm = values.distanceKm,
                        isWarmup = values.isWarmup,
                        pair = values.pair,
                    ),
                    exercise.config(),
                )
                val p = progress[exercise.id]
                val bestSoFar = listOfNotNull(p?.recordScore, p?.currentBest).maxOrNull()
                if (score != null && p?.record != null && bestSoFar != null && score > bestSoFar + 1e-9) {
                    Toast.makeText(context, newRecordMsg, Toast.LENGTH_LONG).show()
                }
                // После последнего запланированного подхода спрашиваем, насколько было тяжело.
                val planned = state.item.item.plannedSets
                val workingBefore = state.item.sets.count { !it.isWarmup }
                // Последний запланированный подход сворачивает упражнение, даже если его разворачивали.
                if (state.set == null && !values.isWarmup && planned != null && workingBefore + 1 == planned) {
                    expandedDone = expandedDone - state.item.item.id
                }
                if (state.set == null && !values.isWarmup && planned != null && workingBefore + 1 == planned &&
                    exercise.muscles.isNotBlank() && state.item.item.recoveryHours == null
                ) {
                    recoveryFor = state.item
                }
                repo.launch {
                    saveSet(
                        base.copy(
                            reps = values.reps,
                            weight = values.weight,
                            durationSec = values.durationSec,
                            distanceKm = values.distanceKm,
                            isWarmup = values.isWarmup,
                            equipmentId = values.equipmentId,
                            equipment2Id = values.equipment2Id,
                            pair = values.pair,
                            bandMin = values.bandMin,
                        )
                    )
                }
            },
            onDelete = state.set?.let { s -> { repo.launch { deleteSet(s) }; Unit } },
            onDismiss = { setDialog = null },
        )
    }

    recoveryFor?.let { entry ->
        RecoveryDialog(
            exerciseName = entry.exercise.name,
            current = entry.item.recoveryHours,
            onPick = { hours -> repo.launch { setRecoveryHours(entry.item.id, hours) } },
            onDismiss = { recoveryFor = null },
        )
    }

    if (editingWatch) {
        WatchDataDialog(
            workout = workout,
            finishing = false,
            onSave = { v -> repo.launch { saveWatch(workout.id, v) } },
            onSkip = {},
            onDismiss = { editingWatch = false },
        )
    }

    removing?.let { entry ->
        ConfirmDialog(
            title = stringResource(R.string.remove_from_workout) + "?",
            text = stringResource(R.string.remove_exercise_confirm),
            onConfirm = { repo.launch { removeWorkoutExercise(workout.id, entry.item.id) } },
            onDismiss = { removing = null },
        )
    }
}

@Composable
private fun ExerciseCard(
    entry: WorkoutExerciseFull,
    bodyWeight: Double?,
    equipment: Map<String, EquipmentEntity>,
    previous: List<SetEntity>,
    target: TargetUi?,
    progress: ProgressUi?,
    plateauSessions: Int?,
    isFirst: Boolean,
    isLast: Boolean,
    onCollapse: (() -> Unit)?,
    onAddSet: () -> Unit,
    onEditSet: (SetEntity) -> Unit,
    onMove: (Int) -> Unit,
    onRemove: () -> Unit,
    onStats: () -> Unit,
    onRecovery: (() -> Unit)?,
) {
    val exercise = entry.exercise
    val sets = entry.sets.sortedBy { it.position }
    var menu by remember { mutableStateOf(false) }
    var showTechnique by remember { mutableStateOf(false) }
    if (showTechnique) TechniqueDialog(exercise.name, exercise.technique) { showTechnique = false }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    CardHeading(exercise.name)
                    val planned = entry.item.plannedSets
                    val workingSets = sets.count { !it.isWarmup }
                    Text(
                        if (planned != null) stringResource(R.string.sets_progress, workingSets, planned)
                        else stringResource(R.string.sets_count, workingSets),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (planned != null && workingSets >= planned) MaterialTheme.colorScheme.tertiary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (onCollapse != null) {
                    IconButton(onClick = onCollapse) {
                        Icon(Icons.Filled.KeyboardArrowUp, contentDescription = stringResource(R.string.collapse))
                    }
                }
                if (exercise.technique.isNotBlank()) {
                    IconButton(onClick = { showTechnique = true }) {
                        Icon(
                            Icons.Outlined.Info,
                            contentDescription = stringResource(R.string.exercise_technique),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Box {
                    IconButton(onClick = { menu = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.more))
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        if (!isFirst) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.move_up)) },
                                onClick = { menu = false; onMove(-1) },
                            )
                        }
                        if (!isLast) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.move_down)) },
                                onClick = { menu = false; onMove(1) },
                            )
                        }
                        if (onRecovery != null) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.recovery_menu)) },
                                onClick = { menu = false; onRecovery() },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.statistics)) },
                            onClick = { menu = false; onStats() },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.remove_from_workout)) },
                            onClick = { menu = false; onRemove() },
                        )
                    }
                }
            }

            ProgressLines(progress, exercise, equipment, plateauSessions)

            // Часы восстановления не показываем: строка статична, а значение доступно
            // в меню карточки («Восстановление») — карточка подходов компактнее.
            if (previous.isNotEmpty() || target != null) {
                Column(
                    Modifier.fillMaxWidth().padding(top = 4.dp, end = 12.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (previous.isNotEmpty()) {
                        val text = compactSets(previous.map { formatSet(it, exercise, null, equipment) })
                        Text(
                            stringResource(R.string.previous_time, text),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    target?.let { TargetLine(it, exercise, equipment) }
                }
            }

            if (sets.isNotEmpty()) {
                HorizontalDivider(Modifier.padding(end = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
            }
            sets.forEachIndexed { i, set ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onEditSet(set) }
                        .heightIn(min = 48.dp)
                        .padding(end = 12.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (set.isWarmup) stringResource(R.string.warmup_short) else "${i + 1}.",
                        modifier = Modifier.width(32.dp),
                        color = if (set.isWarmup) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(formatSet(set, exercise, bodyWeight, equipment), style = MaterialTheme.typography.bodyLarge)
                }
            }

            FilledTonalButton(onClick = onAddSet, modifier = Modifier.fillMaxWidth().padding(top = 4.dp, end = 12.dp)) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.add_set))
            }
        }
    }
}

/** Выполненное по плану упражнение одной строкой: название и «3 из 3»; нажатие разворачивает карточку. */
@Composable
private fun CollapsedExerciseCard(entry: WorkoutExerciseFull, onExpand: () -> Unit) {
    val working = entry.sets.count { !it.isWarmup }
    Card(Modifier.fillMaxWidth().clickable(onClick = onExpand)) {
        Row(
            Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Filled.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                entry.exercise.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                stringResource(R.string.sets_done_short, working, entry.item.plannedSets ?: working),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.padding(start = 8.dp),
            )
            IconButton(onClick = onExpand) {
                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = stringResource(R.string.expand))
            }
        }
    }
}

/** Техника выполнения упражнения — по значку ⓘ в карточке. */
@Composable
fun TechniqueDialog(name: String, technique: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(stringResource(R.string.exercise_technique), style = MaterialTheme.typography.labelLarge)
                Text(name)
            }
        },
        text = {
            Text(
                technique,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ok)) } },
    )
}

private suspend fun Repository.saveWatch(workoutId: String, v: WatchValues) =
    setWorkoutWatch(workoutId, v.maxHeartRate, v.avgHeartRate, v.durationSec, v.calories)

/** После завершения тренировки данные с часов подтянутся сами — когда Garmin Connect их получит. */
private fun requestGarminSync(context: Context) {
    if (Flavor.GARMIN) GarminWorker.requestSoon(context)
}

/** Одинаковые подряд подходы сворачиваются: «2 × 12 кг · 11 повт. ×3; 2 × 12 кг · 9 повт.». */
private fun compactSets(sets: List<String>): String {
    val groups = mutableListOf<Pair<String, Int>>()
    sets.forEach { text ->
        val last = groups.lastOrNull()
        if (last != null && last.first == text) groups[groups.lastIndex] = text to last.second + 1 else groups += text to 1
    }
    return groups.joinToString("; ") { (text, count) -> if (count > 1) "$text ×$count" else text }
}

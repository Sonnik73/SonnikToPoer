package com.sonnik.topower

import android.app.Application
import androidx.work.WorkManager
import com.sonnik.topower.backup.BackupWorker
import com.sonnik.topower.backup.DriveBackup
import com.sonnik.topower.backup.FileBackup
import com.sonnik.topower.backup.FileBackupWorker
import com.sonnik.topower.data.AppDatabase
import com.sonnik.topower.data.AppSettings
import com.sonnik.topower.data.Repository
import com.sonnik.topower.data.RestorePoint
import com.sonnik.topower.ecosystem.EcosystemChanges
import com.sonnik.topower.garmin.GarminSync
import com.sonnik.topower.garmin.GarminWorker
import com.sonnik.topower.reminders.Reminders
import com.sonnik.topower.reminders.muscleStatuses
import com.sonnik.topower.timer.RestTimer
import com.sonnik.topower.updates.UpdateChecker
import com.sonnik.topower.widget.MuscleWidget
import com.sonnik.topower.widget.WatchWidget
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class SonnikApp : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val restorePoint by lazy { RestorePoint(noBackupFilesDir.resolve("before-restore.json")) }
    val repository: Repository by lazy { Repository(AppDatabase.build(this), appScope, settings, restorePoint) }
    val settings: AppSettings by lazy { AppSettings(this) }
    val restTimer: RestTimer by lazy { RestTimer(this) }
    val reminders: Reminders by lazy { Reminders(this, settings) }
    val updates: UpdateChecker by lazy { UpdateChecker(this) }
    val driveBackup: DriveBackup by lazy { DriveBackup(this, repository) }
    val fileBackup: FileBackup by lazy { FileBackup(this, repository) }
    val garmin: GarminSync by lazy { GarminSync(this, repository, appScope, settings) }

    override fun onCreate() {
        super.onCreate()
        appScope.launch {
            repository.seedDefaultsIfNeeded(settings, russian = Locale.getDefault().language == "ru")
        }
        restoreBackgroundWork()
        // Приложения экосистемы обновляются сами после любого изменения тренировок.
        // Файл копии на Диске перезаписывается вскоре после изменений.
        repository.observeTrainingChanges {
            EcosystemChanges.onDataChanged(this)
            if (fileBackup.state.value.enabled) FileBackupWorker.requestSoon(this)
        }
        repository.observeOtherChanges {
            EcosystemChanges.onOtherDataChanged(this)
            if (fileBackup.state.value.enabled) FileBackupWorker.requestSoon(this)
        }
        // Уведомления перепланируются при любом изменении тренировок или их настроек.
        appScope.launch {
            combine(
                settings.reminders,
                repository.dao.observeMuscleWork(),
                repository.dao.observeLastWorkoutStart(),
                settings.femaleBody, // виджет перерисовывается и при смене схемы мышц
            ) { _, rows, last, _ -> muscleStatuses(rows) to last }
                .collectLatest { (statuses, last) ->
                    // Картинка виджета рисуется не в главном потоке, чтобы сохранение подхода не подтормаживало.
                    withContext(Dispatchers.Default) {
                        reminders.reschedule(statuses, last)
                        MuscleWidget.update(this@SonnikApp, statuses)
                    }
                }
        }
        // Виджет «Данные с часов» перерисовывается, когда синхронизация с Garmin или импорт копии
        // меняют показатели. Первые данные включают его в списке виджетов.
        appScope.launch {
            combine(repository.dao.observeHealthDays(), settings.readinessAdvice) { days, _ -> days }
                .collectLatest { days ->
                    delay(300) // одна синхронизация записывает показатели много раз подряд
                    if (days.isEmpty()) return@collectLatest
                    val shown = days.takeLast(WatchWidget.DAYS)
                    withContext(Dispatchers.Default) {
                        WatchWidget.listInLauncher(this@SonnikApp)
                        WatchWidget.update(this@SonnikApp, shown, garminSyncedAt())
                    }
                }
        }
    }

    /** Установка fdroid поверх full сохраняет очередь WorkManager. Оставляем локальную копию,
     * а задачи сетевых функций снимаем, не трогая дневник и настройки для возврата на full. */
    internal fun restoreBackgroundWork() {
        if (!WorkManager.isInitialized()) return
        if (!Flavor.DRIVE_SIGN_IN) BackupWorker.cancel(this)
        else if (driveBackup.state.value.connected) BackupWorker.schedule(this)
        if (!Flavor.GARMIN) GarminWorker.cancel(this)
        else if (garmin.state.value.connected) GarminWorker.schedule(this)
        if (fileBackup.state.value.enabled) FileBackupWorker.schedule(this)
    }

    /** Когда показатели последний раз получены с сервера; 0 — синхронизации в этой сборке нет. */
    private fun garminSyncedAt(): Long = if (Flavor.GARMIN) garmin.state.value.lastSyncAt else 0L
}

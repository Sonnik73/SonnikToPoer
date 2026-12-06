package com.sonnik.topower.garmin

import android.content.Context
import androidx.annotation.StringRes
import com.sonnik.topower.Flavor
import com.sonnik.topower.R
import com.sonnik.topower.data.AppSettings
import com.sonnik.topower.data.CURVE_DAY_BATTERY
import com.sonnik.topower.data.CURVE_DAY_HR
import com.sonnik.topower.data.DayCurveEntity
import com.sonnik.topower.data.GarminCurveRef
import com.sonnik.topower.data.HealthDayEntity
import com.sonnik.topower.data.Repository
import com.sonnik.topower.data.hasData
import com.sonnik.topower.data.toDayCurve
import com.sonnik.topower.domain.HrSeries
import com.sonnik.topower.domain.matchWorkoutsToActivities
import com.sonnik.topower.domain.resampleHeartRate
import com.sonnik.topower.fit.FitDecoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Что помешало синхронизации — от этого зависит, повторять ли и что показать в настройках. */
enum class GarminError { KEY, RATE_LIMIT, NETWORK, OTHER }

/** Сколько чего получено за последнюю синхронизацию — видно в настройках. */
data class GarminCounts(
    val days: Int = 0,
    val nights: Int = 0,
    val activities: Int = 0,
    val curves: Int = 0,
)

/** Состояние синхронизации с Garmin для экрана настроек. */
data class GarminState(
    val connected: Boolean = false,
    val lastSyncAt: Long = 0L,
    val lastError: String? = null,
    val errorKind: GarminError? = null,
    val running: Boolean = false,
    /** Сколько тренировок привязано к активностям за последнюю синхронизацию. */
    val linkedWorkouts: Int = 0,
    /** Что получено за последнюю синхронизацию и какие части не вышло. */
    val counts: GarminCounts = GarminCounts(),
    val warnings: List<String> = emptyList(),
)

/**
 * Синхронизация с Garmin Connect через Personal API: тренировки приложения связываются с
 * активностями на часах и получают их пульс и калории, а всё остальное, что записали часы, —
 * показатели за сутки, кривые за день и любые активности — складывается в базу, есть
 * тренировки в приложении или нет. [secrets] хранит ключ и токен, [apiFactory] даёт доступ
 * к серверу, [schedule] и [cancel] управляют фоновой работой — в тестах всё это подменяется.
 * Ключ вводит пользователь, поэтому всё молчит, пока он не введён.
 */
class GarminSync(
    private val context: Context,
    private val repository: Repository,
    private val scope: CoroutineScope,
    private val settings: AppSettings,
    private val secrets: SecretStore = Flavor.garminSecrets(context),
    private val apiFactory: (SecretStore) -> GarminApi = Flavor::garminApi,
    private val schedule: (Context) -> Unit = GarminWorker::schedule,
    private val cancel: (Context) -> Unit = GarminWorker::cancel,
) {
    private val prefs = context.getSharedPreferences("garmin", Context.MODE_PRIVATE)
    private val lock = Mutex()

    private val _state = MutableStateFlow(
        GarminState(
            connected = prefs.getBoolean(KEY_HAS_KEY, false),
            lastSyncAt = prefs.getLong(KEY_LAST, 0L),
            lastError = prefs.getString(KEY_ERROR, null),
            errorKind = prefs.getString(KEY_ERROR_KIND, null)?.let { name -> GarminError.entries.firstOrNull { it.name == name } },
            linkedWorkouts = prefs.getInt(KEY_LINKED, 0),
            counts = GarminCounts(
                days = prefs.getInt(KEY_COUNT_DAYS, 0),
                nights = prefs.getInt(KEY_COUNT_NIGHTS, 0),
                activities = prefs.getInt(KEY_COUNT_ACTIVITIES, 0),
                curves = prefs.getInt(KEY_COUNT_CURVES, 0),
            ),
            warnings = prefs.getString(KEY_WARNINGS, null)?.split('\n')?.filter { it.isNotBlank() }.orEmpty(),
        ),
    )
    val state: StateFlow<GarminState> = _state.asStateFlow()

    /** Запоминает ключ и сразу проверяет его первой синхронизацией. false — ключ не годится или сеть недоступна (причина в [state]). */
    suspend fun connect(key: String, now: Long = System.currentTimeMillis()): Boolean {
        val trimmed = key.trim()
        if (trimmed.isEmpty()) return false
        withContext(Dispatchers.IO) { GarminAuth.saveKey(secrets, trimmed) }
        prefs.edit().putBoolean(KEY_HAS_KEY, true).apply()
        _state.value = _state.value.copy(connected = true)
        val ok = syncNow(now)
        if (!ok && _state.value.errorKind == GarminError.KEY) {
            // Ключ не принят: забываем его, а причину оставляем на экране.
            withContext(Dispatchers.IO) { GarminAuth.clear(secrets) }
            prefs.edit().putBoolean(KEY_HAS_KEY, false).apply()
            _state.value = _state.value.copy(connected = false)
            return false
        }
        if (ok) schedule(context)
        return ok
    }

    /** Отключает синхронизацию и удаляет ключ. Уже полученные данные остаются. */
    fun disconnect() {
        scope.launch { withContext(Dispatchers.IO) { GarminAuth.clear(secrets) } }
        prefs.edit().putBoolean(KEY_HAS_KEY, false).remove(KEY_ERROR).remove(KEY_ERROR_KIND).apply()
        _state.value = _state.value.copy(connected = false, lastError = null, errorKind = null)
        cancel(context)
    }

    fun launchSyncIfDue() {
        scope.launch { syncIfDue() }
    }

    /** Синхронизирует, если подключено и прошло достаточно времени с прошлой попытки. */
    suspend fun syncIfDue(now: Long = System.currentTimeMillis()) {
        val s = _state.value
        if (!s.connected || lock.isLocked || !syncIsDue(s.lastSyncAt, prefs.getLong(KEY_ATTEMPT, 0L), now)) return
        syncNow(now)
    }

    suspend fun syncNow(now: Long = System.currentTimeMillis()): Boolean = lock.withLock {
        if (!_state.value.connected) return@withLock false
        _state.value = _state.value.copy(running = true)
        prefs.edit().putLong(KEY_ATTEMPT, now).apply()
        val report = SyncReport()
        try {
            val api = apiFactory(secrets)
            val today = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate()
            val linked = linkWorkouts(api, today, now, report)
            syncDays(api, today, now, report)
            syncDayCurves(api, today, now, report)
            // Фитнес-возраст — «на сегодня»; у каких часов он есть, те отдадут его этим адресом.
            report.optional(R.string.garmin_part_age) { api.fitnessAge(today) }?.let { repository.mergeHealthDays(listOf(it), now) }
            // Максимум пульса берётся из зон Garmin, пока пользователь не задал свой.
            if (settings.maxHeartRate.value == null) {
                report.optional(R.string.garmin_part_zones) { api.hrZones() }?.let { settings.setMaxHeartRate(it.maxHr) }
            }
            val warnings = report.warnings.joinToString("\n")
            prefs.edit().putLong(KEY_LAST, now).putInt(KEY_LINKED, linked)
                .putInt(KEY_COUNT_DAYS, report.days).putInt(KEY_COUNT_NIGHTS, report.nights)
                .putInt(KEY_COUNT_ACTIVITIES, report.activities).putInt(KEY_COUNT_CURVES, report.curves)
                .putString(KEY_WARNINGS, warnings).remove(KEY_ERROR).remove(KEY_ERROR_KIND).apply()
            _state.value = _state.value.copy(
                lastSyncAt = now,
                lastError = null,
                errorKind = null,
                linkedWorkouts = linked,
                counts = GarminCounts(report.days, report.nights, report.activities, report.curves),
                warnings = report.warnings,
            )
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: GarminAuthException) {
            // Ключа нет в хранилище — так бывает после переноса приложения на другой телефон:
            // ключ Keystore не переносится, и пометка «подключено» остаётся без ключа.
            val hasKey = withContext(Dispatchers.IO) { GarminAuth.hasKey(secrets) }
            fail(GarminError.KEY, context.getString(R.string.garmin_error_key), connected = hasKey)
        } catch (e: GarminRateLimitException) {
            fail(GarminError.RATE_LIMIT, context.getString(R.string.garmin_error_rate_limit))
        } catch (e: IOException) {
            fail(GarminError.NETWORK, context.getString(R.string.garmin_error_io, e.message?.take(160).orEmpty()))
        } catch (e: Exception) {
            fail(GarminError.OTHER, e.message ?: e.javaClass.simpleName)
        } finally {
            _state.value = _state.value.copy(running = false)
        }
    }

    /** Возвращает число тренировок, привязанных за эту синхронизацию. */
    private suspend fun linkWorkouts(api: GarminApi, today: LocalDate, now: Long, report: SyncReport): Int {
        val candidates = repository.workoutsToLink(LINK_WINDOW_DAYS, now)
        val links = if (candidates.isEmpty()) {
            emptyList()
        } else {
            val from = Instant.ofEpochMilli(candidates.minOf { it.start }).atZone(ZoneId.systemDefault()).toLocalDate().minusDays(1)
            val activities = report.optional(R.string.garmin_part_activities) { api.activities(from, today) }.orEmpty()
            matchWorkoutsToActivities(candidates, activities).onEach { (workout, activity) ->
                repository.linkGarminActivity(workout.workoutId, activity, now)
            }
        }
        // Кривая пульса — из файла тренировки. Файл появляется в Garmin Connect с опозданием, поэтому
        // неудачные скачивания не повторяют каждую синхронизацию, а раз в [FAILED_RETRY_MS] проверяют снова.
        val failed = prefs.getStringSet(KEY_FAILED_CURVES, emptySet()).orEmpty().toMutableSet()
        val recheck = now >= prefs.getLong(KEY_RECHECK_AT, 0L)
        repository.workoutsWithoutCurve(LINK_WINDOW_DAYS, now)
            .filter { recheck || it.activityId.toString() !in failed }
            .take(MAX_CURVE_DOWNLOADS)
            .forEach { ref ->
                val id = ref.activityId.toString()
                if (fetchCurve(api, ref)) failed -= id else failed += id
            }
        prefs.edit().putStringSet(KEY_FAILED_CURVES, failed).apply()
        if (recheck) prefs.edit().putLong(KEY_RECHECK_AT, now + FAILED_RETRY_MS).apply()
        return links.size
    }

    /** Скачивает файл тренировки и сохраняет кривую пульса. false — файла нет или он не разбирается; сбой сети бросает исключение. */
    private suspend fun fetchCurve(api: GarminApi, ref: GarminCurveRef): Boolean {
        val file = try {
            api.activityFile(ref.activityId)
        } catch (e: GarminHttpException) {
            null // сервер отказал именно этому файлу — он попадёт в неудавшиеся и повторится позже
        }
        val series = file?.let(FitDecoder::decode)?.let { resampleHeartRate(it.heartRate) } ?: return false
        repository.saveHrCurve(ref.workoutId, series)
        return true
    }

    /**
     * Показатели за сутки — окнами по [DAYS_CHUNK] дней. История читается с [HISTORY_DAYS] назад,
     * курсор движется от старых дней к новым. За синхронизацию — не больше [MAX_WINDOWS] окон
     * с данными, чтобы не посылать сотню запросов одним разом; пустые окна (часов тогда ещё не
     * было) считаются отдельно, до [MAX_EMPTY_WINDOWS], и история до покупки часов проходится
     * за несколько синхронизаций, а не за тринадцать. Последние [RECENT_DAYS] перечитываются
     * каждый раз: итоги дня и сон приходят с опозданием, и иначе они оставались бы утренними.
     */
    private suspend fun syncDays(api: GarminApi, today: LocalDate, now: Long, report: SyncReport) {
        val cursor = prefs.getString(KEY_HISTORY_UNTIL, null)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        var withData = 0
        var empty = 0
        for ((from, to) in historyWindows(cursor, today, MAX_WINDOWS + MAX_EMPTY_WINDOWS)) {
            if (syncWindow(api, from, to, now, report)) withData++ else empty++
            prefs.edit().putString(KEY_HISTORY_UNTIL, to.plusDays(1).toString()).apply()
            if (withData >= MAX_WINDOWS || empty >= MAX_EMPTY_WINDOWS) break
        }
        // Курсор прежней версии (читала только вперёд от последнего дня) больше не нужен.
        prefs.edit().remove(KEY_DAYS_UNTIL_LEGACY).apply()
        syncWindow(api, today.minusDays(RECENT_DAYS), today, now, report)
    }

    /**
     * Одно окно дат: сводки, сон, HRV и вес складываются в сутки, Body Battery и активности — в свои таблицы.
     * Возвращает false, только если все адреса ответили пустым: окно можно не считать за работу.
     */
    private suspend fun syncWindow(api: GarminApi, from: LocalDate, to: LocalDate, now: Long, report: SyncReport): Boolean {
        val parts = ArrayList<HealthDayEntity>()
        val failuresBefore = report.failures
        report.optional(R.string.garmin_part_days) { api.daily(from, to) }?.let { days ->
            parts += days
            report.days += days.count { it.hasData }
        }
        report.optional(R.string.garmin_part_sleep) { api.sleep(from, to) }?.let { nights ->
            parts += nights
            report.nights += nights.size
        }
        report.optional(R.string.garmin_part_hrv) { api.hrv(from, to) }?.let { parts += it }
        report.optional(R.string.garmin_part_weight) { api.weight(from, to) }?.let { parts += it }
        repository.mergeHealthDays(parts, now)

        var received = parts.isNotEmpty()
        report.optional(R.string.garmin_part_battery) { api.bodyBattery(from, to) }?.let { curves ->
            repository.saveDayCurves(curves.mapNotNull { it.toDayCurve(now) }, now)
            report.curves += curves.size
            received = received || curves.isNotEmpty()
        }
        report.optional(R.string.garmin_part_activities) { api.activities(from, to) }?.let { activities ->
            repository.saveWatchActivities(activities.map { it.toEntity() })
            report.activities += activities.size
            received = received || activities.isNotEmpty()
        }
        // Сбой адреса — не пустое окно: его нельзя пропускать, будто данных не было.
        return received || report.failures > failuresBefore
    }

    /**
     * Пульс за сутки и подробная сводка дня — по запросу на день, поэтому с лимитом за
     * синхронизацию ([curveDates]). День без пульса запоминается пустой кривой, чтобы не спрашивать его снова.
     */
    private suspend fun syncDayCurves(api: GarminApi, today: LocalDate, now: Long, report: SyncReport) {
        val startOfToday = today.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val stored = repository.dayCurves(CURVE_DAY_HR).associateBy { it.date }
        for (date in curveDates(today, stored, startOfToday)) {
            report.optional(R.string.garmin_part_heart) { api.dayHeartRate(date) }?.let { samples ->
                val series = resampleHeartRate(samples, stepMs = DAY_HR_STEP_MS, maxGapMs = DAY_HR_GAP_MS)
                    ?: HrSeries(date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(), DAY_HR_STEP_MS, ByteArray(0))
                repository.saveDayCurves(listOf(series.toDayCurve(date, CURVE_DAY_HR)), now)
                report.curves++
            }
            report.optional(R.string.garmin_part_detail) { api.dayDetail(date) }?.let { repository.mergeHealthDays(listOf(it), now) }
        }
    }

    /**
     * Часть синхронизации, сбой которой не должен мешать остальным: ответ одного адреса
     * превращается в предупреждение в настройках. Нет сети, ключ отклонён или сервер просит
     * не спешить — падает вся синхронизация, как и раньше.
     */
    private suspend fun <T> SyncReport.optional(@StringRes part: Int, block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        when (e) {
            is IOException, is GarminAuthException, is GarminRateLimitException -> throw e
            else -> {
                failures++
                warn(context.getString(R.string.garmin_warning, context.getString(part), e.message?.take(160) ?: e.javaClass.simpleName))
                null
            }
        }
    }

    private fun fail(kind: GarminError, message: String?, connected: Boolean = _state.value.connected): Boolean {
        prefs.edit().putString(KEY_ERROR, message).putString(KEY_ERROR_KIND, kind.name).putBoolean(KEY_HAS_KEY, connected).apply()
        _state.value = _state.value.copy(lastError = message, errorKind = kind, connected = connected)
        return false
    }

    /** Счётчики и предупреждения одной синхронизации. */
    private class SyncReport {
        var days = 0
        var nights = 0
        var activities = 0
        var curves = 0
        private val warned = ArrayList<String>()
        val warnings: List<String> get() = warned

        /** Сбоев адресов за синхронизацию — по одному на вызов, без объединения одинаковых. */
        var failures = 0

        /** Один адрес спрашивается несколькими окнами — предупреждение о нём одно. */
        fun warn(text: String) {
            if (text !in warned) warned += text
        }
    }

    private companion object {
        /** Активность появляется в Garmin Connect не сразу; старше этого тренировки не привязываются. */
        const val LINK_WINDOW_DAYS = 90

        /** Файлов тренировок за одну синхронизацию: остальное — в следующий раз, чтобы не сидеть в сети подолгу. */
        const val MAX_CURVE_DOWNLOADS = 20

        /** Через сколько снова пробовать файлы, которые скачать не удалось. */
        const val FAILED_RETRY_MS = 6 * 60 * 60 * 1000L

        const val KEY_HAS_KEY = "has_key"
        const val KEY_LAST = "last_sync_at"
        const val KEY_ATTEMPT = "last_attempt_at"
        const val KEY_ERROR = "last_error"
        const val KEY_ERROR_KIND = "last_error_kind"
        const val KEY_LINKED = "linked_workouts"
        const val KEY_HISTORY_UNTIL = "history_until"
        const val KEY_FAILED_CURVES = "failed_curves"
        const val KEY_RECHECK_AT = "recheck_at"
        const val KEY_COUNT_DAYS = "count_days"
        const val KEY_COUNT_NIGHTS = "count_nights"
        const val KEY_COUNT_ACTIVITIES = "count_activities"
        const val KEY_COUNT_CURVES = "count_curves"
        const val KEY_WARNINGS = "warnings"

        /** Курсор синхронизации до 1.52: последний прочитанный день. */
        const val KEY_DAYS_UNTIL_LEGACY = "days_until"
    }
}

/** Автосинхронизация при входе в приложение — не чаще раза в час. */
private const val SYNC_INTERVAL_MS = 60 * 60 * 1000L

/** После неудачной попытки (в том числе по просьбе сервера) — пауза. */
private const val RETRY_PAUSE_MS = 15 * 60 * 1000L

/** На сколько дней назад читается история показателей — предел суточных сводок. */
const val HISTORY_DAYS = 365L

/** Сон, Body Battery и HRV отдаются диапазонами не длиннее 28–31 дня. */
const val DAYS_CHUNK = 28L

/** Окон истории с данными за одну синхронизацию. */
const val MAX_WINDOWS = 2

/** Пустых окон истории за одну синхронизацию: время до покупки часов проходится быстро, но не одним залпом. */
const val MAX_EMPTY_WINDOWS = 4

/** Последние дни перечитываются на каждой синхронизации: итоги приходят с опозданием. */
const val RECENT_DAYS = 3L

/** Пульс за сутки хранится по минутам; разрыв больше пяти минут — пульс неизвестен. */
const val DAY_HR_STEP_MS = 60_000
const val DAY_HR_GAP_MS = 5 * 60_000L

/** Насколько дней назад получать пульс за сутки и сколько дней просить за одну синхронизацию. */
const val CURVE_HISTORY_DAYS = 90
const val RECENT_CURVE_DAYS = 14
const val MAX_CURVE_DATES = 8

/** Body Battery: шаг кривой и допустимый разрыв между отсчётами. */
const val BATTERY_STEP_MS = 5 * 60_000
const val BATTERY_GAP_MS = 20 * 60_000L

/** Пора ли синхронизировать при входе: прошёл час с прошлой синхронизации и пауза с прошлой попытки. */
fun syncIsDue(lastSyncAt: Long, lastAttemptAt: Long, now: Long): Boolean =
    (now - lastSyncAt >= SYNC_INTERVAL_MS || now < lastSyncAt) && now - lastAttemptAt >= RETRY_PAUSE_MS

/**
 * Окна истории для этой синхронизации — от [cursor] (первого непрочитанного дня) до дня перед
 * последними [RECENT_DAYS] днями, которые перечитываются всегда. Без курсора история
 * начинается с [HISTORY_DAYS] назад.
 */
fun historyWindows(cursor: LocalDate?, today: LocalDate, maxWindows: Int = MAX_WINDOWS): List<Pair<LocalDate, LocalDate>> {
    var from = cursor ?: today.minusDays(HISTORY_DAYS)
    val until = today.minusDays(RECENT_DAYS + 1)
    val out = ArrayList<Pair<LocalDate, LocalDate>>()
    while (from <= until && out.size < maxWindows) {
        val to = minOf(from.plusDays(DAYS_CHUNK - 1), until)
        out += from to to
        from = to.plusDays(1)
    }
    return out
}

/**
 * Дни, для которых в эту синхронизацию нужно получить пульс за сутки, — новые раньше старых.
 * Сегодня читается всегда; последние [RECENT_CURVE_DAYS] — пока кривая не получена уже сегодня
 * ([startOfToday]); более старые, до [CURVE_HISTORY_DAYS] назад, — пока кривой нет.
 * Всего не больше [MAX_CURVE_DATES] дней.
 */
fun curveDates(
    today: LocalDate,
    stored: Map<String, DayCurveEntity>,
    startOfToday: Long,
): List<LocalDate> = (0 until CURVE_HISTORY_DAYS).map { today.minusDays(it.toLong()) }.filter { date ->
    val saved = stored[date.toString()]
    date == today || saved == null || (date > today.minusDays(RECENT_CURVE_DAYS.toLong()) && saved.updatedAt < startOfToday)
}.take(MAX_CURVE_DATES)

/** Кривая Body Battery на сетке в пять минут; уровень хранится на единицу больше — ноль занят «нет отсчёта». */
private fun GarminBatteryCurve.toDayCurve(now: Long): DayCurveEntity? {
    val series = resampleHeartRate(
        samples.map { (time, level) -> time to level + 1 },
        stepMs = BATTERY_STEP_MS,
        maxGapMs = BATTERY_GAP_MS,
    ) ?: return null
    return series.toDayCurve(date, CURVE_DAY_BATTERY).copy(updatedAt = now)
}

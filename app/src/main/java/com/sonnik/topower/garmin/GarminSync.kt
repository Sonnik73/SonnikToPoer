package com.sonnik.topower.garmin

import android.content.Context
import com.sonnik.topower.Flavor
import com.sonnik.topower.R
import com.sonnik.topower.data.AppSettings
import com.sonnik.topower.data.GarminCurveRef
import com.sonnik.topower.data.HealthDayEntity
import com.sonnik.topower.data.Repository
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

/** Состояние синхронизации с Garmin для экрана настроек. */
data class GarminState(
    val connected: Boolean = false,
    val lastSyncAt: Long = 0L,
    val lastError: String? = null,
    val errorKind: GarminError? = null,
    val running: Boolean = false,
    /** Сколько тренировок привязано к активностям за последнюю синхронизацию. */
    val linkedWorkouts: Int = 0,
)

/**
 * Синхронизация с Garmin Connect через Personal API: тренировки приложения связываются с
 * активностями на часах и получают их пульс и калории, а сон и дневные показатели
 * складываются по дням. [secrets] хранит ключ и токен, [apiFactory] даёт доступ к серверу,
 * [schedule] и [cancel] управляют фоновой работой — в тестах всё это подменяется. Ключ вводит
 * пользователь, поэтому всё молчит, пока он не введён.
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
        )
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
        try {
            val api = apiFactory(secrets)
            val today = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate()
            val linked = linkWorkouts(api, today, now)
            syncDays(api, today, now)
            // Максимум пульса берётся из зон Garmin, пока пользователь не задал свой.
            if (settings.maxHeartRate.value == null) api.hrZones()?.let { settings.setMaxHeartRate(it.maxHr) }
            prefs.edit().putLong(KEY_LAST, now).putInt(KEY_LINKED, linked).remove(KEY_ERROR).remove(KEY_ERROR_KIND).apply()
            _state.value = _state.value.copy(lastSyncAt = now, lastError = null, errorKind = null, linkedWorkouts = linked)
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
    private suspend fun linkWorkouts(api: GarminApi, today: LocalDate, now: Long): Int {
        val candidates = repository.workoutsToLink(LINK_WINDOW_DAYS, now)
        val links = if (candidates.isEmpty()) {
            emptyList()
        } else {
            val from = Instant.ofEpochMilli(candidates.minOf { it.start }).atZone(ZoneId.systemDefault()).toLocalDate().minusDays(1)
            matchWorkoutsToActivities(candidates, api.activities(from, today)).onEach { (workout, activity) ->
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
        val series = api.activityFile(ref.activityId)?.let(FitDecoder::decode)?.let { resampleHeartRate(it.heartRate) } ?: return false
        repository.saveHrCurve(ref.workoutId, series)
        return true
    }

    /**
     * Сон и дневные показатели: от дня после последней синхронизации окнами по [DAYS_CHUNK] дней.
     * Сегодня читается каждый раз — день ещё накапливается.
     */
    private suspend fun syncDays(api: GarminApi, today: LocalDate, now: Long) {
        val from = prefs.getString(KEY_DAYS_UNTIL, null)?.let(LocalDate::parse)?.plusDays(1)
            ?: today.minusDays(INITIAL_DAYS)
        var start = from
        while (!start.isAfter(today)) {
            val end = minOf(start.plusDays(DAYS_CHUNK - 1L), today)
            val days = api.daily(start, end).associateBy { it.date }
            val sleep = api.sleep(start, end).associateBy { it.date }
            val hrv = api.hrv(start, end).associateBy { it.date }
            val saved = repository.healthDays(start, end).associateBy { it.date }
            val merged = (days.keys + sleep.keys + hrv.keys).sorted().mapNotNull { date ->
                mergeDay(date, days[date], sleep[date], hrv[date])?.fillFrom(saved[date.toString()])
            }
            if (merged.isNotEmpty()) repository.saveHealthDays(merged, now)
            start = end.plusDays(1)
        }
        prefs.edit().putString(KEY_DAYS_UNTIL, today.minusDays(1).toString()).apply()
    }

    /** [connected] = false — ключа в хранилище больше нет, остаётся ввести его заново. */
    private fun fail(kind: GarminError, message: String?, connected: Boolean = _state.value.connected): Boolean {
        prefs.edit().putString(KEY_ERROR, message).putString(KEY_ERROR_KIND, kind.name).putBoolean(KEY_HAS_KEY, connected).apply()
        _state.value = _state.value.copy(lastError = message, errorKind = kind, connected = connected)
        return false
    }

    private companion object {
        /** Активность появляется в Garmin Connect не сразу; старше этого тренировки не привязываются. */
        const val LINK_WINDOW_DAYS = 90

        /** Дневные показатели за сколько дней читать при первой синхронизации. */
        const val INITIAL_DAYS = 30L

        /** Сон и стресс отдаются диапазонами не длиннее 28–31 дня. */
        const val DAYS_CHUNK = 28L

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
        const val KEY_DAYS_UNTIL = "days_until"
        const val KEY_FAILED_CURVES = "failed_curves"
        const val KEY_RECHECK_AT = "recheck_at"
    }
}

/** Автосинхронизация при входе в приложение — не чаще раза в час. */
private const val SYNC_INTERVAL_MS = 60 * 60 * 1000L

/** После неудачной попытки (в том числе по просьбе сервера) — пауза. */
private const val RETRY_PAUSE_MS = 15 * 60 * 1000L

/** Пора ли синхронизировать при входе: прошёл час с прошлой синхронизации и пауза с прошлой попытки. */
fun syncIsDue(lastSyncAt: Long, lastAttemptAt: Long, now: Long): Boolean =
    (now - lastSyncAt >= SYNC_INTERVAL_MS || now < lastSyncAt) && now - lastAttemptAt >= RETRY_PAUSE_MS

/** Сутки из трёх ответов; null — данных за день нет совсем. */
private fun mergeDay(date: LocalDate, day: GarminDay?, sleep: GarminSleep?, hrv: GarminHrv?): HealthDayEntity? {
    if (day == null && sleep == null && hrv == null) return null
    return HealthDayEntity(
        date = date.toString(),
        sleepStartAt = sleep?.start,
        sleepEndAt = sleep?.end,
        sleepSec = sleep?.sleepSec,
        deepSec = sleep?.deepSec,
        lightSec = sleep?.lightSec,
        remSec = sleep?.remSec,
        awakeSec = sleep?.awakeSec,
        napSec = sleep?.napSec,
        sleepScore = sleep?.score,
        restingHr = day?.restingHr,
        avgStress = day?.avgStress,
        bodyBatteryMax = day?.bodyBatteryMax,
        bodyBatteryEnd = day?.bodyBatteryEnd,
        hrv = hrv?.lastNight,
        hrvStatus = hrv?.status,
        steps = day?.steps,
        activeKcal = day?.activeKcal,
    )
}

/** Чего в новом ответе не оказалось, берётся из сохранённого: показатели приходят с опозданием. */
private fun HealthDayEntity.fillFrom(saved: HealthDayEntity?): HealthDayEntity = if (saved == null) this else copy(
    sleepStartAt = sleepStartAt ?: saved.sleepStartAt,
    sleepEndAt = sleepEndAt ?: saved.sleepEndAt,
    sleepSec = sleepSec ?: saved.sleepSec,
    deepSec = deepSec ?: saved.deepSec,
    lightSec = lightSec ?: saved.lightSec,
    remSec = remSec ?: saved.remSec,
    awakeSec = awakeSec ?: saved.awakeSec,
    napSec = napSec ?: saved.napSec,
    sleepScore = sleepScore ?: saved.sleepScore,
    restingHr = restingHr ?: saved.restingHr,
    avgStress = avgStress ?: saved.avgStress,
    bodyBatteryMax = bodyBatteryMax ?: saved.bodyBatteryMax,
    bodyBatteryEnd = bodyBatteryEnd ?: saved.bodyBatteryEnd,
    hrv = hrv ?: saved.hrv,
    hrvStatus = hrvStatus ?: saved.hrvStatus,
    steps = steps ?: saved.steps,
    activeKcal = activeKcal ?: saved.activeKcal,
)

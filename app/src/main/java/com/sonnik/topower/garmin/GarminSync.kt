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
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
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
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Что помешало синхронизации — от этого зависит, повторять ли и что показать в настройках.
 * [BUDGET] — не ошибка: приложение само не посылает запросы сверх дневного предела.
 */
enum class GarminError { KEY, RATE_LIMIT, BUDGET, NETWORK, OTHER }

/** Сколько чего получено за последнюю синхронизацию — видно в настройках. */
data class GarminCounts(
    val days: Int = 0,
    val nights: Int = 0,
    val activities: Int = 0,
    val curves: Int = 0,
    /** Запросов к Garmin ушло на эту синхронизацию. */
    val requests: Int = 0,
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
    /** Чем Garmin ответил на «слишком много запросов» — для диагностики. */
    val errorDetail: String? = null,
    /** Запросов к Garmin с начала дня и предел, который приложение само установило на день для автомата. */
    val requestsToday: Int = 0,
    val requestLimit: Int = REQUESTS_PER_DAY,
)

/**
 * Синхронизация с Garmin Connect через Personal API: тренировки приложения связываются с
 * активностями на часах и получают их пульс и калории, а всё остальное, что записали часы, —
 * показатели за сутки, кривые за день и любые активности — складывается в базу, есть
 * тренировки в приложении или нет. [secrets] хранит ключ и токен, [apiFactory] даёт доступ
 * к серверу, [schedule] и [cancel] управляют фоновой работой — в тестах всё это подменяется.
 * Ключ вводит пользователь, поэтому всё молчит, пока он не введён.
 *
 * Garmin не публикует лимиты, а за превышение блокирует. Поэтому запросы расходуются бережно:
 * у автоматической синхронизации есть дневной предел ([REQUESTS_PER_DAY]), она делится на лёгкую
 * и полную ([FULL_EVERY_MS]), а на ответ «слишком много запросов» приложение перестаёт ходить
 * в сеть надолго ([RATE_LIMIT_FIRST_MS]) и предел уменьшает. По кнопке можно выйти за дневной
 * предел, но срок ожидания, заданный Garmin, действует и для ручных попыток.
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
                requests = prefs.getInt(KEY_COUNT_REQUESTS, 0),
            ),
            warnings = prefs.getString(KEY_WARNINGS, null)?.split('\n')?.filter { it.isNotBlank() }.orEmpty(),
            errorDetail = prefs.getString(KEY_ERROR_DETAIL, null),
            requestsToday = spentToday(LocalDate.now()),
            requestLimit = prefs.getInt(KEY_REQ_CAP, REQUESTS_PER_DAY),
        ),
    )
    val state: StateFlow<GarminState> = _state.asStateFlow()

    /** Запоминает ключ и сразу проверяет его первой синхронизацией. false — ключ не годится или сеть недоступна (причина в [state]). */
    suspend fun connect(key: String, now: Long = System.currentTimeMillis()): Boolean = lock.withLock {
        val trimmed = key.trim()
        if (trimmed.isEmpty()) return false
        withContext(Dispatchers.IO) { GarminAuth.saveKey(secrets, trimmed) }
        prefs.edit().putBoolean(KEY_HAS_KEY, true).apply()
        _state.value = _state.value.copy(connected = true)
        val ok = syncLocked(now, full = null, manual = false)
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
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            lock.withLock { disconnectLocked() }
        }
    }

    private suspend fun disconnectLocked() {
        prefs.edit().putBoolean(KEY_HAS_KEY, false).remove(KEY_ERROR).remove(KEY_ERROR_KIND).remove(KEY_ERROR_DETAIL).apply()
        _state.value = _state.value.copy(connected = false, lastError = null, errorKind = null, errorDetail = null)
        cancel(context)
        withContext(Dispatchers.IO + NonCancellable) { GarminAuth.clear(secrets) }
    }

    /** Дожидаемся текущей синхронизации, чтобы её запоздалый ответ не вернул данные после удаления. */
    suspend fun eraseWatchData(includeSummaries: Boolean) = lock.withLock {
        withContext(NonCancellable) {
            disconnectLocked()
            repository.eraseWatchData(includeSummaries)
            if (includeSummaries) settings.setMaxHeartRate(null)
            // Сохраняем лимиты и срок ожидания Garmin даже при повторном подключении.
            val metadata = listOf(
                KEY_LAST, KEY_ATTEMPT, KEY_LAST_FULL, KEY_LINKED, KEY_HISTORY_UNTIL, KEY_DAYS_UNTIL_LEGACY,
                KEY_FAILED_CURVES, KEY_RECHECK_AT, KEY_COUNT_DAYS, KEY_COUNT_NIGHTS, KEY_COUNT_ACTIVITIES,
                KEY_COUNT_CURVES, KEY_COUNT_REQUESTS, KEY_WARNINGS,
            )
            prefs.edit().apply { metadata.forEach { remove(it) } }.apply()
            _state.value = GarminState(requestsToday = state.value.requestsToday, requestLimit = state.value.requestLimit)
        }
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

    /**
     * Одна синхронизация. [full] = null — полная, если с прошлой полной прошло [FULL_EVERY_MS]
     * (иначе лёгкая: шаги, активности, Body Battery и пульс за сегодня); true и false задают
     * вид явно. false — не получилось; причина в [state]. Если Garmin просил не спешить или
     * дневной предел запросов исчерпан, в сеть не ходим вовсе.
     *
     * [manual] — по кнопке в настройках: такая синхронизация идёт в сеть и поверх дневного
     * предела, и во время паузы. Единственное, чего она ждёт, — минуту после отказа Garmin
     * ([MANUAL_RETRY_MS]) и срок, который Garmin назвал сам.
     */
    suspend fun syncNow(now: Long = System.currentTimeMillis(), full: Boolean? = null, manual: Boolean = false): Boolean = lock.withLock {
        syncLocked(now, full, manual)
    }

    private suspend fun syncLocked(now: Long, full: Boolean?, manual: Boolean): Boolean {
        if (!_state.value.connected) return false
        val today = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate()
        // Сначала пауза: у кого она перешла из прошлой версии, тот и предел запросов получает уменьшенный.
        val pausedUntil = ratePauseUntil(now)
        val allowedAt = if (manual) manualAllowedAt(now, pausedUntil) else pausedUntil
        if (now < allowedAt) {
            _state.value = _state.value.copy(
                lastError = context.getString(
                    if (manual) R.string.garmin_manual_wait else R.string.garmin_error_rate_limit,
                    formatTime(allowedAt),
                ),
                errorKind = GarminError.RATE_LIMIT,
                errorDetail = prefs.getString(KEY_ERROR_DETAIL, null),
                requestLimit = prefs.getInt(KEY_REQ_CAP, REQUESTS_PER_DAY),
            )
            return false
        }
        // Заблокированные попытки на следующий день не должны поднимать предел раз за разом.
        val cap = requestLimit(today, now)
        val spent = spentToday(today)
        _state.value = _state.value.copy(running = true)
        prefs.edit().putLong(KEY_ATTEMPT, now).apply()
        val report = SyncReport()
        var client: GarminApi? = null
        return try {
            val api = apiFactory(secrets).also { client = it }
            // Чего ещё можно попросить сегодня: шаги синхронизации расходуют запросы по важности
            // и сверяются не с планом, а с реально ушедшими. Ручная не считается с дневным пределом:
            // на лёгкую часть запросы находятся всегда, на остальное — запас сверх предела ([MANUAL_ALLOWANCE]).
            fun left() = if (manual) maxOf(cap + MANUAL_ALLOWANCE - spent - api.requestCount, LIGHT_SYNC_REQUESTS) else cap - spent - api.requestCount
            val sinceFull = now - prefs.getLong(KEY_LAST_FULL, 0L)
            val fullSync = (full ?: (sinceFull >= FULL_EVERY_MS)) && left() >= FULL_SYNC_REQUESTS
            if (left() < LIGHT_SYNC_REQUESTS) throw BudgetSpent()
            val linked = linkWorkouts(api, today, now, report, ::left)
            syncRecent(api, today, now, report, fullSync)
            syncDayCurves(api, today, now, report, ::left, fullSync)
            // Фитнес-возраст — «на сегодня»; у каких часов он есть, те отдадут его этим адресом.
            if (fullSync && left() >= 1) {
                report.optional(R.string.garmin_part_age) { api.fitnessAge(today) }?.let { repository.mergeHealthDays(listOf(it), now) }
            }
            // Максимум пульса берётся из зон Garmin, пока пользователь не задал свой.
            if (settings.maxHeartRate.value == null && left() >= 1) {
                report.optional(R.string.garmin_part_zones) { api.hrZones() }?.let { settings.setMaxHeartRate(it.maxHr) }
            }
            downloadCurves(api, now, report, ::left)
            if (fullSync) syncHistory(api, today, now, report, ::left)
            if (fullSync) prefs.edit().putLong(KEY_LAST_FULL, now).apply()
            prefs.edit().putLong(KEY_LAST, now).putInt(KEY_LINKED, linked)
                .putInt(KEY_COUNT_DAYS, report.days).putInt(KEY_COUNT_NIGHTS, report.nights)
                .putInt(KEY_COUNT_ACTIVITIES, report.activities).putInt(KEY_COUNT_CURVES, report.curves)
                .putInt(KEY_COUNT_REQUESTS, api.requestCount)
                .putString(KEY_WARNINGS, report.warnings.joinToString("\n"))
                .putLong(KEY_RATE_UNTIL, 0L).putLong(KEY_RATE_ADVISORY, 0L).putInt(KEY_RATE_STRIKES, 0).remove(KEY_ERROR_DETAIL)
                .remove(KEY_ERROR).remove(KEY_ERROR_KIND).apply()
            _state.value = _state.value.copy(
                lastSyncAt = now,
                lastError = null,
                errorKind = null,
                errorDetail = null,
                linkedWorkouts = linked,
                counts = GarminCounts(report.days, report.nights, report.activities, report.curves, api.requestCount),
                warnings = report.warnings,
                requestsToday = spent + api.requestCount,
                requestLimit = cap,
            )
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: BudgetSpent) {
            fail(GarminError.BUDGET, context.getString(R.string.garmin_error_budget))
        } catch (e: GarminAuthException) {
            // Ключа нет в хранилище — так бывает после переноса приложения на другой телефон:
            // ключ Keystore не переносится, и пометка «подключено» остаётся без ключа.
            val hasKey = withContext(Dispatchers.IO) { GarminAuth.hasKey(secrets) }
            fail(GarminError.KEY, context.getString(R.string.garmin_error_key), connected = hasKey)
        } catch (e: GarminRateLimitException) {
            // Первое «слишком много запросов» — час паузы, каждое следующее — вдвое дольше, до суток;
            // срок, названный Garmin, обязателен. И предел на день уменьшаем: раз Garmin отказал,
            // своих запросов для него было много.
            val strikes = prefs.getInt(KEY_RATE_STRIKES, 0)
            // Ограничиваем только собственную паузу. Сервер может потребовать больше суток.
            val backoff = (RATE_LIMIT_FIRST_MS shl strikes.coerceIn(0, 5)).coerceAtMost(RATE_LIMIT_MAX_MS)
            val advisedUntil = e.retryInSeconds?.takeIf { it > 0 }?.let { seconds ->
                val maxSeconds = (Long.MAX_VALUE - now - RATE_MARGIN_MS) / 1000
                now + seconds.coerceAtMost(maxSeconds) * 1000 + RATE_MARGIN_MS
            } ?: 0L
            val pauseUntil = maxOf(now + backoff, advisedUntil)
            prefs.edit().putLong(KEY_RATE_UNTIL, pauseUntil).putLong(KEY_RATE_LAST, now).putInt(KEY_RATE_STRIKES, strikes + 1)
                // Названный Garmin срок запоминается отдельно: его ждёт и ручная синхронизация.
                .putLong(KEY_RATE_ADVISORY, advisedUntil)
                .putInt(KEY_REQ_CAP, maxOf(REQUESTS_MIN_DAY, cap / 2)).apply()
            fail(
                GarminError.RATE_LIMIT,
                context.getString(R.string.garmin_error_rate_limit, formatTime(pauseUntil)),
                detail = e.detail?.take(200),
            )
        } catch (e: IOException) {
            fail(GarminError.NETWORK, context.getString(R.string.garmin_error_io, e.message?.take(160).orEmpty()))
        } catch (e: Exception) {
            fail(GarminError.OTHER, e.message ?: e.javaClass.simpleName)
        } finally {
            // Ушедшие запросы считаются израсходованными, даже если синхронизация не удалась.
            client?.let {
                prefs.edit().putString(KEY_REQ_DAY, today.toString()).putInt(KEY_DAY_REQUESTS, spent + it.requestCount).apply()
                _state.value = _state.value.copy(
                    running = false,
                    requestsToday = spent + it.requestCount,
                    requestLimit = prefs.getInt(KEY_REQ_CAP, REQUESTS_PER_DAY),
                )
            } ?: run { _state.value = _state.value.copy(running = false) }
        }
    }

    /** До какого момента автоматическая синхронизация не ходит в сеть (ms); 0 — можно. */
    private fun ratePauseUntil(now: Long): Long {
        // В 1.53 после отказа ждали четверть часа: кто с отказом уже столкнулся, после обновления
        // ждёт ещё час, а предел запросов у него вдвое меньше.
        if (prefs.getLong(KEY_RATE_UNTIL, 0L) == 0L && prefs.getString(KEY_ERROR_KIND, null) == GarminError.RATE_LIMIT.name) {
            prefs.edit().putLong(KEY_RATE_UNTIL, prefs.getLong(KEY_ATTEMPT, 0L) + RATE_LIMIT_FIRST_MS)
                .putInt(KEY_RATE_STRIKES, 1).putInt(KEY_REQ_CAP, REQUESTS_PER_DAY / 2).apply()
        }
        // В 1.56 общий таймер мог быть короче уже сохранённого срока от Garmin.
        return maxOf(prefs.getLong(KEY_RATE_UNTIL, 0L), prefs.getLong(KEY_RATE_ADVISORY, 0L))
    }

    /**
     * Когда ручная синхронизация может снова пойти в сеть. Пауза ([ratePauseUntil]) — для автомата:
     * по кнопке идём и в ней, но не сразу после отказа — минута, и вдвое дольше после каждого
     * следующего, — и не раньше срока, который Garmin назвал сам. 0 — идти можно.
     */
    private fun manualAllowedAt(now: Long, pausedUntil: Long): Long {
        if (now >= pausedUntil) return 0L
        val strikes = prefs.getInt(KEY_RATE_STRIKES, 1).coerceIn(1, 5)
        val spacing = prefs.getLong(KEY_RATE_LAST, 0L) + (MANUAL_RETRY_MS shl (strikes - 1))
        return maxOf(prefs.getLong(KEY_RATE_ADVISORY, 0L), spacing)
    }

    /** Запросов к Garmin с начала [today]; в новый день счётчик начинается заново. */
    private fun spentToday(today: LocalDate): Int =
        if (prefs.getString(KEY_REQ_DAY, null) == today.toString()) prefs.getInt(KEY_DAY_REQUESTS, 0) else 0

    /**
     * Предел запросов на день. День, когда запросы ещё не считались, начинается с текущего предела,
     * а каждый следующий — прибавляет [REQUESTS_STEP_DAY], если сутки обошлось без отказов.
     */
    private fun requestLimit(today: LocalDate, now: Long): Int {
        val cap = prefs.getInt(KEY_REQ_CAP, REQUESTS_PER_DAY)
        val countedDay = prefs.getString(KEY_REQ_DAY, null) ?: return cap
        if (countedDay == today.toString() || now - prefs.getLong(KEY_RATE_LAST, 0L) < DAY_MS) return cap
        return minOf(REQUESTS_PER_DAY, cap + REQUESTS_STEP_DAY).also { limit ->
            prefs.edit().putInt(KEY_REQ_CAP, limit).apply()
        }
    }

    /** Ищет активность Garmin для завершённых тренировок приложения. Возвращает число новых привязок. */
    private suspend fun linkWorkouts(api: GarminApi, today: LocalDate, now: Long, report: SyncReport, left: () -> Int): Int {
        val candidates = repository.workoutsToLink(LINK_WINDOW_DAYS, now)
        if (candidates.isEmpty() || left() < 1) return 0
        val from = Instant.ofEpochMilli(candidates.minOf { it.start }).atZone(ZoneId.systemDefault()).toLocalDate().minusDays(1)
        val activities = report.optional(R.string.garmin_part_activities) { api.activities(from, today) }.orEmpty()
        val links = matchWorkoutsToActivities(candidates, activities)
        links.forEach { (workout, activity) -> repository.linkGarminActivity(workout.workoutId, activity, now) }
        return links.size
    }

    /**
     * Файлы тренировок, у которых ещё нет кривой пульса. Файл появляется в Garmin Connect с опозданием,
     * поэтому неудачные скачивания запоминаются и проверяются снова — раз в сутки и по несколько штук,
     * чтобы файлы, которых нет вовсе, не съедали запросы каждую синхронизацию.
     */
    private suspend fun downloadCurves(api: GarminApi, now: Long, report: SyncReport, left: () -> Int) {
        val failed = prefs.getStringSet(KEY_FAILED_CURVES, emptySet()).orEmpty().toMutableSet()
        val recheck = now >= prefs.getLong(KEY_RECHECK_AT, 0L)
        val withoutCurve = repository.workoutsWithoutCurve(LINK_WINDOW_DAYS, now)
        val queue = withoutCurve.filter { it.activityId.toString() !in failed }.take(MAX_CURVE_DOWNLOADS) +
            if (recheck) withoutCurve.filter { it.activityId.toString() in failed }.take(MAX_RECHECK_DOWNLOADS) else emptyList()
        for (ref in queue) {
            if (left() < 1) break
            val id = ref.activityId.toString()
            if (fetchCurve(api, ref)) failed -= id else failed += id
        }
        prefs.edit().putStringSet(KEY_FAILED_CURVES, failed).apply()
        if (recheck) prefs.edit().putLong(KEY_RECHECK_AT, now + FAILED_RETRY_MS).apply()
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
     * Последние [RECENT_DAYS] дней — в каждую синхронизацию: шаги, активности и Body Battery
     * меняются за день, а итоги прошедшего дня приходят с опозданием. Сон, HRV и вес меняются
     * раз в сутки — их читает только полная синхронизация ([full]).
     */
    private suspend fun syncRecent(api: GarminApi, today: LocalDate, now: Long, report: SyncReport, full: Boolean) {
        val from = today.minusDays(RECENT_DAYS)
        val parts = ArrayList<HealthDayEntity>()
        report.optional(R.string.garmin_part_days) { api.daily(from, today) }?.let { days ->
            parts += days
            report.days += days.count { it.hasData }
        }
        if (full) {
            report.optional(R.string.garmin_part_sleep) { api.sleep(from, today) }?.let { nights ->
                parts += nights
                report.nights += nights.size
            }
            report.optional(R.string.garmin_part_hrv) { api.hrv(from, today) }?.let { parts += it }
            report.optional(R.string.garmin_part_weight) { api.weight(from, today) }?.let { parts += it }
        }
        repository.mergeHealthDays(parts, now)

        report.optional(R.string.garmin_part_battery) { api.bodyBattery(from, today) }?.let { curves ->
            repository.saveDayCurves(curves.mapNotNull { it.toDayCurve(now) }, now)
            report.curves += curves.size
        }
        report.optional(R.string.garmin_part_activities) { api.activities(from, today) }?.let { activities ->
            repository.saveWatchActivities(activities.map { it.toEntity() })
            report.activities += activities.size
        }
    }

    /**
     * Пульс за сутки и подробная сводка дня — по запросу на день. Сегодня читается в каждую
     * синхронизацию, остальные дни — по [curveDates] и только в полной; день без пульса
     * запоминается пустой кривой, чтобы не спрашивать его снова. Подробная сводка (время
     * сидя и в движении) — только за последние дни: в старых она уже не меняется.
     */
    private suspend fun syncDayCurves(api: GarminApi, today: LocalDate, now: Long, report: SyncReport, left: () -> Int, full: Boolean) {
        val startOfToday = today.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val stored = repository.dayCurves(CURVE_DAY_HR).associateBy { it.date }
        val dates = curveDates(today, stored, startOfToday).let { if (full) it else it.takeWhile { date -> date == today } }
        for (date in dates) {
            if (left() < 1) break
            report.optional(R.string.garmin_part_heart) { api.dayHeartRate(date) }?.let { samples ->
                val series = resampleHeartRate(samples, stepMs = DAY_HR_STEP_MS, maxGapMs = DAY_HR_GAP_MS)
                    ?: HrSeries(date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(), DAY_HR_STEP_MS, ByteArray(0))
                repository.saveDayCurves(listOf(series.toDayCurve(date, CURVE_DAY_HR)), now)
                report.curves++
            }
            if (full && date >= today.minusDays(RECENT_DAYS) && left() >= 1) {
                report.optional(R.string.garmin_part_detail) { api.dayDetail(date) }?.let { repository.mergeHealthDays(listOf(it), now) }
            }
        }
    }

    /**
     * История показателей — окнами по [DAYS_CHUNK] дней с [HISTORY_DAYS] назад; курсор движется
     * от старых дней к новым. Она читается последней и только на оставшиеся запросы: за
     * синхронизацию — одно окно с данными ([MAX_WINDOWS]) или до [MAX_EMPTY_WINDOWS] пустых
     * окон (часов тогда ещё не было — у такого окна спрашиваются только сводка и активности).
     */
    private suspend fun syncHistory(api: GarminApi, today: LocalDate, now: Long, report: SyncReport, left: () -> Int) {
        if (left() < HISTORY_MIN_LEFT) return
        val cursor = prefs.getString(KEY_HISTORY_UNTIL, null)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        var withData = 0
        var empty = 0
        for ((from, to) in historyWindows(cursor, today, MAX_WINDOWS + MAX_EMPTY_WINDOWS)) {
            if (left() < 2) break
            // Окно, на которое не хватило запросов или где не прочиталась сводка, останется за курсором и повторится.
            val hadData = historyWindow(api, from, to, now, report, left) ?: break
            prefs.edit().putString(KEY_HISTORY_UNTIL, to.plusDays(1).toString()).apply()
            if (hadData) withData++ else empty++
            if (withData >= MAX_WINDOWS || empty >= MAX_EMPTY_WINDOWS) break
        }
        // Курсор прежней версии (читала только вперёд от последнего дня) больше не нужен.
        prefs.edit().remove(KEY_DAYS_UNTIL_LEGACY).apply()
    }

    /**
     * Одно окно истории. Сводка спрашивается первой: нет дней с показателями — значит, в этом
     * окне могут быть только активности, и остальные адреса не трогаются. Возвращает true,
     * если окно прочитано с данными, false — если пустое, null — если не дочитано (кончился
     * дневной предел запросов или сводка не удалась): тогда окно нельзя считать пройденным.
     */
    private suspend fun historyWindow(
        api: GarminApi,
        from: LocalDate,
        to: LocalDate,
        now: Long,
        report: SyncReport,
        left: () -> Int,
    ): Boolean? {
        val parts = ArrayList<HealthDayEntity>()
        val failuresBefore = report.failures
        val days = report.optional(R.string.garmin_part_days) { api.daily(from, to) }.orEmpty()
        if (report.failures > failuresBefore) return null
        parts += days
        report.days += days.count { it.hasData }
        if (days.isNotEmpty()) {
            // Показатели за эти дни есть — долистываем остальное, на это нужно ещё пять запросов;
            // пока их нет, прочитанное сохраняем, а окно повторится в следующий раз целиком.
            if (left() < 5) {
                repository.mergeHealthDays(parts, now)
                return null
            }
            report.optional(R.string.garmin_part_sleep) { api.sleep(from, to) }?.let { nights ->
                parts += nights
                report.nights += nights.size
            }
            report.optional(R.string.garmin_part_hrv) { api.hrv(from, to) }?.let { parts += it }
            report.optional(R.string.garmin_part_weight) { api.weight(from, to) }?.let { parts += it }
        }
        repository.mergeHealthDays(parts, now)

        var received = days.isNotEmpty()
        if (days.isNotEmpty()) {
            report.optional(R.string.garmin_part_battery) { api.bodyBattery(from, to) }?.let { curves ->
                repository.saveDayCurves(curves.mapNotNull { it.toDayCurve(now) }, now)
                report.curves += curves.size
                received = received || curves.isNotEmpty()
            }
        }
        report.optional(R.string.garmin_part_activities) { api.activities(from, to) }?.let { activities ->
            repository.saveWatchActivities(activities.map { it.toEntity() })
            report.activities += activities.size
            received = received || activities.isNotEmpty()
        }
        return received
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

    private fun fail(kind: GarminError, message: String?, connected: Boolean = _state.value.connected, detail: String? = null): Boolean {
        prefs.edit().putString(KEY_ERROR, message).putString(KEY_ERROR_KIND, kind.name).putBoolean(KEY_HAS_KEY, connected)
            .putString(KEY_ERROR_DETAIL, detail).apply()
        _state.value = _state.value.copy(lastError = message, errorKind = kind, connected = connected, errorDetail = detail)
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

    /** Дневной предел запросов исчерпан ещё до начала — в сеть не ходим. */
    private class BudgetSpent : Exception()

    private companion object {
        /** Активность появляется в Garmin Connect не сразу; старше этого тренировки не привязываются. */
        const val LINK_WINDOW_DAYS = 90

        /** Файлов тренировок за одну синхронизацию: остальное — в следующий раз. */
        const val MAX_CURVE_DOWNLOADS = 6

        /** Сколько неудачных файлов проверяется снова за раз. */
        const val MAX_RECHECK_DOWNLOADS = 3

        /** Через сколько снова пробовать файлы, которые скачать не удалось. */
        const val FAILED_RETRY_MS = 24 * 60 * 60 * 1000L

        const val KEY_HAS_KEY = "has_key"
        const val KEY_LAST = "last_sync_at"
        const val KEY_ATTEMPT = "last_attempt_at"
        const val KEY_ERROR = "last_error"
        const val KEY_ERROR_KIND = "last_error_kind"
        const val KEY_ERROR_DETAIL = "last_error_detail"
        const val KEY_LINKED = "linked_workouts"
        const val KEY_HISTORY_UNTIL = "history_until"
        const val KEY_FAILED_CURVES = "failed_curves"
        const val KEY_RECHECK_AT = "recheck_at"
        const val KEY_COUNT_DAYS = "count_days"
        const val KEY_COUNT_NIGHTS = "count_nights"
        const val KEY_COUNT_ACTIVITIES = "count_activities"
        const val KEY_COUNT_CURVES = "count_curves"
        const val KEY_COUNT_REQUESTS = "count_requests"
        const val KEY_WARNINGS = "warnings"
        const val KEY_LAST_FULL = "last_full_at"
        const val KEY_RATE_UNTIL = "rate_until"
        const val KEY_RATE_LAST = "rate_last_at"
        const val KEY_RATE_STRIKES = "rate_strikes"
        const val KEY_RATE_ADVISORY = "rate_advisory_until"
        const val KEY_REQ_DAY = "requests_day"
        const val KEY_DAY_REQUESTS = "requests_count"
        const val KEY_REQ_CAP = "requests_cap"

        /** Курсор синхронизации до 1.52: последний прочитанный день. */
        const val KEY_DAYS_UNTIL_LEGACY = "days_until"
    }
}

/** Автосинхронизация при входе в приложение — не чаще раза в час. */
private const val SYNC_INTERVAL_MS = 60 * 60 * 1000L

/** После неудачной попытки — пауза. Для «слишком много запросов» она своя и гораздо длиннее. */
private const val RETRY_PAUSE_MS = 15 * 60 * 1000L

/** На сколько дней назад читается история показателей — предел суточных сводок. */
const val HISTORY_DAYS = 365L

/** Сон, Body Battery и HRV отдаются диапазонами не длиннее 28–31 дня. */
const val DAYS_CHUNK = 28L

/** Окон истории с данными за одну синхронизацию. */
const val MAX_WINDOWS = 1

/** Пустых окон истории за одну синхронизацию: время до покупки часов проходится быстро, но не одним залпом. */
const val MAX_EMPTY_WINDOWS = 6

/** Последние дни перечитываются на каждой синхронизации: итоги приходят с опозданием. */
const val RECENT_DAYS = 3L

/** Пульс за сутки хранится по минутам; разрыв больше пяти минут — пульс неизвестен. */
const val DAY_HR_STEP_MS = 60_000
const val DAY_HR_GAP_MS = 5 * 60_000L

/** Насколько дней назад получать пульс за сутки; за одну полную синхронизацию — не больше [MAX_CURVE_DATES] дней. */
const val CURVE_HISTORY_DAYS = 90
const val RECENT_CURVE_DAYS = 14
const val MAX_CURVE_DATES = 4

/** Body Battery: шаг кривой и допустимый разрыв между отсчётами. */
const val BATTERY_STEP_MS = 5 * 60_000
const val BATTERY_GAP_MS = 20 * 60_000L

/**
 * Полная синхронизация — раз в [FULL_EVERY_MS]: история, сон, HRV, вес, кривые за день, фитнес-возраст.
 * Остальные — лёгкие: привязка тренировок, шаги, активности, Body Battery и пульс за сегодня
 * ([LIGHT_SYNC_REQUESTS] запросов). На полную нужно не меньше [FULL_SYNC_REQUESTS] из дневного предела.
 */
const val FULL_EVERY_MS = 6 * 60 * 60 * 1000L
const val LIGHT_SYNC_REQUESTS = 5
const val FULL_SYNC_REQUESTS = 14

/** История читается, только когда после обязательных данных осталось столько запросов. */
const val HISTORY_MIN_LEFT = 8

/**
 * Мягкий предел запросов к Garmin за день — лимиты не опубликованы, а за превышение аккаунт
 * блокируют. После отказа предел уменьшается вдвое (но не меньше [REQUESTS_MIN_DAY]), а каждый
 * день без отказов возвращается к [REQUESTS_PER_DAY] шагами по [REQUESTS_STEP_DAY].
 */
const val REQUESTS_PER_DAY = 80
const val REQUESTS_MIN_DAY = 20
const val REQUESTS_STEP_DAY = 10

/**
 * Пауза после «слишком много запросов»: час, каждым следующим отказом вдвое дольше, до суток.
 * Если Garmin назвал срок сам ([GarminRateLimitException.retryInSeconds]), ждём не меньше его.
 */
const val RATE_LIMIT_FIRST_MS = 60 * 60 * 1000L
const val RATE_LIMIT_MAX_MS = 24 * 60 * 60 * 1000L
private const val RATE_MARGIN_MS = 60_000L
private const val DAY_MS = 86_400_000L

/**
 * Запас запросов сверх дневного предела — для синхронизации по кнопке. Пока он не израсходован,
 * ручная синхронизация полная; лёгкая часть (шаги, активности, Body Battery и пульс за сегодня)
 * идёт по кнопке всегда.
 */
const val MANUAL_ALLOWANCE = 60

/**
 * Ручная синхронизация не ждёт паузу целиком, но и не стучит в Garmin сразу после отказа:
 * минута после первого, вдвое дольше после каждого следующего.
 */
const val MANUAL_RETRY_MS = 60_000L

/** Пора ли синхронизировать при входе: прошёл час с прошлой синхронизации и пауза с прошлой попытки. */
fun syncIsDue(lastSyncAt: Long, lastAttemptAt: Long, now: Long): Boolean =
    (now - lastSyncAt >= SYNC_INTERVAL_MS || now < lastSyncAt) && now - lastAttemptAt >= RETRY_PAUSE_MS

/** «6 дек. 14:35» — момент следующей попытки в настройках. */
private fun formatTime(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.getDefault()))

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

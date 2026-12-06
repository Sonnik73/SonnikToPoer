package com.sonnik.topower.garmin

import com.sonnik.topower.data.HealthDayEntity
import java.time.LocalDate

/**
 * Чтение своих данных из Garmin Connect через Personal API. Логика синхронизации работает
 * с интерфейсом; единственная реализация с сетью ([com.sonnik.topower.garmin.HttpGarminApi])
 * лежит в сборке full — у сборки для F-Droid сети нет.
 *
 * Суточные данные каждый адрес возвращает своей группой полей [HealthDayEntity]; чего в ответе
 * нет — null. Пустой ответ (204, 404) означает «данных нет» и читается как пустой список.
 */
interface GarminApi {
    /** Сколько запросов к серверу ушло с создания объекта — синхронизация укладывает их в дневной предел. */
    val requestCount: Int get() = 0

    /** Активности с [from] по [to] включительно, по дате начала. */
    suspend fun activities(from: LocalDate, to: LocalDate): List<GarminActivity>

    /** Исходный файл активности (FIT). null — файла нет. */
    suspend fun activityFile(id: Long): ByteArray?

    /** Суточные сводки: шаги, этажи, калории, пульс, стресс, Body Battery, дыхание, кислород, вода. */
    suspend fun daily(from: LocalDate, to: LocalDate): List<HealthDayEntity>

    suspend fun sleep(from: LocalDate, to: LocalDate): List<HealthDayEntity>

    suspend fun hrv(from: LocalDate, to: LocalDate): List<HealthDayEntity>

    /** Вес с составом тела, если есть умные весы. */
    suspend fun weight(from: LocalDate, to: LocalDate): List<HealthDayEntity>

    /** Кривая Body Battery по дням за диапазон. */
    suspend fun bodyBattery(from: LocalDate, to: LocalDate): List<GarminBatteryCurve>

    /** Подробная сводка за дату: время сидя, в движении и Body Battery на момент пробуждения. */
    suspend fun dayDetail(date: LocalDate): HealthDayEntity?

    /** Фитнес-возраст на дату. null — Garmin его не считает. */
    suspend fun fitnessAge(date: LocalDate): HealthDayEntity?

    /** Пульс за сутки: epoch millis → уд/мин. Пусто — часов не было. */
    suspend fun dayHeartRate(date: LocalDate): List<Pair<Long, Int>>

    suspend fun hrZones(): GarminHrZones?
}

/** Ключ недействителен, отозван или истёк: повтор не поможет, нужно рассказать в настройках. */
class GarminAuthException : Exception("Garmin API key rejected")

/**
 * Сервер просит не спешить: следующая попытка — не раньше чем через паузу. [retryInSeconds] — если
 * Garmin сам назвал срок (иначе null и паузу выбирает приложение), [detail] — чем он ответил.
 */
class GarminRateLimitException(
    val retryInSeconds: Long? = null,
    val detail: String? = null,
) : Exception("Garmin API rate limited" + (detail?.let { ": $it" } ?: ""))

/**
 * Сервер отклонил один запрос (400, 500…). Прочие данные при этом синхронизируются,
 * а неудавшаяся часть повторится в следующий раз.
 */
class GarminHttpException(val status: Int, detail: String) : Exception("HTTP $status: $detail")

/**
 * Хранилище ключа и токена. В сборке full — настройки, зашифрованные ключом из Android Keystore;
 * в тестах — память.
 */
interface SecretStore {
    fun get(name: String): String?

    /** null — удалить. */
    fun put(name: String, value: String?)
}

/** Страница Garmin Connect, где создаётся ключ Personal API. */
const val GARMIN_KEY_PAGE_URL = "https://connect.garmin.com/app/settings/personalApiToken"

package com.sonnik.topower.garmin

import java.time.LocalDate

/**
 * Чтение своих данных из Garmin Connect через Personal API. Логика синхронизации работает
 * с интерфейсом; единственная реализация с сетью ([com.sonnik.topower.garmin.HttpGarminApi])
 * лежит в сборке full — у сборки для F-Droid сети нет.
 */
interface GarminApi {
    /** Активности с [from] по [to] включительно, по дате начала. */
    suspend fun activities(from: LocalDate, to: LocalDate): List<GarminActivity>

    /** Исходный файл активности (FIT). null — файла нет. */
    suspend fun activityFile(id: Long): ByteArray?

    /** Дневные показатели: шаги, пульс покоя, стресс, Body Battery. */
    suspend fun daily(from: LocalDate, to: LocalDate): List<GarminDay>

    suspend fun sleep(from: LocalDate, to: LocalDate): List<GarminSleep>

    suspend fun hrv(from: LocalDate, to: LocalDate): List<GarminHrv>

    suspend fun hrZones(): GarminHrZones?
}

/** Ключ недействителен, отозван или истёк: повтор не поможет, нужно рассказать в настройках. */
class GarminAuthException : Exception("Garmin API key rejected")

/** Сервер просит не спешить: следующая попытка — не раньше чем через паузу. */
class GarminRateLimitException : Exception("Garmin API rate limited")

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

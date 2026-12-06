package com.sonnik.topower.garmin

import com.sonnik.topower.data.HealthDayEntity
import com.sonnik.topower.garmin.GarminJson.retrySeconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.util.zip.ZipInputStream

/**
 * Garmin Connect Personal API без сторонних библиотек, как [com.sonnik.topower.backup.DriveRest].
 * Токен доступа получается в [GarminAuth] в обмен на ключ пользователя; если сервер его
 * отклоняет, токен обновляется и запрос повторяется один раз.
 */
class HttpGarminApi(private val auth: GarminAuth) : GarminApi {
    /** Запросы данных плюс обмены ключа на токен — все считаются. */
    override val requestCount: Int
        get() = calls + auth.tokenRequests

    private var calls = 0
    override suspend fun activities(from: LocalDate, to: LocalDate): List<GarminActivity> {
        val out = ArrayList<GarminActivity>()
        var start = 0
        repeat(MAX_PAGES) {
            val page = GarminJson.activities(
                get("/activitylist-service/activities/search/activities?startDate=$from&endDate=$to&start=$start&limit=$PAGE_SIZE")
                    .toString(Charsets.UTF_8)
            )
            out += page
            if (page.size < PAGE_SIZE) return out
            start += PAGE_SIZE
        }
        return out
    }

    /** ZIP с FIT-файлом внутри; отдельные активности отдаются самим файлом. Файла может не быть — тогда пусто. */
    override suspend fun activityFile(id: Long): ByteArray? {
        val body = get("/download-service/files/activity/$id", accept = "application/zip, application/octet-stream", missingIsEmpty = true)
        if (body.size < 12) return null
        return unzipFit(body) ?: body.takeIf { it.isFit() }
    }

    override suspend fun daily(from: LocalDate, to: LocalDate): List<HealthDayEntity> =
        json("/usersummary-service/v2/dailysummaries?startDate=$from&endDate=$to")?.let(GarminJson::days).orEmpty()

    override suspend fun sleep(from: LocalDate, to: LocalDate): List<HealthDayEntity> =
        json("/sleep-service/sleep/dailySleepSummariesByDate?startDate=$from&endDate=$to")?.let(GarminJson::sleep).orEmpty()

    override suspend fun hrv(from: LocalDate, to: LocalDate): List<HealthDayEntity> =
        json("/hrv-service/hrv/daily/$from/$to")?.let(GarminJson::hrv).orEmpty()

    override suspend fun weight(from: LocalDate, to: LocalDate): List<HealthDayEntity> =
        json("/weight-service/weight/range/$from/$to")?.let(GarminJson::weight).orEmpty()

    override suspend fun bodyBattery(from: LocalDate, to: LocalDate): List<GarminBatteryCurve> =
        json("/wellness-service/wellness/bodyBattery/reports/daily?startDate=$from&endDate=$to")
            ?.let(GarminJson::bodyBattery).orEmpty()

    override suspend fun dayDetail(date: LocalDate): HealthDayEntity? =
        json("/usersummary-service/usersummary/daily?calendarDate=$date")?.let(GarminJson::dayDetail)

    override suspend fun fitnessAge(date: LocalDate): HealthDayEntity? =
        json("/fitnessage-service/fitnessage/v2/$date")?.let { GarminJson.fitnessAge(it, date) }

    override suspend fun dayHeartRate(date: LocalDate): List<Pair<Long, Int>> =
        json("/wellness-service/wellness/dailyHeartRate?date=$date")?.let(GarminJson::dayHeartRate).orEmpty()

    override suspend fun hrZones(): GarminHrZones? =
        json("/biometric-service/heartRateZones/v2")?.let(GarminJson::hrZones)

    /** Тело ответа JSON; null — ответа нет (204 или 404: таких данных Garmin не заводил). */
    private suspend fun json(path: String): String? =
        get(path, missingIsEmpty = true).text().takeIf { it.isNotBlank() }

    /**
     * GET с токеном; если токен отклонён, один раз получает новый и повторяет запрос.
     * При [missingIsEmpty] ответ 404 — не сбой, а пустой ответ: файла или данных может не быть.
     * Прочий код ошибки — [GarminHttpException]: он касается одного адреса, а не всей синхронизации.
     * То же для 403: токен по ключу получен, значит, закрыт только этот адрес (например, у ключа нет
     * к нему доступа); законченный ключ отклоняется ещё при получении токена.
     */
    private suspend fun get(path: String, accept: String = "application/json", missingIsEmpty: Boolean = false): ByteArray {
        var token = auth.token()
        repeat(2) { attempt ->
            val reply = call(path, token, accept)
            when {
                reply.code in 200..299 -> return reply.body
                reply.code == 404 && missingIsEmpty -> return ByteArray(0)
                reply.code == 401 && attempt == 0 -> token = auth.refreshToken()
                reply.code == 401 -> throw GarminAuthException()
                // «Слишком много запросов»: срок, названный сервером, и чем он ответил — паузу выбирает синхронизация.
                reply.code == 429 -> throw GarminRateLimitException(
                    retryInSeconds = reply.retryAfterSeconds ?: retrySeconds(reply.body.text()),
                    detail = reply.body.text().take(200),
                )
                else -> throw GarminHttpException(reply.code, reply.body.text().take(300))
            }
        }
        throw GarminAuthException()
    }

    private suspend fun call(path: String, token: String, accept: String): Reply =
        withContext(Dispatchers.IO) {
            Pacer.waitTurn()
            calls++
            val conn = (URL("$BASE$path").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Accept", accept)
                connectTimeout = 20_000
                readTimeout = 60_000
            }
            try {
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                Reply(code, stream?.use { it.readBytes() } ?: ByteArray(0), conn.getHeaderField("Retry-After")?.trim()?.toLongOrNull())
            } finally {
                conn.disconnect()
            }
        }

    private fun ByteArray.text(): String = toString(Charsets.UTF_8)

    /** Ответ сервера: код, тело и заголовок Retry-After в секундах (HTTP-дата не разбирается — паузу выберет приложение). */
    private class Reply(val code: Int, val body: ByteArray, val retryAfterSeconds: Long?)

    /** Первый FIT из архива. */
    private fun unzipFit(zip: ByteArray): ByteArray? = runCatching {
        ZipInputStream(zip.inputStream()).use { z ->
            generateSequence { z.nextEntry }.take(MAX_ENTRIES).forEach { entry ->
                if (entry.name.endsWith(".fit", ignoreCase = true)) {
                    val out = ByteArrayOutputStream()
                    val buffer = ByteArray(64 * 1024)
                    while (out.size() <= MAX_FILE_BYTES) {
                        val n = z.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                    }
                    return out.toByteArray()
                }
            }
            null
        }
    }.getOrNull()

    /** Заголовок FIT: размер 12 или 14 и подпись «.FIT». */
    private fun ByteArray.isFit(): Boolean =
        size >= 12 && (this[0] == 12.toByte() || this[0] == 14.toByte()) &&
            this[4] == '.'.code.toByte() && this[5] == 'F'.code.toByte() &&
            this[6] == 'I'.code.toByte() && this[7] == 'T'.code.toByte()

    companion object {
        const val BASE = "https://personal.connectapi.garmin.com"
        private const val TOKEN_PATH = "/personalapitoken-service/personal-api/personal-api-key/token"
        private const val PAGE_SIZE = 99
        private const val MAX_PAGES = 40
        private const val MAX_ENTRIES = 64
        private const val MAX_FILE_BYTES = 64 * 1024 * 1024

        /** Токен доступа в обмен на ключ Personal API; тело ответа — токен текстом. */
        suspend fun requestToken(key: String): String = withContext(Dispatchers.IO) {
            Pacer.waitTurn()
            val conn = (URL("$BASE$TOKEN_PATH").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Authorization", "ApiKey ${key.trim()}")
                setRequestProperty("Accept", "*/*")
                doOutput = true
                connectTimeout = 20_000
                readTimeout = 30_000
            }
            try {
                conn.outputStream.use { it.write(ByteArray(0)) }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val text = stream?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty().trim()
                when {
                    code == 401 || code == 403 -> throw GarminAuthException()
                    // У этого адреса лимит жёстче остальных, а после превышения аккаунт блокируется надолго:
                    // повторять «через пятнадцать минут» здесь нельзя, только долгая пауза.
                    code == 429 -> throw GarminRateLimitException(retrySeconds(text), text.take(200))
                    code !in 200..299 -> throw IOException("Garmin token $code: ${text.take(200)}")
                    text.isEmpty() -> throw IOException("Garmin token: empty response")
                }
                text
            } finally {
                conn.disconnect()
            }
        }
    }
}

/**
 * Запросы к Garmin идут по очереди и не чаще [MIN_INTERVAL_MS]: лимиты не опубликованы, и ровный
 * темп вместо залпа надёжнее. Общий для всех клиентов приложения, включая обмен ключа на токен.
 */
private object Pacer {
    private const val MIN_INTERVAL_MS = 1000L
    private var nextFreeAt = 0L

    /** Останавливает поток до ближайшего свободного слота; вызывать только вне главного потока. */
    fun waitTurn() {
        val wait = synchronized(this) {
            val now = System.currentTimeMillis()
            val slot = maxOf(now, nextFreeAt)
            nextFreeAt = slot + MIN_INTERVAL_MS
            slot - now
        }
        if (wait > 0L) Thread.sleep(wait)
    }
}

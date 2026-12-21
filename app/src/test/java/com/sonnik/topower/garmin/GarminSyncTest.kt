package com.sonnik.topower.garmin

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sonnik.topower.data.AppDatabase
import com.sonnik.topower.data.AppSettings
import com.sonnik.topower.data.CURVE_DAY_BATTERY
import com.sonnik.topower.data.CURVE_DAY_HR
import com.sonnik.topower.data.DayCurveEntity
import com.sonnik.topower.data.ExerciseEntity
import com.sonnik.topower.data.HealthDayEntity
import com.sonnik.topower.data.Repository
import com.sonnik.topower.data.SetEntity
import com.sonnik.topower.data.WorkoutEntity
import com.sonnik.topower.data.batteryAt
import com.sonnik.topower.data.isEmpty
import com.sonnik.topower.data.toSeries
import com.sonnik.topower.fit.fitFileWithHeartRate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Синхронизация с Garmin на фейковом API: что попадает в базу, чего там не затирается
 * и сколько запросов на это уходит — лимиты у Garmin не опубликованы, за превышение блокируют.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class GarminSyncTest {
    private class MemorySecrets : SecretStore {
        val values = HashMap<String, String>()
        override fun get(name: String): String? = values[name]
        override fun put(name: String, value: String?) {
            if (value == null) values.remove(name) else values[name] = value
        }
    }

    /** Сервер Garmin с заранее известными ответами; считает запросы по адресам. */
    private class FakeApi : GarminApi {
        val activities = ArrayList<GarminActivity>()
        val days = ArrayList<HealthDayEntity>()
        val nights = ArrayList<HealthDayEntity>()
        val hrvDays = ArrayList<HealthDayEntity>()
        val weights = ArrayList<HealthDayEntity>()
        val battery = ArrayList<GarminBatteryCurve>()
        /** Пульс за сутки по дате. */
        val heartRate = HashMap<LocalDate, List<Pair<Long, Int>>>()
        /** Файлы тренировок (FIT) по id активности; остальных у «сервера» нет. */
        val files = HashMap<Long, ByteArray>()
        var failure: Exception? = null
        var fileFailure: Exception? = null
        /** Провал одного адреса по имени метода: остальные данные должны синхронизироваться. */
        val failures = HashMap<String, Exception>()
        val calls = HashMap<String, Int>()
        val dayRanges = ArrayList<Pair<LocalDate, LocalDate>>()
        val heartRateDates = ArrayList<LocalDate>()

        private fun count(method: String) {
            calls[method] = (calls[method] ?: 0) + 1
            failure?.let { throw it }
            failures[method]?.let { throw it }
        }

        /** Всего запросов с создания «сервера». */
        val total: Int get() = calls.values.sum()

        /** Запросы с начала текущей синхронизации: настоящий клиент создаётся на одну синхронизацию. */
        override val requestCount: Int get() = total - sessionStart
        private var sessionStart = 0

        fun startSession() {
            sessionStart = total
        }
        val fileRequests: Int get() = calls["activityFile"] ?: 0
        val sleepRequests: Int get() = calls["sleep"] ?: 0
        val hrvRequests: Int get() = calls["hrv"] ?: 0
        val heartRateRequests: Int get() = calls["dayHeartRate"] ?: 0

        private fun inRange(date: LocalDate, from: LocalDate, to: LocalDate) = date in from..to

        override suspend fun activities(from: LocalDate, to: LocalDate): List<GarminActivity> {
            count("activities")
            val zone = ZoneId.systemDefault()
            return activities.filter { inRange(Instant.ofEpochMilli(it.start).atZone(zone).toLocalDate(), from, to) }
        }

        override suspend fun activityFile(id: Long): ByteArray? {
            count("activityFile")
            fileFailure?.let { throw it }
            return files[id]
        }

        override suspend fun daily(from: LocalDate, to: LocalDate): List<HealthDayEntity> {
            count("daily")
            dayRanges += from to to
            return days.filter { inRange(LocalDate.parse(it.date), from, to) }
        }

        override suspend fun sleep(from: LocalDate, to: LocalDate): List<HealthDayEntity> {
            count("sleep")
            return nights.filter { inRange(LocalDate.parse(it.date), from, to) }
        }

        override suspend fun hrv(from: LocalDate, to: LocalDate): List<HealthDayEntity> {
            count("hrv")
            return hrvDays.filter { inRange(LocalDate.parse(it.date), from, to) }
        }

        override suspend fun weight(from: LocalDate, to: LocalDate): List<HealthDayEntity> {
            count("weight")
            return weights.filter { inRange(LocalDate.parse(it.date), from, to) }
        }

        override suspend fun bodyBattery(from: LocalDate, to: LocalDate): List<GarminBatteryCurve> {
            count("bodyBattery")
            return battery.filter { inRange(it.date, from, to) }
        }

        override suspend fun dayDetail(date: LocalDate): HealthDayEntity? {
            count("dayDetail")
            return null
        }

        override suspend fun fitnessAge(date: LocalDate): HealthDayEntity? {
            count("fitnessAge")
            return null
        }

        override suspend fun dayHeartRate(date: LocalDate): List<Pair<Long, Int>> {
            count("dayHeartRate")
            heartRateDates += date
            return heartRate[date].orEmpty()
        }

        override suspend fun hrZones(): GarminHrZones? {
            count("hrZones")
            return GarminHrZones(maxHr = 190, restingHr = 55, zoneFloors = listOf(95, 114, 133, 152, 171))
        }
    }

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private val api = FakeApi()
    private val secrets = MemorySecrets()
    private lateinit var settings: AppSettings
    private var scheduled = 0
    private var cancelled = 0
    private lateinit var sync: GarminSync
    private val min = 60_000L

    /**
     * Полдень — не позже чем полчаса назад: тренировки уже в прошлом, а сдвиги на часы вперёд
     * не зависят от того, когда запущены тесты (в полночь «+61 минута» — уже другие сутки).
     */
    private val now: Long = run {
        val real = Instant.now()
        val noon = real.atZone(ZoneId.systemDefault()).toLocalDate().atTime(12, 0).atZone(ZoneId.systemDefault())
        (if (noon.toInstant().toEpochMilli() > real.toEpochMilli() - 30 * min) noon.minusDays(1) else noon).toInstant().toEpochMilli()
    }

    /** Ждёт условие, которое выполняется в другом потоке (очистка ключа идёт в фоне), — не дольше пары секунд. */
    private fun awaitUntil(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!condition() && System.currentTimeMillis() < deadline) Thread.sleep(20)
    }

    private val today: LocalDate get() = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate()
    private val prefs get() = context.getSharedPreferences("garmin", Context.MODE_PRIVATE)

    @Before fun setUp() {
        prefs.edit().clear().commit()
        settings = AppSettings(context)
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        repo = Repository(db, CoroutineScope(Dispatchers.Unconfined))
        // Фоновая работа не планируется: в тестах она не нужна, а WorkManager тут не запущен.
        sync = newSync(api)
    }

    private fun newSync(server: GarminApi = api) = GarminSync(
        context, repo, CoroutineScope(Dispatchers.Unconfined), settings, secrets, { api.startSession(); server },
        schedule = { scheduled++ }, cancel = { cancelled++ },
    )

    @After fun tearDown() = db.close()

    /** Завершённая тренировка с одним подходом в конце; минуты от [now], отрицательные — в прошлом. */
    private suspend fun workout(startMin: Long, endMin: Long, manualWatch: Boolean = false): String {
        val exercise = ExerciseEntity(name = "Жим")
        db.dao().insertExercises(listOf(exercise))
        val w = WorkoutEntity(startedAt = now + startMin * min)
        db.dao().upsertWorkout(w)
        repo.addExercisesToWorkout(w.id, listOf(exercise.id))
        val item = db.dao().getWorkoutExercises(w.id).single()
        db.dao().upsertSet(SetEntity(workoutExerciseId = item.id, position = 0, reps = 10, createdAt = now + endMin * min))
        repo.finishWorkout(w.id)
        if (manualWatch) repo.setWorkoutWatch(w.id, maxHr = 170, avgHr = 130, durationSec = 3000, calories = 400)
        return w.id
    }

    private fun activity(startMin: Long, lengthMin: Long) = GarminActivity(
        id = 12345678901L,
        start = now + startMin * min,
        elapsedSec = lengthMin * 60.0,
        avgHr = 128,
        maxHr = 165,
        calories = 431,
        typeKey = "strength_training",
        hrZones = listOf(602, 1203, 901, 300, 6),
    )

    /** Сутки из суточной сводки. */
    private fun day(
        date: LocalDate,
        steps: Int? = null,
        restingHr: Int? = null,
        avgStress: Int? = null,
        bodyBatteryMax: Int? = null,
        bodyBatteryEnd: Int? = null,
        activeKcal: Int? = null,
    ) = HealthDayEntity(
        date = date.toString(), steps = steps, restingHr = restingHr, avgStress = avgStress,
        bodyBatteryMax = bodyBatteryMax, bodyBatteryEnd = bodyBatteryEnd, activeKcal = activeKcal,
    )

    private fun night(date: LocalDate, start: Long? = null, end: Long? = null, sleepSec: Int, deepSec: Int? = null, lightSec: Int? = null, remSec: Int? = null, awakeSec: Int? = null, napSec: Int? = null, score: Int? = null) =
        HealthDayEntity(
            date = date.toString(), sleepStartAt = start, sleepEndAt = end, sleepSec = sleepSec, deepSec = deepSec,
            lightSec = lightSec, remSec = remSec, awakeSec = awakeSec, napSec = napSec, sleepScore = score,
        )

    /** Ключ принят, тренировка привязана, данные с часов заполнились сами. */
    @Test fun connectLinksWorkoutAndFillsWatchData() = runBlocking {
        val id = workout(startMin = -70, endMin = -10)
        api.activities += activity(startMin = -72, lengthMin = 65)
        api.activities += activity(startMin = -3000, lengthMin = 40).copy(id = 999)

        assertTrue(sync.connect("my-key", now))

        val w = db.dao().getWorkout(id)!!
        assertEquals(12345678901L, w.garminActivityId)
        assertEquals(128, w.avgHeartRate)
        assertEquals(165, w.maxHeartRate)
        assertEquals(431, w.calories)
        assertEquals(3900, w.watchDurationSec)
        assertEquals(listOf(602, 1203, 901, 300, 6), w.hrZoneSeconds)

        val s = sync.state.value
        assertTrue(s.connected)
        assertEquals(now, s.lastSyncAt)
        assertEquals(1, s.linkedWorkouts)
        assertNull(s.lastError)
        assertEquals("my-key", secrets.values[GarminAuth.KEY_KEY])
        assertEquals(190, settings.maxHeartRate.value)
        assertEquals(1, scheduled)
        assertEquals(2, s.counts.activities)
        // Привязанная тренировка больше не ищется в Garmin: в следующей синхронизации новых привязок нет.
        assertTrue(db.dao().unlinkedFinishedWorkouts(0).none { it.id == id })
        sync.syncNow(now + 2 * 60 * min)
        assertEquals(0, sync.state.value.linkedWorkouts)
        assertEquals(2, db.dao().allWatchActivities().size)
    }

    /** Внесённое вручную не затирается, а привязка всё равно запоминается. */
    @Test fun manualWatchDataIsKept() = runBlocking {
        val manual = workout(startMin = -70, endMin = -10, manualWatch = true)
        val auto = workout(startMin = -400, endMin = -340)
        api.activities += activity(startMin = -72, lengthMin = 65)
        api.activities += activity(startMin = -402, lengthMin = 65).copy(id = 7)

        assertTrue(sync.connect("my-key", now))

        val m = db.dao().getWorkout(manual)!!
        assertEquals(170, m.maxHeartRate)
        assertEquals(3000, m.watchDurationSec)
        assertEquals(12345678901L, m.garminActivityId)
        val a = db.dao().getWorkout(auto)!!
        assertEquals(165, a.maxHeartRate)
        assertEquals(7L, a.garminActivityId)
    }

    /** Тренировки старше трёх месяцев больше не привязываются: активность в Garmin появляется за минуты. */
    @Test fun oldWorkoutsAreNotLookedUp() = runBlocking {
        workout(startMin = -200 * 24 * 60, endMin = -200 * 24 * 60 + 50)
        assertTrue(sync.connect("my-key", now))
        assertEquals(0, sync.state.value.linkedWorkouts)
        assertNull(db.dao().allWorkouts().single().garminActivityId)
    }

    /** Garmin не принял ключ: ключ забывается, причина остаётся на экране. */
    @Test fun rejectedKeyIsForgotten() = runBlocking {
        workout(startMin = -70, endMin = -10)
        api.failure = GarminAuthException()

        assertFalse(sync.connect("bad-key", now))

        val s = sync.state.value
        assertFalse(s.connected)
        assertEquals(GarminError.KEY, s.errorKind)
        assertEquals(0, scheduled)
        assertFalse(secrets.values.containsKey(GarminAuth.KEY_KEY))
        assertFalse(s.running)
    }

    /** Сбой сети — не вина ключа: он остаётся, синхронизация повторится. */
    @Test fun networkErrorKeepsKey() = runBlocking {
        workout(startMin = -70, endMin = -10)
        api.failure = IOException("timeout")

        assertFalse(sync.connect("my-key", now))

        val s = sync.state.value
        assertTrue(s.connected)
        assertEquals(GarminError.NETWORK, s.errorKind)
        assertEquals(0L, s.lastSyncAt)
        assertTrue(s.lastError!!.contains("timeout"))
    }

    /** После неудачной попытки — пауза 15 минут, даже если час уже прошёл. */
    @Test fun retryWaitsAfterFailure() = runBlocking {
        api.failure = IOException("timeout")
        assertFalse(sync.connect("my-key", now))
        val before = api.total
        sync.syncIfDue(now + 10 * min)
        assertEquals(before, api.total)
        sync.syncIfDue(now + 16 * min)
        assertTrue(api.total > before)
    }

    @Test fun syncsWhenDueOnly() = runBlocking {
        workout(startMin = -70, endMin = -10)
        assertTrue(sync.connect("my-key", now))
        val after = api.total
        sync.syncIfDue(now + 30 * min)
        assertEquals(after, api.total)
        sync.syncIfDue(now + 61 * min)
        assertTrue(api.total > after)
        // Отключение снимает автосинхронизацию и удаляет ключ; данные остаются.
        sync.disconnect()
        assertFalse(sync.state.value.connected)
        assertEquals(1, cancelled)
        awaitUntil { !secrets.values.containsKey(GarminAuth.KEY_KEY) }
        assertFalse(secrets.values.containsKey(GarminAuth.KEY_KEY))
        val off = api.total
        sync.syncIfDue(now + 5 * 60 * min)
        assertEquals(off, api.total)
        assertEquals(1, db.dao().allWorkouts().size)
    }

    /** Максимум пульса берётся из зон Garmin, пока пользователь не задаст свой. */
    @Test fun erasePreservesTheDiaryAndSharedFieldsByDefault() = runBlocking {
        val id = workout(-70, -10, manualWatch = true)
        val dao = db.dao()
        repo.setWorkoutNote(id, "Keep")
        repo.setWorkoutBodyWeight(id, 74.0)
        api.activities += activity(-72, 65)
        api.days += day(today, steps = 1234)
        api.files[12345678901L] = fitFileWithHeartRate(now - 72 * min, (0 until 90).map { 90 + it })
        assertTrue(sync.connect("test", now))
        val before = dao.getWorkout(id)!!
        val sets = dao.allSets()
        assertTrue(dao.allHrCurves().isNotEmpty())
        assertTrue(dao.allHealthDays().isNotEmpty())
        assertTrue(dao.allWatchActivities().isNotEmpty())
        prefs.edit().putString("failed_curves", "123").putLong("rate_advisory_until", now + min).apply()
        secrets.put(GarminAuth.KEY_TOKEN, "test token")

        sync.eraseWatchData(includeSummaries = false)

        val after = dao.getWorkout(id)!!
        assertEquals(before.copy(garminActivityId = null, hrZones = null, updatedAt = after.updatedAt), after)
        assertEquals(sets, dao.allSets())
        assertTrue(dao.allHrCurves().isEmpty())
        assertTrue(dao.allWatchActivities().isEmpty())
        assertTrue(dao.allHealthDays().isEmpty())
        assertEquals(190, settings.maxHeartRate.value)
        assertTrue(secrets.values.isEmpty())
        assertEquals(1, cancelled)
        val restarted = newSync()
        assertFalse(restarted.state.value.connected)
        assertEquals(0L, restarted.state.value.lastSyncAt)
        assertEquals(GarminCounts(), restarted.state.value.counts)
        assertFalse(prefs.contains("failed_curves"))
        assertEquals(now + min, prefs.getLong("rate_advisory_until", 0))
        assertFalse(restarted.syncNow(now + 2 * min, manual = true))

        restarted.eraseWatchData(includeSummaries = true)
        val cleared = dao.getWorkout(id)!!
        assertFalse(cleared.hasWatchData)
        assertNull(settings.maxHeartRate.value)
        assertEquals("Keep", cleared.note)
        assertEquals(74.0, cleared.bodyWeight)
        assertEquals(before.finishedAt, cleared.finishedAt)
        assertEquals(sets, dao.allSets())
    }

    @Test fun eraseWaitsForAnInFlightImport() = runBlocking {
        val received = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        val slow = newSync(object : GarminApi by api {
            override suspend fun daily(from: LocalDate, to: LocalDate): List<HealthDayEntity> {
                received.complete(Unit)
                resume.await()
                return listOf(day(to, steps = 5000))
            }
        })
        val connect = async { slow.connect("test", now) }
        kotlinx.coroutines.withTimeout(5000) { received.await() }
        val erase = async(start = CoroutineStart.UNDISPATCHED) { slow.eraseWatchData(false) }
        assertFalse(erase.isCompleted)
        resume.complete(Unit)
        assertTrue(connect.await())
        erase.await()
        assertFalse(slow.state.value.connected)
        assertTrue(db.dao().allHealthDays().isEmpty())
        assertTrue(secrets.values.isEmpty())
    }

    @Test fun ownMaxHeartRateIsKept() = runBlocking {
        assertTrue(sync.connect("my-key", now))
        assertEquals(190, settings.maxHeartRate.value)
        settings.setMaxHeartRate(185)
        sync.syncNow(now + 61 * min)
        assertEquals(185, settings.maxHeartRate.value)
        // Очистили поле — при следующей синхронизации снова из Garmin.
        settings.setMaxHeartRate(null)
        sync.syncNow(now + 3 * 60 * min)
        assertEquals(190, settings.maxHeartRate.value)
    }

    /** Кривая пульса — из файла тренировки, приведённая к сетке в секунду. */
    @Test fun curveIsStoredFromActivityFile() = runBlocking {
        val id = workout(startMin = -70, endMin = -10)
        api.activities += activity(startMin = -72, lengthMin = 65)
        // Время в FIT целое в секундах, поэтому и ожидаем кривую с начала секунды.
        val start = now / 1000 * 1000 - 72 * min
        api.files[12345678901L] = fitFileWithHeartRate(start, (0 until 120).map { 100 + it })

        assertTrue(sync.connect("my-key", now))

        val series = db.dao().observeHrCurve(id).first()!!.toSeries()
        assertEquals(start, series.startAt)
        assertEquals(100, series.at(start))
        assertEquals(219, series.at(start + 119_000L))
        assertNull(series.at(start + 130_000L))
        assertEquals(1, api.fileRequests)
        // Кривая уже есть — файл больше не скачивается.
        sync.syncNow(now + 61 * min)
        assertEquals(1, api.fileRequests)
    }

    /** Файла у активности нет: тренировка остаётся привязанной, а файл не запрашивается каждую синхронизацию. */
    @Test fun missingFileIsNotRequestedEverySync() = runBlocking {
        workout(startMin = -70, endMin = -10)
        api.activities += activity(startMin = -72, lengthMin = 65)

        assertTrue(sync.connect("my-key", now))

        val w = db.dao().allWorkouts().single()
        assertEquals(165, w.maxHeartRate)
        assertNull(db.dao().observeHrCurve(w.id).first())
        assertEquals(1, api.fileRequests)
        sync.syncNow(now + 61 * min)
        assertEquals(1, api.fileRequests)
    }

    /** Файл появляется в Garmin Connect с опозданием: спустя сутки неудачное скачивание проверяется снова. */
    @Test fun missingFileIsRecheckedLater() = runBlocking {
        val id = workout(startMin = -70, endMin = -10)
        api.activities += activity(startMin = -72, lengthMin = 65)
        val start = now / 1000 * 1000 - 72 * min

        assertTrue(sync.connect("my-key", now))
        assertEquals(1, api.fileRequests)

        api.files[12345678901L] = fitFileWithHeartRate(start, listOf(120, 125))
        // Через два часа и через 23 часа файл не запрашивается, через 25 — уже на месте.
        assertTrue(sync.state.value.lastError, sync.syncNow(now + 2 * 60 * min))
        assertEquals(1, api.fileRequests)
        assertTrue(sync.state.value.lastError, sync.syncNow(now + 23 * 60 * min))
        assertEquals(1, api.fileRequests)
        assertTrue(sync.state.value.lastError, sync.syncNow(now + 25 * 60 * min))
        assertEquals(2, api.fileRequests)
        assertEquals(120, db.dao().observeHrCurve(id).first()!!.toSeries().at(start))
    }

    /** Сервер отказал одному файлу тренировки: это неудавшееся скачивание, а не сбой всей синхронизации. */
    @Test fun fileHttpErrorIsNotASyncFailure() = runBlocking {
        workout(startMin = -70, endMin = -10)
        api.activities += activity(startMin = -72, lengthMin = 65)
        api.fileFailure = GarminHttpException(500, "boom")

        assertTrue(sync.connect("my-key", now))
        assertEquals(165, db.dao().allWorkouts().single().maxHeartRate)
        assertNull(sync.state.value.lastError)
        sync.syncNow(now + 61 * min)
        assertEquals(1, api.fileRequests)
    }

    /** Приложение перенесли на другой телефон: пометка «подключено» осталась, а ключ — нет (ключ Keystore не переносится). */
    @Test fun missingKeyMeansDisconnected() = runBlocking {
        prefs.edit().putBoolean("has_key", true).commit()
        val auth = GarminAuth(secrets) { "token" }
        // Как настоящий клиент: сначала токен, а без ключа его не получить.
        val guarded = object : GarminApi by api {
            override suspend fun activities(from: LocalDate, to: LocalDate): List<GarminActivity> {
                auth.token(now)
                return api.activities(from, to)
            }
        }
        // Непривязанная тренировка — чтобы синхронизация пошла в активности, а не только в дни.
        workout(startMin = -70, endMin = -10)
        val restored = newSync(guarded)

        assertTrue(restored.state.value.connected)
        assertFalse(restored.syncNow(now))

        assertFalse(restored.state.value.connected)
        assertEquals(GarminError.KEY, restored.state.value.errorKind)
        // Ключа нет — и в сеть с ним не ходят.
        assertEquals(0, api.total)
        restored.syncIfDue(now + 60 * min)
        assertEquals(0, api.total)
    }

    /** Ключ закончился (они живут до года): об этом сообщается и предлагается замена, подключение остаётся. */
    @Test fun expiredKeyIsReported() = runBlocking {
        assertTrue(sync.connect("my-key", now))

        api.failure = GarminAuthException()
        assertFalse(sync.syncNow(now + 61 * min))

        val s = sync.state.value
        assertTrue(s.connected)
        assertEquals(GarminError.KEY, s.errorKind)
        assertTrue(secrets.values.containsKey(GarminAuth.KEY_KEY))
    }

    /** Сбой сети при скачивании файла — сбой всей синхронизации: в следующий раз файл попробуют снова. */
    @Test fun networkFailureOnFileIsRetried() = runBlocking {
        val id = workout(startMin = -70, endMin = -10)
        api.activities += activity(startMin = -72, lengthMin = 65)
        val start = now / 1000 * 1000 - 72 * min
        api.files[12345678901L] = fitFileWithHeartRate(start, listOf(120, 125))
        api.fileFailure = IOException("connection reset")

        assertFalse(sync.connect("my-key", now))
        assertEquals(GarminError.NETWORK, sync.state.value.errorKind)
        // Привязка успела сохраниться до сбоя.
        assertEquals(165, db.dao().getWorkout(id)!!.maxHeartRate)

        api.fileFailure = null
        assertTrue(sync.state.value.lastError, sync.syncNow(now + 61 * min))
        assertEquals(120, db.dao().observeHrCurve(id).first()!!.toSeries().at(start))
    }

    /** Показатели складываются по дням из разных ответов; история читается окнами, последние дни — каждый раз. */
    @Test fun daysAreMergedAndHistoryIsReadInWindows() = runBlocking {
        val yesterday = today.minusDays(1)
        api.days += day(today, steps = 8123, restingHr = 54, avgStress = 27, bodyBatteryMax = 93, bodyBatteryEnd = 31, activeKcal = 420)
        api.days += day(yesterday, steps = 6400, restingHr = 56, avgStress = 31, bodyBatteryMax = 88, bodyBatteryEnd = 40, activeKcal = 300)
        api.nights += night(today, start = 1L, end = 2L, sleepSec = 26100, deepSec = 5400, lightSec = 14400, remSec = 6300, awakeSec = 1500, napSec = 0, score = 84)
        api.weights += HealthDayEntity(date = yesterday.toString(), weightKg = 82.4)

        assertTrue(sync.connect("my-key", now))

        val saved = db.dao().observeHealthDays().first()
        assertEquals(listOf(yesterday.toString(), today.toString()), saved.map { it.date })
        val d = saved.last()
        assertEquals(8123, d.steps)
        assertEquals(26100, d.sleepSec)
        assertEquals(5400, d.deepSec)
        assertEquals(84, d.sleepScore)
        assertEquals(2L, d.sleepEndAt)
        assertNull(saved.first().sleepSec)
        assertEquals(82.4, saved.first().weightKg!!, 1e-12)
        assertEquals(GarminCounts(days = 2, nights = 1, curves = 4, requests = 28), sync.state.value.counts)
        assertEquals(28, api.total)

        // История читается с года назад окнами по 28 дней после последних дней, которые перечитываются каждый раз.
        val first = today.minusDays(365)
        fun window(back: Long) = first.plusDays(back) to first.plusDays(back + 27)
        assertEquals(listOf(today.minusDays(3) to today, window(0), window(28), window(56), window(84), window(112), window(140)), api.dayRanges)
        api.dayRanges.clear()
        sync.syncNow(now + 61 * min, full = true)
        assertEquals(listOf(today.minusDays(3) to today, window(168), window(196), window(224), window(252), window(280), window(308)), api.dayRanges)
        // Того же дня не становится два.
        assertEquals(2, db.dao().allHealthDays().size)
    }

    /** Итоги прошедшего дня приходят с опозданием: последние дни перечитываются, и новое значение побеждает. */
    @Test fun recentDaysAreReread() = runBlocking {
        val yesterday = today.minusDays(1)
        api.days += day(yesterday, steps = 6400)
        assertTrue(sync.connect("my-key", now))
        assertEquals(6400, db.dao().healthDay(yesterday.toString())!!.steps)

        api.days[0] = day(yesterday, steps = 9100)
        sync.syncNow(now + 61 * min)
        assertEquals(9100, db.dao().healthDay(yesterday.toString())!!.steps)
    }

    /** День без часов приходит с одними целями — он не сохраняется. */
    @Test fun dayWithoutWatchIsNotStored() = runBlocking {
        val quiet = today.minusDays(2)
        api.days += day(quiet, steps = 0).copy(stepGoal = 10000)
        assertTrue(sync.connect("my-key", now))
        assertTrue(db.dao().allHealthDays().none { it.date == quiet.toString() })
        assertEquals(GarminCounts(curves = 4, requests = 28), sync.state.value.counts)
    }

    /** Сервер отказал одному адресу: остальные данные синхронизируются, а в настройках видно, что не вышло. */
    @Test fun optionalEndpointFailureIsAWarning() = runBlocking {
        api.failures["bodyBattery"] = GarminHttpException(400, "bad range")
        api.days += day(today, steps = 8123)

        assertTrue(sync.connect("my-key", now))

        val s = sync.state.value
        assertNull(s.lastError)
        assertEquals(8123, db.dao().healthDay(today.toString())!!.steps)
        assertEquals(1, s.warnings.size)
        assertTrue(s.warnings.single(), s.warnings.single().startsWith("Body Battery: HTTP 400"))
    }

    /** Любая активность часов сохраняется — не только привязанная к тренировке. */
    @Test fun watchActivitiesAreStored() = runBlocking {
        val walk = activity(startMin = -30, lengthMin = 40).copy(
            id = 555, typeKey = "walking", name = "Прогулка", distanceM = 3200, movingSec = 2300, avgSpeedMps = 1.39,
        )
        api.activities += walk

        assertTrue(sync.connect("my-key", now))

        val stored = db.dao().allWatchActivities().single()
        assertEquals(555L, stored.id)
        assertEquals("walking", stored.typeKey)
        assertEquals("Прогулка", stored.name)
        assertEquals(3200, stored.distanceM)
        assertEquals(2300, stored.movingSec)
        assertEquals(1.39, stored.avgSpeedMps!!, 1e-12)
        assertEquals(2400, stored.elapsedSec)
        assertEquals(listOf(602, 1203, 901, 300, 6), stored.hrZoneSeconds)
        assertEquals(1, sync.state.value.counts.activities)

        // Повторная синхронизация перечитывает те же активности — записей не становится больше.
        sync.syncNow(now + 61 * min)
        assertEquals(1, db.dao().allWatchActivities().size)
    }

    /** Кривая Body Battery за день — на сетке в пять минут; время отсчёта сохраняется. */
    @Test fun batteryCurvesAreStored() = runBlocking {
        val noon = today.minusDays(1).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        api.battery += GarminBatteryCurve(today.minusDays(1), listOf(noon to 55, noon + 900_000L to 57, noon + 1_800_000L to 56))

        assertTrue(sync.connect("my-key", now))

        val curve = db.dao().dayCurves(CURVE_DAY_BATTERY).single()
        assertEquals(today.minusDays(1).toString(), curve.date)
        assertEquals(5 * 60_000, curve.stepMs)
        assertEquals(55, curve.batteryAt(noon + 60_000L))
        assertEquals(57, curve.batteryAt(noon + 900_000L))
        assertEquals(57, curve.batteryAt(noon + 1_700_000L))
        assertNull(curve.batteryAt(noon + 2_700_000L))
        // Одна кривая Body Battery и четыре кривых пульса за день.
        assertEquals(5, sync.state.value.counts.curves)
    }

    /** Пульс за сутки стоит отдельного запроса: сегодня — в каждую синхронизацию, остальные дни — по четыре за полную. */
    @Test fun dayHeartRateIsLimitedPerSync() = runBlocking {
        val noon = today.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        api.heartRate[today] = listOf(noon to 70, noon + 60_000L to 72)

        assertTrue(sync.connect("my-key", now))

        assertEquals((0 until 4).map { today.minusDays(it.toLong()) }, api.heartRateDates)
        val curve = db.dao().dayCurves(CURVE_DAY_HR).first { it.date == today.toString() }
        assertEquals(60_000, curve.stepMs)
        assertEquals(70, curve.toSeries().at(noon))
        assertEquals(72, curve.toSeries().at(noon + 60_000L))
        assertNull(curve.toSeries().at(noon + 6 * 60_000L))
        // Дни без пульса запомнены пустыми кривыми — чтобы не спрашивать их снова.
        val curves = db.dao().dayCurves(CURVE_DAY_HR)
        assertEquals(3, curves.count { it.isEmpty })
        assertEquals(4, curves.size)
        assertEquals(4, sync.state.value.counts.curves)

        // В тот же день — снова только сегодня.
        api.heartRateDates.clear()
        sync.syncNow(now + 61 * min)
        assertEquals(listOf(today), api.heartRateDates)

        // На следующие сутки: новый день и три последних, в лимит полной синхронизации влезает четыре дня.
        api.heartRateDates.clear()
        sync.syncNow(now + 25 * 60 * min)
        val tomorrow = today.plusDays(1)
        assertEquals(listOf(tomorrow) + (0..2).map { today.minusDays(it.toLong()) }, api.heartRateDates)
    }

    /** Ошибка одного адреса не мешает перечитыванию: сводка дня при сбое просто повторится. */
    @Test fun detailFailureDoesNotStopOtherDays() = runBlocking {
        api.failures["dayDetail"] = GarminHttpException(500, "oops")
        assertTrue(sync.connect("my-key", now))
        // Четыре даты по два запроса; день сводки не сломал пульс.
        assertEquals(4, api.heartRateRequests)
        // Адрес один и тот же — предупреждение одно.
        assertEquals(1, sync.state.value.warnings.size)
        assertEquals(4, db.dao().dayCurves(CURVE_DAY_HR).size)
    }

    /** Часы куплены недавно: пустые окна истории проходятся по шесть за полную синхронизацию — по два запроса на окно. */
    @Test fun emptyHistoryWindowsAreSkippedFaster() = runBlocking {
        api.days += day(today, steps = 8123)
        assertTrue(sync.connect("my-key", now))
        val first = today.minusDays(365)
        fun window(back: Long) = first.plusDays(back) to first.plusDays(back + 27)
        assertEquals(listOf(today.minusDays(3) to today, window(0), window(28), window(56), window(84), window(112), window(140)), api.dayRanges)
        // Сон у пустых окон не спрашивают — он есть только у последних дней.
        assertEquals(1, api.sleepRequests)
        api.dayRanges.clear()
        sync.syncNow(now + 61 * min, full = true)
        assertEquals(listOf(today.minusDays(3) to today, window(168), window(196), window(224), window(252), window(280), window(308)), api.dayRanges)
    }

    /** Окно с данными стоит шести запросов: за синхронизацию — одно, остальное — в следующий раз. */
    @Test fun windowsWithDataAreLimitedPerSync() = runBlocking {
        val first = today.minusDays(365)
        // Данные есть в первом и в третьем окне истории: после первого окно с данными синхронизация истории останавливается.
        api.days += day(first.plusDays(5), steps = 5000)
        api.days += day(first.plusDays(70), steps = 6000)
        assertTrue(sync.connect("my-key", now))
        fun window(back: Long) = first.plusDays(back) to first.plusDays(back + 27)
        assertEquals(listOf(today.minusDays(3) to today, window(0)), api.dayRanges)
        assertEquals(5000, db.dao().healthDay(first.plusDays(5).toString())!!.steps)
        api.dayRanges.clear()
        sync.syncNow(now + 61 * min, full = true)
        // Дальше — пустое окно (два запроса) и второе окно с данными.
        assertEquals(listOf(today.minusDays(3) to today, window(28), window(56)), api.dayRanges)
        assertEquals(6000, db.dao().healthDay(first.plusDays(70).toString())!!.steps)
    }

    /** Сводка окна не прочиталась — окно не считается пройденным и повторится в следующий раз. */
    @Test fun failedSummaryKeepsWindowForNextTime() = runBlocking {
        api.failures["daily"] = GarminHttpException(500, "oops")
        // Остальные данные синхронизировались, а история — нет: курсор не сдвинулся.
        assertTrue(sync.connect("my-key", now))
        assertTrue(api.dayRanges.isEmpty())
        assertNull(prefs.getString("history_until", null))
        assertEquals(1, sync.state.value.warnings.size)

        api.failures.clear()
        assertTrue(sync.state.value.lastError, sync.syncNow(now + 61 * min, full = true))
        // Последние дни читаются до истории, а история снова начинается с первого окна, не со второго.
        val first = today.minusDays(365)
        fun window(back: Long) = first.plusDays(back) to first.plusDays(back + 27)
        assertEquals(listOf(today.minusDays(3) to today, window(0), window(28), window(56), window(84), window(112), window(140)), api.dayRanges)
        // Шесть пустых окон пройдены — в следующий раз история продолжится с седьмого.
        assertEquals(first.plusDays(168).toString(), prefs.getString("history_until", null))
    }

    /** На дочитывание окна с данными не хватило дневного предела: сводка сохраняется, а окно в следующий раз читается целиком. */
    @Test fun windowWithoutEnoughRequestsIsRepeated() = runBlocking {
        prefs.edit().putInt("requests_cap", 24).commit()
        val first = today.minusDays(365)
        // Данные — в третьем окне: после обязательных запросов и двух пустых окон на него остаётся четыре.
        api.days += day(first.plusDays(60), steps = 7000)

        assertTrue(sync.connect("my-key", now))

        assertEquals(7000, db.dao().healthDay(first.plusDays(60).toString())!!.steps)
        assertEquals(GarminCounts(days = 1, curves = 4, requests = 21), sync.state.value.counts)
        assertTrue(sync.state.value.warnings.isEmpty())
        assertEquals(first.plusDays(56).toString(), prefs.getString("history_until", null))

        // На следующий день предел обновился — окно дочитывается остальными адресами.
        assertTrue(sync.state.value.lastError, sync.syncNow(now + 26 * 60 * min))
        assertEquals(first.plusDays(84).toString(), prefs.getString("history_until", null))
    }

    /** Между полными синхронизациями — лёгкие: шаги, активности, Body Battery и пульс за сегодня. */
    @Test fun lightSyncSkipsSlowEndpointsAndHistory() = runBlocking {
        assertTrue(sync.connect("my-key", now))
        api.calls.clear()
        api.dayRanges.clear()
        api.heartRateDates.clear()

        assertTrue(sync.state.value.lastError, sync.syncNow(now + 61 * min))

        assertEquals(0, api.sleepRequests)
        assertEquals(0, api.hrvRequests)
        assertEquals(listOf(today.minusDays(3) to today), api.dayRanges)
        assertEquals(listOf(today), api.heartRateDates)
        assertEquals(4, sync.state.value.counts.requests)
        // Шесть часов спустя синхронизация снова полная.
        assertTrue(sync.state.value.lastError, sync.syncNow(now + 6 * 60 * min))
        assertTrue(api.sleepRequests > 0)
    }

    /**
     * «Слишком много запросов»: автоматическая синхронизация час не ходит в сеть; каждый следующий отказ
     * удваивает паузу; ответ Garmin виден в настройках; успех всё сбрасывает, а предел запросов
     * возвращается к норме лишь после суток без отказов. По кнопке — отдельный тест.
     */
    @Test fun rateLimitPausesDoublesAndBlocksAllRequests() = runBlocking {
        assertTrue(sync.connect("my-key", now))
        assertEquals(REQUESTS_PER_DAY, sync.state.value.requestLimit)
        api.failure = GarminRateLimitException(detail = """{"count":244,"limit":100,"retryInSeconds":-1}""")

        // Следующая попытка — через час после подключения; полдень + 61 минута + час паузы = 14:01.
        assertFalse(sync.syncNow(now + 61 * min))
        val refused = sync.state.value
        assertEquals(GarminError.RATE_LIMIT, refused.errorKind)
        assertTrue(refused.lastError!!.contains("14:"))
        assertTrue(refused.errorDetail!!.contains("\"limit\":100"))
        assertEquals(REQUESTS_PER_DAY / 2, refused.requestLimit)

        // Пауза — час: через полчаса автоматическая синхронизация в сеть не ходит.
        val sent = api.total
        assertFalse(sync.syncNow(now + 90 * min))
        assertEquals(sent, api.total)
        assertEquals(GarminError.RATE_LIMIT, sync.state.value.errorKind)

        // Час прошёл — пробуем снова; Garmin снова отказывает, и теперь пауза два часа, а предел — 20.
        assertFalse(sync.syncNow(now + 122 * min))
        assertTrue(api.total > sent)
        assertEquals(REQUESTS_PER_DAY / 4, sync.state.value.requestLimit)
        val sentAgain = api.total
        assertFalse(sync.syncNow(now + 4 * 60 * min))
        assertEquals(sentAgain, api.total)

        // Сегодня потрачено больше нового предела: даже с улучшившейся сетью ждём завтра.
        api.failure = null
        assertFalse(sync.syncNow(now + 5 * 60 * min))
        assertEquals(GarminError.BUDGET, sync.state.value.errorKind)
        assertEquals(sentAgain, api.total)

        // Завтра предел ещё уменьшенный, но синхронизация проходит; успех снимает паузу и счётчик отказов.
        assertTrue(sync.state.value.lastError, sync.syncNow(now + 26 * 60 * min))
        assertNull(sync.state.value.errorKind)
        assertEquals(0, prefs.getInt("rate_strikes", -1))
        assertEquals(REQUESTS_PER_DAY / 4, sync.state.value.requestLimit)
        // Сутки после отказа прошли — предел растёт.
        assertTrue(sync.state.value.lastError, sync.syncNow(now + 50 * 60 * min))
        assertEquals(REQUESTS_PER_DAY / 4 + REQUESTS_STEP_DAY, sync.state.value.requestLimit)
    }

    /** Garmin сам назвал срок — ждём не меньше него, даже если по счётчику хватило бы часа. */
    @Test fun advisedRetryAfterIsHonoured() = runBlocking {
        assertTrue(sync.connect("my-key", now))
        api.failure = GarminRateLimitException(retryInSeconds = 7200)
        assertFalse(sync.syncNow(now + 61 * min))
        // Два часа и запас в минуту: 13:01 + 2:01 = 15:02.
        assertTrue(sync.state.value.lastError!!.contains("15:"))
        val sent = api.total
        assertFalse(sync.syncNow(now + 3 * 60 * min))
        assertEquals(sent, api.total)
    }

    @Test fun longServerPauseSurvivesRestartAndAppliesToBothSyncModes() = runBlocking {
        assertTrue(sync.connect("my-key", now))
        val refusedAt = now + 61 * min
        val retryAt = refusedAt + 48 * 60 * min + min
        api.failure = GarminRateLimitException(retryInSeconds = 48L * 3600)
        assertFalse(sync.syncNow(refusedAt))
        assertEquals(retryAt, prefs.getLong("rate_until", 0L))
        val sent = api.total
        api.failure = null
        // Ранее 1.56 сохраняла короткий таймер, но полный срок оставляла в rate_advisory_until.
        prefs.edit().putLong("rate_until", refusedAt + RATE_LIMIT_MAX_MS).commit()
        val restarted = newSync()
        assertFalse(restarted.syncNow(refusedAt + 25 * 60 * min))
        assertFalse(restarted.syncNow(refusedAt + 25 * 60 * min, manual = true))
        assertFalse(restarted.syncNow(retryAt - 1))
        assertEquals(sent, api.total)
        assertEquals(REQUESTS_PER_DAY / 2, restarted.state.value.requestLimit)
        assertTrue(restarted.syncNow(retryAt))
        assertTrue(api.total > sent)
        assertEquals(0L, prefs.getLong("rate_advisory_until", -1L))
    }

    /** Дневной предел запросов: когда он исчерпан, синхронизация не ходит в сеть до завтра. */
    @Test fun dailyRequestBudgetStopsSyncing() = runBlocking {
        prefs.edit().putInt("requests_cap", 12).commit()
        // Полной синхронизации нужно 14 запросов — с пределом 12 первая будет лёгкой.
        assertTrue(sync.connect("my-key", now))
        assertEquals(5, api.total)
        assertEquals(5, sync.state.value.requestsToday)
        assertEquals(12, sync.state.value.requestLimit)
        assertTrue(sync.state.value.lastError, sync.syncNow(now + 61 * min))
        assertEquals(9, api.total)

        // Осталось три запроса — меньше лёгкой синхронизации: в сеть не ходим.
        assertFalse(sync.syncNow(now + 2 * 60 * min))
        assertEquals(GarminError.BUDGET, sync.state.value.errorKind)
        assertEquals(9, api.total)
        assertEquals(9, sync.state.value.requestsToday)
        assertEquals(12, sync.state.value.requestLimit)

        // На следующий день счётчик обнуляется, и синхронизация снова идёт.
        assertTrue(sync.state.value.lastError, sync.syncNow(now + 26 * 60 * min))
        assertTrue(api.total > 9)
    }

    /**
     * По кнопке синхронизация идёт в сеть и поверх дневного предела. Лёгкая часть (шаги, активности,
     * Body Battery и пульс за сегодня) — всегда; полная — пока не израсходован запас сверх предела.
     * Счётчик при этом честно показывает, что за день ушло больше предела.
     */
    @Test fun manualSyncGoesOverDailyBudget() = runBlocking {
        prefs.edit().putInt("requests_cap", 40).commit()
        assertTrue(sync.connect("my-key", now))
        // Столько запросов «уже потрачено» сегодня.
        fun spentToday(n: Int) = prefs.edit().putString("requests_day", today.toString()).putInt("requests_count", n).commit()

        // Предел исчерпан: автоматическая синхронизация в сеть не ходит.
        spentToday(40)
        assertFalse(sync.syncNow(now + 61 * min))
        assertEquals(GarminError.BUDGET, sync.state.value.errorKind)

        // По кнопке через шесть часов — полная: у неё запас сверх предела.
        api.calls.clear()
        assertTrue(sync.syncNow(now + 6 * 60 * min, manual = true))
        assertTrue(api.sleepRequests > 0)
        assertNull(sync.state.value.errorKind)

        // Запаса хватает только на лёгкую — по кнопке идёт лёгкая.
        spentToday(40 + MANUAL_ALLOWANCE - 10)
        api.calls.clear()
        assertTrue(sync.state.value.lastError, sync.syncNow(now + 7 * 60 * min, manual = true))
        assertEquals(0, api.sleepRequests)
        assertEquals(4, sync.state.value.counts.requests)

        // Запас кончился совсем: автомат не ходит, а лёгкая по кнопке идёт.
        spentToday(40 + MANUAL_ALLOWANCE)
        val before = api.total
        assertFalse(sync.syncNow(now + 8 * 60 * min))
        assertEquals(before, api.total)
        assertTrue(sync.syncNow(now + 8 * 60 * min, manual = true))
        assertEquals(4, sync.state.value.counts.requests)
        assertEquals(40 + MANUAL_ALLOWANCE + 4, sync.state.value.requestsToday)
        assertEquals(40, sync.state.value.requestLimit)
    }

    /**
     * Пауза после «слишком много запросов» — для автомата: по кнопке синхронизация идёт в сеть и в ней,
     * но не раньше минуты после отказа (каждый следующий отказ удваивает ожидание) и не раньше срока,
     * названного самим Garmin. Отказ на ручную попытку паузу продлевает, успех всё сбрасывает.
     */
    @Test fun manualSyncOverridesPauseButNotSoSoonAfterRefusal() = runBlocking {
        assertTrue(sync.connect("my-key", now))
        api.failure = GarminRateLimitException(detail = """{"count":244,"limit":100,"retryInSeconds":-1}""")

        // Полдень + 61 минута = 13:01: отказ, пауза автомата до 14:01.
        assertFalse(sync.syncNow(now + 61 * min))
        val sent = api.total

        // Через полминуты по кнопке ещё не ходим.
        assertFalse(sync.syncNow(now + 61 * min + 30 * 1000, manual = true))
        assertEquals(sent, api.total)
        assertEquals(GarminError.RATE_LIMIT, sync.state.value.errorKind)
        assertTrue(sync.state.value.lastError!!.contains("13:02"))

        // Через минуту можно; Garmin снова отказывает: пауза два часа, а кнопка ждёт уже две минуты.
        assertFalse(sync.syncNow(now + 63 * min, manual = true))
        assertEquals(sent + 1, api.total)
        assertEquals(2, prefs.getInt("rate_strikes", 0))
        assertFalse(sync.syncNow(now + 64 * min, manual = true))
        assertEquals(sent + 1, api.total)
        assertTrue(sync.state.value.lastError!!.contains("13:05"))

        // Срок, названный Garmin, обязателен и для кнопки: два часа с 13:06 и запас на минуту.
        api.failure = GarminRateLimitException(retryInSeconds = 7200)
        assertFalse(sync.syncNow(now + 66 * min, manual = true))
        assertFalse(sync.syncNow(now + 68 * min, manual = true))
        assertEquals(sent + 2, api.total)
        assertTrue(sync.state.value.lastError!!.contains("15:07"))

        // Garmin отпустил: кнопка проходит ещё во время паузы автомата и всё сбрасывает.
        api.failure = null
        assertTrue(sync.syncNow(now + 4 * 60 * min, manual = true))
        assertNull(sync.state.value.errorKind)
        assertEquals(0, prefs.getInt("rate_strikes", -1))
        assertEquals(0L, prefs.getLong("rate_until", -1))
        assertEquals(0L, prefs.getLong("rate_advisory_until", -1))
    }

    /** С обновлением приходит и старая пауза: кто уже получил отказ в 1.53, не начинает стучать в Garmin заново. */
    @Test fun rateLimitFromPreviousVersionIsKept() = runBlocking {
        prefs.edit().putBoolean("has_key", true).putString("last_error_kind", "RATE_LIMIT")
            .putLong("last_attempt_at", now - 10 * min).putLong("last_sync_at", now - 20 * min).commit()
        val upgraded = newSync()
        assertFalse(upgraded.syncNow(now))
        assertEquals(0, api.total)
        assertEquals(GarminError.RATE_LIMIT, upgraded.state.value.errorKind)
        assertEquals(REQUESTS_PER_DAY / 2, upgraded.state.value.requestLimit)
        // Час с той попытки прошёл — снова пробуем.
        assertTrue(upgraded.syncNow(now + 51 * min))
        assertTrue(api.total > 0)
    }

    /** Окна истории идут от первого непрочитанного дня до дня перед перечитываемыми, не больше двух за раз. */
    @Test fun historyWindowsMoveForward() {
        fun window(back: Long, length: Long) = today.minusDays(back) to today.minusDays(back - length)
        assertEquals(listOf(window(365, 27)), historyWindows(null, today))
        assertEquals(listOf(window(365, 27), window(337, 27)), historyWindows(null, today, maxWindows = 2))
        assertEquals(listOf(window(12, 8)), historyWindows(today.minusDays(12), today))
        // Остался день перед перечитываемыми — окно в один день; дальше окон нет, последние дни перечитывает отдельное окно.
        assertEquals(listOf(window(4, 0)), historyWindows(today.minusDays(4), today))
        assertTrue(historyWindows(today.minusDays(3), today).isEmpty())
        assertTrue(historyWindows(today.minusDays(1), today).isEmpty())
    }

    /**
     * Пульс за сутки: сегодня — всегда, последние две недели — раз в сутки, старее — пока
     * кривая не получена; за одну синхронизацию не больше четырёх дней.
     */
    @Test fun curveDatesAreLimited() {
        val startOfToday = today.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        fun stored(backs: List<Int>, updatedAt: Long = startOfToday + 1): Map<String, DayCurveEntity> =
            backs.associate { back ->
                val date = today.minusDays(back.toLong()).toString()
                date to DayCurveEntity(date, CURVE_DAY_HR, 0, 60_000, "", updatedAt)
            }
        fun days(backs: List<Int>) = backs.map { today.minusDays(it.toLong()) }

        assertEquals(days((0..3).toList()), curveDates(today, emptyMap(), startOfToday))
        // Последние семь дней свежие — дальше идут те, которых ещё не получали.
        assertEquals(days(listOf(0, 8, 9, 10)), curveDates(today, stored((1..7).toList()), startOfToday))
        // Получены вчера — вся неделя перечитывается, но в лимит влезает четыре дня.
        assertEquals(days((0..3).toList()), curveDates(today, stored((1..7).toList(), startOfToday - 1), startOfToday))
        // Старше двух недель кривая спрашивается, только если её так и не получили.
        val old = stored(listOf(20), updatedAt = 0) + stored(listOf(1))
        assertEquals(days(listOf(0, 2, 3, 4)), curveDates(today, old, startOfToday))
    }
}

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
import kotlinx.coroutines.CoroutineScope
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

/** Синхронизация с Garmin на фейковом API: что попадает в базу и чего там не затирается. */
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

    /** Сервер Garmin с заранее известными ответами; считает запросы. */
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
        var activityRequests = 0
        var fileRequests = 0
        /** Вызовов адреса сна — по одному на каждое окно дат. */
        var windowRequests = 0
        var dayHeartRateRequests = 0
        val heartRateDates = ArrayList<LocalDate>()
        var totalRequests = 0
        val dayRanges = ArrayList<Pair<LocalDate, LocalDate>>()

        private fun count(method: String) {
            totalRequests++
            failure?.let { throw it }
            failures[method]?.let { throw it }
        }

        private fun inRange(date: LocalDate, from: LocalDate, to: LocalDate) = date in from..to

        override suspend fun activities(from: LocalDate, to: LocalDate): List<GarminActivity> {
            count("activities")
            activityRequests++
            val zone = ZoneId.systemDefault()
            return activities.filter { inRange(Instant.ofEpochMilli(it.start).atZone(zone).toLocalDate(), from, to) }
        }

        override suspend fun activityFile(id: Long): ByteArray? {
            count("activityFile")
            fileRequests++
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
            windowRequests++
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
            dayHeartRateRequests++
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
    private val now = System.currentTimeMillis()
    private val min = 60_000L

    private val today: LocalDate get() = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate()

    @Before fun setUp() {
        context.getSharedPreferences("garmin", Context.MODE_PRIVATE).edit().clear().commit()
        settings = AppSettings(context)
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        repo = Repository(db, CoroutineScope(Dispatchers.Unconfined))
        // Фоновая работа не планируется: в тестах она не нужна, а WorkManager тут не запущен.
        sync = GarminSync(
            context, repo, CoroutineScope(Dispatchers.Unconfined), settings, secrets, { api },
            schedule = { scheduled++ }, cancel = { cancelled++ },
        )
    }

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
        val before = api.totalRequests
        sync.syncIfDue(now + 10 * min)
        assertEquals(before, api.totalRequests)
        sync.syncIfDue(now + 16 * min)
        assertTrue(api.totalRequests > before)
    }

    @Test fun syncsWhenDueOnly() = runBlocking {
        workout(startMin = -70, endMin = -10)
        assertTrue(sync.connect("my-key", now))
        val after = api.totalRequests
        sync.syncIfDue(now + 30 * min)
        assertEquals(after, api.totalRequests)
        sync.syncIfDue(now + 61 * min)
        assertTrue(api.totalRequests > after)
        // Отключение снимает автосинхронизацию и удаляет ключ; данные остаются.
        sync.disconnect()
        assertFalse(sync.state.value.connected)
        assertEquals(1, cancelled)
        assertFalse(secrets.values.containsKey(GarminAuth.KEY_KEY))
        val off = api.totalRequests
        sync.syncIfDue(now + 5 * 60 * min)
        assertEquals(off, api.totalRequests)
        assertEquals(1, db.dao().allWorkouts().size)
    }

    /** Максимум пульса берётся из зон Garmin, пока пользователь не задаст свой. */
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

    /** Файл появляется в Garmin Connect с опозданием: спустя несколько часов неудачное скачивание проверяется снова. */
    @Test fun missingFileIsRecheckedLater() = runBlocking {
        val id = workout(startMin = -70, endMin = -10)
        api.activities += activity(startMin = -72, lengthMin = 65)
        val start = now / 1000 * 1000 - 72 * min

        assertTrue(sync.connect("my-key", now))
        assertEquals(1, api.fileRequests)

        api.files[12345678901L] = fitFileWithHeartRate(start, listOf(120, 125))
        // Через два часа файл всё ещё не запрашивается, через семь — уже на месте.
        assertTrue(sync.syncNow(now + 2 * 60 * min))
        assertEquals(1, api.fileRequests)
        assertTrue(sync.syncNow(now + 7 * 60 * min))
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
        context.getSharedPreferences("garmin", Context.MODE_PRIVATE).edit().putBoolean("has_key", true).commit()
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
        val restored = GarminSync(context, repo, CoroutineScope(Dispatchers.Unconfined), settings, secrets, { guarded })

        assertTrue(restored.state.value.connected)
        assertFalse(restored.syncNow(now))

        assertFalse(restored.state.value.connected)
        assertEquals(GarminError.KEY, restored.state.value.errorKind)
        // Ключа нет — и в сеть с ним не ходят.
        assertEquals(0, api.totalRequests)
        restored.syncIfDue(now + 60 * min)
        assertEquals(0, api.totalRequests)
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
        assertTrue(sync.syncNow(now + 61 * min))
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
        assertEquals(GarminCounts(days = 2, nights = 1, curves = 8), sync.state.value.counts)

        // История читается с года назад окнами по 28 дней, а последние 3 дня — каждый раз.
        val first = today.minusDays(365)
        fun window(back: Long) = first.plusDays(back) to first.plusDays(back + 27)
        assertEquals(listOf(window(0), window(28), window(56), window(84), today.minusDays(3) to today), api.dayRanges)
        api.dayRanges.clear()
        sync.syncNow(now + 61 * min)
        assertEquals(listOf(window(112), window(140), window(168), window(196), today.minusDays(3) to today), api.dayRanges)
        // Того же дня не становится два.
        assertEquals(2, db.dao().allHealthDays().size)
    }

    /** Часы куплены недавно: пустые окна истории проходятся по четыре за синхронизацию, а не по два. */
    @Test fun emptyHistoryWindowsAreSkippedFaster() = runBlocking {
        api.days += day(today, steps = 8123)
        assertTrue(sync.connect("my-key", now))
        // Одно окно с данными (последние дни) и четыре пустых в начале истории.
        assertEquals(5, api.windowRequests)
        val first = today.minusDays(365)
        fun window(back: Long) = first.plusDays(back) to first.plusDays(back + 27)
        assertEquals(listOf(window(0), window(28), window(56), window(84)), api.dayRanges.take(4))
        api.dayRanges.clear()
        sync.syncNow(now + 61 * min)
        assertEquals(listOf(window(112), window(140), window(168), window(196), today.minusDays(3) to today), api.dayRanges)
    }

    /** Окна с данными стоят дороже пустых: за синхронизацию их не больше двух, остальное — в следующий раз. */
    @Test fun windowsWithDataAreLimitedPerSync() = runBlocking {
        val first = today.minusDays(365)
        // Данные есть в первом и в третьем окне истории: после третьего окна синхронизация останавливается.
        api.days += day(first.plusDays(5), steps = 5000)
        api.days += day(first.plusDays(70), steps = 6000)
        assertTrue(sync.connect("my-key", now))
        fun window(back: Long) = first.plusDays(back) to first.plusDays(back + 27)
        assertEquals(listOf(window(0), window(28), window(56), today.minusDays(3) to today), api.dayRanges)
        api.dayRanges.clear()
        sync.syncNow(now + 61 * min)
        // Дальше данных нет: четвёртое окно и ещё три пустых, затем — последние дни.
        assertEquals(listOf(window(84), window(112), window(140), window(168), today.minusDays(3) to today), api.dayRanges)
    }

    /** Сбой адреса — не пустое окно: иначе время сбоя выпало бы из истории. */
    @Test fun failedWindowIsNotSkippedAsEmpty() = runBlocking {
        api.failures["daily"] = GarminHttpException(500, "oops")
        assertTrue(sync.connect("my-key", now))
        // Два окна с предупреждением (как с данными) и последние дни — а не четыре «пустых».
        assertEquals(3, api.windowRequests)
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
        assertEquals(GarminCounts(curves = 8), sync.state.value.counts)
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
        // Восемь кривых пульса за день сюда же не входят — считаются отдельно.
        assertEquals(9, sync.state.value.counts.curves)
    }

    /** Пульс за сутки стоит отдельного запроса: не больше восьми дней за синхронизацию, сегодня — каждый раз. */
    @Test fun dayHeartRateIsLimitedPerSync() = runBlocking {
        val noon = today.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        api.heartRate[today] = listOf(noon to 70, noon + 60_000L to 72)

        assertTrue(sync.connect("my-key", now))

        assertEquals((0 until 8).map { today.minusDays(it.toLong()) }, api.heartRateDates)
        val curve = db.dao().dayCurves(CURVE_DAY_HR).first { it.date == today.toString() }
        assertEquals(60_000, curve.stepMs)
        assertEquals(70, curve.toSeries().at(noon))
        assertEquals(72, curve.toSeries().at(noon + 60_000L))
        assertNull(curve.toSeries().at(noon + 6 * 60_000L))
        // Дни без пульса запомнены пустыми кривыми — чтобы не спрашивать их снова.
        val curves = db.dao().dayCurves(CURVE_DAY_HR)
        assertEquals(7, curves.count { it.isEmpty })
        assertEquals(8, curves.size)
        assertEquals(8, sync.state.value.counts.curves)

        // В тот же день — сегодня и следующие дни истории, которых ещё не было.
        api.heartRateDates.clear()
        sync.syncNow(now + 61 * min)
        assertEquals(listOf(today) + (8..14).map { today.minusDays(it.toLong()) }, api.heartRateDates)
        assertEquals(15, db.dao().dayCurves(CURVE_DAY_HR).size)

        // На следующие сутки вся история получена: сегодня и последние две недели, в лимит влезает восемь дней.
        api.heartRateDates.clear()
        sync.syncNow(now + 25 * 60 * min)
        val tomorrow = today.plusDays(1)
        assertEquals(listOf(tomorrow) + (0..6).map { today.minusDays(it.toLong()) }, api.heartRateDates)
    }

    /** Ошибка одного адреса не мешает перечитыванию: сводка дня при сбое просто повторится. */
    @Test fun detailFailureDoesNotStopOtherDays() = runBlocking {
        api.failures["dayDetail"] = GarminHttpException(500, "oops")
        assertTrue(sync.connect("my-key", now))
        // Восемь дат по два запроса; день сводки не сломал пульс.
        assertEquals(8, api.dayHeartRateRequests)
        // Адрес один и тот же — предупреждение одно.
        assertEquals(1, sync.state.value.warnings.size)
        assertEquals(8, db.dao().dayCurves(CURVE_DAY_HR).size)
    }

    /** Окна истории идут от первого непрочитанного дня до дня перед перечитываемыми, не больше двух за раз. */
    @Test fun historyWindowsMoveForward() {
        fun window(back: Long, length: Long) = today.minusDays(back) to today.minusDays(back - length)
        assertEquals(listOf(window(365, 27), window(337, 27)), historyWindows(null, today))
        assertEquals(listOf(window(40, 27), window(12, 8)), historyWindows(today.minusDays(40), today))
        assertEquals(listOf(window(12, 8)), historyWindows(today.minusDays(12), today))
        // Остался день перед перечитываемыми — окно в один день; дальше окон нет.
        assertEquals(listOf(window(4, 0)), historyWindows(today.minusDays(4), today))
        assertTrue(historyWindows(today.minusDays(3), today).isEmpty())
        assertTrue(historyWindows(today.minusDays(1), today).isEmpty())
    }

    /**
     * Пульс за сутки: сегодня — всегда, последние две недели — раз в сутки, старее — пока
     * кривая не получена; за одну синхронизацию не больше восьми дней.
     */
    @Test fun curveDatesAreLimited() {
        val startOfToday = today.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        fun stored(backs: List<Int>, updatedAt: Long = startOfToday + 1): Map<String, DayCurveEntity> =
            backs.associate { back ->
                val date = today.minusDays(back.toLong()).toString()
                date to DayCurveEntity(date, CURVE_DAY_HR, 0, 60_000, "", updatedAt)
            }
        fun days(backs: List<Int>) = backs.map { today.minusDays(it.toLong()) }

        assertEquals(days((0..7).toList()), curveDates(today, emptyMap(), startOfToday))
        // Последние семь дней свежие — дальше идут те, которых ещё не получали.
        assertEquals(days(listOf(0, 8, 9, 10, 11, 12, 13, 14)), curveDates(today, stored((1..7).toList()), startOfToday))
        // Получены вчера — вся неделя перечитывается, но в лимит не влезает.
        assertEquals(days((0..7).toList()), curveDates(today, stored((1..7).toList(), startOfToday - 1), startOfToday))
        // Старше двух недель кривая спрашивается, только если её так и не получили.
        val old = stored(listOf(20), updatedAt = 0) + stored(listOf(1))
        assertEquals(days(listOf(0, 2, 3, 4, 5, 6, 7, 8)), curveDates(today, old, startOfToday))
    }
}

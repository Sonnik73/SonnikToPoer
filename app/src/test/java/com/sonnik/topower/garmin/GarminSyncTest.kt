package com.sonnik.topower.garmin

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sonnik.topower.data.AppDatabase
import com.sonnik.topower.data.AppSettings
import com.sonnik.topower.data.ExerciseEntity
import com.sonnik.topower.data.Repository
import com.sonnik.topower.data.toSeries
import com.sonnik.topower.data.SetEntity
import com.sonnik.topower.data.WorkoutEntity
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
        val days = ArrayList<GarminDay>()
        val nights = ArrayList<GarminSleep>()
        /** Файлы тренировок (FIT) по id активности; остальных у «сервера» нет. */
        val files = HashMap<Long, ByteArray>()
        var failure: Exception? = null
        var fileFailure: Exception? = null
        var activityRequests = 0
        var fileRequests = 0
        var totalRequests = 0
        val dayRanges = ArrayList<Pair<LocalDate, LocalDate>>()

        private fun count() {
            totalRequests++
            failure?.let { throw it }
        }

        override suspend fun activities(from: LocalDate, to: LocalDate): List<GarminActivity> {
            count()
            activityRequests++
            val zone = ZoneId.systemDefault()
            return activities.filter {
                Instant.ofEpochMilli(it.start).atZone(zone).toLocalDate().let { d -> d >= from && d <= to }
            }
        }

        override suspend fun activityFile(id: Long): ByteArray? {
            count()
            fileRequests++
            fileFailure?.let { throw it }
            return files[id]
        }

        override suspend fun daily(from: LocalDate, to: LocalDate): List<GarminDay> {
            count()
            dayRanges += from to to
            return days.filter { it.date >= from && it.date <= to }
        }

        override suspend fun sleep(from: LocalDate, to: LocalDate): List<GarminSleep> {
            count()
            return nights.filter { it.date >= from && it.date <= to }
        }

        override suspend fun hrv(from: LocalDate, to: LocalDate): List<GarminHrv> {
            count()
            return emptyList()
        }

        override suspend fun hrZones(): GarminHrZones? {
            count()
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

    /** Ключ принят, тренировка привязана, данные с часов заполнились сами. */
    @Test fun connectLinksWorkoutAndFillsWatchData() = runBlocking {
        val id = workout(startMin = -70, endMin = -10)
        api.activities += activity(startMin = -72, lengthMin = 65)
        api.activities += activity(startMin = -3000, lengthMin = 40)

        assertTrue(sync.connect("  my-key  ", now))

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
        // Привязанная тренировка больше не ищется в Garmin.
        assertTrue(db.dao().unlinkedFinishedWorkouts(0).none { it.id == id })
        sync.syncNow(now + 2 * 60 * min)
        assertEquals(1, api.activityRequests)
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

    /** Тренировки старше трёх месяцев больше не ищутся: активность в Garmin появляется за минуты. */
    @Test fun oldWorkoutsAreNotLookedUp() = runBlocking {
        workout(startMin = -200 * 24 * 60, endMin = -200 * 24 * 60 + 50)
        assertTrue(sync.connect("my-key", now))
        assertEquals(0, api.activityRequests)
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

    /** Сон и дневные показатели складываются по дням; при следующей синхронизации читаются только новые дни. */
    @Test fun daysAreMergedAndResumed() = runBlocking {
        val yesterday = today.minusDays(1)
        api.days += GarminDay(today, steps = 8123, restingHr = 54, avgStress = 27, bodyBatteryMax = 93, bodyBatteryEnd = 31, activeKcal = 420)
        api.days += GarminDay(yesterday, steps = 6400, restingHr = 56, avgStress = 31, bodyBatteryMax = 88, bodyBatteryEnd = 40, activeKcal = 300)
        api.nights += GarminSleep(today, start = 1L, end = 2L, sleepSec = 26100, deepSec = 5400, lightSec = 14400, remSec = 6300, awakeSec = 1500, napSec = 0, score = 84)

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

        // Впервые читается 30 дней двумя окнами; затем — только «сегодня».
        api.dayRanges.clear()
        sync.syncNow(now + 61 * min)
        assertEquals(listOf(today to today), api.dayRanges)
        // Того же дня не становится два.
        assertEquals(2, db.dao().allHealthDays().size)
    }
}

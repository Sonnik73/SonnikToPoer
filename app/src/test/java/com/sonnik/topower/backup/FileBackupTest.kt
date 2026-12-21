package com.sonnik.topower.backup

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sonnik.topower.data.AppDatabase
import com.sonnik.topower.data.BackupCodec
import com.sonnik.topower.data.BackupFile
import com.sonnik.topower.data.InvalidBackupException
import com.sonnik.topower.data.MeasurementEntity
import com.sonnik.topower.data.ExerciseEntity
import com.sonnik.topower.data.Repository
import com.sonnik.topower.ecosystem.EcosystemChanges
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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

/** Файлы в памяти вместо Google Диска. */
private class MemoryIo : FileIo {
    val files = mutableMapOf<Uri, ByteArray>()
    var writes = 0
    var denied = false
    var breaks = 0
    var truncateOnce = false
    override suspend fun read(uri: Uri) = files[uri]
    override suspend fun write(uri: Uri, bytes: ByteArray) {
        if (denied) throw SecurityException("revoked")
        if (breaks > 0) {
            breaks--
            files[uri] = bytes.copyOf(bytes.size / 2)
            throw java.io.IOException("storage full")
        }
        files[uri] = if (truncateOnce) bytes.copyOf(20) else bytes
        truncateOnce = false
        writes++
    }
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class FileBackupTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private val io = MemoryIo()
    private val uri = Uri.parse("content://com.google.android.apps.docs.storage/document/acc%3D1%3Bdoc%3D42")

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        repo = Repository(db, CoroutineScope(Dispatchers.Unconfined))
        io.files[uri] = byteArrayOf() // Только что созданный документ
    }

    @After fun tearDown() = db.close()

    private fun text() = io.files.getValue(uri).toString(Charsets.UTF_8)

    @Test fun writesBackupOnlyWhenDataChanged() = runBlocking {
        db.dao().insertExercises(listOf(ExerciseEntity(name = "Жим")))
        val backup = FileBackup(context, repo, io)
        assertTrue(backup.write()) // не подключён — нечего делать
        assertEquals(0, io.writes)

        backup.attach(uri)
        assertTrue(backup.state.value.enabled)
        assertTrue(backup.write(now = 10_000L)) // первая запись — всегда
        assertTrue(text().contains("Жим"))
        assertEquals(10_000L, backup.state.value.lastAt)

        EcosystemChanges.onDataChanged(context, now = 5_000L) // изменение раньше записи
        backup.write(now = 11_000L)
        assertEquals(1, io.writes)
        EcosystemChanges.onDataChanged(context, now = 12_000L)
        backup.write(now = 13_000L)
        assertEquals(2, io.writes)
        backup.write(force = true, now = 14_000L)
        assertEquals(3, io.writes)
        // Правка шаблонов или инвентаря тоже требует новой копии.
        EcosystemChanges.onOtherDataChanged(context, now = 15_000L)
        backup.write(now = 16_000L)
        assertEquals(4, io.writes)
    }

    @Test fun lostAccessIsReported() = runBlocking {
        val backup = FileBackup(context, repo, io)
        backup.attach(uri)
        io.denied = true
        assertFalse(backup.write(force = true))
        assertTrue(backup.state.value.error!!.isNotBlank())
        io.denied = false
        assertTrue(backup.write(force = true))
        assertNull(backup.state.value.error)
    }

    @Test fun existingFileCanBeRestored() = runBlocking {
        db.dao().insertExercises(listOf(ExerciseEntity(name = "С прежнего телефона")))
        val old = FileBackup(context, repo, io)
        old.attach(uri)
        old.write(force = true)

        db.dao().clearExercises()
        val fresh = FileBackup(context, repo, io)
        val found = fresh.readBackup(uri)
        assertTrue(db.dao().allExercises().isEmpty())
        repo.importBackup(found)
        assertEquals(listOf("С прежнего телефона"), db.dao().allExercises().map { it.name })
    }

    @Test fun unreadableAndIncompatibleFilesAreNeverOverwritten() = runBlocking {
        val backup = FileBackup(context, repo, io)
        val newer = BackupCodec.encode(BackupFile(formatVersion = 999))
        for (contents in listOf("not json", "{}", newer)) {
            io.files[uri] = contents.toByteArray()
            assertTrue(runCatching { backup.readBackup(uri) }.exceptionOrNull() is InvalidBackupException)
            assertFalse(backup.state.value.enabled)
            // Даже если документ уже был подключён, запись должна остановиться.
            backup.attach(uri)
            assertFalse(backup.write(force = true))
            assertEquals(contents, text())
            backup.detach()
        }
        io.files.remove(uri)
        assertTrue(runCatching { backup.readBackup(uri) }.isFailure)
        backup.attach(uri)
        assertFalse(backup.write(force = true))
        assertEquals(0, io.writes)
    }

    @Test fun emptyFileIsWritableOnlyOnCreation() = runBlocking {
        val backup = FileBackup(context, repo, io)
        assertTrue(runCatching { backup.readBackup(uri) }.exceptionOrNull() is InvalidBackupException)
        backup.attach(uri)
        assertTrue(backup.write(force = true))
        io.files[uri] = byteArrayOf() // Провайдер вернул пустой документ при следующем чтении.
        val restarted = FileBackup(context, repo, io)
        assertFalse(restarted.write(force = true))
        assertEquals(1, io.writes)
        assertTrue(text().isEmpty())
    }

    @Test fun backupWithMeasurementsOnlyIsOfferedForRestore() = runBlocking {
        val backup = FileBackup(context, repo, io)
        val only = MeasurementEntity(takenAt = 10, part = "CHEST", valueCm = 91.0)
        io.files[uri] = BackupCodec.encode(BackupFile(measurements = listOf(only))).toByteArray()
        val found = backup.readBackup(uri)
        assertEquals(listOf(only), found.measurements)
        repo.importBackup(found)
        backup.attach(uri, restored = true)
        assertTrue(backup.write())
        assertEquals(0, io.writes)
        assertEquals(listOf(only), db.dao().allMeasurements())
    }

    @Test fun validChangeFromAnotherDeviceStopsEvenForcedWritesUntilApproved() = runBlocking {
        val backup = FileBackup(context, repo, io)
        backup.attach(uri)
        assertTrue(backup.write(now = 1000))
        val shared = BackupCodec.decode(text())
        val external = shared.copy(exercises = listOf(ExerciseEntity(name = "Other phone")))
        io.files[uri] = BackupCodec.encode(external).toByteArray()
        db.dao().insertExercises(listOf(ExerciseEntity(name = "Local")))
        EcosystemChanges.onDataChanged(context, now = 2000)
        val restarted = FileBackup(context, repo, io)
        assertFalse(restarted.write(now = 3000))
        assertFalse(restarted.write(force = true))
        assertEquals(external, restarted.readBackup(uri))
        assertEquals(1000L, restarted.state.value.lastAt)
        val (_, approved) = restarted.preview(uri)
        restarted.attach(uri, approved = approved)
        io.files[uri] = BackupCodec.encode(shared).toByteArray() // Смена после предпросмотра.
        assertFalse(restarted.write(force = true))
        restarted.attach(uri, approved = restarted.preview(uri).second)
        assertTrue(restarted.write(force = true))
        assertEquals("Local", restarted.readBackup(uri).exercises.single().name)
        assertEquals(shared, restarted.previous.read())
    }

    @Test fun interruptedAndSilentShortWritesRollBackAndRetry() = runBlocking {
        val backup = FileBackup(context, repo, io)
        backup.attach(uri)
        db.dao().insertExercises(listOf(ExerciseEntity(name = "Keep")))
        assertTrue(backup.write(now = 1000))
        val saved = backup.readBackup(uri)
        db.dao().insertExercises(listOf(ExerciseEntity(name = "New")))
        EcosystemChanges.onDataChanged(context, now = 2000)
        io.breaks = 1
        assertFalse(backup.write(now = 3000))
        assertEquals(saved, backup.readBackup(uri))
        io.truncateOnce = true
        assertFalse(backup.write(now = 4000))
        assertEquals(saved, backup.readBackup(uri))
        assertEquals(1000L, backup.state.value.lastAt)
        assertTrue(backup.write(now = 5000))
        assertEquals(2, backup.readBackup(uri).exercises.size)
        assertEquals(saved, backup.previous.read())
    }

    @Test fun persistentFailureLeavesARecoverableLocalFileAfterRestart() = runBlocking {
        val backup = FileBackup(context, repo, io)
        backup.attach(uri)
        assertTrue(backup.write(now = 1000))
        val saved = backup.readBackup(uri)
        db.dao().insertExercises(listOf(ExerciseEntity(name = "Local")))
        io.breaks = 3
        assertFalse(backup.write(force = true))
        val restarted = FileBackup(context, repo, io)
        assertFalse(restarted.write(force = true))
        assertEquals(saved, restarted.previous.read())
        assertEquals(1, db.dao().allExercises().size)
        restarted.previous.delete()
        assertFalse(restarted.previous.available.value)
    }

    @Test fun legacyConnectionWithoutFingerprintRequiresReview() = runBlocking {
        val original = BackupCodec.encode(BackupFile())
        io.files[uri] = original.toByteArray()
        val prefs = context.getSharedPreferences("file_backup", Context.MODE_PRIVATE)
        prefs.edit().clear().putString("uri", uri.toString()).putLong("last_at", 1000).apply()
        val upgraded = FileBackup(context, repo, io)
        assertFalse(upgraded.write(force = true))
        assertEquals(original, text())
        upgraded.attach(uri, restored = true, approved = upgraded.preview(uri).second)
        assertTrue(upgraded.write(force = true))
    }

    @Test fun detachForgetsFile() {
        val backup = FileBackup(context, repo, io)
        backup.attach(uri)
        backup.detach()
        assertFalse(backup.state.value.enabled)
        assertFalse(FileBackup(context, repo, io).state.value.enabled)
    }
}

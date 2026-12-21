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
    override suspend fun read(uri: Uri) = files[uri]
    override suspend fun write(uri: Uri, bytes: ByteArray) {
        if (denied) throw SecurityException("revoked")
        files[uri] = bytes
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

    @Test fun detachForgetsFile() {
        val backup = FileBackup(context, repo, io)
        backup.attach(uri)
        backup.detach()
        assertFalse(backup.state.value.enabled)
        assertFalse(FileBackup(context, repo, io).state.value.enabled)
    }
}

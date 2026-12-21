package com.sonnik.topower.data

import org.junit.Assert.*
import org.junit.Test

class ProtectedBackupTest {
    private val password = "Тренировка 🏋 1".toCharArray()
    private val backup = BackupFile(exercises = listOf(ExerciseEntity(name = "Личная запись")))
    private val json = BackupCodec.encode(backup)

    @Test fun roundTripWithUnicodeAndFreshSalt() {
        val first = ProtectedBackup.seal(json, password)
        assertTrue(ProtectedBackup.matches(first))
        assertFalse(ProtectedBackup.matches(json.toByteArray()))
        assertFalse(first.decodeToString().contains("Личная запись"))
        assertFalse(first.contentEquals(ProtectedBackup.seal(json, password)))
        assertEquals(backup, ProtectedBackup.open(first, password))
    }

    @Test fun refusesWrongPasswordBrokenFileAndInvalidLog() {
        val file = ProtectedBackup.seal(json, password)
        assertTrue(runCatching { ProtectedBackup.open(file, "другой пароль".toCharArray()) }.isFailure)
        file[file.lastIndex] = (file.last().toInt() xor 1).toByte()
        assertTrue(runCatching { ProtectedBackup.open(file, password) }.isFailure)
        assertTrue(runCatching { ProtectedBackup.open(file.copyOf(20), password) }.isFailure)
        val invalid = ProtectedBackup.seal("{}", password)
        assertTrue(runCatching { ProtectedBackup.open(invalid, password) }.exceptionOrNull() is InvalidBackupException)
    }

    @Test fun rejectsShortOrBlankPasswords() {
        for (weak in listOf("123456789", "            ")) {
            assertTrue(runCatching { ProtectedBackup.seal(json, weak.toCharArray()) }.isFailure)
        }
    }
}

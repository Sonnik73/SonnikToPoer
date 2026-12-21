package com.sonnik.topower.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Одна локальная копия перед импортом. Хранится в noBackupFilesDir и не уходит в облако. */
class RestorePoint(private val file: File) {
    private val _available = MutableStateFlow(file.isFile)
    val available = _available.asStateFlow()

    suspend fun read(): BackupFile = withContext(Dispatchers.IO) {
        BackupCodec.decode(file.readText())
    }

    /** Вызывается на потоке транзакции Room. Ошибка записи должна прервать импорт. */
    @Synchronized
    internal fun save(json: String) {
        val temp = File(file.parentFile, file.name + ".tmp")
        try {
            temp.outputStream().use {
                it.write(json.toByteArray())
                it.fd.sync()
            }
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            _available.value = true
        } finally {
            temp.delete()
        }
    }

    suspend fun delete() = withContext(Dispatchers.IO) {
        synchronized(this@RestorePoint) {
            Files.deleteIfExists(file.toPath())
            _available.value = false
        }
    }
}

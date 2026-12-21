package com.sonnik.topower.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.sonnik.topower.R
import com.sonnik.topower.data.BackupCodec
import com.sonnik.topower.data.BackupFile
import com.sonnik.topower.data.InvalidBackupException
import com.sonnik.topower.data.Repository
import com.sonnik.topower.ecosystem.EcosystemChanges
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException

/** Копия одним файлом: где он и как прошла последняя запись. */
data class FileBackupState(val uri: String? = null, val lastAt: Long = 0L, val error: String? = null) {
    val enabled: Boolean get() = uri != null
}

/** Чтение и запись файла по адресу из системного окна — в тестах подменяется. */
interface FileIo {
    suspend fun read(uri: Uri): ByteArray?
    suspend fun write(uri: Uri, bytes: ByteArray)
}

/** Файл через ContentResolver: Google Диск, «Файлы», карта памяти — что выбрали в окне «Сохранить в…». */
class ResolverFileIo(private val context: Context) : FileIo {
    override suspend fun read(uri: Uri): ByteArray? = withContext(Dispatchers.IO) {
        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
    }

    override suspend fun write(uri: Uri, bytes: ByteArray) = withContext(Dispatchers.IO) {
        // «wt» — перезаписать целиком; не все хранилища его понимают, тогда обычная запись.
        val out = runCatching { context.contentResolver.openOutputStream(uri, "wt") }.getOrNull()
            ?: context.contentResolver.openOutputStream(uri, "w")
            ?: throw FileNotFoundException(uri.toString())
        out.use { it.write(bytes) }
    }
}

/**
 * Копия одним JSON-файлом, как хранение файлом в Pin: файл создаётся через системное окно «Сохранить в…»
 * (например, на Google Диске), и приложение само перезаписывает его после изменений. Вход в Google
 * и Google Cloud не нужны — в облако файл отправляет приложение Диска. Формат — тот же, что «Сохранить в файл».
 */
class FileBackup(
    private val context: Context,
    private val repository: Repository,
    private val io: FileIo = ResolverFileIo(context),
) {
    private val prefs = context.getSharedPreferences("file_backup", Context.MODE_PRIVATE)
    private val lock = Mutex()

    private val _state = MutableStateFlow(
        FileBackupState(prefs.getString(KEY_URI, null), prefs.getLong(KEY_LAST, 0L), prefs.getString(KEY_ERROR, null))
    )
    val state: StateFlow<FileBackupState> = _state.asStateFlow()

    @Synchronized
    private fun update(change: (FileBackupState) -> FileBackupState) {
        val s = change(_state.value)
        prefs.edit().putString(KEY_URI, s.uri).putLong(KEY_LAST, s.lastAt).putString(KEY_ERROR, s.error).apply()
        _state.value = s
    }

    /** Запоминает выбранный файл; доступ к нему сохраняется и после перезапуска телефона. */
    fun attach(uri: Uri, restored: Boolean = false) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching { context.contentResolver.takePersistableUriPermission(uri, flags) }
        update { FileBackupState(uri = uri.toString(), lastAt = if (restored) System.currentTimeMillis() else 0L) }
    }

    /** Перестаёт писать в файл. Сам файл остаётся. */
    fun detach() {
        _state.value.uri?.let { u ->
            runCatching {
                context.contentResolver.releasePersistableUriPermission(
                    Uri.parse(u),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
        }
        update { FileBackupState() }
    }

    /**
     * Записывает копию в файл, если данные менялись после прошлой записи (или [force]).
     * false — не удалось, причина в [state].
     */
    suspend fun write(force: Boolean = false, now: Long = System.currentTimeMillis()): Boolean = lock.withLock {
        val s = _state.value
        val uri = s.uri?.let(Uri::parse) ?: return@withLock true
        if (!force && s.lastAt != 0L && !BackupPolicy.autoDue(s.lastAt, EcosystemChanges.lastBackupDataChangedAt(context))) {
            return@withLock true
        }
        try {
            // Файл на Диске мог измениться на другом устройстве после подключения.
            // Проверяем до открытия на запись, которое само по себе обнуляет содержимое.
            val bytes = io.read(uri) ?: throw FileNotFoundException()
            if (s.lastAt != 0L || bytes.isNotEmpty()) decode(bytes)
            val snapshot = repository.exportBackup().toByteArray(Charsets.UTF_8)
            if (_state.value !== s) return@withLock false
            io.write(uri, snapshot)
            update { if (it === s) it.copy(lastAt = now, error = null) else it }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val message = when (e) {
                is InvalidBackupException -> context.getString(R.string.backup_invalid)
                is SecurityException, is FileNotFoundException -> context.getString(R.string.file_backup_no_access)
                else -> e.message ?: e.javaClass.simpleName
            }
            update { if (it === s) it.copy(error = message) else it }
            false
        }
    }

    /** Открытие существующего файла всегда требует читаемой копии, включая копии без тренировок. */
    suspend fun readBackup(uri: Uri): BackupFile =
        decode(io.read(uri) ?: throw FileNotFoundException())

    private suspend fun decode(bytes: ByteArray): BackupFile = withContext(Dispatchers.Default) {
        BackupCodec.decode(bytes.toString(Charsets.UTF_8))
    }

    private companion object {
        const val KEY_URI = "uri"
        const val KEY_LAST = "last_at"
        const val KEY_ERROR = "error"
    }
}

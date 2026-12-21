package com.sonnik.topower.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.sonnik.topower.R
import com.sonnik.topower.data.BackupCodec
import com.sonnik.topower.data.BackupFile
import com.sonnik.topower.data.InvalidBackupException
import com.sonnik.topower.data.Repository
import com.sonnik.topower.data.RestorePoint
import java.security.MessageDigest
import java.util.Base64
import kotlinx.coroutines.NonCancellable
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
data class FileBackupState(
    val uri: String? = null,
    val lastAt: Long = 0L,
    val error: String? = null,
    val fingerprint: String? = null,
) {
    val enabled: Boolean get() = uri != null
    val needsAttention: Boolean get() = enabled && (error != null || fingerprint == null)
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
    val previous = RestorePoint(context.noBackupFilesDir.resolve("before-file-write.json"))

    private fun fingerprint(bytes: ByteArray): String =
        Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(bytes))

    /** Отпечаток именно тех байтов, которые пользователь проверил в предпросмотре. */
    suspend fun preview(uri: Uri): Pair<BackupFile, String> = withContext(Dispatchers.IO) {
        val bytes = io.read(uri) ?: throw FileNotFoundException()
        decode(bytes) to fingerprint(bytes)
    }

    private val _state = MutableStateFlow(
        FileBackupState(prefs.getString(KEY_URI, null), prefs.getLong(KEY_LAST, 0L), prefs.getString(KEY_ERROR, null),
            prefs.getString(KEY_FINGERPRINT, null))
    )
    val state: StateFlow<FileBackupState> = _state.asStateFlow()

    @Synchronized
    private fun update(change: (FileBackupState) -> FileBackupState) {
        val s = change(_state.value)
        prefs.edit().putString(KEY_URI, s.uri).putLong(KEY_LAST, s.lastAt).putString(KEY_ERROR, s.error)
            .putString(KEY_FINGERPRINT, s.fingerprint).apply()
        _state.value = s
    }

    /** Запоминает выбранный файл; доступ к нему сохраняется и после перезапуска телефона. */
    fun attach(uri: Uri, restored: Boolean = false, approved: String? = null) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching { context.contentResolver.takePersistableUriPermission(uri, flags) }
        val expected = approved ?: if (restored) null else fingerprint(byteArrayOf())
        update { FileBackupState(uri.toString(), if (restored) System.currentTimeMillis() else 0L, fingerprint = expected) }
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
            withContext(Dispatchers.IO) {
                val snapshot = repository.exportBackup().toByteArray(Charsets.UTF_8)
                val before = io.read(uri) ?: throw FileNotFoundException()
                // Файлы из старых версий без отпечатка тоже требуют подтверждения.
                if (s.fingerprint == null || fingerprint(before) != s.fingerprint) throw FileChanged()
                if (before.isNotEmpty()) {
                    decode(before)
                    // Не трогаем внешний файл, если не удалось надёжно сохранить прежний.
                    previous.save(before.toString(Charsets.UTF_8))
                }
                // Пока писали локальную копию, мог прийти ответ от облачного провайдера.
                if (!before.contentEquals(io.read(uri))) throw FileChanged()
                if (_state.value !== s) return@withContext false
                val next = fingerprint(snapshot)
                withContext(NonCancellable) {
                    replaceAndVerify(uri, before, snapshot)
                    update { if (it === s) it.copy(lastAt = now, error = null, fingerprint = next) else it }
                    true
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val message = when (e) {
                is FileChanged -> context.getString(R.string.file_backup_conflict)
                is InvalidBackupException -> context.getString(R.string.backup_invalid)
                is SecurityException, is FileNotFoundException -> context.getString(R.string.file_backup_no_access)
                else -> context.getString(R.string.file_backup_write_failed)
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

    private class FileChanged : Exception()

    /** У SAF нет общей атомарной замены. Восстанавливаем только узнаваемый обрыв нашей записи. */
    private suspend fun replaceAndVerify(uri: Uri, before: ByteArray, snapshot: ByteArray) {
        try {
            io.write(uri, snapshot)
            if (!snapshot.contentEquals(io.read(uri))) throw java.io.IOException()
        } catch (failure: Exception) {
            val current = runCatching { io.read(uri) }.getOrNull()
            if (current != null && current.contentEquals(snapshot)) return
            if (before.isNotEmpty() && current != null && current.size < snapshot.size &&
                !current.contentEquals(before) && current.indices.all { current[it] == snapshot[it] }
            ) {
                // Если хранилище по-прежнему недоступно, в настройках остаётся локальная копия.
                runCatching { io.write(uri, before) }
            }
            throw failure
        }
    }

    private companion object {
        const val KEY_FINGERPRINT = "fingerprint"
        const val KEY_URI = "uri"
        const val KEY_LAST = "last_at"
        const val KEY_ERROR = "error"
    }
}

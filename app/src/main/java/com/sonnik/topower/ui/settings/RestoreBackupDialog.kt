package com.sonnik.topower.ui.settings

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.sonnik.topower.R
import com.sonnik.topower.SonnikApp
import com.sonnik.topower.data.BackupCounts
import com.sonnik.topower.data.BackupFile
import com.sonnik.topower.data.InvalidBackupException
import com.sonnik.topower.ui.LocalRepository
import com.sonnik.topower.ui.common.ConfirmDialog
import com.sonnik.topower.ui.common.formatDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Выбор файла с одинаковой проверкой и отменой в настройках и при первом запуске. */
@Composable
internal fun rememberBackupPicker(): () -> Unit {
    val app = LocalContext.current.applicationContext as SonnikApp
    var pending by remember { mutableStateOf<Uri?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { pending = it }
    pending?.let { uri ->
        RestoreBackupDialog(load = { app.fileBackup.readBackup(uri) }, onDismiss = { pending = null })
    }
    return { launcher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }
}

/** Один предпросмотр для импорта, подключения файла, Google Диска и возврата к прежним данным. */
@Composable
internal fun RestoreBackupDialog(
    load: suspend () -> BackupFile,
    onDismiss: () -> Unit,
    onRestored: () -> Unit = {},
    onOverwrite: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val repo = LocalRepository.current
    val scope = rememberCoroutineScope()
    var preview by remember { mutableStateOf<Pair<BackupFile, BackupCounts>?>(null) }
    var error by remember { mutableStateOf<Int?>(null) }
    var restoring by remember { mutableStateOf(false) }
    var confirmOverwrite by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        try {
            preview = load() to repo.dao.backupCounts()
        } catch (e: CancellationException) {
            throw e
        } catch (e: InvalidBackupException) {
            error = R.string.backup_invalid
        } catch (e: Exception) {
            error = R.string.backup_unreadable
        }
    }

    error?.let { message ->
        AlertDialog(
            onDismissRequest = onDismiss,
            text = { Text(stringResource(message)) },
            confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ok)) } },
        )
        return
    }
    val ready = preview
    if (ready == null || restoring) {
        AlertDialog(
            onDismissRequest = { if (!restoring) onDismiss() },
            title = { Text(stringResource(if (restoring) R.string.backup_restoring else R.string.backup_checking)) },
            icon = { CircularProgressIndicator() },
            confirmButton = {
                if (!restoring) TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            },
        )
        return
    }
    if (confirmOverwrite && onOverwrite != null) {
        ConfirmDialog(
            title = stringResource(R.string.file_backup_overwrite),
            text = stringResource(R.string.file_backup_overwrite_confirm),
            confirmText = stringResource(R.string.file_backup_overwrite),
            onConfirm = {
                onOverwrite()
                onDismiss()
            },
            onDismiss = { confirmOverwrite = false },
        )
        return
    }
    val (backup, current) = ready
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.import_confirm_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(
                    R.string.import_confirm_text, formatDateTime(backup.exportedAt),
                    backup.workouts.size, backup.measurements.size, current.workouts, current.measurements,
                ))
                if (onOverwrite != null) {
                    Text(stringResource(R.string.file_backup_restore_hint))
                    TextButton(onClick = { confirmOverwrite = true }) { Text(stringResource(R.string.file_backup_overwrite)) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (restoring) return@TextButton
                restoring = true
                scope.launch(Dispatchers.Main.immediate) {
                    try {
                        repo.importBackup(backup)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error = R.string.backup_restore_failed
                        return@launch
                    }
                    onRestored()
                    Toast.makeText(context, R.string.import_done, Toast.LENGTH_LONG).show()
                    onDismiss()
                }
            }) { Text(stringResource(R.string.file_backup_restore)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

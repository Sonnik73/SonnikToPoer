package com.sonnik.topower.ui.settings

import android.net.Uri
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sonnik.topower.R
import com.sonnik.topower.backup.ResolverFileIo
import com.sonnik.topower.data.BackupCodec
import com.sonnik.topower.data.BackupFile
import com.sonnik.topower.data.ProtectedBackup
import com.sonnik.topower.ui.LocalRepository
import com.sonnik.topower.ui.share.fileTimestamp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException

/** При уходе в системный выбор файла сохраняем в памяти только готовый шифротекст. */
internal class PendingExport : ViewModel() {
    var bytes: ByteArray? = null
}

@Composable
internal fun ProtectedExportButton() {
    val context = LocalContext.current
    val repo = LocalRepository.current
    val pending: PendingExport = viewModel(LocalActivity.current as ComponentActivity)
    var ask by remember { mutableStateOf(false) }
    val create = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        val bytes = pending.bytes
        pending.bytes = null
        if (uri == null) return@rememberLauncherForActivityResult
        repo.launch {
            val result = try {
                checkNotNull(bytes)
                val io = ResolverFileIo(context.applicationContext)
                io.write(uri, bytes)
                check(bytes.contentEquals(io.read(uri)))
                R.string.export_done
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                R.string.protected_save_error
            }
            Toast.makeText(context.applicationContext, result, Toast.LENGTH_LONG).show()
        }
    }
    OutlinedButton(onClick = { ask = true }, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.protected_export))
    }
    if (ask) PasswordDialog(creating = true, dismiss = { ask = false }) { password ->
        val json = repo.exportBackup()
        pending.bytes = withContext(Dispatchers.Default) { ProtectedBackup.seal(json, password) }
        try {
            create.launch("SonnikToPower-${fileTimestamp()}.stp")
            ask = false
        } catch (e: Exception) {
            pending.bytes = null
            throw e
        }
    }
}

@Composable
internal fun ImportPreview(uri: Uri, dismiss: () -> Unit) {
    val context = LocalContext.current
    var encrypted by remember(uri) { mutableStateOf<ByteArray?>(null) }
    var decoded by remember(uri) { mutableStateOf<BackupFile?>(null) }
    var failure by remember(uri) { mutableStateOf<Exception?>(null) }
    LaunchedEffect(uri) {
        try {
            val bytes = ResolverFileIo(context).read(uri) ?: throw FileNotFoundException()
            if (ProtectedBackup.matches(bytes)) encrypted = bytes
            else decoded = withContext(Dispatchers.Default) { BackupCodec.decode(bytes.toString(Charsets.UTF_8)) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = e
        }
    }
    val bytes = encrypted
    when {
        decoded != null || failure != null -> RestoreBackupDialog(
            load = { decoded ?: throw checkNotNull(failure) }, onDismiss = dismiss,
        )
        bytes != null -> PasswordDialog(creating = false, dismiss = dismiss) { password ->
            decoded = withContext(Dispatchers.Default) { ProtectedBackup.open(bytes, password) }
            encrypted = null
        }
        else -> AlertDialog(
            onDismissRequest = dismiss,
            title = { Text(stringResource(R.string.backup_checking)) },
            icon = { CircularProgressIndicator() },
            confirmButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun PasswordDialog(creating: Boolean, dismiss: () -> Unit, run: suspend (CharArray) -> Unit) {
    // Значения не попадут в сохранённое состояние Activity.
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val mismatch = creating && repeat.isNotEmpty() && password != repeat
    val ready = password.isNotBlank() && (!creating || (password.length >= ProtectedBackup.MIN_LENGTH && password == repeat))
    Dialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn, usePlatformDefaultWidth = false),
        onDismissRequest = { if (!busy) dismiss() },
    ) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(
                Modifier.safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    stringResource(if (creating) R.string.protected_export else R.string.protected_unlock),
                    style = MaterialTheme.typography.headlineSmall,
                )
                if (creating) Text(stringResource(R.string.protected_hint, ProtectedBackup.MIN_LENGTH))
                PasswordField(password, R.string.protected_password, !busy) { password = it; failed = false }
                if (creating) PasswordField(repeat, R.string.protected_repeat, !busy) { repeat = it; failed = false }
                if (mismatch || failed) Text(
                    stringResource(when {
                        mismatch -> R.string.protected_mismatch
                        creating -> R.string.protected_save_error
                        else -> R.string.protected_open_error
                    }),
                    color = MaterialTheme.colorScheme.error,
                )
                if (busy) CircularProgressIndicator()
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(enabled = !busy, onClick = dismiss) { Text(stringResource(R.string.cancel)) }
                    TextButton(enabled = ready && !busy, onClick = {
                        if (busy) return@TextButton
                        busy = true
                        failed = false
                        scope.launch {
                            val chars = password.toCharArray()
                            try {
                                run(chars)
                                password = ""
                                repeat = ""
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                failed = true
                            } finally {
                                chars.fill('\u0000')
                                busy = false
                            }
                        }
                    }) { Text(stringResource(if (creating) R.string.save else R.string.protected_unlock)) }
                }
            }
        }
    }
}

@Composable
private fun PasswordField(text: String, label: Int, enabled: Boolean, change: (String) -> Unit) {
    OutlinedTextField(
        value = text,
        onValueChange = change,
        enabled = enabled,
        label = { Text(stringResource(label)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        visualTransformation = remember { PasswordVisualTransformation() },
        modifier = Modifier.fillMaxWidth(),
    )
}

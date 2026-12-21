package com.sonnik.topower.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.app.NotificationManagerCompat
import com.sonnik.topower.Flavor
import com.sonnik.topower.R
import com.sonnik.topower.SonnikApp
import com.sonnik.topower.backup.DriveBackupState
import com.sonnik.topower.backup.FileBackupState

/** Только версия, тип сборки и состояния функций. Не добавлять сюда ошибки, пути и логи. */
internal fun diagnosticReport(
    version: String, api: Int, notifications: Boolean, file: FileBackupState, drive: DriveBackupState,
): String {
    fun status(enabled: Boolean, error: Boolean, last: Long) = when {
        !enabled -> "off"
        error -> "check"
        last == 0L -> "pending"
        else -> "ok"
    }
    return listOfNotNull(
        "SonnikToPower ${version.takeIf { it.matches(Regex("[0-9]+[.][0-9]+")) } ?: "?"} ${if (Flavor.GARMIN) "full" else "fdroid"}",
        "Android API $api",
        "Notifications ${if (notifications) "on" else "off"}",
        "File backup ${status(file.enabled, file.needsAttention, file.lastAt)}",
        if (Flavor.DRIVE_SIGN_IN) "Drive backup ${status(drive.connected, drive.lastError != null, drive.lastBackupAt)}" else null,
    ).joinToString("\n")
}

@Composable
internal fun DiagnosticsButton(app: SonnikApp, version: String) {
    val context = LocalContext.current
    var report by remember { mutableStateOf<String?>(null) }
    OutlinedButton(
        modifier = Modifier.fillMaxWidth(),
        onClick = {
            report = diagnosticReport(
                version, Build.VERSION.SDK_INT, NotificationManagerCompat.from(context).areNotificationsEnabled(),
                app.fileBackup.state.value, app.driveBackup.state.value,
            )
        },
    ) { Text(stringResource(R.string.diagnostics)) }
    report?.let { text ->
        AlertDialog(
            onDismissRequest = { report = null },
            title = { Text(stringResource(R.string.diagnostics)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.diagnostics_hint))
                    Text("\n$text")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("SonnikToPower", text))
                    report = null
                }) { Text(stringResource(R.string.diagnostics_copy)) }
            },
            dismissButton = { TextButton(onClick = { report = null }) { Text(stringResource(R.string.close)) } },
        )
    }
}

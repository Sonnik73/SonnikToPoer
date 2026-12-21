package com.sonnik.topower.ui.settings

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonnik.topower.R
import com.sonnik.topower.SonnikApp
import com.sonnik.topower.domain.parseInt
import com.sonnik.topower.garmin.GARMIN_KEY_PAGE_URL
import com.sonnik.topower.garmin.GarminError
import com.sonnik.topower.ui.LocalAppSettings
import com.sonnik.topower.ui.common.NumberField
import com.sonnik.topower.ui.common.SectionCard
import com.sonnik.topower.ui.common.formatDateTime
import com.sonnik.topower.ui.common.CardHeading
import kotlinx.coroutines.launch

/**
 * Синхронизация с Garmin Connect: ключ Personal API, данные тренировок подтягиваются сами,
 * в фоне и по кнопке.
 */
@Composable
fun GarminSettings() {
    val context = LocalContext.current
    val sync = (context.applicationContext as SonnikApp).garmin
    val settings = LocalAppSettings.current
    val state by sync.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var enteringKey by remember { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current
    val doneText = stringResource(R.string.garmin_sync_done)
    val failedText = stringResource(R.string.garmin_sync_failed)

    SectionCard {
        CardHeading(stringResource(R.string.garmin_title))
        Text(stringResource(R.string.garmin_description), style = MaterialTheme.typography.bodyMedium)
        if (!state.connected) {
            OutlinedButton(onClick = { enteringKey = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.garmin_enter_key))
            }
            TextButton(onClick = { runCatching { uriHandler.openUri(GARMIN_KEY_PAGE_URL) } }) {
                Text(stringResource(R.string.garmin_open_key_page))
            }
            return@SectionCard
        }
        Text(
            when {
                state.running -> stringResource(R.string.garmin_syncing)
                state.lastError != null -> stringResource(R.string.garmin_error, state.lastError!!)
                state.lastSyncAt == 0L -> stringResource(R.string.garmin_never)
                else -> stringResource(R.string.garmin_last, formatDateTime(state.lastSyncAt), state.linkedWorkouts)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = if (state.lastError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
        state.errorDetail?.let {
            // Чем Garmin ответил на «слишком много запросов» — по этому подбирают паузу.
            Text(
                stringResource(R.string.garmin_error_detail, it),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (state.lastSyncAt != 0L) {
            Text(
                stringResource(R.string.garmin_received, state.counts.days, state.counts.nights, state.counts.activities, state.counts.curves),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            stringResource(R.string.garmin_requests, state.requestsToday, state.requestLimit),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (state.warnings.isNotEmpty()) {
            // Адрес, на котором сервер отказал: остальные данные за синхронизацию получены.
            Text(
                stringResource(R.string.garmin_warnings_title),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
            state.warnings.forEach { warning ->
                Text(
                    "• " + warning,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(
            stringResource(R.string.garmin_auto_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // Дневной предел и пауза — для автомата: кнопка синхронизирует и поверх них.
        val limited = state.errorKind == GarminError.RATE_LIMIT || state.errorKind == GarminError.BUDGET
        Button(
            onClick = {
                scope.launch {
                    val ok = sync.syncNow(manual = true)
                    val after = sync.state.value
                    val limitedNow = after.errorKind == GarminError.RATE_LIMIT || after.errorKind == GarminError.BUDGET
                    // Из-за предела или отказа не вышло — так и говорим, а не общее «не удалось».
                    toast(context, if (ok) doneText else if (limitedNow) after.lastError ?: failedText else failedText)
                }
            },
            enabled = !state.running,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(if (limited) R.string.garmin_sync_anyway else R.string.garmin_sync_now)) }
        if (state.errorKind == GarminError.KEY) {
            OutlinedButton(onClick = { enteringKey = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.garmin_replace_key))
            }
        }
        MaxHeartRateField(settings.maxHeartRate.collectAsStateWithLifecycle().value, onSave = settings::setMaxHeartRate)
        TextButton(onClick = { sync.disconnect() }) { Text(stringResource(R.string.garmin_disconnect)) }
    }

    if (enteringKey) {
        KeyDialog(
            onDismiss = { enteringKey = false },
            onSave = { key ->
                scope.launch {
                    val ok = sync.connect(key)
                    toast(context, context.getString(if (ok) R.string.garmin_connected else R.string.garmin_key_rejected))
                    enteringKey = false
                }
            },
        )
    }
}

/** Максимум пульса: сохраняется по мере ввода, пустое поле — брать из Garmin. */
@Composable
private fun MaxHeartRateField(value: Int?, onSave: (Int?) -> Unit) {
    var text by remember(value) { mutableStateOf(value?.toString().orEmpty()) }
    NumberField(
        value = text,
        onValueChange = {
            text = it
            onSave(parseInt(it)?.takeIf { v -> v in MIN_MAX_HR..MAX_MAX_HR })
        },
        label = stringResource(R.string.garmin_max_hr),
        modifier = Modifier.fillMaxWidth(),
        supportingText = stringResource(R.string.garmin_max_hr_hint),
        decimal = false,
    )
}

private const val MIN_MAX_HR = 100
private const val MAX_MAX_HR = 250

/** Ввод ключа: поле скрытое, вставка из буфера обмена работает как обычно. */
@Composable
private fun KeyDialog(onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var key by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.garmin_key_label)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.garmin_key_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    label = { Text(stringResource(R.string.garmin_key_label)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(key) }, enabled = key.isNotBlank()) {
                Text(stringResource(R.string.garmin_key_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

private fun toast(context: android.content.Context, text: String) =
    Toast.makeText(context, text, Toast.LENGTH_LONG).show()

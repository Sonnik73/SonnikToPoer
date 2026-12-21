package com.sonnik.topower.ui.settings

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonnik.topower.Flavor
import com.sonnik.topower.LocalDeviceAuth
import com.sonnik.topower.LockAction
import com.sonnik.topower.R
import com.sonnik.topower.SonnikApp
import com.sonnik.topower.ui.common.SectionCard
import com.sonnik.topower.ui.common.CardHeading
import kotlinx.coroutines.CancellationException

@Composable
internal fun PrivacySettings(app: SonnikApp) {
    val sync by app.garmin.state.collectAsStateWithLifecycle()
    val counts by remember(app) { app.repository.dao.observeWatchCounts() }.collectAsStateWithLifecycle(null)
    var details by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var erasing by remember { mutableStateOf(false) }
    SectionCard {
        CardHeading(stringResource(R.string.privacy_title))
        val auth = LocalDeviceAuth.current
        val locked by app.settings.lockEnabled.collectAsStateWithLifecycle()
        OutlinedButton(
            onClick = { auth?.request(if (locked) LockAction.DISABLE else LockAction.ENABLE) },
            enabled = auth != null, modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(if (locked) R.string.lock_disable else R.string.lock_enable)) }
        Text(stringResource(R.string.lock_hint), style = MaterialTheme.typography.bodySmall)
        Text(stringResource(R.string.privacy_transfer), style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(onClick = { details = true }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.privacy_more))
        }
        counts?.let {
            Text(stringResource(R.string.privacy_counts, it.days, it.activities, it.curves), style = MaterialTheme.typography.bodySmall)
        }
        TextButton(onClick = { confirm = true }, enabled = !sync.running && !erasing) {
            Text(
                stringResource(when {
                    erasing -> R.string.watch_erasing
                    sync.running -> R.string.garmin_syncing
                    else -> R.string.watch_erase
                }),
                color = if (erasing || sync.running) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
            )
        }
    }

    if (details) {
        AlertDialog(
            onDismissRequest = { details = false },
            title = { Text(stringResource(R.string.privacy_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.privacy_local))
                    Text(stringResource(if (Flavor.GARMIN) R.string.privacy_full else R.string.privacy_offline))
                    Text(stringResource(R.string.privacy_copies))
                    Text(stringResource(R.string.privacy_watches))
                }
            },
            confirmButton = { TextButton(onClick = { details = false }) { Text(stringResource(R.string.close)) } },
        )
    }

    if (confirm) {
        // При повторном открытии итоги с ручным вводом снова защищены.
        var summaries by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.watch_erase_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.watch_erase_scope))
                    Text(stringResource(R.string.watch_erase_copies))
                    Row(
                        Modifier.fillMaxWidth().toggleable(summaries, role = Role.Checkbox, onValueChange = { summaries = it }),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Checkbox(checked = summaries, onCheckedChange = null)
                        Text(stringResource(R.string.watch_erase_summaries))
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !erasing && !sync.running,
                    onClick = {
                        val includeSummaries = summaries
                        confirm = false
                        erasing = true
                        // Завершаем очистку и при уходе из настроек.
                        app.repository.launch {
                            val message = try {
                                app.garmin.eraseWatchData(includeSummaries)
                                R.string.watch_erased
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                R.string.watch_erase_failed
                            } finally {
                                erasing = false
                            }
                            Toast.makeText(app, message, Toast.LENGTH_LONG).show()
                        }
                    },
                ) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

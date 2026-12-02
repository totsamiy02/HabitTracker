package com.yaroslav.habittracker.settings

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yaroslav.habittracker.R
import com.yaroslav.habittracker.ui.Panel
import com.yaroslav.habittracker.ui.ScreenContent
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
internal fun AutomaticBackupScreen(model: AutomaticBackup) {
    val status by model.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var picked by rememberSaveable { mutableStateOf<Uri?>(null) }
    var frequency by rememberSaveable(status.frequency) { mutableStateOf(status.frequency) }
    var saving by remember { mutableStateOf(false) }
    var message by rememberSaveable { mutableStateOf<Int?>(null) }
    val chooser = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { output ->
        if (output.resultCode == Activity.RESULT_OK) {
            picked = output.data?.data?.takeIf { it.scheme == "content" && DocumentsContract.isTreeUri(it) }
            message = if (picked == null) R.string.auto_backup_settings_error else null
        }
    }
    val busy = saving || status.writing
    val folder = picked ?: status.folder
    val draftName = picked?.let { DocumentsContract.getTreeDocumentId(it).substringAfterLast('/').substringAfterLast(':') }
    val folderLabel = draftName ?: status.folderName
    ScreenContent {
        Panel(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(stringResource(R.string.auto_backup_frequency), style = MaterialTheme.typography.titleMedium)
                for (choice in BackupFrequency.entries) {
                    FilterChip(
                        selected = frequency == choice, onClick = { frequency = choice },
                        label = { Text(stringResource(choice.label)) }, enabled = !busy,
                    )
                }
                Text(stringResource(R.string.auto_backup_schedule_hint), style = MaterialTheme.typography.bodySmall)
            }
        }
        Panel(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(stringResource(R.string.auto_backup_folder), style = MaterialTheme.typography.titleMedium)
                Text(folderLabel ?: stringResource(R.string.auto_backup_unset))
                OutlinedButton(onClick = {
                    try {
                        chooser.launch(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                            .putExtra(Intent.EXTRA_LOCAL_ONLY, true)
                            .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION
                                or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION))
                    } catch (_: ActivityNotFoundException) {
                        message = R.string.auto_backup_settings_error
                    }
                }, modifier = Modifier.fillMaxWidth(), enabled = !busy) {
                    Text(stringResource(R.string.auto_backup_pick))
                }
            }
        }
        Text(stringResource(R.string.auto_backup_hint), style = MaterialTheme.typography.bodySmall)
        Button(onClick = {
            saving = true
            scope.launch {
                try {
                    val ok = model.configure(folder, frequency)
                    if (ok) picked = null
                    message = if (ok) R.string.auto_backup_saved else R.string.auto_backup_settings_error
                } finally {
                    saving = false
                }
            }
        }, modifier = Modifier.fillMaxWidth(), enabled = !busy && (frequency == BackupFrequency.Off || folder != null)) {
            Text(stringResource(R.string.save_changes))
        }
        if (status.folder != null) {
            OutlinedButton(onClick = {
                saving = true
                message = null
                scope.launch {
                    try {
                        val ok = model.createCopy(automatic = false)
                        message = if (ok) R.string.auto_backup_created else R.string.auto_backup_error
                    } finally {
                        saving = false
                    }
                }
            }, modifier = Modifier.fillMaxWidth(), enabled = !busy && picked == null && frequency == status.frequency) {
                Text(stringResource(if (status.writing) R.string.auto_backup_writing else R.string.auto_backup_now))
            }
        }
        if (status.lastCopy > 0) {
            val format = DateTimeFormatter.ofPattern("d MMMM, HH:mm", Locale.forLanguageTag("ru"))
            val time = Instant.ofEpochMilli(status.lastCopy).atZone(ZoneId.systemDefault()).format(format)
            Text(stringResource(R.string.auto_backup_last, time), style = MaterialTheme.typography.bodySmall)
        }
        if (status.failed && message != R.string.auto_backup_error) {
            Text(stringResource(R.string.auto_backup_error), color = MaterialTheme.colorScheme.error)
        }
        message?.let {
            Text(stringResource(it), color = if (it == R.string.auto_backup_settings_error || it == R.string.auto_backup_error)
                MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
        }
    }
}

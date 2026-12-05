package com.yaroslav.habittracker.planning

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.yaroslav.habittracker.HabitTrackerApplication
import com.yaroslav.habittracker.R
import com.yaroslav.habittracker.ui.Panel
import com.yaroslav.habittracker.ui.ScreenContent

@Composable
internal fun ReminderStatusScreen() {
    val context = LocalContext.current
    val app = context.applicationContext as HabitTrackerApplication
    var revision by remember { mutableIntStateOf(0) }
    var result by rememberSaveable { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(context) {
        ensureReminderChannel(context, ENTRY_REMINDER_CHANNEL)
        ensureReminderChannel(context, PLAN_REMINDER_CHANNEL)
        revision++
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { revision++ }
    val entriesAllowed = remember(context, revision) { remindersEnabled(context, ENTRY_REMINDER_CHANNEL) }
    val plansAllowed = remember(context, revision) { remindersEnabled(context, PLAN_REMINDER_CHANNEL) }
    val xiaomi = Build.MANUFACTURER.lowercase() in listOf("xiaomi", "redmi", "poco")

    ScreenContent {
        Panel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.reminders_channel), style = MaterialTheme.typography.titleMedium)
                if (entriesAllowed) Text(stringResource(R.string.reminders_enabled))
                else ReminderPermission(ENTRY_REMINDER_CHANNEL, showTiming = false)
                Button({ result = app.reminders.scheduleTest() }, enabled = entriesAllowed, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.reminders_test_button))
                }
                result?.let { scheduled ->
                    Text(stringResource(if (scheduled) R.string.reminders_test_scheduled else R.string.reminders_test_failed))
                }
            }
        }
        Panel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.plan_reminder_channel), style = MaterialTheme.typography.titleMedium)
                if (plansAllowed) Text(stringResource(R.string.reminders_enabled))
                else ReminderPermission(PLAN_REMINDER_CHANNEL, showTiming = false)
            }
        }
        Panel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ExactReminderPermission(context, showAllowed = true)
                if (xiaomi) {
                    Text(stringResource(R.string.reminders_xiaomi_help), style = MaterialTheme.typography.bodyMedium)
                    TextButton({
                        context.openReminderSetting(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                            .setData(Uri.fromParts("package", context.packageName, null)))
                    }) { Text(stringResource(R.string.reminders_app_settings)) }
                }
            }
        }
    }
}

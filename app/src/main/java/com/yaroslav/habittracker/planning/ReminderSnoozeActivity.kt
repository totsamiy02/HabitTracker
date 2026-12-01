package com.yaroslav.habittracker.planning

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.lifecycleScope
import com.yaroslav.habittracker.HabitTrackerApplication
import com.yaroslav.habittracker.R
import com.yaroslav.habittracker.ui.theme.HabitTrackerTheme
import java.time.ZonedDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class ReminderSnoozeActivity : ComponentActivity() {
    private var busy by mutableStateOf(false)
    private var failed by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ref = intent.takeIf { it.action == SNOOZE_ENTRY_REMINDER }?.data?.let(ReminderRef::parse)
        if (ref == null || ref.kind == EntryKind.Shift) {
            finish()
            return
        }
        val choices = SNOOZE_MINUTES.filter { ref.snoozeAllowed(it, ZonedDateTime.now()) }
        setContent {
            HabitTrackerTheme {
                AlertDialog(
                    onDismissRequest = { if (!busy) finish() },
                    title = { Text(stringResource(R.string.reminders_snooze)) },
                    text = {
                        Column {
                            for (minutes in choices) {
                                TextButton(onClick = { save(ref, minutes) }, enabled = !busy) {
                                    Text(stringResource(R.string.reminders_in_minutes, minutes))
                                }
                            }
                            if (choices.isEmpty() || failed) Text(stringResource(R.string.reminders_snooze_unavailable))
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { finish() }, enabled = !busy) {
                            Text(stringResource(R.string.cancel))
                        }
                    },
                )
            }
        }
    }

    private fun save(ref: ReminderRef, minutes: Int) {
        if (busy) return
        busy = true
        lifecycleScope.launch {
            try {
                if ((application as HabitTrackerApplication).reminders.snooze(ref, minutes)) finish()
                else failed = true
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                failed = true
            } finally {
                busy = false
            }
        }
    }
}

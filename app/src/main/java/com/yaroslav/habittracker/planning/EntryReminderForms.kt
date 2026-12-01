package com.yaroslav.habittracker.planning

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yaroslav.habittracker.R
import com.yaroslav.habittracker.calendar.PlanTimeDialog
import com.yaroslav.habittracker.calendar.calendarDateLabel
import com.yaroslav.habittracker.calendar.planClockLabel
import com.yaroslav.habittracker.habits.Habit
import com.yaroslav.habittracker.ui.Panel
import com.yaroslav.habittracker.ui.ScreenContent
import com.yaroslav.habittracker.work.SHIFT_REMINDER_LEADS
import com.yaroslav.habittracker.work.WorkShift
import java.time.LocalDate
import java.time.ZoneId

@Composable
internal fun ReminderSwitch(checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = change)
            .padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.reminders_title), fontWeight = FontWeight.SemiBold)
        Switch(checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
internal fun HabitReminderScreen(habit: Habit, busy: Boolean, save: (Int?) -> Unit) {
    var enabled by rememberSaveable(habit.id) { mutableStateOf(habit.reminderMinute != null) }
    var minute by rememberSaveable(habit.id) { mutableIntStateOf(habit.reminderMinute ?: 21 * 60) }
    var picker by rememberSaveable { mutableStateOf(false) }
    ScreenContent {
        Text(habit.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Panel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ReminderSwitch(enabled, !busy && !habit.archived) { enabled = it }
                if (enabled) {
                    OutlinedButton({ picker = true }, Modifier.fillMaxWidth(), enabled = !busy) {
                        Text(stringResource(R.string.reminders_when, planClockLabel(minute)))
                    }
                    Text(
                        stringResource(R.string.reminders_habit_schedule),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    ReminderPermission(ENTRY_REMINDER_CHANNEL)
                }
            }
        }
        Button({ save(minute.takeIf { enabled }) }, Modifier.fillMaxWidth(), enabled = !busy && !habit.archived) {
            Text(stringResource(R.string.save_changes))
        }
    }
    if (picker) PlanTimeDialog(minute, { picker = false }) {
        minute = it
        picker = false
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ShiftReminderDialog(
    shift: WorkShift,
    current: Int?,
    busy: Boolean,
    failed: Boolean,
    dismiss: () -> Unit,
    save: (Int?) -> Unit,
) {
    var enabled by rememberSaveable(shift.id) { mutableStateOf(current != null) }
    var lead by rememberSaveable(shift.id) { mutableIntStateOf(current ?: 30) }
    AlertDialog(
        onDismissRequest = { if (!busy) dismiss() },
        title = { Text(stringResource(R.string.reminders_shift_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(shift.title, fontWeight = FontWeight.SemiBold)
                ReminderSwitch(enabled, !busy) { enabled = it }
                if (enabled) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (value in SHIFT_REMINDER_LEADS) FilterChip(lead == value, { lead = value }, {
                            Text(stringResource(R.string.reminders_minutes_short, value))
                        }, enabled = !busy)
                    }
                    val start = shift.planned.startMinute
                    val notice = LocalDate.ofEpochDay(shift.day).atTime(start / 60, start % 60)
                        .atZone(ZoneId.systemDefault()).minusMinutes(lead.toLong())
                    Text(stringResource(
                        R.string.task_reminder_summary,
                        calendarDateLabel(notice.toLocalDate()), planClockLabel(notice.hour * 60 + notice.minute),
                    ))
                    ReminderPermission(ENTRY_REMINDER_CHANNEL)
                }
                if (failed) Text(stringResource(R.string.reminders_save_error), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(dismiss, enabled = !busy) { Text(stringResource(R.string.cancel)) } },
        confirmButton = {
            TextButton({ save(lead.takeIf { enabled }) }, enabled = !busy) { Text(stringResource(R.string.save_changes)) }
        },
    )
}

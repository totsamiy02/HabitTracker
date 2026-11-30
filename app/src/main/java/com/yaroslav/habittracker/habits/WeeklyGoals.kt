package com.yaroslav.habittracker.habits

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yaroslav.habittracker.R
import com.yaroslav.habittracker.ui.AppIcon
import com.yaroslav.habittracker.ui.Panel
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val shortDate = DateTimeFormatter.ofPattern("d MMMM", russianLocale)

@Composable
internal fun HabitActions(writing: Boolean, edit: () -> Unit, archive: () -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }, enabled = !writing) {
            AppIcon(R.drawable.ic_more, description = stringResource(R.string.habit_actions))
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.edit_habit)) }, onClick = {
                expanded = false
                edit()
            })
            DropdownMenuItem(text = { Text(stringResource(R.string.habit_archive_action)) }, onClick = {
                expanded = false
                confirm = true
            })
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.habit_archive_title)) },
            text = { Text(stringResource(R.string.habit_archive_hint)) },
            confirmButton = {
                TextButton({
                    confirm = false
                    archive()
                }, enabled = !writing) { Text(stringResource(R.string.habit_archive_confirm)) }
            },
            dismissButton = { TextButton({ confirm = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
internal fun WeeklyGoalLabel(progress: HabitProgress) {
    val goal = progress.habit.weeklyGoal ?: return
    Text(
        stringResource(R.string.habit_week_short, progress.weekCompletedDays.size, goal),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
internal fun WeeklyGoalCard(
    progress: HabitProgress,
    date: LocalDate,
    writing: Boolean,
    save: (Int?, () -> Unit) -> Unit,
) {
    val goal = progress.habit.weeklyGoal
    var editing by rememberSaveable(progress.habit.id) { mutableStateOf(false) }
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.habit_week_goal), Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                TextButton({ editing = true }, enabled = !writing) {
                    Text(stringResource(if (goal == null) R.string.habit_week_configure else R.string.calendar_edit))
                }
            }
            if (goal == null) {
                Text(stringResource(R.string.habit_week_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                val first = date.weekStart()
                Text(stringResource(R.string.habit_week_period, first.format(shortDate), first.plusDays(6).format(shortDate)),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (offset in 0L..6L) {
                        val day = first.plusDays(offset)
                        val completed = day.toEpochDay() in progress.weekCompletedDays
                        val description = stringResource(R.string.habit_week_day_state, day.format(shortDate),
                            stringResource(if (completed) R.string.habit_done else R.string.habit_week_day_empty))
                        Column(
                            Modifier.weight(1f).clearAndSetSemantics { contentDescription = description },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(stringResource(weekdayLabels[offset.toInt()]), style = MaterialTheme.typography.labelSmall)
                            val colors = MaterialTheme.colorScheme
                            Surface(
                                modifier = Modifier.fillMaxWidth().heightIn(min = 26.dp),
                                shape = RoundedCornerShape(8.dp),
                                color = if (completed) colors.primaryContainer else colors.surface,
                                border = BorderStroke(1.dp, if (day == date || completed) colors.primary else colors.outlineVariant),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    if (completed) AppIcon(R.drawable.ic_check, Modifier.heightIn(max = 18.dp))
                                }
                            }
                        }
                    }
                }
                val count = progress.weekCompletedDays.size
                LinearProgressIndicator(
                    progress = { (count.toFloat() / goal).coerceAtMost(1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
                val value = stringResource(R.string.habit_week_progress, count, goal)
                Text(if (count >= goal) stringResource(R.string.habit_week_met, value) else value,
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
    if (editing) {
        WeeklyGoalEditor(goal, writing, dismiss = { editing = false }) { value ->
            save(value) { editing = false }
        }
    }
}

@Composable
private fun WeeklyGoalEditor(goal: Int?, writing: Boolean, dismiss: () -> Unit, save: (Int?) -> Unit) {
    var enabled by rememberSaveable { mutableStateOf(goal != null) }
    var target by rememberSaveable { mutableIntStateOf(goal ?: 3) }
    AlertDialog(
        onDismissRequest = { if (!writing) dismiss() },
        title = { Text(stringResource(R.string.habit_week_goal)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val switchLabel = stringResource(R.string.habit_week_enable)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(switchLabel, Modifier.weight(1f))
                    Switch(enabled, { enabled = it }, enabled = !writing,
                        modifier = Modifier.semantics { contentDescription = switchLabel })
                }
                if (enabled) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically) {
                        val decrease = stringResource(R.string.habit_week_less)
                        FilledTonalIconButton({ target-- }, enabled = !writing && target > 1,
                            modifier = Modifier.semantics { contentDescription = decrease }) { Text("−") }
                        val unit = when (target) {
                            1 -> R.string.habit_week_target_one
                            in 2..4 -> R.string.habit_week_target_few
                            else -> R.string.habit_week_target_many
                        }
                        Text(stringResource(unit, target), fontWeight = FontWeight.SemiBold)
                        FilledTonalIconButton({ target++ }, enabled = !writing && target < 7) {
                            AppIcon(R.drawable.ic_add, description = stringResource(R.string.habit_week_more))
                        }
                    }
                }
                Text(stringResource(R.string.habit_week_hint), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton({ save(target.takeIf { enabled }) }, enabled = !writing) {
                Text(stringResource(R.string.save_changes))
            }
        },
        dismissButton = { TextButton(dismiss, enabled = !writing) { Text(stringResource(R.string.cancel)) } },
    )
}

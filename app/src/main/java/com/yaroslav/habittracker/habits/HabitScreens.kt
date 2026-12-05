package com.yaroslav.habittracker.habits

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.yaroslav.habittracker.R
import com.yaroslav.habittracker.calendar.planClockLabel
import com.yaroslav.habittracker.ui.AppIcon
import com.yaroslav.habittracker.ui.Panel
import com.yaroslav.habittracker.ui.ScreenContent
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val russianLocale: Locale = Locale.forLanguageTag("ru-RU")
private val historyFormat = DateTimeFormatter.ofPattern("d MMMM yyyy", russianLocale)

internal fun LocalDate.historyLabel(): String = format(historyFormat)



@Composable
internal fun AllHabitsScreen(
    state: HabitsState.Loaded,
    archived: Boolean,
    select: (Boolean) -> Unit,
    create: () -> Unit,
    open: (Long) -> Unit,
) {
    val shown = if (archived) state.habits.filter { it.habit.archived } else state.active
    ScreenContent {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!archived, { select(false) }, { Text(stringResource(R.string.habit_active_list)) },
                modifier = Modifier.weight(1f))
            FilterChip(archived, { select(true) }, { Text(stringResource(R.string.habit_archive)) },
                modifier = Modifier.weight(1f))
        }
        if (!archived) Button(create, Modifier.fillMaxWidth()) { Text(stringResource(R.string.create_habit)) }
        if (shown.isEmpty()) {
            Panel(Modifier.fillMaxWidth()) {
                Text(stringResource(if (archived) R.string.habit_archive_empty else R.string.habit_active_empty),
                    Modifier.padding(16.dp))
            }
        }
        for (progress in shown) {
            HabitCard(progress) { open(progress.habit.id) }
        }
    }
}

@Composable
internal fun FirstHabitCard(create: () -> Unit) {
    Panel(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Mosaic(0, Modifier.size(86.dp))
            Text(stringResource(R.string.first_habit), style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text(stringResource(R.string.first_habit_hint), textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(create, Modifier.fillMaxWidth()) { Text(stringResource(R.string.create_habit)) }
        }
    }
}

@Composable
private fun HabitCard(progress: HabitProgress, open: () -> Unit) {
    val layout = progress.mosaicLayout()
    Panel(Modifier.fillMaxWidth(), onClick = open) {
        Row(
            Modifier.fillMaxWidth().padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(progress.habit.name, style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold)
                if (progress.habit.archived) {
                    Text(stringResource(R.string.habit_archived), color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    HabitDayProgress(progress)
                    WeeklyGoalLabel(progress)
                }
                Text(
                    stringResource(R.string.mosaic_progress, progress.completedDays, layout.capacity),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Mosaic(progress.completedDays, Modifier.size(60.dp), layout = layout)
            AppIcon(R.drawable.ic_next, Modifier.size(18.dp))
        }
    }
}

@Composable
internal fun HabitDayProgress(progress: HabitProgress) {
    val target = progress.habit.targetMinutes
    if (progress.missedToday) {
        Text(stringResource(R.string.habit_missed), color = MaterialTheme.colorScheme.error,
            fontWeight = FontWeight.SemiBold)
    } else if (target == null) {
        Text(
            stringResource(if (progress.completedToday) R.string.habit_done else R.string.habit_pending),
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold,
        )
    } else {
        Text(stringResource(R.string.time_progress, progress.todayMillis / 60_000L, target),
            color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
        LinearProgressIndicator(
            progress = { (progress.todayMillis.toDouble() / (target * 60_000L)).toFloat().coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun BulkMarkScreen(state: HabitsState.Loaded, writing: Boolean, save: (Set<Long>) -> Unit) {
    var selected by rememberSaveable { mutableStateOf(longArrayOf()) }
    val candidates = state.scheduled.filter { it.habit.canMarkSimply && !it.completedToday }
    val eligible = candidates.map { it.habit.id }.toSet()
    val valid = selected.filter { it in eligible }.toSet()
    ScreenContent {
        Text(stringResource(R.string.bulk_hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (candidates.isEmpty()) Text(stringResource(R.string.no_habits_today))
        for (progress in candidates) {
            val id = progress.habit.id
            val checked = id in valid
            Panel(Modifier.fillMaxWidth(), onClick = {
                if (!writing) selected = (if (checked) selected.filter { it != id }
                    else selected.toList() + id).toLongArray()
            }) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Checkbox(checked = checked, onCheckedChange = null)
                    Column {
                        Text(progress.habit.name, fontWeight = FontWeight.SemiBold)
                        Text(stringResource(R.string.mosaic_progress, progress.completedDays,
                            progress.mosaicLayout().capacity), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        Button({ save(valid) }, Modifier.fillMaxWidth(), enabled = valid.isNotEmpty() && !writing) {
            Text(pluralStringResource(R.plurals.bulk_action, valid.size, valid.size))
        }
    }
}

@Composable
internal fun HabitDetailsScreen(
    progress: HabitProgress,
    date: LocalDate,
    writing: Boolean,
    restore: () -> Unit,
    saveWeekly: (Int?, () -> Unit) -> Unit,
    changeMosaic: () -> Unit,
    arrangeMosaic: () -> Unit,
    editCell: (Long, Long?, Boolean) -> Unit,
    flexibleSettings: () -> Unit,
    editPause: (Long?) -> Unit,
    cancelPause: (Long) -> Unit,
    recordQuantity: (Int, Boolean) -> Unit,
    markFallback: (Boolean) -> Unit,
    changeReminder: () -> Unit,
    markToday: () -> Unit,
    undoToday: () -> Unit,
    setMissed: (Boolean) -> Unit,
    markPast: () -> Unit,
    openTimer: () -> Unit,
    addTime: () -> Unit,
    history: () -> Unit,
) {
    val habit = progress.habit
    val timed = habit.targetMinutes != null
    val archived = habit.archived
    val paused = progress.pauseToday != null
    val canEdit = !archived && !writing
    val canMark = !archived && !paused && !progress.completedToday && !progress.missedToday
    val layout = remember(progress, canMark) { progress.mosaicLayout(allowNext = canMark) }

    fun tap(cell: Long, missed: Boolean) {
        val existing = layout.markAt(cell)
        if (existing != null && progress.canClearMosaicDay(existing) ||
            existing == null && canMark && (missed || habit.canMarkSimply)
        ) {
            editCell(cell, existing?.day, missed)
        }
    }

    ScreenContent {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(habit.name, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
            if (habit.description.isNotBlank()) {
                Text(habit.description, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                if (archived) stringResource(R.string.habit_archived) else scheduleLabel(habit.weekdays),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!archived) {
                HabitActionTile(R.drawable.ic_calendar, stringResource(R.string.habit_another_date), Modifier.weight(1f), canEdit, markPast)
            }
            HabitActionTile(R.drawable.ic_today, stringResource(R.string.habit_history), Modifier.weight(1f), true, history)
        }

        Panel(Modifier.fillMaxWidth()) {
            Column(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.mosaic), style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold)
                        Text(
                            stringResource(habit.mosaicPattern.title),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!archived) {
                        TextButton(onClick = changeMosaic, enabled = canEdit) {
                            Text(stringResource(R.string.mosaic_pattern_action))
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.mosaic_grid_size, layout.side, layout.side),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(stringResource(R.string.mosaic_progress, progress.completedDays, layout.capacity),
                        fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary)
                }
                Mosaic(
                    completedDays = progress.completedDays,
                    modifier = Modifier.widthIn(max = minOf(51.dp * layout.side, 400.dp)).fillMaxWidth(),
                    highlightNext = canMark && habit.canMarkSimply,
                    emphasizeDay = progress.today.takeIf { progress.completedToday },
                    onMarkToday = markToday.takeIf { canEdit && canMark && habit.canMarkSimply },
                    layout = layout,
                    onCellTap = if (canEdit) { cell -> tap(cell, false) } else null,
                    onCellDoubleTap = if (canEdit) { cell -> tap(cell, true) } else null,
                )
                if (!archived) {
                    Text(
                        stringResource(if (habit.canMarkSimply) R.string.mosaic_gestures else R.string.mosaic_skip_gesture),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (!progress.mosaicDays.isNullOrEmpty()) {
                        TextButton(arrangeMosaic, enabled = canEdit) { Text(stringResource(R.string.mosaic_arrange)) }
                    }
                }
            }
        }

        if (archived) {
            Text(stringResource(R.string.habit_archive_summary), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(restore, Modifier.fillMaxWidth(), enabled = !writing) { Text(stringResource(R.string.habit_archive_restore)) }
        } else {
            if (!paused) {
                if (timed || progress.completedToday || progress.missedToday) HabitDayProgress(progress)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (timed) {
                        Button(openTimer, Modifier.weight(1f)) { Text(stringResource(R.string.timer_start_from_habit)) }
                    } else if (habit.canMarkSimply && !progress.completedToday) {
                        Button(markToday, Modifier.weight(1f), enabled = canEdit) {
                            Text(stringResource(R.string.habit_mark_today))
                        }
                    }
                    if (progress.missedToday || !progress.completedToday) {
                        OutlinedButton({ setMissed(!progress.missedToday) }, Modifier.weight(1f), enabled = canEdit) {
                            Text(stringResource(if (progress.missedToday) R.string.habit_undo_missed else R.string.habit_mark_missed))
                        }
                    } else if (progress.today in progress.marks) {
                        OutlinedButton(undoToday, Modifier.weight(1f), enabled = canEdit) {
                            Text(stringResource(R.string.habit_undo))
                        }
                    }
                }
                if (timed) {
                    TextButton(addTime, Modifier.fillMaxWidth()) { Text(stringResource(R.string.add_time)) }
                }
                habit.quantityGoal?.let { HabitQuantityCard(progress, it, writing, recordQuantity) }
                habit.fallbackRule?.let { HabitFallbackCard(progress, it, writing, markFallback) }
            }
            WeeklyGoalCard(progress, date, writing, saveWeekly)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val minute = habit.reminderMinute
                HabitActionTile(
                    R.drawable.ic_timer_status,
                    if (minute == null) stringResource(R.string.reminders_title)
                    else stringResource(R.string.reminders_summary, planClockLabel(minute)),
                    Modifier.weight(1f), canEdit, changeReminder,
                )
                HabitActionTile(R.drawable.ic_settings, stringResource(R.string.habit_flex_settings),
                    Modifier.weight(1f), canEdit, flexibleSettings)
            }
            HabitPauseCard(progress, writing, editPause, cancelPause)
        }
    }
}

@Composable
private fun HabitActionTile(icon: Int, label: String, modifier: Modifier, enabled: Boolean, open: () -> Unit) {
    Surface(
        onClick = open,
        modifier = modifier,
        enabled = enabled,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(icon, Modifier.size(20.dp))
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

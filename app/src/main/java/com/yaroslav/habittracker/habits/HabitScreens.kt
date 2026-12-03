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
import androidx.compose.material3.FilledTonalButton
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
    if (target == null) {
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
    placeCell: (Long) -> Unit,
    flexibleSettings: () -> Unit,
    editPause: (Long?) -> Unit,
    cancelPause: (Long) -> Unit,
    recordQuantity: (Int, Boolean) -> Unit,
    markFallback: (Boolean) -> Unit,
    changeReminder: () -> Unit,
    markToday: () -> Unit,
    undoToday: () -> Unit,
    markPast: () -> Unit,
    openTimer: () -> Unit,
    addTime: () -> Unit,
    history: () -> Unit,
) {
    val timed = progress.habit.targetMinutes != null
    val archived = progress.habit.archived
    val paused = progress.pauseToday != null
    val simple = progress.habit.canMarkSimply
    val canChoose = !archived && !paused && simple && !progress.completedToday
    val layout = progress.mosaicLayout(allowNext = canChoose)

    ScreenContent {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(progress.habit.name, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
            if (progress.habit.description.isNotBlank()) {
                Text(progress.habit.description, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                if (archived) stringResource(R.string.habit_archived) else scheduleLabel(progress.habit.weekdays),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (archived) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                shape = RoundedCornerShape(16.dp),
            ) {
                Text(stringResource(R.string.habit_archive_summary), Modifier.padding(14.dp))
            }
        } else {
            if (timed && !paused) HabitDayProgress(progress)
            WeeklyGoalCard(progress, date, writing, saveWeekly)
            OutlinedButton(changeReminder, Modifier.fillMaxWidth(), enabled = !writing) {
                val minute = progress.habit.reminderMinute
                Text(if (minute == null) stringResource(R.string.reminders_title)
                    else stringResource(R.string.reminders_summary, planClockLabel(minute)))
            }
        }
        Panel(Modifier.fillMaxWidth()) {
            Column(
                Modifier.fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.mosaic),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            stringResource(progress.habit.mosaicPattern.title),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!archived) {
                        TextButton(onClick = changeMosaic, enabled = !writing) {
                            Text(stringResource(R.string.mosaic_change))
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        stringResource(R.string.mosaic_grid_size, layout.side, layout.side),
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        stringResource(R.string.mosaic_progress, progress.completedDays, layout.capacity),
                        fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Mosaic(
                    completedDays = progress.completedDays,
                    modifier = Modifier.widthIn(max = minOf(51.dp * layout.side, 400.dp)).fillMaxWidth(),
                    highlightNext = canChoose,
                    emphasizeLast = !archived && progress.completedToday,
                    onMarkToday = if (canChoose && !writing) markToday else null,
                    layout = layout,
                    onCellTap = if (canChoose && !writing) {
                        { cell -> if (layout.earningAt(cell) > progress.completedDays) placeCell(cell) }
                    } else null,
                )
                if (!archived && (progress.completedDays > 0 || canChoose)) {
                    TextButton(arrangeMosaic, enabled = !writing) { Text(stringResource(R.string.mosaic_arrange)) }
                }
            }
        }

        if (!archived && progress.completedToday) {
            Surface(
                Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
            ) {
                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(R.drawable.ic_check)
                    Text(stringResource(if (timed) R.string.habit_goal_met else R.string.habit_done_today),
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        fontWeight = FontWeight.SemiBold)
                }
            }
        }

        if (!archived && !paused) {
            progress.habit.quantityGoal?.let { HabitQuantityCard(progress, it, writing, recordQuantity) }
            progress.habit.fallbackRule?.let { HabitFallbackCard(progress, it, writing, markFallback) }
        }
        if (archived) {
            Button(restore, Modifier.fillMaxWidth(), enabled = !writing) { Text(stringResource(R.string.habit_archive_restore)) }
        } else if (paused) {
            HabitPauseCard(progress, writing, editPause, cancelPause)
        } else if (timed) {
            Button(openTimer, Modifier.fillMaxWidth()) { Text(stringResource(R.string.timer_start_from_habit)) }
            OutlinedButton(addTime, Modifier.fillMaxWidth()) { Text(stringResource(R.string.add_time)) }
        } else if (simple && progress.today in progress.marks) {
            OutlinedButton(undoToday, Modifier.fillMaxWidth(), enabled = !writing) {
                Text(stringResource(R.string.habit_undo))
            }
        } else if (canChoose) {
            if (layout.capacity > progress.completedDays) {
                Text(stringResource(R.string.mosaic_arrange_mark), Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Button(markToday, Modifier.fillMaxWidth(), enabled = !writing) {
                Text(stringResource(R.string.habit_mark_today))
            }
        }
        if (!archived) {
            OutlinedButton(markPast, Modifier.fillMaxWidth(), enabled = !writing) {
                Text(stringResource(R.string.habit_mark_past))
            }
            if (!paused) HabitPauseCard(progress, writing, editPause, cancelPause)
            OutlinedButton(flexibleSettings, Modifier.fillMaxWidth(), enabled = !writing) {
                Text(stringResource(R.string.habit_flex_settings))
            }
        }
        FilledTonalButton(history, Modifier.fillMaxWidth()) { Text(stringResource(R.string.habit_history)) }
    }
}

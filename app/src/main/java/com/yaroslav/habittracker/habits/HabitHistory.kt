package com.yaroslav.habittracker.habits

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.yaroslav.habittracker.R
import com.yaroslav.habittracker.timer.FocusSession
import com.yaroslav.habittracker.timer.MAX_SESSION_MINUTES
import com.yaroslav.habittracker.timer.clockText
import com.yaroslav.habittracker.ui.AppIcon
import com.yaroslav.habittracker.ui.Panel
import com.yaroslav.habittracker.ui.ScreenContent
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val hourFormat = DateTimeFormatter.ofPattern("HH:mm", russianLocale)

@Composable
internal fun HistoryScreen(
    progress: HabitProgress,
    today: LocalDate,
    writing: Boolean,
    changeMark: (LocalDate, Boolean, Long?) -> Unit,
    addTime: () -> Unit,
    editTime: (String) -> Unit,
) {
    var chooseDate by rememberSaveable { mutableStateOf(false) }
    var armMove by rememberSaveable { mutableStateOf<Long?>(null) }
    var selectedMark by rememberSaveable { mutableStateOf<Long?>(null) }
    val timed = progress.habit.targetMinutes != null
    val archived = progress.habit.archived
    val missedDates = progress.mosaicDays.orEmpty().filter { it.missed }.mapTo(hashSetOf()) { it.day }

    ScreenContent {
        Text(progress.habit.name, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
        if (archived) {
            Text(stringResource(R.string.habit_archived), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else if (timed) {
            HabitDayProgress(progress)
            Button(addTime, Modifier.fillMaxWidth()) { Text(stringResource(R.string.add_time)) }
        } else {
            Button(
                { armMove = null; chooseDate = true },
                Modifier.fillMaxWidth(),
                enabled = !writing,
            ) {
                Text(stringResource(R.string.history_add_mark))
            }
        }

        if (progress.marks.isEmpty() && progress.sessions.isEmpty() && progress.pauses.isEmpty() &&
            progress.logs.none { it.day in missedDates || it.quantity != null || it.fallback != null }
        ) {
            Text(stringResource(R.string.history_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (progress.marks.isNotEmpty()) {
            Text(stringResource(R.string.history_marks), style = MaterialTheme.typography.titleLarge)
        }
        for (day in progress.marks) {
            HistoryRow(
                title = LocalDate.ofEpochDay(day).historyLabel(),
                hint = null,
                open = if (archived) null else ({ selectedMark = day }),
            )
        }
        for (log in progress.logs) {
            val day = LocalDate.ofEpochDay(log.day).historyLabel()
            if (log.day in missedDates) HistoryRow(day, stringResource(R.string.habit_missed), open = null)
            log.quantity?.let { count ->
                val goal = progress.habit.quantityGoal
                val hint = when {
                    log.limitConfirmed -> stringResource(if (log.quantityMet == true) R.string.habit_quantity_confirmed else R.string.habit_quantity_over)
                    log.quantityMet == null -> stringResource(R.string.habit_quantity_pending)
                    else -> stringResource(R.string.habit_quantity_goal)
                }
                HistoryRow(day, hint, stringResource(R.string.habit_quantity_saved_summary, count, log.quantityUnit ?: goal?.unit.orEmpty()), open = null)
            }
            log.fallback?.let { action ->
                HistoryRow(day, action, stringResource(if (log.fallbackMet) R.string.habit_fallback_credited else R.string.habit_fallback_saved), open = null)
            }
        }
        for (pause in progress.pauses) {
            HistoryRow(stringResource(R.string.habit_pause_title), pauseLabel(pause), open = null)
        }
        if (progress.sessions.isNotEmpty()) {
            Text(stringResource(R.string.history_sessions), style = MaterialTheme.typography.titleLarge)
        }
        for (session in progress.sessions) {
            val date = LocalDate.ofEpochDay(session.day).historyLabel()
            val start = session.startedAtMillis?.let {
                Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(hourFormat)
            } ?: stringResource(R.string.time_manual)
            HistoryRow(title = date, hint = start, end = clockText(session.durationMillis),
                open = if (archived) null else ({ editTime(session.id) }))
        }
    }

    selectedMark?.takeUnless { archived }?.let { mark ->
        AlertDialog(
            onDismissRequest = { selectedMark = null },
            title = { Text(LocalDate.ofEpochDay(mark).historyLabel()) },
            confirmButton = {
                TextButton(onClick = {
                    selectedMark = null
                    armMove = mark
                    chooseDate = true
                }) { Text(stringResource(R.string.history_move_mark)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    selectedMark = null
                    changeMark(LocalDate.ofEpochDay(mark), false, null)
                }) { Text(stringResource(R.string.history_remove_mark)) }
            },
        )
    }
    if (chooseDate && !archived) {
        DayPicker(
            initial = armMove?.let(LocalDate::ofEpochDay) ?: today.minusDays(1),
            maxDate = today,
            dismiss = { chooseDate = false },
        ) { selected ->
            chooseDate = false
            changeMark(selected, true, armMove)
            armMove = null
        }
    }
}

@Composable
private fun HistoryRow(title: String, hint: String?, end: String? = null, open: (() -> Unit)?) {
    Panel(Modifier.fillMaxWidth(), onClick = open) {
        Row(
            Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold)
                if (hint != null) Text(hint, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (end != null) Text(end, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            if (open != null) AppIcon(R.drawable.ic_next)
        }
    }
}

@Composable
internal fun PastHabitDayScreen(
    record: HabitRecord,
    selectedDay: Long,
    today: LocalDate,
    writing: Boolean,
    selectDate: (LocalDate) -> Unit,
    mark: (Long) -> Unit,
    setMissed: (Long, Boolean) -> Unit,
    recordQuantity: (Long, Int, Boolean) -> Unit,
    markFallback: (Long, Boolean) -> Unit,
    addTime: (Long) -> Unit,
) {
    val latest = today.minusDays(1)
    var choosing by rememberSaveable { mutableStateOf(false) }
    val day = selectedDay.coerceAtMost(latest.toEpochDay())
    val date = LocalDate.ofEpochDay(day)
    val progress = remember(record, day) { record.progress(day) }
    val habit = progress.habit

    ScreenContent(Modifier.imePadding()) {
        Text(habit.name, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
        OutlinedButton({ choosing = true }, Modifier.fillMaxWidth(), enabled = !writing) {
            Text(stringResource(R.string.date) + " · " + date.historyLabel())
        }
        if (progress.completedToday) {
            Text(stringResource(R.string.habit_past_done), color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold)
        } else if (progress.missedToday) {
            Text(stringResource(R.string.habit_missed), color = MaterialTheme.colorScheme.error,
                fontWeight = FontWeight.SemiBold)
        }
        when {
            habit.archived -> Text(stringResource(R.string.habit_archived))
            progress.pauseToday != null -> Text(stringResource(R.string.habit_past_paused))
            else -> {
                if (!progress.completedToday) {
                    OutlinedButton({ setMissed(day, !progress.missedToday) }, Modifier.fillMaxWidth(), enabled = !writing) {
                        Text(stringResource(if (progress.missedToday) R.string.habit_undo_missed else R.string.habit_mark_missed))
                    }
                }
                if (habit.targetMinutes != null) {
                    HabitDayProgress(progress)
                    if (!progress.completedToday) {
                        Button({ addTime(day) }, Modifier.fillMaxWidth(), enabled = !writing) {
                            Text(stringResource(R.string.add_time))
                        }
                    }
                } else if (habit.canMarkSimply && !progress.completedToday) {
                    Button({ mark(day) }, Modifier.fillMaxWidth(), enabled = !writing) {
                        Text(stringResource(R.string.habit_past_save))
                    }
                }
                habit.quantityGoal?.let { goal ->
                    HabitQuantityCard(progress, goal, writing) { count, confirm ->
                        recordQuantity(day, count, confirm)
                    }
                }
                habit.fallbackRule?.let { rule ->
                    HabitFallbackCard(progress, rule, writing) { markFallback(day, it) }
                }
            }
        }
    }

    if (choosing) {
        DayPicker(date, latest, dismiss = { choosing = false }) {
            choosing = false
            selectDate(it)
        }
    }
}

@Composable
internal fun ManualTimeScreen(
    habit: Habit,
    session: FocusSession?,
    today: LocalDate,
    writing: Boolean,
    save: (LocalDate, Long) -> Unit,
    remove: (() -> Unit)?,
    pastDay: Long? = null,
) {
    var day by rememberSaveable(session?.id, pastDay) {
        mutableStateOf(session?.day ?: pastDay ?: today.toEpochDay())
    }
    var minutes by rememberSaveable(session?.id) {
        mutableStateOf(session?.let { (it.durationMillis / 60_000L).toString() }.orEmpty())
    }
    var seconds by rememberSaveable(session?.id) {
        mutableStateOf(session?.let { ((it.durationMillis / 1000L) % 60).toString() }.orEmpty())
    }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var confirmingDelete by rememberSaveable { mutableStateOf(false) }
    val enteredSeconds = (minutes.toLongOrNull() ?: 0L) * 60 + (seconds.toLongOrNull() ?: 0L)
    val duration = session?.durationMillis?.takeIf { it / 1000L == enteredSeconds }
        ?: enteredSeconds * 1000L
    val date = LocalDate.ofEpochDay(day)

    ScreenContent(Modifier.imePadding()) {
        Text(habit.name, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
        if (pastDay != null) {
            Text(stringResource(R.string.date) + " · " + date.historyLabel())
        } else {
            OutlinedButton({ choosing = true }, Modifier.fillMaxWidth(), enabled = !writing) {
                Text(stringResource(R.string.date) + " · " + date.historyLabel())
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(minutes, { if (it.length <= 4 && it.all(Char::isDigit)) minutes = it },
                Modifier.weight(1f), enabled = !writing, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                label = { Text(stringResource(R.string.timer_minutes)) })
            OutlinedTextField(seconds, { if (it.length <= 2 && it.all(Char::isDigit)) seconds = it },
                Modifier.weight(1f), enabled = !writing, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                label = { Text(stringResource(R.string.timer_seconds)) })
        }
        if (session != null) {
            Text(stringResource(R.string.time_shared_notice), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Button(
            { save(date, duration) },
            Modifier.fillMaxWidth(),
            enabled = !writing && duration in 1..MAX_SESSION_MINUTES * 60_000L &&
                (seconds.toIntOrNull() ?: 0) in 0..59,
        ) {
            Text(stringResource(R.string.save_time))
        }
        if (remove != null) {
            TextButton({ confirmingDelete = true }, Modifier.fillMaxWidth(), enabled = !writing) {
                Text(stringResource(R.string.time_delete), color = MaterialTheme.colorScheme.error)
            }
        }
    }
    if (choosing) {
        DayPicker(date, today, dismiss = { choosing = false }) {
            day = it.toEpochDay()
            choosing = false
        }
    }
    if (confirmingDelete && remove != null) {
        AlertDialog(
            onDismissRequest = { confirmingDelete = false },
            title = { Text(stringResource(R.string.time_delete_title)) },
            text = { Text(stringResource(R.string.time_delete_body)) },
            confirmButton = {
                TextButton(onClick = { confirmingDelete = false; remove() }) {
                    Text(stringResource(R.string.time_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmingDelete = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DayPicker(
    initial: LocalDate,
    maxDate: LocalDate,
    dismiss: () -> Unit,
    select: (LocalDate) -> Unit,
) {
    val selectable = remember(maxDate) {
        object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean = !utcDay(utcTimeMillis).isAfter(maxDate)
            override fun isSelectableYear(year: Int): Boolean = year <= maxDate.year
        }
    }
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
        selectableDates = selectable,
    )
    DatePickerDialog(
        onDismissRequest = dismiss,
        confirmButton = {
            val selected = state.selectedDateMillis?.let(::utcDay)
            TextButton(onClick = { selected?.let(select) }, enabled = selected != null && !selected.isAfter(maxDate)) {
                Text(stringResource(R.string.done))
            }
        },
        dismissButton = { TextButton(dismiss) { Text(stringResource(R.string.cancel)) } },
    ) {
        DatePicker(state, title = { Text(stringResource(R.string.choose_date), Modifier.padding(24.dp)) })
    }
}

private fun utcDay(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()

package com.yaroslav.habittracker.timer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yaroslav.habittracker.R
import com.yaroslav.habittracker.calendar.calendarDateLabel
import com.yaroslav.habittracker.ui.ErrorScreen
import com.yaroslav.habittracker.ui.LoadingScreen
import com.yaroslav.habittracker.ui.Panel
import com.yaroslav.habittracker.ui.ScreenContent
import java.time.LocalDate

@Composable
internal fun FocusRecordCard(session: FocusSession, open: () -> Unit) {
    Panel(Modifier.fillMaxWidth(), onClick = open) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(calendarDateLabel(LocalDate.ofEpochDay(session.day)), Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                Text(clockText(session.durationMillis))
            }
            session.taskTitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            if (session.pomodoroRounds != null) {
                Text(stringResource(R.string.pomodoro), style = MaterialTheme.typography.bodySmall)
            }
            if (session.note != null) {
                Text(stringResource(R.string.focus_note_exists), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun FocusHistoryScreen(state: FocusHistory, retry: () -> Unit, open: (String) -> Unit) {
    when (state) {
        FocusHistory.Loading -> LoadingScreen()
        FocusHistory.Error -> ErrorScreen(R.string.focus_history_error, retry)
        is FocusHistory.Ready -> {
            if (state.sessions.isEmpty()) {
                ScreenContent { Text(stringResource(R.string.focus_history_empty)) }
            } else {
                LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(state.sessions, key = { it.id }) { session ->
                        FocusRecordCard(session) { open(session.id) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun FocusEntryScreen(state: FocusHistory, id: String, model: TimerViewModel) {
    when (state) {
        FocusHistory.Loading -> LoadingScreen()
        FocusHistory.Error -> ErrorScreen(R.string.focus_history_error, model::retryHistory)
        is FocusHistory.Ready -> {
            val session = state.sessions.firstOrNull { it.id == id }
            ScreenContent {
                if (session == null) {
                    Text(stringResource(R.string.focus_entry_missing))
                } else {
                    Text(calendarDateLabel(LocalDate.ofEpochDay(session.day)), style = MaterialTheme.typography.titleLarge)
                    session.taskTitle?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
                    Text(stringResource(R.string.timer_saved_time, clockText(session.durationMillis)))
                    session.pomodoroRounds?.let { Text(stringResource(R.string.pomodoro_round_count, it)) }
                    FocusNoteCard(model, session)
                    model.notice?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }
}

@Composable
internal fun FocusNoteCard(model: TimerViewModel, session: FocusSession) {
    var editing by rememberSaveable(session.id) { mutableStateOf(false) }
    var value by rememberSaveable(session.id) { mutableStateOf("") }
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.focus_note), fontWeight = FontWeight.SemiBold)
            session.note?.let { Text(it) }
            OutlinedButton({
                value = session.note.orEmpty()
                editing = true
            }, Modifier.fillMaxWidth(), enabled = !model.busy) {
                Text(stringResource(if (session.note == null) R.string.focus_note_add else R.string.focus_note_edit))
            }
        }
    }
    if (editing) {
        AlertDialog(
            onDismissRequest = { if (!model.busy) editing = false },
            title = { Text(stringResource(R.string.focus_note)) },
            text = {
                OutlinedTextField(
                    value, { if (it.length <= FOCUS_NOTE_LIMIT) value = it },
                    minLines = 3, maxLines = 6, enabled = !model.busy,
                    label = { Text(stringResource(R.string.focus_note_prompt)) },
                )
            },
            confirmButton = {
                TextButton({ model.saveNote(session.id, value) { editing = false } }, enabled = !model.busy) {
                    Text(stringResource(R.string.save_changes))
                }
            },
            dismissButton = { TextButton({ editing = false }, enabled = !model.busy) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

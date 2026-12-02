package com.yaroslav.habittracker.journal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yaroslav.habittracker.R
import com.yaroslav.habittracker.calendar.CalendarDateDialog
import com.yaroslav.habittracker.calendar.calendarDateLabel
import com.yaroslav.habittracker.ui.Panel
import com.yaroslav.habittracker.ui.ScreenContent
import java.time.LocalDate

private val energies = listOf(
    R.string.journal_energy_1, R.string.journal_energy_2, R.string.journal_energy_3,
    R.string.journal_energy_4, R.string.journal_energy_5,
)

@Composable
private fun energySummary(energy: Int) =
    stringResource(R.string.journal_energy_summary, energy, stringResource(energies[energy - 1]))

@Composable
internal fun JournalScreen(
    entries: List<JournalEntry>,
    today: LocalDate,
    open: (Long) -> Unit,
    backup: () -> Unit,
) {
    var selected by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    var picker by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val current = entries.firstOrNull { it.day == selected }
    val search = query.trim()
    val matches = remember(entries, search) {
        entries.filter { entry ->
            val date = LocalDate.ofEpochDay(entry.day)
            search.isEmpty() || entry.note.contains(search, ignoreCase = true) ||
                calendarDateLabel(date).contains(search, ignoreCase = true) || date.toString().contains(search)
        }
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Panel(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(stringResource(R.string.journal_day_select), style = MaterialTheme.typography.titleSmall)
                OutlinedButton({ picker = true }, Modifier.fillMaxWidth()) {
                    Text(calendarDateLabel(LocalDate.ofEpochDay(selected)))
                }
                if (current == null) Text(stringResource(R.string.journal_empty_day), style = MaterialTheme.typography.bodySmall)
                else {
                    current.energy?.let { Text(energySummary(it), style = MaterialTheme.typography.bodySmall) }
                    if (current.note.isNotEmpty()) Text(current.note)
                }
                Button({ open(selected) }, Modifier.fillMaxWidth()) {
                    Text(stringResource(if (current == null) R.string.journal_create else R.string.journal_edit))
                }
            }
        } }
        item { OutlinedButton(backup, Modifier.fillMaxWidth()) { Text(stringResource(R.string.auto_backup_title)) } }
        item { Text(stringResource(R.string.journal_history), style = MaterialTheme.typography.titleMedium) }
        item {
            OutlinedTextField(
                query, { query = it.take(100) }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(stringResource(R.string.journal_search)) },
                placeholder = { Text(stringResource(R.string.journal_search_hint)) },
            )
        }
        items(matches, key = { it.day }) { entry ->
            val dateLabel = calendarDateLabel(LocalDate.ofEpochDay(entry.day))
            Panel(Modifier.fillMaxWidth(), onClick = { open(entry.day) }) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(dateLabel, style = MaterialTheme.typography.titleSmall)
                    if (entry.note.isNotEmpty()) Text(entry.note, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    entry.energy?.let { Text(energySummary(it), style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
        if (matches.isEmpty()) {
            item { Text(stringResource(if (search.isEmpty()) R.string.journal_empty_history else R.string.journal_no_results)) }
        }
    }
    if (picker) CalendarDateDialog(selected, { picker = false }) { day ->
        if (day <= today.toEpochDay()) selected = day
        picker = false
    }
}

@Composable
internal fun JournalDayScreen(entry: JournalEntry?, day: Long, writing: Boolean, save: (JournalEntry) -> Unit, delete: () -> Unit) {
    var note by rememberSaveable(day) { mutableStateOf(entry?.note.orEmpty()) }
    var energy by rememberSaveable(day) { mutableStateOf(entry?.energy) }
    var confirmDelete by rememberSaveable(day) { mutableStateOf(false) }
    val draft = remember(day, note, energy) { JournalEntry(day, note.trim(), energy) }
    ScreenContent {
        Text(calendarDateLabel(LocalDate.ofEpochDay(day)), style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(
            note, { note = it.take(JOURNAL_NOTE_LIMIT) }, Modifier.fillMaxWidth(),
            enabled = !writing, minLines = 4,
            label = { Text(stringResource(R.string.journal_short_note)) },
            placeholder = { Text(stringResource(R.string.journal_prompt)) },
            supportingText = { Text(stringResource(R.string.journal_length, note.length, JOURNAL_NOTE_LIMIT)) },
        )
        Panel(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                val value = energy
                Text(stringResource(R.string.journal_energy), style = MaterialTheme.typography.titleMedium)
                Text(if (value == null) stringResource(R.string.journal_optional) else energySummary(value),
                    style = MaterialTheme.typography.bodySmall)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    for (level in 1..5) {
                        FilterChip(
                            selected = energy == level, onClick = { energy = level.takeUnless { energy == it } },
                            label = { Text(level.toString()) }, modifier = Modifier.weight(1f),
                            enabled = !writing,
                        )
                    }
                }
                if (energy != null) TextButton({ energy = null }, enabled = !writing) {
                    Text(stringResource(R.string.journal_clear_energy))
                }
            }
        }
        Button({ save(draft) }, Modifier.fillMaxWidth(), enabled = !writing && draft.isValid()) {
            Text(stringResource(R.string.journal_save))
        }
        if (entry != null) OutlinedButton({ confirmDelete = true }, Modifier.fillMaxWidth(), enabled = !writing) {
            Text(stringResource(R.string.journal_delete))
        }
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text(stringResource(R.string.journal_delete_title)) },
        confirmButton = {
            TextButton({ confirmDelete = false; delete() }, enabled = !writing) { Text(stringResource(R.string.journal_delete)) }
        },
        dismissButton = { TextButton({ confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

package com.yaroslav.habittracker.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yaroslav.habittracker.R
import com.yaroslav.habittracker.calendar.CalendarDateDialog
import com.yaroslav.habittracker.calendar.PlanTimeDialog
import com.yaroslav.habittracker.calendar.calendarDateLabel
import com.yaroslav.habittracker.calendar.planClockLabel
import com.yaroslav.habittracker.habits.HabitsViewModel
import com.yaroslav.habittracker.tasks.ChecklistTask
import com.yaroslav.habittracker.tasks.taskDays
import com.yaroslav.habittracker.ui.Panel
import com.yaroslav.habittracker.ui.ScreenContent
import java.time.LocalDate
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

@Composable
internal fun dayFocusState(model: HabitsViewModel, day: Long): DayFocusState? {
    val flow = remember(model, day) {
        model.observeDayFocus(day).map<DayFocusState, DayFocusState?> { it }.catch { emit(null) }
    }
    val state by flow.collectAsStateWithLifecycle(initialValue = null)
    return state
}

@Composable
internal fun DayFocusSection(
    state: DayFocusState,
    tasks: List<ChecklistTask>,
    canStart: Boolean,
    openTemplates: () -> Unit,
    editPins: () -> Unit,
    openTask: (Long) -> Unit,
    toggle: (ChecklistTask) -> Unit,
    start: (ChecklistTask) -> Unit,
) {
    val pinned = state.pinnedIds.mapNotNull { id -> tasks.firstOrNull { it.id == id } }
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(state.type.label), style = MaterialTheme.typography.titleSmall)
                    Text(
                        stringResource(R.string.day_focus_recommendation, state.preset.taskCount, state.preset.workMinutes),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(openTemplates) { Text(stringResource(R.string.day_focus_templates)) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.day_focus_title), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.day_focus_count, pinned.size, MAX_FOCUS_PINS),
                        style = MaterialTheme.typography.bodySmall)
                }
                TextButton(editPins) {
                    Text(stringResource(if (pinned.isEmpty()) R.string.day_focus_choose else R.string.day_focus_edit))
                }
            }
            if (pinned.isEmpty()) Text(stringResource(R.string.day_focus_hint), style = MaterialTheme.typography.bodySmall)
            for (task in pinned) {
                Panel(Modifier.fillMaxWidth(), onClick = { openTask(task.id) }) {
                    Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(task.done, { toggle(task) })
                        Text(task.title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        if (!task.done) {
                            TextButton({ start(task) }, enabled = canStart) { Text(stringResource(R.string.pomodoro)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun FocusPinsScreen(state: DayFocusState, tasks: List<ChecklistTask>, day: Long, writing: Boolean, save: (List<Long>) -> Unit) {
    var selected by rememberSaveable(day) { mutableStateOf(state.pinnedIds.toLongArray()) }
    val candidates = tasks.filter { !it.done || it.id in state.pinnedIds }
    ScreenContent {
        Text(stringResource(R.string.day_focus_count, selected.size, MAX_FOCUS_PINS),
            style = MaterialTheme.typography.titleLarge)
        if (candidates.isEmpty()) Text(stringResource(R.string.day_focus_empty_tasks))
        for (task in candidates) {
            val checked = task.id in selected
            Panel(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().toggleable(
                        value = checked, role = Role.Checkbox,
                        enabled = !writing && (checked || selected.size < MAX_FOCUS_PINS),
                    ) {
                        selected = if (checked) selected.filterNot { it == task.id }.toLongArray() else selected + task.id
                    }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Checkbox(checked, onCheckedChange = null)
                    Text(task.title)
                }
            }
        }
        Button({ save(selected.toList()) }, Modifier.fillMaxWidth(), enabled = !writing && !selected.contentEquals(state.pinnedIds.toLongArray())) {
            Text(stringResource(R.string.save_changes))
        }
    }
}

@Composable
internal fun FocusTemplatesScreen(state: DayFocusState, writing: Boolean, save: (List<FocusPreset>) -> Unit) {
    val types = FocusDayType.entries
    var slots by rememberSaveable { mutableStateOf(ArrayList(types.map { (state.presets[it.key] ?: it.default()).taskCount.toString() })) }
    var minutes by rememberSaveable { mutableStateOf(ArrayList(types.map { (state.presets[it.key] ?: it.default()).workMinutes.toString() })) }
    val updated = types.mapIndexed { index, type ->
        FocusPreset(type.key, slots[index].toIntOrNull() ?: 0, minutes[index].toIntOrNull() ?: 0)
    }
    ScreenContent {
        Text(stringResource(R.string.day_focus_templates_hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
        for ((index, type) in types.withIndex()) {
            Panel(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(type.label), style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            slots[index],
                            { value -> if (value.length <= 1 && value.all(Char::isDigit)) slots = ArrayList(slots).apply { set(index, value) } },
                            modifier = Modifier.weight(1f), label = { Text(stringResource(R.string.day_focus_slots)) },
                            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        )
                        OutlinedTextField(
                            minutes[index],
                            { value -> if (value.length <= 3 && value.all(Char::isDigit)) minutes = ArrayList(minutes).apply { set(index, value) } },
                            modifier = Modifier.weight(1f), label = { Text(stringResource(R.string.day_focus_minutes)) },
                            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        )
                    }
                }
            }
        }
        Button({ save(updated) }, Modifier.fillMaxWidth(), enabled = !writing && updated.all { it.isValid() }) {
            Text(stringResource(R.string.save_changes))
        }
    }
}

@Composable
internal fun PlanTaskFocusScreen(task: ChecklistTask, today: LocalDate, model: HabitsViewModel, save: (Long, Int) -> Unit) {
    val date = today.toEpochDay()
    var day by rememberSaveable(task.id) { mutableLongStateOf((date + 1).coerceAtMost(taskDays.last)) }
    var minute by rememberSaveable(task.id) { mutableIntStateOf(11 * 60) }
    var showDate by rememberSaveable { mutableStateOf(false) }
    var showTime by rememberSaveable { mutableStateOf(false) }
    val focus = dayFocusState(model, day)
    ScreenContent {
        Text(task.title, style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.day_focus_plan_day))
        OutlinedButton({ showDate = true }, Modifier.fillMaxWidth()) { Text(calendarDateLabel(LocalDate.ofEpochDay(day))) }
        Text(stringResource(R.string.day_focus_plan_time))
        OutlinedButton({ showTime = true }, Modifier.fillMaxWidth()) { Text(planClockLabel(minute)) }
        if (focus != null) {
            Text(stringResource(R.string.day_focus_plan_length, stringResource(focus.type.label), focus.preset.workMinutes))
        }
        Button({ save(day, minute) }, Modifier.fillMaxWidth(), enabled = !model.writing && day >= date && focus != null) {
            Text(stringResource(R.string.day_focus_plan_action))
        }
    }
    if (showDate) CalendarDateDialog(day, { showDate = false }) {
        day = it
        showDate = false
    }
    if (showTime) PlanTimeDialog(minute, { showTime = false }) {
        minute = it
        showTime = false
    }
}

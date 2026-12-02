package com.yaroslav.habittracker.tasks

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.yaroslav.habittracker.R
import com.yaroslav.habittracker.calendar.calendarDateLabel
import com.yaroslav.habittracker.calendar.planClockLabel
import com.yaroslav.habittracker.ui.AppIcon
import com.yaroslav.habittracker.ui.ErrorScreen
import com.yaroslav.habittracker.ui.LoadingScreen
import com.yaroslav.habittracker.ui.Panel
import com.yaroslav.habittracker.ui.ScreenContent
import java.time.LocalDate

private enum class TaskFilter(val label: Int) {
    Active(R.string.task_active), Inbox(R.string.task_inbox), Done(R.string.task_done_filter), All(R.string.task_all),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TaskScreen(
    model: TaskViewModel,
    state: TaskState,
    activeTimer: (@Composable () -> Unit)?,
    date: LocalDate,
    openTask: (Long) -> Unit,
    openProjects: () -> Unit,
    create: () -> Unit,
) {
    var otherFilter by rememberSaveable { mutableStateOf(TaskFilter.Active) }
    val filter = if (model.showInbox) TaskFilter.Inbox else otherFilter
    TaskLoaded(state, model) { loaded ->
        ScreenContent {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.task_tab), Modifier.weight(1f),
                    style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold,
                )
                FilledTonalIconButton(onClick = create) {
                    AppIcon(R.drawable.ic_add, description = stringResource(R.string.task_add))
                }
            }
            activeTimer?.invoke()
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (choice in TaskFilter.entries) {
                    FilterChip(filter == choice, {
                        model.showInbox = choice == TaskFilter.Inbox
                        if (!model.showInbox) otherFilter = choice
                    }, {
                        Text(if (choice == TaskFilter.Inbox) {
                            stringResource(R.string.task_inbox_count, loaded.items.count { it.inInbox })
                        } else stringResource(choice.label))
                    })
                }
            }
            if (filter == TaskFilter.Inbox) Text(
                stringResource(R.string.task_inbox_hint), color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (model.failed) TaskSaveError()
            val shown = loaded.records.filter {
                when (filter) {
                    TaskFilter.Inbox -> it.task.inInbox
                    TaskFilter.Active -> !it.task.done
                    TaskFilter.Done -> it.task.done
                    TaskFilter.All -> true
                }
            }
            TaskList(shown, date, model, openTask)
            OutlinedButton(openProjects, Modifier.fillMaxWidth()) { Text(stringResource(R.string.task_projects)) }
        }
    }
}

@Composable
internal fun TaskLoaded(state: TaskState, model: TaskViewModel, loaded: @Composable (TaskState.Ready) -> Unit) {
    when (state) {
        TaskState.Loading -> LoadingScreen()
        TaskState.Failed -> ErrorScreen(R.string.task_load_error, model::retry)
        is TaskState.Ready -> loaded(state)
    }
}

@Composable
internal fun QuickTaskDialog(model: TaskViewModel, dismiss: () -> Unit, saved: () -> Unit) {
    TaskTitleDialog(
        R.string.task_quick_add, R.string.task_quick_question, R.string.task_quick_save,
        model.busy, model.failed, dismiss, R.string.task_quick_hint,
    ) { model.save(ChecklistTask(title = it), saved = saved) }
}

@Composable
private fun TaskTitleDialog(
    @StringRes title: Int,
    @StringRes field: Int,
    @StringRes action: Int,
    busy: Boolean,
    failed: Boolean,
    dismiss: () -> Unit,
    @StringRes hint: Int? = null,
    save: (String) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = { if (!busy) dismiss() },
        title = { Text(stringResource(title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    name, { if (it.length <= TASK_TITLE_LIMIT) name = it }, Modifier.fillMaxWidth().focusRequester(focus),
                    label = { Text(stringResource(field)) }, singleLine = true, enabled = !busy,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (name.isNotBlank() && !busy) save(name) }),
                )
                LaunchedEffect(Unit) { focus.requestFocus() }
                hint?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall) }
                if (failed) TaskSaveError()
            }
        },
        dismissButton = { TextButton(dismiss, enabled = !busy) { Text(stringResource(R.string.cancel)) } },
        confirmButton = {
            TextButton(onClick = { save(name) }, enabled = name.isNotBlank() && !busy) {
                Text(stringResource(action))
            }
        },
    )
}

@Composable
internal fun TaskProjectsScreen(
    loaded: TaskState.Ready,
    model: TaskViewModel,
    open: (Long) -> Unit,
) {
    var adding by rememberSaveable { mutableStateOf(false) }
    ScreenContent {
        for (project in loaded.projects) {
            Panel(Modifier.fillMaxWidth(), onClick = { open(project.id) }) {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(project.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            stringResource(R.string.task_project_active, loaded.items.count { it.projectId == project.id && !it.done }),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    AppIcon(R.drawable.ic_next)
                }
            }
        }
        if (loaded.projects.isEmpty()) Text(stringResource(R.string.task_projects_empty))
        Button({
            model.clearError()
            adding = true
        }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.task_project_new)) }
    }
    if (adding) TaskTitleDialog(
        R.string.task_project_new, R.string.task_project_title, R.string.task_project_create,
        model.busy, model.failed, { adding = false },
    ) { title ->
        model.createProject(title) { id ->
            adding = false
            open(id)
        }
    }
}

@Composable
internal fun TaskProjectScreen(
    project: TaskProject,
    loaded: TaskState.Ready,
    model: TaskViewModel,
    date: LocalDate,
    openTask: (Long) -> Unit,
    create: () -> Unit,
) {
    ScreenContent {
        Text(project.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        if (model.failed) TaskSaveError()
        TaskList(loaded.records.filter { it.task.projectId == project.id }, date, model, openTask)
        Button(create, Modifier.fillMaxWidth()) { Text(stringResource(R.string.task_add)) }
    }
}

@Composable
private fun TaskList(records: List<TaskRecord>, date: LocalDate, model: TaskViewModel, open: (Long) -> Unit) {
    if (records.isEmpty()) {
        Panel(Modifier.fillMaxWidth()) { Text(stringResource(R.string.task_empty), Modifier.padding(18.dp)) }
    }
    for (record in records) {
        TaskCard(record.task, !model.busy, date.toEpochDay(), open = { open(record.task.id) }, steps = record.steps) {
            model.toggle(record.task)
        }
    }
}

@Composable
internal fun TaskCard(
    task: ChecklistTask,
    enabled: Boolean,
    day: Long,
    open: (() -> Unit)? = null,
    steps: List<TaskStep> = emptyList(),
    toggle: () -> Unit,
) {
    val deadline = task.deadlineDay
    val overdue = !task.done && deadline != null && deadline < day
    val checkbox = stringResource(if (task.done) R.string.task_reopen_named else R.string.task_mark_named, task.title)
    Panel(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(task.done, { toggle() }, Modifier.semantics { contentDescription = checkbox }, enabled = enabled)
            val target = if (open == null) Modifier else Modifier.clickable(onClick = open)
            Column(
                target.weight(1f).padding(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(task.title, fontWeight = FontWeight.SemiBold,
                    textDecoration = if (task.done) TextDecoration.LineThrough else TextDecoration.None)
                val plannedLabel = task.plannedDay?.let {
                    stringResource(R.string.task_planned_name, calendarDateLabel(LocalDate.ofEpochDay(it)))
                }
                val deadlineLabel = deadline?.let {
                    stringResource(
                        if (overdue) R.string.task_past_deadline else R.string.task_deadline,
                        calendarDateLabel(LocalDate.ofEpochDay(it)),
                    )
                }
                val dates = listOfNotNull(plannedLabel, deadlineLabel).joinToString(" · ")
                Text(dates.ifEmpty { stringResource(R.string.task_unscheduled) },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (overdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                if (task.priority != 0) Text(
                    stringResource(if (task.priority > 0) R.string.task_priority_high_label else R.string.task_priority_low_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (task.priority > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (steps.isNotEmpty()) Text(
                    stringResource(R.string.task_steps_count, steps.count { it.done }, steps.size),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (open != null) AppIcon(R.drawable.ic_next, Modifier.padding(start = 4.dp))
        }
    }
}

@Composable
internal fun TaskDetailsScreen(
    record: TaskRecord,
    loaded: TaskState.Ready,
    model: TaskViewModel,
    today: LocalDate,
    startFocus: (() -> Unit)?,
    planFocus: () -> Unit,
    canStartFocus: Boolean,
    edit: () -> Unit,
) {
    val task = record.task
    val next = if (task.done) loaded.items.firstOrNull { it.id == task.nextId } else task.nextOccurrence(today)
    val nextDate = next?.deadlineDay ?: next?.plannedDay
    ScreenContent {
        Text(task.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        loaded.projects.firstOrNull { it.id == task.projectId }?.let {
            Text(it.title, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Panel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TaskDetailValue(R.string.task_planned_day, task.plannedDay)
                TaskDetailValue(R.string.task_deadline_label, task.deadlineDay)
                TaskDetailValue(R.string.task_completed_on, task.completedDay, onlyIfSet = true)
                Text(
                    task.reminder?.let {
                        stringResource(
                            R.string.task_reminder_summary,
                            calendarDateLabel(LocalDate.ofEpochDay(it.day)), planClockLabel(it.minute),
                        )
                    } ?: stringResource(R.string.reminders_off),
                )
            }
        }
        if (record.steps.isNotEmpty()) Panel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.task_steps), fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.task_steps_count, record.steps.count { it.done }, record.steps.size))
                }
                for (step in record.orderedSteps) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val change = stringResource(R.string.task_step_named, step.title)
                        Checkbox(step.done, { model.markStep(task.id, step, it) }, Modifier.semantics {
                            contentDescription = change
                        }, enabled = !model.busy)
                        Text(step.title)
                    }
                }
            }
        }
        task.repeat?.let { rule ->
            Panel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(stringResource(R.string.task_repeat), fontWeight = FontWeight.Bold)
                    Text(taskRepeatLabel(rule))
                    if (nextDate != null) Text(
                        stringResource(if (task.done) R.string.task_repeat_next else R.string.task_repeat_preview,
                            calendarDateLabel(LocalDate.ofEpochDay(nextDate))),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
        if (model.failed) TaskSaveError()
        if (!task.done) {
            startFocus?.let { start ->
                FilledTonalButton(start, Modifier.fillMaxWidth(), enabled = canStartFocus) {
                    Text(stringResource(R.string.pomodoro))
                }
            }
            OutlinedButton(planFocus, Modifier.fillMaxWidth()) { Text(stringResource(R.string.day_focus_plan)) }
        }
        Button({ model.toggle(task) }, Modifier.fillMaxWidth(), enabled = !model.busy) {
            Text(stringResource(if (task.done) R.string.task_reopen else R.string.task_complete))
        }
        OutlinedButton(edit, Modifier.fillMaxWidth(), enabled = !model.busy) { Text(stringResource(R.string.task_edit)) }
    }
}

@Composable
private fun TaskDetailValue(@StringRes label: Int, day: Long?, onlyIfSet: Boolean = false) {
    if (day == null && onlyIfSet) return
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(stringResource(label), Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(day?.let { calendarDateLabel(LocalDate.ofEpochDay(it)) } ?: stringResource(R.string.task_unset))
    }
}

@Composable
internal fun TaskSaveError() {
    Text(stringResource(R.string.task_save_error), color = MaterialTheme.colorScheme.error)
}

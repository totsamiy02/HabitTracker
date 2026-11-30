package com.yaroslav.habittracker.tasks

import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.yaroslav.habittracker.R
import com.yaroslav.habittracker.calendar.CalendarDateDialog
import com.yaroslav.habittracker.calendar.calendarDateLabel
import com.yaroslav.habittracker.ui.AppIcon
import com.yaroslav.habittracker.ui.ErrorScreen
import com.yaroslav.habittracker.ui.LoadingScreen
import com.yaroslav.habittracker.ui.Panel
import com.yaroslav.habittracker.ui.ScreenContent
import java.time.LocalDate

private enum class TaskFilter(val label: Int) {
    Active(R.string.task_active), Done(R.string.task_done_filter), All(R.string.task_all),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TaskScreen(
    model: TaskViewModel,
    state: TaskState,
    activeTimer: (@Composable () -> Unit)?,
    date: LocalDate,
) {
    var filter by rememberSaveable { mutableStateOf(TaskFilter.Active) }
    var editorId by rememberSaveable { mutableStateOf<Long?>(null) }

    when (state) {
        TaskState.Loading -> LoadingScreen()
        TaskState.Failed -> ErrorScreen(R.string.task_load_error, model::retry)
        is TaskState.Ready -> ScreenContent {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.task_tab),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                )
                FilledTonalIconButton(onClick = {
                    model.clearError()
                    editorId = 0L
                }) {
                    AppIcon(R.drawable.ic_add, description = stringResource(R.string.task_add))
                }
            }
            activeTimer?.invoke()
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (item in TaskFilter.entries) {
                    FilterChip(filter == item, { filter = item }, { Text(stringResource(item.label)) })
                }
            }
            if (model.failed && editorId == null) {
                Text(stringResource(R.string.task_save_error), color = MaterialTheme.colorScheme.error)
            }

            val shown = state.items.filter { filter == TaskFilter.All || it.done == (filter == TaskFilter.Done) }
            if (shown.isEmpty()) {
                Panel(Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.task_empty), Modifier.padding(18.dp))
                }
            }
            for (task in shown) {
                TaskCard(task, !model.busy, date.toEpochDay(), edit = {
                    model.clearError()
                    editorId = task.id
                }) { model.toggle(task) }
            }
        }
    }

    editorId?.let { id ->
        val task = (state as? TaskState.Ready)?.items?.firstOrNull { it.id == id }
        if (id == 0L || task != null) {
            TaskEditor(
                initial = task,
                writing = model.busy,
                failed = model.failed,
                dismiss = { editorId = null },
                save = { title, deadline, priority ->
                    model.save(task?.id, title, deadline, priority) {
                        editorId = null
                        if (task == null) filter = TaskFilter.Active
                    }
                },
            )
        }
    }
}

@Composable
internal fun TaskCard(
    task: ChecklistTask,
    enabled: Boolean,
    day: Long,
    edit: (() -> Unit)? = null,
    toggle: () -> Unit,
) {
    val deadline = task.deadlineDay
    val overdue = !task.done && deadline != null && deadline < day
    val priority = TaskPriority.entries.firstOrNull { it.value == task.priority } ?: TaskPriority.Normal
    Panel(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f)
                    .toggleable(value = task.done, enabled = enabled, role = Role.Checkbox, onValueChange = { toggle() })
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Checkbox(task.done, onCheckedChange = null, enabled = enabled)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        task.title,
                        fontWeight = FontWeight.SemiBold,
                        textDecoration = if (task.done) TextDecoration.LineThrough else TextDecoration.None,
                    )
                    val dateLabel = deadline?.let {
                        if (it == day) stringResource(R.string.today) else calendarDateLabel(LocalDate.ofEpochDay(it))
                    } ?: stringResource(R.string.task_no_deadline)
                    Text(
                        if (overdue) stringResource(R.string.task_past_deadline, dateLabel) else dateLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (overdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (priority != TaskPriority.Normal) {
                        Text(
                            stringResource(if (priority == TaskPriority.High) R.string.task_priority_high_label
                                else R.string.task_priority_low_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (priority == TaskPriority.High) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (task.done && edit == null) {
                    Text(stringResource(R.string.habit_done), style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (edit != null) {
                IconButton(onClick = edit, enabled = enabled) {
                    AppIcon(R.drawable.ic_next, description = stringResource(R.string.task_edit_named, task.title))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun TaskEditor(
    initial: ChecklistTask?,
    writing: Boolean,
    failed: Boolean,
    dismiss: () -> Unit,
    save: (String, LocalDate?, TaskPriority) -> Unit,
) {
    var title by rememberSaveable(initial?.id) { mutableStateOf(initial?.title.orEmpty()) }
    var deadline by rememberSaveable(initial?.id) { mutableStateOf(initial?.deadlineDay) }
    var priority by rememberSaveable(initial?.id) {
        mutableStateOf(TaskPriority.entries.firstOrNull { it.value == initial?.priority } ?: TaskPriority.Normal)
    }
    var picking by rememberSaveable { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = { if (!writing) dismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Text(stringResource(if (initial == null) R.string.task_new else R.string.task_edit),
                style = MaterialTheme.typography.headlineSmall)
            OutlinedTextField(
                title, { if (it.length <= TASK_TITLE_LIMIT) title = it },
                modifier = Modifier.fillMaxWidth(),
                enabled = !writing,
                singleLine = true,
                label = { Text(stringResource(R.string.habit_name)) },
            )
            OutlinedButton({ picking = true }, Modifier.fillMaxWidth(), enabled = !writing) {
                Text(
                    deadline?.let { stringResource(R.string.task_deadline, calendarDateLabel(LocalDate.ofEpochDay(it))) }
                        ?: stringResource(R.string.task_set_deadline),
                )
            }
            if (deadline != null) {
                TextButton(onClick = { deadline = null }, enabled = !writing) {
                    Text(stringResource(R.string.task_no_deadline))
                }
            }
            Text(stringResource(R.string.task_priority), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (option in TaskPriority.entries) {
                    FilterChip(
                        selected = priority == option,
                        onClick = { priority = option },
                        enabled = !writing,
                        label = { Text(stringResource(option.label)) },
                    )
                }
            }
            if (failed) {
                Text(stringResource(R.string.task_save_error), color = MaterialTheme.colorScheme.error)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(dismiss, Modifier.weight(1f), enabled = !writing) { Text(stringResource(R.string.cancel)) }
                Button(
                    onClick = { save(title, deadline?.let(LocalDate::ofEpochDay), priority) },
                    modifier = Modifier.weight(1.5f),
                    enabled = title.isNotBlank() && !writing,
                ) {
                    Text(stringResource(R.string.task_save))
                }
            }
        }
    }
    if (picking) CalendarDateDialog(deadline ?: LocalDate.now().toEpochDay(), { picking = false }) {
        deadline = it
        picking = false
    }
}

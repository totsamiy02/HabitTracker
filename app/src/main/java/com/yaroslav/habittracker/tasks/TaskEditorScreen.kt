package com.yaroslav.habittracker.tasks

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.yaroslav.habittracker.R
import com.yaroslav.habittracker.calendar.CalendarDateDialog
import com.yaroslav.habittracker.calendar.PlanTimeDialog
import com.yaroslav.habittracker.calendar.calendarDateLabel
import com.yaroslav.habittracker.calendar.planClockLabel
import com.yaroslav.habittracker.planning.ENTRY_REMINDER_CHANNEL
import com.yaroslav.habittracker.planning.ReminderPermission
import com.yaroslav.habittracker.planning.ReminderSwitch
import com.yaroslav.habittracker.ui.Panel
import com.yaroslav.habittracker.ui.ScreenContent
import java.time.LocalDate

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TaskEditorScreen(
    record: TaskRecord?,
    initialProject: Long?,
    projects: List<TaskProject>,
    model: TaskViewModel,
    today: LocalDate,
    close: () -> Unit,
) {
    val task = record?.task ?: ChecklistTask(title = "", projectId = initialProject)
    var title by rememberSaveable(task.id) { mutableStateOf(task.title) }
    var planned by rememberSaveable(task.id) { mutableStateOf(task.plannedDay) }
    var deadline by rememberSaveable(task.id) { mutableStateOf(task.deadlineDay) }
    var projectId by rememberSaveable(task.id, initialProject) { mutableStateOf(task.projectId) }
    var priority by rememberSaveable(task.id) { mutableIntStateOf(task.priority) }
    var reminderOn by rememberSaveable(task.id) { mutableStateOf(task.reminder != null) }
    var reminderDay by rememberSaveable(task.id) { mutableStateOf(task.reminder?.day) }
    var minute by rememberSaveable(task.id) { mutableIntStateOf(task.reminder?.minute ?: 19 * 60) }
    var timePicker by rememberSaveable { mutableStateOf(false) }
    var mode by rememberSaveable(task.id) { mutableIntStateOf(task.repeat?.mode ?: 0) }
    var unit by rememberSaveable(task.id) { mutableIntStateOf(task.repeat?.unit ?: RepeatUnit.Months.code) }
    var monthDay by rememberSaveable(task.id) {
        mutableStateOf((task.repeat?.monthDay ?: task.deadlineDay?.let {
            LocalDate.ofEpochDay(it).dayOfMonth
        } ?: 15).toString())
    }
    var every by rememberSaveable(task.id) { mutableStateOf((task.repeat?.every ?: 1).toString()) }
    var stepTitles by rememberSaveable(task.id) {
        mutableStateOf(ArrayList(record?.orderedSteps?.map { it.title }.orEmpty()))
    }
    var stepChecks by rememberSaveable(task.id) {
        mutableStateOf(record?.orderedSteps?.map { it.done }.orEmpty().toBooleanArray())
    }
    var stepDraft by rememberSaveable(task.id) { mutableStateOf("") }

    val validRepeat = when (mode) {
        RepeatMode.Calendar.code -> TaskRepeat(
            mode, unit, 1, monthDay.toIntOrNull().takeIf { unit == RepeatUnit.Months.code },
        )
        RepeatMode.AfterCompletion.code -> TaskRepeat(mode, unit, every.toIntOrNull() ?: 0)
        else -> null
    }
    val needsAnchor = mode == RepeatMode.Calendar.code && planned == null && deadline == null
    val enabled = !model.busy && title.isNotBlank() && !needsAnchor && validRepeat?.isValid() != false &&
        (!reminderOn || reminderDay != null)
    Column(Modifier.fillMaxSize().imePadding()) {
        ScreenContent(Modifier.weight(1f)) {
            Panel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        title, { if (it.length <= TASK_TITLE_LIMIT) title = it }, Modifier.fillMaxWidth(),
                        singleLine = true, label = { Text(stringResource(R.string.task_title)) }, enabled = !model.busy,
                    )
                    TaskDateField(R.string.task_planned_day, planned, today, !model.busy) { planned = it }
                    TaskDateField(R.string.task_deadline_label, deadline, today, !model.busy) { deadline = it }
                    Text(stringResource(R.string.task_dates_hint), style = MaterialTheme.typography.bodySmall)
                    if (projects.isNotEmpty()) {
                        Text(stringResource(R.string.task_project), fontWeight = FontWeight.SemiBold)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(projectId == null, { projectId = null },
                                { Text(stringResource(R.string.task_project_none)) }, enabled = !model.busy)
                            for (project in projects) FilterChip(projectId == project.id, { projectId = project.id },
                                { Text(project.title) }, enabled = !model.busy)
                        }
                    }
                    Text(stringResource(R.string.task_priority), fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (choice in TaskPriority.entries) FilterChip(
                            priority == choice.value, { priority = choice.value }, { Text(stringResource(choice.label)) },
                            enabled = !model.busy,
                        )
                    }
                }
            }

            Panel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ReminderSwitch(reminderOn, !model.busy) { checked ->
                        reminderOn = checked
                        if (checked && reminderDay == null) reminderDay = planned ?: deadline ?: today.toEpochDay()
                    }
                    if (reminderOn) {
                        TaskDateField(
                            R.string.task_reminder_day, reminderDay, today, !model.busy, clear = false,
                        ) { reminderDay = it }
                        OutlinedButton({ timePicker = true }, Modifier.fillMaxWidth(), enabled = !model.busy) {
                            Text(stringResource(R.string.reminders_when, planClockLabel(minute)))
                        }
                        ReminderPermission(ENTRY_REMINDER_CHANNEL)
                    }
                }
            }

            Panel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.task_repeat), fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for ((value, label) in listOf(
                            0 to R.string.task_repeat_none,
                            RepeatMode.Calendar.code to R.string.task_repeat_calendar,
                            RepeatMode.AfterCompletion.code to R.string.task_repeat_after,
                        )) FilterChip(mode == value, { mode = value },
                            { Text(stringResource(label)) }, enabled = !model.busy)
                    }
                    if (mode != 0) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (choice in RepeatUnit.entries) FilterChip(
                                unit == choice.code, { unit = choice.code },
                                { Text(stringResource(repeatUnitLabel(choice, mode))) }, enabled = !model.busy,
                            )
                        }
                        if (mode == RepeatMode.AfterCompletion.code || unit == RepeatUnit.Months.code) {
                            val after = mode == RepeatMode.AfterCompletion.code
                            OutlinedTextField(
                                if (after) every else monthDay,
                                { value -> if (value.length <= 2 && value.all(Char::isDigit)) {
                                    if (after) every = value else monthDay = value
                                } },
                                Modifier.fillMaxWidth(), singleLine = true, enabled = !model.busy,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                label = { Text(stringResource(if (after) R.string.task_repeat_every else R.string.task_repeat_month_day)) },
                            )
                        }
                        if (needsAnchor) Text(stringResource(R.string.task_repeat_need_date), color = MaterialTheme.colorScheme.error)
                    }
                }
            }

            Panel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.task_steps), fontWeight = FontWeight.SemiBold)
                    for ((index, step) in stepTitles.withIndex()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(step, Modifier.weight(1f))
                            TextButton({
                                stepTitles = ArrayList(stepTitles.filterIndexed { i, _ -> i != index })
                                stepChecks = stepChecks.filterIndexed { i, _ -> i != index }.toBooleanArray()
                            }, enabled = !model.busy) { Text(stringResource(R.string.task_step_remove)) }
                        }
                    }
                    if (stepTitles.size < MAX_TASK_STEPS) {
                        OutlinedTextField(
                            stepDraft, { if (it.length <= TASK_TITLE_LIMIT) stepDraft = it }, Modifier.fillMaxWidth(),
                            singleLine = true, enabled = !model.busy,
                            label = { Text(stringResource(R.string.task_step_new)) },
                        )
                        TextButton({
                            stepTitles = ArrayList(stepTitles + stepDraft.trim())
                            stepChecks += false
                            stepDraft = ""
                        }, enabled = stepDraft.isNotBlank() && !model.busy) {
                            Text(stringResource(R.string.task_step_add))
                        }
                    }
                }
            }
            if (model.failed) TaskSaveError()
        }
        Button(
            onClick = {
                val reminder = if (reminderOn) TaskReminder(requireNotNull(reminderDay), minute) else null
                val steps = stepTitles.mapIndexed { i, step -> TaskStep(task.id, i, step, stepChecks[i]) }
                model.save(task.copy(
                    title = title.trim(), plannedDay = planned, deadlineDay = deadline, projectId = projectId,
                    priority = priority, reminder = reminder, repeat = validRepeat,
                ), steps, close)
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 7.dp),
            enabled = enabled,
        ) { Text(stringResource(R.string.task_save)) }
    }
    if (timePicker) PlanTimeDialog(minute, { timePicker = false }) {
        minute = it
        timePicker = false
    }
}

@Composable
private fun TaskDateField(
    @StringRes label: Int, date: Long?, today: LocalDate, enabled: Boolean, clear: Boolean = true, select: (Long?) -> Unit,
) {
    var picking by rememberSaveable { mutableStateOf(false) }
    Column {
        Text(stringResource(label), style = MaterialTheme.typography.labelLarge)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(
                { picking = true }, Modifier.weight(1f), enabled = enabled,
            ) { Text(date?.let { calendarDateLabel(LocalDate.ofEpochDay(it)) } ?: stringResource(R.string.task_choose_date)) }
            if (clear && date != null) TextButton({ select(null) }, enabled = enabled) {
                Text(stringResource(R.string.task_clear_date))
            }
        }
    }
    if (picking) CalendarDateDialog(date ?: today.toEpochDay(), { picking = false }) {
        select(it)
        picking = false
    }
}

@Composable
internal fun taskRepeatLabel(rule: TaskRepeat): String {
    val unit = RepeatUnit.entries.first { it.code == rule.unit }
    if (rule.mode == RepeatMode.Calendar.code) {
        return if (unit == RepeatUnit.Months) stringResource(R.string.task_repeat_monthly_on, requireNotNull(rule.monthDay))
        else stringResource(repeatUnitLabel(unit, rule.mode))
    }
    val count = pluralStringResource(when (unit) {
        RepeatUnit.Days -> R.plurals.task_repeat_day_count
        RepeatUnit.Weeks -> R.plurals.task_repeat_week_count
        RepeatUnit.Months -> R.plurals.task_repeat_month_count
    }, rule.every, rule.every)
    return stringResource(R.string.task_repeat_after_count, count)
}

@StringRes
private fun repeatUnitLabel(unit: RepeatUnit, mode: Int): Int =
    if (mode == RepeatMode.Calendar.code) when (unit) {
        RepeatUnit.Days -> R.string.task_repeat_daily
        RepeatUnit.Weeks -> R.string.task_repeat_weekly
        RepeatUnit.Months -> R.string.task_repeat_monthly
    } else when (unit) {
        RepeatUnit.Days -> R.string.task_repeat_days
        RepeatUnit.Weeks -> R.string.task_repeat_weeks
        RepeatUnit.Months -> R.string.task_repeat_months
    }

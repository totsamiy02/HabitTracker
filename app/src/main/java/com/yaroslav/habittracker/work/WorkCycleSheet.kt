package com.yaroslav.habittracker.work

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yaroslav.habittracker.R
import com.yaroslav.habittracker.calendar.CalendarDateDialog
import com.yaroslav.habittracker.calendar.CalendarFilter
import com.yaroslav.habittracker.calendar.MonthPanel
import com.yaroslav.habittracker.calendar.calendarDateLabel
import com.yaroslav.habittracker.ui.Panel
import java.time.LocalDate
import java.time.YearMonth

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WorkCycleSheet(
    model: WorkViewModel,
    initialDay: Long,
    schedule: WorkSchedule,
    templates: WorkLoad<List<ShiftTemplate>>,
    dismiss: () -> Unit,
    saved: (LocalDate) -> Unit,
) {
    val existing = remember(initialDay) {
        schedule.cycles.lastOrNull { it.startDay <= initialDay } ?: schedule.cycles.firstOrNull()
    }
    val minimum = schedule.cycles.firstOrNull()?.startDay
        ?: LocalDate.now().toEpochDay().coerceIn(workDays)
    var start by rememberSaveable(initialDay) { mutableLongStateOf(maxOf(initialDay, minimum)) }
    var rhythm by rememberSaveable(initialDay) { mutableStateOf(existing?.rhythm ?: WorkRhythm.TwoTwo) }
    var templateId by rememberSaveable(initialDay) { mutableLongStateOf(if (existing == null) -1L else 0L) }
    var previewDate by rememberSaveable(initialDay) { mutableStateOf<Long?>(null) }
    var previewBase by remember { mutableStateOf<WorkSchedule?>(null) }
    var chooseDate by rememberSaveable { mutableStateOf(false) }
    var chooseTemplate by remember { mutableStateOf(false) }

    val builtIn = builtInShiftTemplates()
    val savedTemplates = (templates as? WorkLoad.Ready)?.value.orEmpty()
    val current = existing?.let {
        ShiftTemplate(0L, it.title, it.night, it.hours, it.hourlyKopecks)
    }
    val options = listOfNotNull(current) + builtIn + savedTemplates
    val chosenTemplate = options.firstOrNull { it.id == templateId }
    val draft = chosenTemplate?.let {
        WorkCycle(start, rhythm.onDays, it.title, it.night, it.hours, it.hourlyKopecks)
    }
    val day = previewDate
    val baseline = previewBase ?: schedule
    val conflict = day != null && baseline.cycles != schedule.cycles

    fun back() {
        if (model.writing) return
        if (previewDate == null) dismiss()
        else {
            previewDate = null
            previewBase = null
            model.beginEdit()
        }
    }

    ModalBottomSheet(onDismissRequest = ::back,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        BackHandler(enabled = day != null, onBack = ::back)
        Column(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (day != null && draft != null) {
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CyclePreview(draft, baseline, LocalDate.ofEpochDay(day)) {
                        previewDate = it.toEpochDay()
                    }
                }
                if (conflict || model.failed) {
                    Text(
                        stringResource(if (conflict) R.string.work_cycle_preview_updated else R.string.work_write_error),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(::back, Modifier.weight(1f), enabled = !model.writing) {
                        Text(stringResource(R.string.back))
                    }
                    Button(
                        onClick = { model.save(draft, baseline.cycles) { saved(LocalDate.ofEpochDay(start)) } },
                        modifier = Modifier.weight(1.55f),
                        enabled = !model.writing && !conflict,
                    ) { Text(stringResource(R.string.work_cycle_save)) }
                }
            } else {
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        stringResource(if (existing == null) R.string.work_cycle else R.string.work_cycle_change),
                        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (option in WorkRhythm.entries) {
                            FilterChip(
                                selected = rhythm == option,
                                onClick = { rhythm = option },
                                modifier = Modifier.weight(1f),
                                label = {
                                    Column(Modifier.padding(vertical = 5.dp)) {
                                        Text(rhythmLabel(option), fontWeight = FontWeight.SemiBold)
                                        Text(
                                            stringResource(if (option == WorkRhythm.TwoTwo) R.string.work_cycle_2_2_hint
                                                else R.string.work_cycle_5_2_hint),
                                            style = MaterialTheme.typography.labelSmall,
                                        )
                                    }
                                },
                            )
                        }
                    }
                    Text(
                        stringResource(if (existing == null) R.string.work_cycle_start else R.string.work_cycle_apply_from),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    OutlinedButton({ chooseDate = true }, Modifier.fillMaxWidth()) {
                        Text(calendarDateLabel(LocalDate.ofEpochDay(start)))
                    }
                    if (start < minimum) {
                        Text(stringResource(R.string.work_cycle_date_hint, calendarDateLabel(LocalDate.ofEpochDay(minimum))),
                            color = MaterialTheme.colorScheme.error)
                    }
                    Text(stringResource(R.string.work_cycle_template), style = MaterialTheme.typography.labelLarge)
                    androidx.compose.foundation.layout.Box {
                        OutlinedButton({ chooseTemplate = true }, Modifier.fillMaxWidth()) {
                            Text(chosenTemplate?.let { cycleTemplateLabel(it) } ?: stringResource(R.string.work_cycle_template))
                        }
                        DropdownMenu(expanded = chooseTemplate, onDismissRequest = { chooseTemplate = false }) {
                            for (option in options) {
                                DropdownMenuItem(
                                    text = { Text(cycleTemplateLabel(option)) },
                                    onClick = {
                                        templateId = option.id
                                        chooseTemplate = false
                                    },
                                )
                            }
                        }
                    }
                    if (templates == WorkLoad.Failed) WorkError(model::retry)
                    Text(
                        stringResource(if (existing == null) R.string.work_cycle_begin_hint else R.string.work_cycle_change_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Button(
                    onClick = {
                        previewBase = schedule
                        previewDate = start
                    },
                    enabled = start >= minimum && draft?.isValid() == true,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.work_cycle_preview_action)) }
                TextButton(::back, Modifier.fillMaxWidth()) { Text(stringResource(R.string.cancel)) }
            }
        }
    }
    if (chooseDate) {
        CalendarDateDialog(start, dismiss = { chooseDate = false }) {
            start = it
            chooseDate = false
        }
    }
}

@Composable
private fun CyclePreview(
    cycle: WorkCycle,
    schedule: WorkSchedule,
    date: LocalDate,
    select: (LocalDate) -> Unit,
) {
    val day = date.toEpochDay()
    val month = YearMonth.from(date)
    val first = month.atDay(1).toEpochDay()
    val last = month.atEndOfMonth().toEpochDay()
    val proposed = remember(schedule, cycle) { schedule.withCycle(cycle) }
    val preview = remember(schedule, proposed, first, last) { schedule.shifts(first - 1, last, proposed) }
    val starts = preview.startingOn(day)
    val continues = preview.continuingOn(day)
    val removed = remember(schedule, starts, day) {
        starts.none { it.cycleDay != null } && schedule.shifts(day, day).any { it.id < 0 }
    }
    val count = preview.count { it.cycleDay != null && it.actual == null && it.day in maxOf(first, cycle.startDay)..last }
    Text(stringResource(R.string.work_cycle_preview), style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.SemiBold)
    Text(stringResource(R.string.work_cycle_template_hours, rhythmLabel(requireNotNull(cycle.rhythm)), cycle.title),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(calendarDateLabel(LocalDate.ofEpochDay(cycle.startDay)), fontWeight = FontWeight.SemiBold)
            Text(stringResource(R.string.work_shift_count, count), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.work_cycle_preview_repeats), style = MaterialTheme.typography.bodySmall)
        }
    }
    MonthPanel(
        selected = date, entryDates = emptySet(), shifts = preview, filter = CalendarFilter.Shifts,
        select = select,
        moveMonth = { offset ->
            val next = month.plusMonths(offset)
            select(next.atDay(minOf(date.dayOfMonth, next.lengthOfMonth())))
        },
    )
    Text(calendarDateLabel(date), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
    for (shift in continues + starts) {
        Panel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(shift.title, fontWeight = FontWeight.SemiBold)
                Text(shiftTimeLabel(shift.hours), style = MaterialTheme.typography.bodyMedium)
                val hint = when {
                    shift.day != day -> R.string.work_continues
                    shift.actual != null -> R.string.work_worked_status
                    shift.cycleDay != null && shift.id > 0L -> R.string.work_cycle_override
                    shift.hours.crossesMidnight -> R.string.work_finish_next_day
                    else -> null
                }
                hint?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
    if (removed || (starts.isEmpty() && continues.isEmpty())) {
        Text(
            stringResource(when {
                removed -> R.string.work_cycle_preview_removed
                day < cycle.startDay -> R.string.work_cycle_preview_before
                else -> R.string.work_cycle_preview_day_off
            }),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    if (schedule.cycles.isNotEmpty()) {
        Text(stringResource(R.string.work_cycle_preview_preserves), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun rhythmLabel(rhythm: WorkRhythm) =
    stringResource(if (rhythm == WorkRhythm.TwoTwo) R.string.work_cycle_2_2 else R.string.work_cycle_5_2)

@Composable
private fun cycleTemplateLabel(template: ShiftTemplate): String {
    val title = if (template.id == 0L) stringResource(R.string.work_cycle_current_template, template.title)
        else template.title
    return stringResource(R.string.work_cycle_template_hours, title, shiftTimeLabel(template.hours))
}

package com.yaroslav.habittracker.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yaroslav.habittracker.R
import com.yaroslav.habittracker.calendar.CalendarViewModel
import com.yaroslav.habittracker.calendar.DayPlan
import com.yaroslav.habittracker.calendar.DayPlanProgress
import com.yaroslav.habittracker.calendar.PlanProgressState
import com.yaroslav.habittracker.calendar.planClockLabel
import com.yaroslav.habittracker.habits.FirstHabitCard
import com.yaroslav.habittracker.habits.HabitDayProgress
import com.yaroslav.habittracker.habits.HabitProgress
import com.yaroslav.habittracker.habits.HabitsState
import com.yaroslav.habittracker.habits.HabitsViewModel
import com.yaroslav.habittracker.habits.Mosaic
import com.yaroslav.habittracker.habits.Screen
import com.yaroslav.habittracker.habits.Tab
import com.yaroslav.habittracker.habits.WeeklyGoalLabel
import com.yaroslav.habittracker.habits.mosaicLayout
import com.yaroslav.habittracker.habits.quantitySummary
import com.yaroslav.habittracker.habits.russianLocale
import com.yaroslav.habittracker.tasks.ChecklistTask
import com.yaroslav.habittracker.tasks.QuickTaskDialog
import com.yaroslav.habittracker.tasks.TaskCard
import com.yaroslav.habittracker.tasks.dueTasks
import com.yaroslav.habittracker.tasks.TaskState
import com.yaroslav.habittracker.tasks.TaskViewModel
import com.yaroslav.habittracker.timer.ActiveTimer
import com.yaroslav.habittracker.timer.FocusSession
import com.yaroslav.habittracker.timer.TimerStartRequest
import com.yaroslav.habittracker.timer.TimerViewModel
import com.yaroslav.habittracker.timer.TodayTimerBar
import com.yaroslav.habittracker.timer.suggestedPlanSeconds
import com.yaroslav.habittracker.ui.AppIcon
import com.yaroslav.habittracker.ui.Panel
import com.yaroslav.habittracker.ui.ScreenContent
import com.yaroslav.habittracker.work.UpcomingWork
import com.yaroslav.habittracker.work.WorkLoad
import com.yaroslav.habittracker.work.WorkMark
import com.yaroslav.habittracker.work.WorkViewModel
import com.yaroslav.habittracker.work.ShiftMarker
import com.yaroslav.habittracker.work.shiftTimeLabel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch

private val todayFormat = DateTimeFormatter.ofPattern("EEEE, d MMMM", russianLocale)
private val shiftDateFormat = DateTimeFormatter.ofPattern("d MMMM", russianLocale)
private val monthShort = DateTimeFormatter.ofPattern("LLL", russianLocale)

@Composable
internal fun TodayScreen(
    state: HabitsState.Loaded,
    habits: HabitsViewModel,
    calendar: CalendarViewModel,
    work: WorkViewModel,
    tasks: TaskViewModel,
    snackbar: SnackbarHostState,
    timer: TimerViewModel,
    active: ActiveTimer?,
    openTimer: () -> Unit,
    startTimer: (TimerStartRequest) -> Unit,
) {
    val date = state.date
    val day = date.toEpochDay()
    val taskState by tasks.tasks.collectAsStateWithLifecycle()
    val focus = dayFocusState(habits, day)
    var quickTask by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(habits.quickTaskRequested) {
        if (habits.quickTaskRequested) {
            tasks.clearError()
            quickTask = true
            habits.consumeQuickTask()
        }
    }
    val scope = rememberCoroutineScope()
    val undo = stringResource(R.string.task_undo)
    val taskCompleted = stringResource(R.string.task_completed_notice)
    val taskReopened = stringResource(R.string.task_reopened_notice)
    val inboxMessage = stringResource(R.string.task_inbox_saved)
    val openInbox = stringResource(R.string.task_inbox_open)

    fun toggle(task: ChecklistTask) {
        tasks.toggle(task) {
            scope.launch {
                snackbar.currentSnackbarData?.dismiss()
                val result = snackbar.showSnackbar(
                    if (task.done) taskReopened else taskCompleted, undo, duration = SnackbarDuration.Short,
                )
                if (result == SnackbarResult.ActionPerformed) tasks.toggle(task.copy(done = !task.done))
            }
        }
    }
    val upcoming by work.upcoming.collectAsStateWithLifecycle(WorkLoad.Loading)
    var plansAttempt by remember(date) { mutableIntStateOf(0) }
    val planState by key(date) {
        val plans = remember(calendar, date, plansAttempt) { calendar.observePlanProgress(date) }
        plans.collectAsStateWithLifecycle(initialValue = PlanProgressState.Loading)
    }
    val plans = (planState as? PlanProgressState.Ready)?.entries.orEmpty()
    val activeToday = active?.takeIf { running ->
        Instant.ofEpochMilli(running.startedAtMillis).atZone(ZoneId.of(running.zoneId))
            .toLocalDate() == date
    }
    val linkedPlan = plans.firstOrNull { it.plan.id == activeToday?.planId }?.plan
    val saved = timer.saved?.takeIf { session ->
        session.day == day && (session.taskTitle != null || session.planId != null &&
            state.habits.any { habit -> habit.sessions.any { it.id == session.id } })
    }
    val unavailableIds = state.habits.filter { it.habit.archived || it.pauseToday != null }.mapTo(mutableSetOf()) { it.habit.id }
    val linkedHabits = plans.mapNotNull { it.plan.habitId }.toSet()
    val shownHabits = state.active.filter { progress ->
        progress.habit.isScheduled(date.dayOfWeek) || progress.habit.id in linkedHabits
    }

    fun openCalendar() {
        calendar.select(date)
        habits.selectTab(Tab.Calendar)
    }

    ScreenContent {
        TodayHeader(date) {
            tasks.clearError()
            quickTask = true
        }
        if (active != null) {
            TodayTimerBar(timer, active, linkedPlan, state.habits, open = openTimer)
        } else if (saved != null) {
            SavedSessionBanner(saved, state.habits)
        }
        timer.notice?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
        (upcoming as? WorkLoad.Ready)?.value?.let { entry ->
            TodayShiftCard(entry) {
                work.todayTarget = entry.openDay
                calendar.select(entry.openDay)
                habits.selectTab(Tab.Calendar)
            }
        }

        if (focus != null && taskState is TaskState.Ready) {
            DayFocusSection(
                focus, (taskState as TaskState.Ready).items, active == null && !timer.busy,
                openTemplates = { habits.open(Screen.FocusTemplates) },
                editPins = { habits.open(Screen.FocusPins) },
                openTask = { tasks.clearError(); habits.open(Screen.TaskDetails(it)) },
                toggle = ::toggle,
                start = { startTimer(taskFocusRequest(it.title, focus.preset.workMinutes)) },
            )
        }

        OutlinedButton({ habits.open(Screen.Journal) }, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.journal_title))
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeading(R.string.calendar_plans)
            when (val current = planState) {
                PlanProgressState.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                PlanProgressState.Failed -> TodaySectionError(R.string.calendar_load_error) { plansAttempt++ }
                is PlanProgressState.Ready -> {
                    if (current.entries.isEmpty()) {
                        TodayEmptyCard(R.string.today_plans_empty, R.string.calendar_back, ::openCalendar)
                    }
                    for (entry in current.entries) {
                        val planTimer = activeToday?.takeIf { it.planId == entry.plan.id }
                        TodayPlanCard(entry, planTimer, !timer.busy && active == null,
                            archived = entry.plan.habitId in unavailableIds) { plan ->
                            if (plan.focusTaskId != null) {
                                startTimer(taskFocusRequest(plan.title, plan.durationMinutes ?: 25, plan.id))
                            } else {
                                val habit = state.habits.firstOrNull { it.habit.id == plan.habitId }
                                val seconds = suggestedPlanSeconds(plan, habit, entry.recordedMillis)
                                startTimer(TimerStartRequest(seconds * 1_000L, planId = plan.id))
                            }
                        }
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionHeading(R.string.habits, Modifier.weight(1f))
                if (active == null) {
                    FilledTonalIconButton(onClick = openTimer) {
                        AppIcon(R.drawable.ic_timer_status, description = stringResource(R.string.timer))
                    }
                }
                if (state.habits.isNotEmpty()) {
                    FilledTonalIconButton(onClick = { habits.open(Screen.HabitEditor()) }) {
                        AppIcon(R.drawable.ic_add, description = stringResource(R.string.create_habit))
                    }
                }
            }
            if (state.habits.isEmpty()) {
                FirstHabitCard { habits.open(Screen.HabitEditor()) }
            } else {
                if (state.scheduled.count { !it.completedToday && it.habit.canMarkSimply } >= 2) {
                    OutlinedButton({ habits.open(Screen.BulkMark) }, Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.bulk_mark))
                    }
                }
                if (shownHabits.isEmpty()) {
                    val empty = if (state.active.isEmpty()) R.string.habit_active_empty else R.string.no_habits_today
                    Text(stringResource(empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                for (progress in shownHabits) {
                    TodayHabitCard(progress) { habits.open(Screen.HabitDetails(progress.habit.id)) }
                }
            }
            if (state.habits.isNotEmpty()) {
                TextButton(habits::openHabitList, Modifier.align(Alignment.End)) {
                    Text(stringResource(R.string.all_habits))
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionHeading(R.string.task_tab, Modifier.weight(1f))
                TextButton({ habits.selectTab(Tab.Tasks) }) { Text(stringResource(R.string.today_tasks_open)) }
            }
            when (val current = taskState) {
                TaskState.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                TaskState.Failed -> TodaySectionError(R.string.task_load_error, tasks::retry)
                is TaskState.Ready -> {
                    val due = current.items.dueTasks(day)
                    if (due.overdue.isEmpty() && due.today.isEmpty()) {
                        Panel(Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.today_tasks_empty), Modifier.padding(12.dp))
                        }
                    }
                    if (due.overdue.isNotEmpty()) {
                        Text(stringResource(R.string.task_overdue_count, due.overdue.size),
                            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error)
                        for (task in due.overdue) {
                            TaskCard(task, enabled = !tasks.busy, day = day, open = {
                                tasks.clearError()
                                habits.open(Screen.TaskDetails(task.id))
                            }) { toggle(task) }
                        }
                    }
                    if (due.overdue.isNotEmpty() && due.today.isNotEmpty()) {
                        Text(stringResource(R.string.task_due_today), style = MaterialTheme.typography.labelLarge)
                    }
                    for (task in due.today) {
                        TaskCard(task, enabled = !tasks.busy, day = day, open = {
                                tasks.clearError()
                                habits.open(Screen.TaskDetails(task.id))
                            }) { toggle(task) }
                    }
                    if (tasks.failed) {
                        Text(stringResource(R.string.task_save_error), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }

        OutlinedButton({ habits.open(Screen.Week) }, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.stats_title))
        }
    }
    if (quickTask) QuickTaskDialog(tasks, dismiss = { quickTask = false }) {
        quickTask = false
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            if (snackbar.showSnackbar(inboxMessage, openInbox, duration = SnackbarDuration.Long) ==
                SnackbarResult.ActionPerformed
            ) {
                tasks.showInbox = true
                habits.selectTab(Tab.Tasks)
            }
        }
    }
}

@Composable
private fun TodayHeader(date: LocalDate, quickAdd: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                stringResource(R.string.today),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                date.format(todayFormat).replaceFirstChar { it.titlecase(russianLocale) },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Surface(
            modifier = Modifier.clearAndSetSemantics {},
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(date.format(monthShort).trimEnd('.').uppercase(russianLocale), style = MaterialTheme.typography.labelSmall)
                Text(date.dayOfMonth.toString(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
        }
        FilledTonalIconButton(quickAdd) {
            AppIcon(R.drawable.ic_add, description = stringResource(R.string.task_quick_add))
        }
    }
}

@Composable
private fun SectionHeading(text: Int, modifier: Modifier = Modifier) {
    Text(
        stringResource(text),
        modifier.semantics { heading() },
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
    )
}

@Composable
private fun TodayPlanCard(
    entry: DayPlanProgress,
    active: ActiveTimer?,
    canStart: Boolean,
    archived: Boolean,
    start: (DayPlan) -> Unit,
) {
    val plan = entry.plan
    val recorded = entry.recordedMillis
    val hasFinished = recorded > 0 && (plan.durationMinutes == null || recorded >= plan.durationMinutes * 60_000L)
    val hint = when {
        recorded > 0 -> stringResource(R.string.today_plan_recorded, durationLabel(recorded))
        plan.durationMinutes != null -> stringResource(R.string.calendar_duration_minutes, plan.durationMinutes)
        else -> null
    }
    Panel(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                shape = RoundedCornerShape(10.dp),
            ) {
                Text(planClockLabel(plan.minuteOfDay), Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            }
            Column(Modifier.weight(1f)) {
                Text(plan.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (hint != null && !hasFinished) {
                    Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            when {
                active != null -> PlanStatus(stringResource(if (active.running) R.string.today_plan_running else R.string.today_plan_paused))
                hasFinished && hint != null -> PlanStatus(hint)
                archived -> PlanStatus(stringResource(R.string.habit_archived))
                plan.habitId != null || plan.focusTaskId != null -> {
                    val label = if (recorded > 0) R.string.today_plan_start_again else R.string.timer_start
                    val description = stringResource(R.string.today_plan_start_description, plan.title)
                    Button(
                        onClick = { start(plan) },
                        modifier = Modifier.semantics { contentDescription = description },
                        enabled = canStart,
                    ) { Text(stringResource(if (plan.focusTaskId != null) R.string.pomodoro else label)) }
                }
            }
        }
    }
}

@Composable
private fun PlanStatus(text: String) {
    Surface(
        shape = RoundedCornerShape(9.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Text(text, Modifier.padding(horizontal = 8.dp, vertical = 5.dp), style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun TodayHabitCard(progress: HabitProgress, open: () -> Unit) {
    val layout = progress.mosaicLayout()
    val target = progress.habit.targetMinutes
    val mosaicSize = if (target == null) 36.dp else 66.dp
    Panel(Modifier.fillMaxWidth(), onClick = open) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (target == null && progress.completedToday) {
                AppIcon(R.drawable.ic_check, Modifier.size(20.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(progress.habit.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (progress.pauseToday != null) {
                    Text(stringResource(R.string.habit_paused), style = MaterialTheme.typography.bodySmall)
                } else {
                    HabitDayProgress(progress)
                    progress.habit.quantityGoal?.let { goal ->
                        Text(quantitySummary(goal, progress.logToday?.quantity ?: 0), style = MaterialTheme.typography.bodySmall)
                    }
                }
                WeeklyGoalLabel(progress)
                if (target != null && progress.pauseToday == null && !progress.missedToday) {
                    val remaining = target * 60_000L - progress.todayMillis
                    val label = if (progress.completedToday) stringResource(R.string.habit_goal_met)
                    else stringResource(R.string.today_goal_remaining, durationLabel(remaining))
                    Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Mosaic(
                    progress.completedDays,
                    Modifier.size(mosaicSize),
                    emphasizeDay = progress.today.takeIf { progress.completedToday },
                    layout = layout,
                )
                Text(
                    stringResource(R.string.mosaic_progress, progress.completedDays, layout.capacity),
                    style = MaterialTheme.typography.labelSmall,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SavedSessionBanner(session: FocusSession, habits: List<HabitProgress>) {
    val addedCell = habits.any { it.earnedCellFrom(session) }
    Surface(
        Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(R.drawable.ic_check, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            Text(
                stringResource(if (addedCell) R.string.today_timer_saved_cell else R.string.today_timer_saved,
                    durationLabel(session.durationMillis)),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

internal fun HabitProgress.earnedCellFrom(session: FocusSession): Boolean {
    val target = (habit.targetMinutes ?: return false) * 60_000L
    if (!completedToday || session.day in marks || todayMillis - session.durationMillis >= target) return false
    return todayMillis >= target && sessions.any { it.id == session.id }
}

@Composable
private fun durationLabel(millis: Long): String = if (millis >= 60_000L) {
    stringResource(R.string.calendar_duration_minutes, millis / 60_000L)
} else {
    stringResource(R.string.calendar_duration_seconds, (millis / 1_000L).coerceAtLeast(1L))
}

@Composable
private fun TodayEmptyCard(message: Int, action: Int, open: () -> Unit) {
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(start = 14.dp, top = 12.dp, end = 14.dp)) {
            Text(stringResource(message), color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(open, Modifier.align(Alignment.End)) { Text(stringResource(action)) }
        }
    }
}

@Composable
private fun TodaySectionError(message: Int, retry: () -> Unit) {
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
            Text(stringResource(message), color = MaterialTheme.colorScheme.error)
            TextButton(onClick = retry) { Text(stringResource(R.string.retry)) }
        }
    }
}

@Composable
private fun TodayShiftCard(entry: UpcomingWork, open: () -> Unit) {
    val shift = entry.shift
    val date = LocalDate.ofEpochDay(shift.day)
    val hours = shift.hours
    val time = if (hours.crossesMidnight) {
        stringResource(R.string.work_today_overnight,
            shiftDateFormat.format(date), planClockLabel(hours.startMinute),
            shiftDateFormat.format(date.plusDays(1)), planClockLabel(hours.endMinute))
    } else {
        stringResource(R.string.work_today_same_day, todayFormat.format(date), shiftTimeLabel(hours))
    }
    val action = stringResource(R.string.work_today_open)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = action, onClick = open)
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ShiftMarker(if (shift.night) WorkMark.Night else WorkMark.Day)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(if (entry.ongoing) R.string.work_today_running else R.string.work_today_next),
                    style = MaterialTheme.typography.labelMedium,
                )
                Text(shift.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(time, style = MaterialTheme.typography.bodySmall)
            }
            AppIcon(R.drawable.ic_next)
        }
    }
}

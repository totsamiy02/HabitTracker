package com.yaroslav.habittracker.planning

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yaroslav.habittracker.R
import com.yaroslav.habittracker.calendar.CalendarDateDialog
import com.yaroslav.habittracker.calendar.calendarDateLabel
import com.yaroslav.habittracker.calendar.planClockLabel
import com.yaroslav.habittracker.habits.HabitsViewModel
import com.yaroslav.habittracker.tasks.ChecklistTask
import com.yaroslav.habittracker.tasks.taskDays
import com.yaroslav.habittracker.ui.AppIcon
import com.yaroslav.habittracker.ui.ErrorScreen
import com.yaroslav.habittracker.ui.LoadingScreen
import com.yaroslav.habittracker.ui.Panel
import com.yaroslav.habittracker.ui.ScreenContent
import com.yaroslav.habittracker.work.WORK_FIRST_DATE
import com.yaroslav.habittracker.work.workDuration
import java.time.LocalDate
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private sealed interface ReviewLoad {
    data object Loading : ReviewLoad
    data object Failed : ReviewLoad
    data class Ready(val review: WeekReview) : ReviewLoad
}

@Composable
internal fun WithWeekReview(
    model: HabitsViewModel,
    day: Long,
    today: LocalDate,
    content: @Composable (WeekReview) -> Unit,
) {
    var attempts by remember(day) { mutableIntStateOf(0) }
    val start = LocalDate.ofEpochDay(day)
    val flow = remember(model, day, today, attempts) {
        model.observeReview(start, today).map<WeekReview, ReviewLoad> { ReviewLoad.Ready(it) }
            .catch { emit(ReviewLoad.Failed) }
    }
    val state by flow.collectAsStateWithLifecycle(initialValue = ReviewLoad.Loading)
    when (val value = state) {
        ReviewLoad.Loading -> LoadingScreen()
        ReviewLoad.Failed -> ErrorScreen(R.string.week_load_error) { attempts++ }
        is ReviewLoad.Ready -> if (value.review.start == start) content(value.review) else LoadingScreen()
    }
}

@Composable
private fun periodLabel(start: LocalDate): String =
    stringResource(R.string.review_week_period, calendarDateLabel(start), calendarDateLabel(start.plusDays(6)))

@Composable
internal fun WeekOverviewScreen(
    review: WeekReview,
    today: LocalDate,
    move: (Long) -> Unit,
    openTasks: (Boolean) -> Unit,
    openGoal: (Long) -> Unit,
    openShift: (LocalDate) -> Unit,
) {
    var showShifts by rememberSaveable(review.start.toEpochDay()) { mutableStateOf(false) }
    ScreenContent {
        Panel(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ move(review.start.minusWeeks(1).toEpochDay()) },
                    enabled = review.start.minusWeeks(1) >= WORK_FIRST_DATE) {
                    AppIcon(R.drawable.ic_back, description = stringResource(R.string.work_previous_period))
                }
                Text(periodLabel(review.start), Modifier.weight(1f), textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleSmall)
                IconButton({ move(review.start.plusWeeks(1).toEpochDay()) },
                    enabled = review.start < today.weekStart()) {
                    AppIcon(R.drawable.ic_next, description = stringResource(R.string.work_next_period))
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReviewMetric(review.completed.size, R.string.review_completed_title, R.string.review_closed_by_date,
                Modifier.weight(1f)) { openTasks(true) }
            ReviewMetric(review.open.size, R.string.review_open_title,
                if (review.moved.isEmpty()) R.string.review_choose_move else R.string.review_moved,
                Modifier.weight(1f)) { openTasks(false) }
        }
        Panel(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.review_shift_load), style = MaterialTheme.typography.titleMedium)
                if (review.shifts.isEmpty()) {
                    Text(stringResource(R.string.review_shifts_empty), style = MaterialTheme.typography.bodySmall)
                } else {
                    Text(stringResource(R.string.review_shift_summary, review.shifts.size, review.shifts.count { it.night }),
                        style = MaterialTheme.typography.bodySmall)
                    val maximum = maxOf(1, review.plannedMinutes, review.actualMinutes).toFloat()
                    WorkBar(stringResource(R.string.stats_work_plan), workDuration(review.plannedMinutes.toLong()), review.plannedMinutes / maximum)
                    val actual = if (review.shifts.any { it.actual != null }) workDuration(review.actualMinutes.toLong())
                    else stringResource(R.string.review_shifts_unconfirmed)
                    WorkBar(stringResource(R.string.stats_work_fact), actual, review.actualMinutes / maximum)
                    OutlinedButton({ showShifts = !showShifts }, Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.work_shifts))
                    }
                }
            }
        }
        if (showShifts) {
            for (shift in review.shifts) {
                val date = LocalDate.ofEpochDay(shift.day)
                val start = planClockLabel(shift.planned.startMinute)
                val end = planClockLabel(shift.planned.endMinute)
                val subtitle = if (shift.planned.crossesMidnight) {
                    stringResource(R.string.review_shift_night_time, calendarDateLabel(date), start,
                        calendarDateLabel(date.plusDays(1)), end)
                } else stringResource(R.string.review_shift_time, calendarDateLabel(date), start, end)
                ReviewRow(shift.title, subtitle) { openShift(date) }
            }
        }
        Text(stringResource(R.string.review_goals), style = MaterialTheme.typography.titleMedium)
        if (review.goals.isEmpty()) Text(stringResource(R.string.review_no_goals), style = MaterialTheme.typography.bodySmall)
        for (goal in review.goals) {
            ReviewRow(goal.habit.name, goalLabel(goal, review.start)) { openGoal(goal.habit.id) }
        }
    }
}

@Composable
private fun goalLabel(goal: ReviewGoal, start: LocalDate): String {
    val target = goal.goal
    if (target != null) return stringResource(R.string.review_goal_count, goal.completed, target)
    val recorded = goal.history.any { it.startDay <= start.toEpochDay() }
    return stringResource(if (recorded) R.string.review_goal_disabled else R.string.review_goal_unknown)
}

@Composable
private fun ReviewMetric(count: Int, title: Int, info: Int, modifier: Modifier, open: () -> Unit) {
    Panel(modifier, onClick = open) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Text(count.toString(), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
            Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(info), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun WorkBar(label: String, duration: String, progress: Float) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Text(duration, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.End)
    }
    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun ReviewRow(title: String, subtitle: String, open: () -> Unit) {
    Panel(Modifier.fillMaxWidth(), onClick = open) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun ReviewTasksScreen(
    review: WeekReview,
    completed: Boolean,
    today: LocalDate,
    writing: Boolean,
    openTask: (Long) -> Unit,
    move: (Long, Set<Long>) -> Unit,
) {
    val first = review.start.toEpochDay()
    val earliest = maxOf(today.toEpochDay(), first + 7)
    var selected by rememberSaveable(first) { mutableStateOf(longArrayOf()) }
    var day by rememberSaveable(first) { mutableLongStateOf(earliest.coerceAtMost(taskDays.last)) }
    var calendar by rememberSaveable(first) { mutableStateOf(false) }
    val picked = selected.toSet().intersect(review.open.map { it.id }.toSet())
    ScreenContent {
        Text(periodLabel(review.start), style = MaterialTheme.typography.titleMedium)
        if (completed) {
            if (review.completed.isEmpty()) Text(stringResource(R.string.review_completed_empty))
            for (task in review.completed) {
                val date = LocalDate.ofEpochDay(requireNotNull(task.completedDay))
                ReviewRow(task.title, stringResource(R.string.review_closed, calendarDateLabel(date))) { openTask(task.id) }
            }
            Text(stringResource(R.string.review_closed_unknown), style = MaterialTheme.typography.bodySmall)
        } else {
            if (review.open.isEmpty()) Text(stringResource(R.string.review_tasks_empty))
            else Text(stringResource(R.string.review_pick), style = MaterialTheme.typography.bodySmall)
            for (task in review.open) {
                val checked = task.id in picked
                Panel(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth().toggleable(checked, enabled = !writing, role = Role.Checkbox) {
                            selected = if (checked) picked.minus(task.id).toLongArray() else (picked + task.id).toLongArray()
                        }.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked, onCheckedChange = null)
                        Column {
                            Text(task.title, style = MaterialTheme.typography.titleSmall)
                            TaskDates(task)
                        }
                    }
                }
            }
            if (review.open.isNotEmpty()) {
                Text(stringResource(R.string.review_new_day))
                OutlinedButton({ calendar = true }, Modifier.fillMaxWidth(), enabled = !writing) {
                    Text(calendarDateLabel(LocalDate.ofEpochDay(day)))
                }
                Text(stringResource(R.string.review_keep_deadline), style = MaterialTheme.typography.bodySmall)
                if (review.open.any { it.id in picked && it.deadlineDay?.let { due -> due < day } == true }) {
                    Text(stringResource(R.string.review_after_deadline), style = MaterialTheme.typography.bodySmall)
                }
                if (day < earliest) Text(stringResource(R.string.review_invalid_date), color = MaterialTheme.colorScheme.error)
                Button({ move(day, picked) }, Modifier.fillMaxWidth(), enabled = !writing && day in earliest..taskDays.last && picked.isNotEmpty()) {
                    Text(stringResource(R.string.review_move))
                }
            }
            if (review.moved.isNotEmpty()) Text(stringResource(R.string.review_moved), style = MaterialTheme.typography.titleMedium)
            for ((task, change) in review.moved) {
                ReviewRow(task.title, stringResource(R.string.review_moved_to, calendarDateLabel(LocalDate.ofEpochDay(change.toDay)))) {
                    openTask(task.id)
                }
            }
        }
    }
    if (calendar) CalendarDateDialog(day, { calendar = false }) {
        day = it
        calendar = false
    }
}

@Composable
private fun TaskDates(task: ChecklistTask) {
    task.plannedDay?.let {
        Text(stringResource(R.string.task_planned_day, calendarDateLabel(LocalDate.ofEpochDay(it))),
            style = MaterialTheme.typography.bodySmall)
    }
    task.deadlineDay?.let {
        Text(stringResource(R.string.task_deadline, calendarDateLabel(LocalDate.ofEpochDay(it))),
            style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun ReviewGoalScreen(review: WeekReview, id: Long, today: LocalDate, writing: Boolean, save: (Int?, LocalDate) -> Unit) {
    val goal = review.goals.firstOrNull { it.habit.id == id }
    if (goal == null) {
        ScreenContent { Text(stringResource(R.string.review_goal_unknown)) }
        return
    }
    val first = today.weekStart()
    var nextWeek by rememberSaveable(id) { mutableStateOf(false) }
    val starts = if (nextWeek) first.plusWeeks(1) else first
    var adjusted by rememberSaveable(id, starts.toEpochDay()) {
        mutableIntStateOf(effectiveWeeklyGoal(goal.habit, goal.history, starts.toEpochDay(), first.toEpochDay()) ?: 0)
    }
    val editable = !writing && !goal.habit.archived
    ScreenContent {
        Panel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(goal.habit.name, style = MaterialTheme.typography.titleLarge)
                Text(periodLabel(review.start), style = MaterialTheme.typography.bodySmall)
                Text(goalLabel(goal, review.start))
            }
        }
        if (!goal.habit.archived) {
            Text(stringResource(R.string.review_goal_start), style = MaterialTheme.typography.titleSmall)
            FilterChip(!nextWeek, { nextWeek = false }, { Text(calendarDateLabel(first)) }, enabled = editable)
            FilterChip(nextWeek, { nextWeek = true }, { Text(calendarDateLabel(first.plusWeeks(1))) }, enabled = editable)
            val decrease = stringResource(R.string.review_goal_decrease)
            val increase = stringResource(R.string.review_goal_increase)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton({ adjusted-- }, Modifier.semantics { contentDescription = decrease },
                    enabled = editable && adjusted > 0) { Text("−") }
                Text(if (adjusted == 0) stringResource(R.string.review_goal_disabled) else adjusted.toString(),
                    style = MaterialTheme.typography.titleMedium)
                OutlinedButton({ adjusted++ }, Modifier.semantics { contentDescription = increase },
                    enabled = editable && adjusted < 7) { Text("+") }
            }
            Text(stringResource(R.string.review_goal_rule), style = MaterialTheme.typography.bodySmall)
            Button({ save(adjusted.takeUnless { it == 0 }, starts) }, Modifier.fillMaxWidth(), enabled = editable) {
                Text(stringResource(R.string.save_changes))
            }
        }
        Text(stringResource(R.string.review_goal_history), style = MaterialTheme.typography.titleMedium)
        if (goal.history.isEmpty()) Text(stringResource(R.string.review_goal_unknown), style = MaterialTheme.typography.bodySmall)
        for (change in goal.history.sortedByDescending { it.startDay }) {
            val label = stringResource(R.string.review_goal_effective, calendarDateLabel(LocalDate.ofEpochDay(change.startDay)))
            Text(label + " · " + (change.target?.toString() ?: stringResource(R.string.review_goal_disabled)))
        }
    }
}

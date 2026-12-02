package com.yaroslav.habittracker.planning

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.yaroslav.habittracker.R
import com.yaroslav.habittracker.calendar.calendarDateLabel
import com.yaroslav.habittracker.habits.russianLocale
import com.yaroslav.habittracker.timer.FocusRecordCard
import com.yaroslav.habittracker.ui.AppIcon
import com.yaroslav.habittracker.ui.ErrorScreen
import com.yaroslav.habittracker.ui.Panel
import com.yaroslav.habittracker.ui.ScreenContent
import com.yaroslav.habittracker.work.workDuration
import com.yaroslav.habittracker.work.workMonthLabel
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle

private val dayLabel = DateTimeFormatter.ofPattern("d MMMM", russianLocale)

private enum class Topic(val label: Int) {
    Work(R.string.stats_work), Focus(R.string.stats_focus), Habits(R.string.stats_habits),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WeekScreen(
    state: WeekState,
    model: WeekViewModel,
    openShift: (LocalDate) -> Unit,
    openFocus: (String) -> Unit,
    openReview: (LocalDate) -> Unit,
) {
    var topic by rememberSaveable { mutableStateOf(Topic.Work) }
    var selectedDay by rememberSaveable(state.range.from.toEpochDay(), state.unit, topic) { mutableStateOf<Long?>(null) }
    ScreenContent {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(state.unit == StatsUnit.Week, { model.select(StatsUnit.Week) }, { Text(stringResource(R.string.stats_week)) })
            FilterChip(state.unit == StatsUnit.Month, { model.select(StatsUnit.Month) }, { Text(stringResource(R.string.stats_month)) })
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ model.move(-1) }) {
                AppIcon(R.drawable.ic_back, description = stringResource(R.string.work_previous_period))
            }
            Text(
                if (state.unit == StatsUnit.Month) workMonthLabel(state.range.from) else rangeLabel(state.range),
                Modifier.weight(1f), textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold,
            )
            IconButton({ model.move(1) }) {
                AppIcon(R.drawable.ic_next, description = stringResource(R.string.work_next_period))
            }
        }
        val previousWeek = LocalDate.now().weekStart().minusWeeks(1)
        val reviewDate = minOf(previousWeek, state.range.through.weekStart())
        OutlinedButton({ openReview(reviewDate) }, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.review_title))
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (item in Topic.entries) {
                FilterChip(topic == item, { topic = item }, { Text(stringResource(item.label)) })
            }
        }
        val data = state.data
        when {
            state.failed -> ErrorScreen(R.string.week_load_error, model::retry)
            data == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            topic == Topic.Habits -> HabitStats(data, state.range)
            else -> {
                val work = topic == Topic.Work
                val overall = data.amounts(state.range, work)
                val groups = state.range.buckets(state.unit).map { it to data.amounts(it, work) }
                val selected = groups.firstOrNull { it.first.from.toEpochDay() == selectedDay }
                val shown = selected?.first ?: state.range
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Metric(Modifier.weight(1f), if (work) R.string.stats_work_plan else R.string.stats_focus_plan,
                        reportTime(overall.plan))
                    Metric(Modifier.weight(1f), if (work) R.string.stats_work_fact else R.string.stats_focus_fact,
                        reportTime(overall.actual), fact = true)
                }
                StatsChart(groups, state.unit, selectedDay) { focus ->
                    selectedDay = focus.takeUnless { selectedDay == it }
                }
                selected?.let { (range, amounts) ->
                    Panel(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text(rangeLabel(range), fontWeight = FontWeight.SemiBold)
                            Text(stringResource(R.string.stats_plan_fact, reportTime(amounts.plan), reportTime(amounts.actual)))
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(if (selected == null) R.string.stats_period_entries else R.string.stats_selected_entries),
                        Modifier.weight(1f), fontWeight = FontWeight.SemiBold,
                    )
                    if (selected != null) TextButton({ selectedDay = null }) { Text(stringResource(R.string.stats_clear)) }
                }
                if (work) {
                    val shifts = data.shifts.filter { it.day in shown.days }
                    if (shifts.isEmpty()) EmptyStats()
                    for (shift in shifts) {
                        val date = LocalDate.ofEpochDay(shift.day)
                        Panel(Modifier.fillMaxWidth(), onClick = { openShift(date) }) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(shift.title, fontWeight = FontWeight.SemiBold)
                                Text(calendarDateLabel(date), style = MaterialTheme.typography.bodySmall)
                                Text(stringResource(R.string.stats_plan_fact,
                                    workDuration(shift.planned.paidMinutes.toLong()),
                                    shift.actual?.let { workDuration(it.paidMinutes.toLong()) }
                                        ?: stringResource(R.string.stats_time_empty)),
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                } else {
                    val sessions = data.sessions.filter { it.day in shown.days }
                    val plans = data.plans.filter { it.day in shown.days }
                    if (sessions.isEmpty() && plans.isEmpty()) EmptyStats()
                    for (session in sessions) FocusRecordCard(session) { openFocus(session.id) }
                    for (plan in plans) {
                        Panel(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(plan.event.title, fontWeight = FontWeight.SemiBold)
                                Text(calendarDateLabel(LocalDate.ofEpochDay(plan.day)), style = MaterialTheme.typography.bodySmall)
                                Text(stringResource(R.string.stats_plan_value, workDuration(plan.event.durationMinutes?.toLong() ?: 0)),
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun rangeLabel(range: StatsRange): String {
    val first = range.from.format(dayLabel)
    return if (range.from == range.through) first
    else stringResource(R.string.week_range, first, range.through.format(dayLabel))
}

@Composable
private fun reportTime(millis: Long): String =
    if (millis in 1..59_999) stringResource(R.string.stats_less_minute) else workDuration(millis / 60_000L)

@Composable
private fun Metric(modifier: Modifier, label: Int, value: String, fact: Boolean = false, hint: Int? = null) {
    Panel(modifier) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(stringResource(label), style = MaterialTheme.typography.labelMedium)
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                color = if (fact) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface)
            hint?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun StatsChart(
    entries: List<Pair<StatsRange, StatsAmounts>>,
    unit: StatsUnit,
    selected: Long?,
    select: (Long) -> Unit,
) {
    val max = entries.maxOfOrNull { (_, values) -> maxOf(values.plan, values.actual) }?.coerceAtLeast(1) ?: 1
    val colors = MaterialTheme.colorScheme
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.stats_plan), color = colors.primary, fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.stats_fact), color = colors.tertiary, fontWeight = FontWeight.SemiBold)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                for ((range, values) in entries) {
                    val day = range.from.toEpochDay()
                    val description = stringResource(R.string.stats_bar_description, rangeLabel(range),
                        reportTime(values.plan), reportTime(values.actual))
                    Column(
                        Modifier.weight(1f)
                            .background(if (selected == day) colors.primaryContainer else colors.surface, RoundedCornerShape(8.dp))
                            .selectable(selected == day, role = Role.Button, onClick = { select(day) })
                            .clearAndSetSemantics {
                                contentDescription = description
                                onClick(action = { select(day); true })
                            }.padding(vertical = 5.dp, horizontal = 3.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(Modifier.fillMaxWidth().height(74.dp), verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            Box(Modifier.weight(1f).height((values.plan.toDouble() / max * 74).dp)
                                .background(colors.primary, RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)))
                            Box(Modifier.weight(1f).height((values.actual.toDouble() / max * 74).dp)
                                .background(colors.tertiary, RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)))
                        }
                        Text(
                            if (unit == StatsUnit.Week) range.from.dayOfWeek.getDisplayName(TextStyle.SHORT, russianLocale)
                            else range.from.dayOfMonth.toString(), style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HabitStats(data: StatisticsData, range: StatsRange) {
    val weeks = data.goalWeeks(range, LocalDate.now())
    val marks = data.habits.sumOf { it.completed.count { day -> day in range.days } }
    val goals = weeks.flatMap { it.goals }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Metric(Modifier.weight(1f), R.string.stats_marks, marks.toString(), hint = R.string.stats_marks_all)
        Metric(Modifier.weight(1f), R.string.stats_goals,
            stringResource(R.string.stats_goal_count, goals.count { it.done >= it.goal }, goals.size),
            fact = true, hint = R.string.stats_goals_reached)
    }
    if (weeks.isNotEmpty()) Text(stringResource(R.string.stats_weeks), fontWeight = FontWeight.SemiBold)
    for (week in weeks) {
        Panel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(rangeLabel(week.range), fontWeight = FontWeight.SemiBold)
                if (week.current) Text(stringResource(R.string.stats_this_week), style = MaterialTheme.typography.labelSmall)
                for (goal in week.goals) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(goal.habit.name, Modifier.weight(1f))
                        Text(stringResource(R.string.stats_goal_count, goal.done, goal.goal))
                    }
                    LinearProgressIndicator(
                        progress = { (goal.done.toFloat() / goal.goal).coerceAtMost(1f) },
                        modifier = Modifier.fillMaxWidth(),
                        color = if (goal.done >= goal.goal) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
    val completed = data.habits.map { it.habit to it.completed.filter { day -> day in range.days }.sorted() }
        .filter { it.second.isNotEmpty() }
    Text(stringResource(R.string.stats_marks_list), fontWeight = FontWeight.SemiBold)
    if (completed.isEmpty()) EmptyStats()
    for ((habit, dates) in completed) {
        Panel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(habit.name, fontWeight = FontWeight.SemiBold)
                Text(dates.joinToString(" · ") { LocalDate.ofEpochDay(it).format(dayLabel) },
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun EmptyStats() {
    Panel(Modifier.fillMaxWidth()) { Text(stringResource(R.string.stats_empty), Modifier.padding(12.dp)) }
}

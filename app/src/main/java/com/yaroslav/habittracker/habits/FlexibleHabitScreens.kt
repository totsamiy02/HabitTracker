package com.yaroslav.habittracker.habits

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.yaroslav.habittracker.R
import com.yaroslav.habittracker.calendar.CalendarDateDialog
import com.yaroslav.habittracker.calendar.calendarDateLabel
import com.yaroslav.habittracker.ui.Panel
import com.yaroslav.habittracker.ui.ScreenContent
import java.time.LocalDate

@Composable
internal fun HabitFlexibleSettings(progress: HabitProgress, writing: Boolean, save: (QuantityGoal?, FallbackRule?) -> Unit) {
    val habit = progress.habit
    val goal = habit.quantityGoal
    val rule = habit.fallbackRule
    var useQuantity by rememberSaveable(habit.id) { mutableStateOf(goal != null) }
    var upper by rememberSaveable(habit.id) { mutableStateOf(goal?.upperLimit ?: false) }
    var target by rememberSaveable(habit.id) { mutableStateOf(goal?.amount?.toString().orEmpty()) }
    var unit by rememberSaveable(habit.id) { mutableStateOf(goal?.unit.orEmpty()) }
    var useFallback by rememberSaveable(habit.id) { mutableStateOf(rule != null) }
    var condition by rememberSaveable(habit.id) { mutableStateOf(rule?.condition.orEmpty()) }
    var action by rememberSaveable(habit.id) { mutableStateOf(rule?.action.orEmpty()) }
    var counts by rememberSaveable(habit.id) { mutableStateOf(rule?.counts ?: false) }

    val updatedGoal = if (useQuantity) QuantityGoal(target.toIntOrNull() ?: -1, unit.trim(), upper) else null
    val updatedRule = if (useFallback) FallbackRule(condition.trim(), action.trim(), counts) else null
    ScreenContent {
        Panel(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LabeledSwitch(R.string.habit_quantity_goal, useQuantity) { useQuantity = it }
                if (useQuantity) {
                    LabeledSwitch(R.string.habit_quantity_limit, upper) { upper = it }
                    OutlinedTextField(target, { if (it.length <= 4 && it.all(Char::isDigit)) target = it },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(stringResource(if (upper) R.string.habit_quantity_maximum else R.string.habit_quantity_target)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    OutlinedTextField(unit, { if (it.length <= HABIT_UNIT_LIMIT) unit = it },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(stringResource(R.string.habit_quantity_unit)) })
                    if (habit.targetMinutes != null) Text(stringResource(R.string.habit_quantity_time_hint),
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Panel(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LabeledSwitch(R.string.habit_fallback_title, useFallback) { useFallback = it }
                if (useFallback) {
                    OutlinedTextField(condition, { if (it.length <= HABIT_RULE_LIMIT) condition = it },
                        modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.habit_fallback_if)) })
                    OutlinedTextField(action, { if (it.length <= HABIT_RULE_LIMIT) action = it },
                        modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.habit_fallback_then)) })
                    LabeledSwitch(R.string.habit_fallback_count, counts) { counts = it }
                }
            }
        }
        Button({ save(updatedGoal, updatedRule) }, Modifier.fillMaxWidth(),
            enabled = !writing && !habit.archived && updatedGoal?.isValid() != false && updatedRule?.isValid() != false) {
            Text(stringResource(R.string.save_changes))
        }
    }
}

@Composable
private fun LabeledSwitch(label: Int, checked: Boolean, change: (Boolean) -> Unit) {
    val title = stringResource(label)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        Switch(checked, change, modifier = Modifier.actionDescription(title))
    }
}

@Composable
internal fun HabitQuantityCard(progress: HabitProgress, goal: QuantityGoal, writing: Boolean, save: (Int, Boolean) -> Unit) {
    val log = progress.logToday
    var countText by rememberSaveable(progress.habit.id, progress.today, log?.quantity) {
        mutableStateOf((log?.quantity ?: 0).toString())
    }
    val count = countText.toIntOrNull()
    val locked = goal.upperLimit && log?.limitConfirmed == true
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(if (goal.upperLimit) R.string.habit_quantity_limit else R.string.habit_quantity_goal),
                style = MaterialTheme.typography.titleMedium)
            Text(quantitySummary(goal, log?.quantity ?: 0), color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (locked) {
                Text(stringResource(if (log?.quantityMet == true) R.string.habit_quantity_confirmed else R.string.habit_quantity_over))
                OutlinedButton({ save(log?.quantity ?: 0, false) }, Modifier.fillMaxWidth(), enabled = !writing) {
                    Text(stringResource(R.string.habit_quantity_open))
                }
            } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton({ countText = ((count ?: 0) - 1).toString() }, enabled = !writing && (count ?: 0) > 0,
                        modifier = Modifier.actionDescription(stringResource(R.string.habit_counter_minus))) { Text("−") }
                    OutlinedTextField(countText, { if (it.length <= 4 && it.all(Char::isDigit)) countText = it },
                        modifier = Modifier.weight(1f), enabled = !writing, singleLine = true,
                        label = { Text(stringResource(R.string.habit_quantity_count)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    TextButton({ countText = ((count ?: 0) + 1).toString() }, enabled = !writing && (count ?: 0) < MAX_HABIT_QUANTITY,
                        modifier = Modifier.actionDescription(stringResource(R.string.habit_counter_plus))) { Text("+") }
                }
                OutlinedButton({ count?.let { save(it, false) } }, Modifier.fillMaxWidth(), enabled = !writing && count != null) {
                    Text(stringResource(R.string.habit_quantity_save))
                }
                if (goal.upperLimit) {
                    Text(stringResource(if (count != null && count > goal.amount) R.string.habit_quantity_above_hint else R.string.habit_quantity_confirm_hint),
                        style = MaterialTheme.typography.bodySmall)
                    Button({ count?.let { save(it, true) } }, Modifier.fillMaxWidth(), enabled = !writing && count != null) {
                        Text(stringResource(R.string.habit_quantity_confirm))
                    }
                }
            }
        }
    }
}

@Composable
internal fun quantitySummary(goal: QuantityGoal, count: Int): String =
    stringResource(if (goal.upperLimit) R.string.habit_quantity_maximum_summary else R.string.habit_quantity_minimum_summary,
        count, goal.amount, goal.unit)

@Composable
internal fun HabitFallbackCard(progress: HabitProgress, rule: FallbackRule, writing: Boolean, save: (Boolean) -> Unit) {
    val log = progress.logToday
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.habit_fallback_title), style = MaterialTheme.typography.titleMedium)
            if (progress.previousScheduledMissed && !progress.completedToday && log?.fallback == null) {
                Text(stringResource(R.string.habit_fallback_return), style = MaterialTheme.typography.bodySmall)
            }
            Text(stringResource(R.string.habit_fallback_line, stringResource(R.string.habit_fallback_if), rule.condition))
            Text(stringResource(R.string.habit_fallback_line, stringResource(R.string.habit_fallback_then), log?.fallback ?: rule.action))
            if (log?.fallback != null) {
                Text(stringResource(if (log.fallbackMet) R.string.habit_fallback_credited else R.string.habit_fallback_saved))
                TextButton({ save(false) }, enabled = !writing) { Text(stringResource(R.string.habit_fallback_remove)) }
            } else {
                Text(stringResource(if (rule.counts) R.string.habit_fallback_earns else R.string.habit_fallback_history_only),
                    style = MaterialTheme.typography.bodySmall)
                FilledTonalButton({ save(true) }, Modifier.fillMaxWidth(), enabled = !writing) {
                    Text(stringResource(R.string.habit_fallback_mark))
                }
            }
        }
    }
}

@Composable
internal fun HabitPauseCard(progress: HabitProgress, writing: Boolean, edit: (Long?) -> Unit, cancel: (Long) -> Unit) {
    val today = progress.today
    val pause = progress.pauseToday ?: progress.pauses.filter { it.startDay > today }.minByOrNull { it.startDay }
    if (pause == null) {
        OutlinedButton({ edit(null) }, Modifier.fillMaxWidth(), enabled = !writing) { Text(stringResource(R.string.habit_pause_action)) }
        return
    }
    val active = pause.covers(today)
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(if (active) R.string.habit_paused else R.string.habit_pause_planned),
                style = MaterialTheme.typography.titleMedium)
            Text(pauseLabel(pause))
            if (active) Text(stringResource(R.string.habit_pause_hint), style = MaterialTheme.typography.bodySmall)
            OutlinedButton({ cancel(pause.startDay) }, Modifier.fillMaxWidth(), enabled = !writing) {
                Text(stringResource(if (active) R.string.habit_pause_resume else R.string.habit_pause_cancel))
            }
            TextButton({ edit(pause.startDay) }, enabled = !writing) { Text(stringResource(R.string.habit_pause_change)) }
        }
    }
}

@Composable
internal fun HabitPauseScreen(progress: HabitProgress, start: Long?, writing: Boolean, save: (HabitPause) -> Unit) {
    val habit = progress.habit
    val today = progress.today
    val current = progress.pauses.firstOrNull { it.startDay == start }
    var from by rememberSaveable(habit.id, start) { mutableLongStateOf(current?.startDay ?: today) }
    var through by rememberSaveable(habit.id, start) { mutableLongStateOf(current?.endDay ?: (today + 2).coerceAtMost(habitEntryDays.last)) }
    var dateField by rememberSaveable { mutableStateOf<Int?>(null) }
    val valid = through >= today && through >= from && (from >= today || from == current?.startDay)
    ScreenContent {
        Text(habit.name, style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.habit_pause_from))
        OutlinedButton({ dateField = 0 }, Modifier.fillMaxWidth()) { Text(calendarDateLabel(LocalDate.ofEpochDay(from))) }
        Text(stringResource(R.string.habit_pause_through))
        OutlinedButton({ dateField = 1 }, Modifier.fillMaxWidth()) { Text(calendarDateLabel(LocalDate.ofEpochDay(through))) }
        Text(stringResource(R.string.habit_pause_hint))
        if (!valid) Text(stringResource(R.string.habit_pause_bad_dates), color = MaterialTheme.colorScheme.error)
        Button({ save(HabitPause(habit.id, from, through)) }, Modifier.fillMaxWidth(), enabled = !writing && valid && !habit.archived) {
            Text(stringResource(R.string.habit_pause_save))
        }
    }
    dateField?.let { field ->
        CalendarDateDialog(if (field == 0) from else through, { dateField = null }) {
            if (field == 0) from = it else through = it
            dateField = null
        }
    }
}

@Composable
internal fun pauseLabel(pause: HabitPause): String = stringResource(
    R.string.habit_pause_dates,
    calendarDateLabel(LocalDate.ofEpochDay(pause.startDay)),
    calendarDateLabel(LocalDate.ofEpochDay(pause.endDay)),
)

private fun Modifier.actionDescription(label: String): Modifier = semantics { contentDescription = label }

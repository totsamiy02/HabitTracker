package com.yaroslav.habittracker.today

import androidx.room.withTransaction
import com.yaroslav.habittracker.calendar.DayPlan
import com.yaroslav.habittracker.calendar.PLAN_TITLE_LIMIT
import com.yaroslav.habittracker.habits.HabitDatabase
import com.yaroslav.habittracker.tasks.taskDays
import com.yaroslav.habittracker.timer.PomodoroSettings
import com.yaroslav.habittracker.timer.TimerStartRequest
import kotlinx.coroutines.flow.map

internal data class DayFocusState(
    val type: FocusDayType,
    val presets: Map<String, FocusPreset>,
    val pinnedIds: List<Long>,
) {
    val preset: FocusPreset get() = presets[type.key] ?: type.default()
}

internal fun taskFocusRequest(title: String, minutes: Int, planId: Long? = null) =
    TimerStartRequest(
        limitMillis = null,
        planId = planId,
        pomodoro = PomodoroSettings(minutes, 5, 15, 1),
        taskTitle = title,
    )

internal class DayFocusRepository(private val database: HabitDatabase) {
    private val dao = database.dayFocus()

    fun observe(day: Long) = database.invalidationTracker.createFlow(
        "focus_pins", "focus_presets", "work_shifts", "work_cycles",
    ).map {
        database.withTransaction {
            DayFocusState(
                database.work().schedule().focusType(day),
                dao.presets().associateBy { it.dayType },
                dao.pins(day).map { it.taskId },
            )
        }
    }

    suspend fun savePins(day: Long, ids: List<Long>) = database.withTransaction {
        require(day in taskDays && ids.size <= MAX_FOCUS_PINS && ids.distinct().size == ids.size)
        val checked = ids.filter { database.tasks().find(it) != null }
        dao.clearPins(day)
        dao.insertPins(checked.mapIndexed { position, id -> FocusPin(day, id, position) })
    }

    suspend fun saveTemplates(presets: List<FocusPreset>) {
        require(presets.all { it.isValid() } && presets.map { it.dayType }.distinct().size == presets.size)
        dao.putPresets(presets)
    }

    suspend fun schedule(taskId: Long, day: Long, minute: Int) = database.withTransaction {
        require(day in taskDays && minute in 0..1439)
        val task = requireNotNull(database.tasks().find(taskId))
        val calendar = database.calendar()
        calendar.findTaskFocus(taskId, day, minute)?.let { return@withTransaction it.id }
        val type = database.work().schedule().focusType(day)
        val minutes = dao.presets().firstOrNull { it.dayType == type.key }?.workMinutes ?: type.default().workMinutes
        calendar.insert(DayPlan(
            title = task.title.take(PLAN_TITLE_LIMIT),
            day = day,
            minuteOfDay = minute,
            durationMinutes = minutes,
            focusTaskId = taskId,
        ))
    }
}

package com.yaroslav.habittracker.settings

import android.content.ContentResolver
import android.net.Uri
import com.yaroslav.habittracker.habits.DEFAULT_MOSAIC_TEMPLATE
import com.yaroslav.habittracker.habits.HabitDao
import com.yaroslav.habittracker.habits.HabitSnapshot
import com.yaroslav.habittracker.habits.INITIAL_MOSAIC_SIDE
import com.yaroslav.habittracker.work.ShiftHours
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal class BackupExporter(private val dao: HabitDao, private val resolver: ContentResolver) {
    suspend fun writeTo(destination: Uri) = withContext(Dispatchers.IO) {
        val backup = dao.snapshot().toBackupDocument()
        val output = resolver.openOutputStream(destination, "wt")
            ?: throw IOException("Cannot open backup document")
        output.bufferedWriter(Charsets.UTF_8).use { it.write(backup) }
    }
}

internal fun HabitSnapshot.toBackupDocument(): String {
    val habitEntries = JSONArray()
    for (habit in habits) {
        habitEntries.put(JSONObject().apply {
            put("id", habit.id)
            put("name", habit.name)
            put("description", habit.description)
            put("weekdays", habit.weekdays)
            put("targetMinutes", habit.targetMinutes ?: JSONObject.NULL)
            put("archived", habit.archived)
            put("weeklyGoal", habit.weeklyGoal ?: JSONObject.NULL)
            put("mosaicTemplate", habit.mosaicPattern.id)
            put("reminderMinute", habit.reminderMinute ?: JSONObject.NULL)
            put("mosaicOrder", habit.mosaicOrder)
            put("quantityGoal", habit.quantityGoal?.let { goal ->
                JSONObject().put("amount", goal.amount).put("unit", goal.unit).put("upperLimit", goal.upperLimit)
            } ?: JSONObject.NULL)
            put("fallbackRule", habit.fallbackRule?.let { rule ->
                JSONObject().put("condition", rule.condition).put("action", rule.action).put("counts", rule.counts)
            } ?: JSONObject.NULL)
        })
    }

    val completionEntries = JSONArray()
    for (completion in completions) {
        completionEntries.put(JSONObject().apply {
            put("habitId", completion.habitId)
            put("date", LocalDate.ofEpochDay(completion.day).toString())
        })
    }

    val linksBySession = links.groupBy { it.sessionId }
    val sessionEntries = JSONArray()
    for (session in sessions) {
        sessionEntries.put(JSONObject().apply {
            put("id", session.id)
            put("date", LocalDate.ofEpochDay(session.day).toString())
            put("durationMillis", session.durationMillis)
            put("startedAtMillis", session.startedAtMillis ?: JSONObject.NULL)
            put("endedAtMillis", session.endedAtMillis)
            put("habitIds", JSONArray(linksBySession[session.id].orEmpty().map { it.habitId }))
            put("planId", session.planId ?: JSONObject.NULL)
            put("note", session.note ?: JSONObject.NULL)
            put("pomodoroRounds", session.pomodoroRounds ?: JSONObject.NULL)
            put("taskTitle", session.taskTitle ?: JSONObject.NULL)
        })
    }

    val planEntries = JSONArray()
    for (plan in plans) {
        planEntries.put(JSONObject().apply {
            put("id", plan.id)
            put("title", plan.title)
            put("date", LocalDate.ofEpochDay(plan.day).toString())
            put("minuteOfDay", plan.minuteOfDay)
            put("habitId", plan.habitId ?: JSONObject.NULL)
            put("focusTaskId", plan.focusTaskId ?: JSONObject.NULL)
            put("durationMinutes", plan.durationMinutes ?: JSONObject.NULL)
            put("repeatMask", plan.repeatMask)
            put("reminderMinutes", plan.reminderMinutes ?: JSONObject.NULL)
            put("endsBefore", plan.endsBefore?.let { LocalDate.ofEpochDay(it).toString() } ?: JSONObject.NULL)
        })
    }

    val skipEntries = JSONArray(skips.map { skip ->
        JSONObject().apply {
            put("planId", skip.planId)
            put("date", LocalDate.ofEpochDay(skip.day).toString())
        }
    })
    val taskEntries = JSONArray(tasks.map { task ->
        JSONObject().apply {
            put("id", task.id)
            put("title", task.title)
            put("deadline", task.deadlineDay?.let { LocalDate.ofEpochDay(it).toString() } ?: JSONObject.NULL)
            put("done", task.done)
            put("priority", task.priority)
            put("plannedDate", task.plannedDay?.let { LocalDate.ofEpochDay(it).toString() } ?: JSONObject.NULL)
            put("completedDate", task.completedDay?.let { LocalDate.ofEpochDay(it).toString() } ?: JSONObject.NULL)
            put("projectId", task.projectId ?: JSONObject.NULL)
            put("nextId", task.nextId ?: JSONObject.NULL)
            put("touched", task.touched)
            put("repeat", task.repeat?.let { rule ->
                JSONObject().apply {
                    put("mode", rule.mode)
                    put("unit", rule.unit)
                    put("every", rule.every)
                    put("monthDay", rule.monthDay ?: JSONObject.NULL)
                }
            } ?: JSONObject.NULL)
            put("reminder", task.reminder?.let { reminder ->
                JSONObject().apply {
                    put("date", LocalDate.ofEpochDay(reminder.day).toString())
                    put("minute", reminder.minute)
                }
            } ?: JSONObject.NULL)
        }
    })
    val shiftEntries = JSONArray(shifts.map { shift ->
        JSONObject().apply {
            put("id", shift.id)
            put("date", LocalDate.ofEpochDay(shift.day).toString())
            put("title", shift.title)
            put("night", shift.night)
            put("planned", shift.planned.toJson())
            put("actual", shift.actual?.toJson() ?: JSONObject.NULL)
            put("hourlyKopecks", shift.hourlyKopecks ?: JSONObject.NULL)
            put("cycleDate", shift.cycleDay?.let { LocalDate.ofEpochDay(it).toString() } ?: JSONObject.NULL)
            put("cancelled", shift.cancelled)
        }
    })
    val templateEntries = JSONArray(templates.map { template ->
        JSONObject().apply {
            put("id", template.id)
            put("title", template.title)
            put("night", template.night)
            put("hours", template.hours.toJson())
            put("hourlyKopecks", template.hourlyKopecks ?: JSONObject.NULL)
        }
    })
    val cycleEntries = JSONArray(cycles.map { cycle ->
        JSONObject().apply {
            put("startDate", LocalDate.ofEpochDay(cycle.startDay).toString())
            put("onDays", cycle.onDays)
            put("title", cycle.title)
            put("night", cycle.night)
            put("hours", cycle.hours.toJson())
            put("hourlyKopecks", cycle.hourlyKopecks ?: JSONObject.NULL)
        }
    })
    return JSONObject().apply {
        put("formatVersion", BACKUP_FORMAT)
        put("journal", JSONArray(journalEntries.map { entry ->
            JSONObject().put("date", LocalDate.ofEpochDay(entry.day).toString())
                .put("note", entry.note).put("energy", entry.energy ?: JSONObject.NULL)
        }))
        put("weeklyGoalChanges", JSONArray(goalChanges.map { goal ->
            JSONObject().put("habitId", goal.habitId).put("start", LocalDate.ofEpochDay(goal.startDay).toString())
                .put("target", goal.target ?: JSONObject.NULL)
        }))
        put("weekTaskMoves", JSONArray(weekTaskMoves.map { move ->
            JSONObject().put("taskId", move.taskId).put("week", LocalDate.ofEpochDay(move.weekStart).toString())
                .put("toDate", LocalDate.ofEpochDay(move.toDay).toString())
        }))
        put("mosaic", JSONObject().apply {
            put("template", DEFAULT_MOSAIC_TEMPLATE)
            put("initialSide", INITIAL_MOSAIC_SIDE)
        })
        put("habits", habitEntries)
        put("completions", completionEntries)
        put("sessions", sessionEntries)
        put("plans", planEntries)
        put("skips", skipEntries)
        put("tasks", taskEntries)
        put("taskProjects", JSONArray(projects.map { project ->
            JSONObject().put("id", project.id).put("title", project.title)
        }))
        put("taskSteps", JSONArray(steps.map { step ->
            JSONObject().put("taskId", step.taskId).put("position", step.position)
                .put("title", step.title).put("done", step.done)
        }))
        put("shiftReminders", JSONArray(shiftReminders.map { reminder ->
            JSONObject().apply {
                put("cycle", reminder.cycle)
                if (reminder.cycle) put("date", LocalDate.ofEpochDay(reminder.key).toString())
                else put("shiftId", reminder.key)
                put("minutesBefore", reminder.minutesBefore)
            }
        }))
        put("shifts", shiftEntries)
        put("shiftTemplates", templateEntries)
        put("workCycles", cycleEntries)
        put("habitLogs", JSONArray(habitLogs.map { log ->
            JSONObject().put("habitId", log.habitId).put("date", LocalDate.ofEpochDay(log.day).toString())
                .put("quantity", log.quantity ?: JSONObject.NULL).put("quantityUnit", log.quantityUnit ?: JSONObject.NULL)
                .put("quantityMet", log.quantityMet ?: JSONObject.NULL)
                .put("limitConfirmed", log.limitConfirmed).put("fallback", log.fallback ?: JSONObject.NULL)
                .put("fallbackMet", log.fallbackMet)
                .put("mosaicSlot", log.mosaicSlot ?: JSONObject.NULL).put("missed", log.missed)
        }))
        put("habitPauses", JSONArray(habitPauses.map { pause ->
            JSONObject().put("habitId", pause.habitId)
                .put("start", LocalDate.ofEpochDay(pause.startDay).toString())
                .put("end", LocalDate.ofEpochDay(pause.endDay).toString())
        }))
        put("focusPins", JSONArray(focusPins.map { pin ->
            JSONObject().put("taskId", pin.taskId).put("date", LocalDate.ofEpochDay(pin.day).toString())
                .put("position", pin.position)
        }))
        put("focusPresets", JSONArray(focusPresets.map { preset ->
            JSONObject().put("type", preset.dayType).put("tasks", preset.taskCount).put("minutes", preset.workMinutes)
        }))
    }.toString(2)
}

private fun ShiftHours.toJson() = JSONObject().apply {
    put("startMinute", startMinute)
    put("endMinute", endMinute)
    put("breakMinutes", breakMinutes)
}

package com.yaroslav.habittracker.settings

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import android.util.JsonReader
import android.util.JsonToken
import com.yaroslav.habittracker.calendar.CALENDAR_YEARS
import com.yaroslav.habittracker.calendar.DayPlan
import com.yaroslav.habittracker.calendar.PLAN_TITLE_LIMIT
import com.yaroslav.habittracker.habits.ALL_WEEKDAYS
import com.yaroslav.habittracker.habits.DEFAULT_MOSAIC_TEMPLATE
import com.yaroslav.habittracker.habits.Habit
import com.yaroslav.habittracker.habits.HabitCompletion
import com.yaroslav.habittracker.habits.HabitSnapshot
import com.yaroslav.habittracker.habits.weekStart
import com.yaroslav.habittracker.journal.JournalEntry
import com.yaroslav.habittracker.planning.WeeklyGoalChange
import com.yaroslav.habittracker.planning.WeekTaskMove
import com.yaroslav.habittracker.habits.FallbackRule
import com.yaroslav.habittracker.habits.HabitDayLog
import com.yaroslav.habittracker.habits.HabitPause
import com.yaroslav.habittracker.habits.HABIT_RULE_LIMIT
import com.yaroslav.habittracker.habits.HABIT_UNIT_LIMIT
import com.yaroslav.habittracker.habits.MAX_HABIT_QUANTITY
import com.yaroslav.habittracker.habits.MosaicOrder
import com.yaroslav.habittracker.habits.QuantityGoal
import com.yaroslav.habittracker.today.FocusPin
import com.yaroslav.habittracker.today.FocusPreset
import com.yaroslav.habittracker.today.MAX_FOCUS_PINS
import com.yaroslav.habittracker.habits.INITIAL_MOSAIC_SIDE
import com.yaroslav.habittracker.habits.MosaicTemplate
import com.yaroslav.habittracker.planning.MAX_PLAN_MINUTES
import com.yaroslav.habittracker.planning.PlanSkip
import com.yaroslav.habittracker.planning.REMINDER_OFFSETS
import com.yaroslav.habittracker.tasks.ChecklistTask
import com.yaroslav.habittracker.tasks.MAX_TASK_STEPS
import com.yaroslav.habittracker.tasks.TaskProject
import com.yaroslav.habittracker.tasks.TaskReminder
import com.yaroslav.habittracker.tasks.TaskRepeat
import com.yaroslav.habittracker.tasks.TaskStep
import com.yaroslav.habittracker.work.ShiftReminder
import com.yaroslav.habittracker.tasks.TASK_TITLE_LIMIT
import com.yaroslav.habittracker.timer.FocusSession
import com.yaroslav.habittracker.timer.FOCUS_NOTE_LIMIT
import com.yaroslav.habittracker.timer.POMODORO_MAX_ROUNDS
import com.yaroslav.habittracker.timer.MAX_SESSION_MINUTES
import com.yaroslav.habittracker.timer.SessionHabit
import com.yaroslav.habittracker.work.SHIFT_TITLE_LIMIT
import com.yaroslav.habittracker.work.ShiftHours
import com.yaroslav.habittracker.work.ShiftTemplate
import com.yaroslav.habittracker.work.WorkCycle
import com.yaroslav.habittracker.work.WorkShift
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.CodingErrorAction
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal const val BACKUP_FORMAT = 13
private const val MAX_BACKUP_BYTES = 8L * 1024 * 1024
private const val MAX_JSON_DEPTH = 16

internal class InvalidBackup : IOException("Invalid HabitTracker backup")
internal class UnsupportedBackup : IOException("Unsupported HabitTracker backup version")

internal data class BackupPayload(val version: Int, val snapshot: HabitSnapshot)
internal data class SelectedBackup(val name: String?, val payload: BackupPayload)

internal class BackupReader(private val resolver: ContentResolver) {
    suspend fun read(uri: Uri): SelectedBackup = withContext(Dispatchers.IO) {
        val stream = resolver.openInputStream(uri) ?: throw InvalidBackup()
        val payload = stream.use(::readBackup).withLegacyGoals(LocalDate.now())
        SelectedBackup(displayName(uri), payload)
    }

    private fun displayName(uri: Uri): String? = try {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getString(0).take(160) else null
        }
    } catch (_: RuntimeException) {
        null
    }
}

internal fun BackupPayload.withLegacyGoals(today: LocalDate): BackupPayload {
    if (version >= 12) return this
    val current = today.weekStart().toEpochDay()
    return copy(snapshot = snapshot.copy(goalChanges = snapshot.habits.mapNotNull { habit ->
        habit.weeklyGoal?.let { WeeklyGoalChange(habit.id, current, it) }
    }))
}

internal fun readBackup(input: InputStream): BackupPayload {
    val decoder = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
    val root = JsonReader(InputStreamReader(CappedBackupStream(input), decoder)).use { reader ->
        val document = reader.value(0).objectValue()
        verify(reader.peek() == JsonToken.END_DOCUMENT)
        document
    }
    val version = root.number("formatVersion")
    if (version !in 1L..BACKUP_FORMAT.toLong()) throw UnsupportedBackup()

    val mosaic = root.required("mosaic").objectValue()
    verify(mosaic.string("template") == DEFAULT_MOSAIC_TEMPLATE)
    verify(mosaic.number("initialSide") == INITIAL_MOSAIC_SIDE.toLong())

    val habits = root.objects("habits").map { habit ->
        Habit(
            id = habit.id("id"),
            name = habit.title("name", 1_024),
            description = habit.string("description").also { verify(it.length <= 16_384) },
            weekdays = if (version >= 2L) habit.int("weekdays", 1..ALL_WEEKDAYS) else ALL_WEEKDAYS,
            targetMinutes = if (version >= 2L) habit.optionalInt("targetMinutes", 1..MAX_SESSION_MINUTES) else null,
            archived = version >= 7L && habit.flag("archived"),
            weeklyGoal = if (version >= 7L) habit.required("weeklyGoal")?.asNumber()?.checkedInt(1..7) else null,
            mosaicTemplate = if (version >= 9L) {
                val template = MosaicTemplate.fromId(habit.string("mosaicTemplate")) ?: throw InvalidBackup()
                template.id
            } else {
                DEFAULT_MOSAIC_TEMPLATE
            },
            reminderMinute = if (version >= 10L) habit.optionalInt("reminderMinute", 0..1439) else null,
            mosaicOrder = if (version >= 11L) habit.string("mosaicOrder").also {
                verify(MosaicOrder.decode(it) != null)
            } else "",
            quantityGoal = if (version >= 11L) habit.required("quantityGoal")?.objectValue()?.let {
                QuantityGoal(it.int("amount", 0..MAX_HABIT_QUANTITY), it.title("unit", HABIT_UNIT_LIMIT), it.flag("upperLimit"))
                    .also { goal -> verify(goal.isValid()) }
            } else null,
            fallbackRule = if (version >= 11L) habit.required("fallbackRule")?.objectValue()?.let {
                FallbackRule(it.title("condition", HABIT_RULE_LIMIT), it.title("action", HABIT_RULE_LIMIT), it.flag("counts"))
            } else null,
        ).also { verify(it.quantityGoal == null || it.targetMinutes == null) }
    }
    val habitIds = unique(habits.map(Habit::id))
    val completions = root.objects("completions").map { mark ->
        HabitCompletion(mark.id("habitId").relatedTo(habitIds), mark.date("date"))
    }
    unique(completions)

    val plans = if (version >= 3L) root.objects("plans").map { plan ->
        DayPlan(
            id = plan.id("id"),
            title = plan.title("title", PLAN_TITLE_LIMIT),
            day = plan.date("date"),
            minuteOfDay = plan.int("minuteOfDay", 0..1_439),
            habitId = plan.optionalId("habitId")?.relatedTo(habitIds),
            durationMinutes = if (version >= 4L) plan.optionalInt("durationMinutes", 1..MAX_PLAN_MINUTES) else null,
            repeatMask = if (version >= 4L) plan.int("repeatMask", 0..ALL_WEEKDAYS) else 0,
            reminderMinutes = if (version >= 4L) plan.optionalInt("reminderMinutes", 0..30)?.also {
                verify(it in REMINDER_OFFSETS)
            } else null,
            endsBefore = if (version >= 4L) plan.optionalDate("endsBefore") else null,
            focusTaskId = if (version >= 11L) plan.optionalId("focusTaskId") else null,
        ).also {
            verify(it.endsBefore == null || (it.repeatMask != 0 && it.endsBefore >= it.day))
            verify(it.focusTaskId == null || (it.habitId == null && (it.durationMinutes ?: 0) in 1..120))
        }
    } else emptyList()
    val planIds = unique(plans.map(DayPlan::id))
    val plansById = plans.associateBy(DayPlan::id)

    val links = mutableListOf<SessionHabit>()
    val sessions = if (version >= 2L) root.objects("sessions").map { session ->
        val id = session.title("id", 128)
        val duration = session.number("durationMillis")
        verify(duration in 1..Long.MAX_VALUE / MAX_BACKUP_BYTES)
        val ids = session.items("habitIds").map { it.asId().relatedTo(habitIds) }
        unique(ids)
        links += ids.map { SessionHabit(id, it) }
        FocusSession(
            id,
            session.date("date"),
            duration,
            session.optionalNumber("startedAtMillis"),
            session.number("endedAtMillis"),
            if (version >= 3L) session.optionalId("planId")?.relatedTo(planIds) else null,
            note = if (version >= 8L) session.required("note")?.let {
                val note = it as? String ?: throw InvalidBackup()
                verify(note.length <= FOCUS_NOTE_LIMIT)
                note
            } else null,
            taskTitle = if (version >= 11L) session.optionalText("taskTitle", TASK_TITLE_LIMIT) else null,
            pomodoroRounds = if (version >= 8L) session.required("pomodoroRounds")
                ?.asNumber()?.checkedInt(0..POMODORO_MAX_ROUNDS) else null,
        )
    } else emptyList()
    unique(sessions.map(FocusSession::id))

    val skips = if (version >= 4L) root.objects("skips").map { skip ->
        val id = skip.id("planId").relatedTo(planIds)
        val day = skip.date("date")
        val plan = plansById.getValue(id)
        verify(plan.repeatMask != 0 && day >= plan.day)
        PlanSkip(id, day)
    } else emptyList()
    unique(skips)

    val projects = if (version >= 10L) root.objects("taskProjects").map { project ->
        TaskProject(project.id("id"), project.title("title", TASK_TITLE_LIMIT))
    } else emptyList()
    val projectIds = unique(projects.map(TaskProject::id))

    val tasks = if (version >= 4L) root.objects("tasks").map { task ->
        ChecklistTask(
            id = task.id("id"),
            title = task.title("title", TASK_TITLE_LIMIT),
            deadlineDay = task.optionalDate("deadline"),
            done = task.flag("done"),
            priority = if (version >= 7L) task.int("priority", -1..1) else 0,
            plannedDay = if (version >= 10L) task.optionalDate("plannedDate") else null,
            completedDay = if (version >= 10L) task.optionalDate("completedDate") else null,
            projectId = if (version >= 10L) task.optionalId("projectId")?.relatedTo(projectIds) else null,
            repeat = if (version >= 10L) task.required("repeat")?.objectValue()?.let {
                TaskRepeat(it.int("mode", 1..2), it.int("unit", 1..3), it.int("every", 1..99),
                    it.optionalInt("monthDay", 1..31))
            } else null,
            reminder = if (version >= 10L) task.required("reminder")?.objectValue()?.let {
                TaskReminder(it.date("date"), it.int("minute", 0..1439))
            } else null,
            nextId = if (version >= 10L) task.optionalId("nextId") else null,
            touched = version >= 10L && task.flag("touched"),
        ).also { verify(it.isValid()) }
    } else emptyList()
    val taskIds = unique(tasks.map(ChecklistTask::id))
    val following = unique(tasks.mapNotNull(ChecklistTask::nextId))
    verify(following.all { it in taskIds } && tasks.all { it.nextId == null || it.nextId > it.id })
    val steps = if (version >= 10L) root.objects("taskSteps").map { step ->
        TaskStep(step.id("taskId").relatedTo(taskIds), step.int("position", 0 until MAX_TASK_STEPS),
            step.title("title", TASK_TITLE_LIMIT), step.flag("done"))
    } else emptyList()
    unique(steps.map { it.taskId to it.position })

    val cycles = if (version >= 6L) root.objects("workCycles").map { cycle ->
        WorkCycle(
            startDay = cycle.date("startDate"),
            onDays = cycle.int("onDays", 2..5),
            title = cycle.title("title", SHIFT_TITLE_LIMIT),
            night = cycle.flag("night"),
            hours = cycle.required("hours").objectValue().shiftHours(),
            hourlyKopecks = cycle.optionalNumber("hourlyKopecks"),
        ).also { verify(it.isValid()) }
    }.sortedBy(WorkCycle::startDay) else emptyList()
    unique(cycles.map(WorkCycle::startDay))
    val firstCycle = cycles.firstOrNull()?.startDay

    val shifts = if (version >= 5L) root.objects("shifts").map { shift ->
        WorkShift(
            id = shift.id("id"),
            day = shift.date("date"),
            title = shift.title("title", SHIFT_TITLE_LIMIT),
            night = shift.flag("night"),
            planned = shift.required("planned").objectValue().shiftHours(),
            hourlyKopecks = shift.optionalNumber("hourlyKopecks"),
            actual = shift.required("actual")?.objectValue()?.shiftHours(),
            cycleDay = if (version >= 6L) shift.required("cycleDate")?.asDate() else null,
            cancelled = version >= 6L && shift.flag("cancelled"),
        ).also { verify(it.isValid()) }
    } else emptyList()
    unique(shifts.map(WorkShift::id))
    val overrides = unique(shifts.mapNotNull(WorkShift::cycleDay))
    verify(overrides.all { firstCycle != null && it >= firstCycle })

    val templates = if (version >= 5L) root.objects("shiftTemplates").map { template ->
        ShiftTemplate(
            id = template.id("id"),
            title = template.title("title", SHIFT_TITLE_LIMIT),
            night = template.flag("night"),
            hours = template.required("hours").objectValue().shiftHours(),
            hourlyKopecks = template.optionalNumber("hourlyKopecks"),
        ).also { verify(it.isValid()) }
    } else emptyList()
    unique(templates.map(ShiftTemplate::id))

    val manualShifts = shifts.filter { it.cycleDay == null }.mapTo(hashSetOf(), WorkShift::id)
    val shiftReminders = if (version >= 10L) root.objects("shiftReminders").map { reminder ->
        val cycle = reminder.flag("cycle")
        ShiftReminder(
            cycle = cycle,
            key = if (cycle) reminder.date("date") else reminder.id("shiftId").relatedTo(manualShifts),
            minutesBefore = reminder.int("minutesBefore", 15..120),
        ).also { verify(it.isValid() && (!cycle || (firstCycle != null && it.key >= firstCycle))) }
    } else emptyList()
    unique(shiftReminders.map { it.cycle to it.key })

    val habitLogs = if (version >= 11L) root.objects("habitLogs").map { log ->
        HabitDayLog(
            habitId = log.id("habitId").relatedTo(habitIds),
            day = log.date("date"),
            quantity = log.optionalInt("quantity", 0..MAX_HABIT_QUANTITY),
            quantityUnit = log.optionalText("quantityUnit", HABIT_UNIT_LIMIT),
            quantityMet = log.required("quantityMet")?.let { it as? Boolean ?: throw InvalidBackup() },
            limitConfirmed = log.flag("limitConfirmed"),
            fallback = log.optionalText("fallback", HABIT_RULE_LIMIT),
            fallbackMet = log.flag("fallbackMet"),
            mosaicSlot = if (version >= 13L) log.optionalNumber("mosaicSlot") else null,
            missed = version >= 13L && log.flag("missed"),
        ).also { verify(it.isValid()) }
    } else emptyList()
    unique(habitLogs.map { it.habitId to it.day })
    unique(habitLogs.mapNotNull { log -> log.mosaicSlot?.let { log.habitId to it } })

    val habitPauses = if (version >= 11L) root.objects("habitPauses").map { pause ->
        HabitPause(pause.id("habitId").relatedTo(habitIds), pause.date("start"), pause.date("end"))
            .also { verify(it.isValid()) }
    } else emptyList()
    for (group in habitPauses.groupBy { it.habitId }.values) {
        verify(group.sortedBy { it.startDay }.zipWithNext().all { (before, after) -> before.endDay < after.startDay })
    }

    val focusPins = if (version >= 11L) root.objects("focusPins").map { pin ->
        FocusPin(pin.date("date"), pin.id("taskId").relatedTo(taskIds), pin.int("position", 0 until MAX_FOCUS_PINS))
    } else emptyList()
    unique(focusPins.map { it.day to it.taskId })
    unique(focusPins.map { it.day to it.position })

    val focusPresets = if (version >= 11L) root.objects("focusPresets").map { preset ->
        FocusPreset(preset.string("type"), preset.int("tasks", 1..MAX_FOCUS_PINS), preset.int("minutes", 1..120))
            .also { verify(it.isValid()) }
    } else emptyList()
    unique(focusPresets.map { it.dayType })

    val journal = if (version >= 12L) root.objects("journal").map { item ->
        JournalEntry(item.date("date"), item.string("note"), item.optionalInt("energy", 1..5))
            .also { verify(it.isValid()) }
    } else emptyList()
    unique(journal.map { it.day })

    val goals = if (version >= 12L) root.objects("weeklyGoalChanges").map { item ->
        WeeklyGoalChange(item.id("habitId").relatedTo(habitIds), item.date("start"), item.optionalInt("target", 1..7))
            .also { verify(it.isValid()) }
    } else emptyList()
    unique(goals.map { it.habitId to it.startDay })

    val moves = if (version >= 12L) root.objects("weekTaskMoves").map { item ->
        WeekTaskMove(item.id("taskId").relatedTo(taskIds), item.date("week"), item.date("toDate"))
            .also { verify(it.isValid()) }
    } else emptyList()
    unique(moves.map { it.taskId to it.weekStart })

    return BackupPayload(
        version.toInt(),
        HabitSnapshot(habits, completions, sessions, links, plans, skips, tasks, shifts, templates, cycles,
            projects, steps, shiftReminders, habitLogs, habitPauses, focusPins, focusPresets, journal, goals, moves),
    )
}

private fun Map<*, *>.optionalText(key: String, limit: Int): String? = required(key)?.let {
    (it as? String ?: throw InvalidBackup()).also { text -> verify(text.isNotBlank() && text.length <= limit) }
}

private fun Map<*, *>.flag(key: String): Boolean = required(key) as? Boolean ?: throw InvalidBackup()

private fun Map<*, *>.shiftHours() = ShiftHours(
    int("startMinute", 0..1_439),
    int("endMinute", 0..1_439),
    int("breakMinutes", 0..1_439),
)

private class CappedBackupStream(input: InputStream) : FilterInputStream(input) {
    private var readBytes = 0L

    override fun read(): Int = super.read().also { if (it != -1) count(1) }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        super.read(buffer, offset, length).also { if (it > 0) count(it) }

    private fun count(bytes: Int) {
        readBytes += bytes
        verify(readBytes <= MAX_BACKUP_BYTES)
    }
}

private data class JsonNumber(val value: String)

private fun JsonReader.value(depth: Int): Any? {
    verify(depth <= MAX_JSON_DEPTH)
    return when (peek()) {
        JsonToken.BEGIN_OBJECT -> {
            val values = mutableMapOf<String, Any?>()
            beginObject()
            while (hasNext()) {
                val name = nextName()
                verify(!values.containsKey(name))
                values[name] = value(depth + 1)
            }
            endObject()
            values
        }
        JsonToken.BEGIN_ARRAY -> {
            val values = mutableListOf<Any?>()
            beginArray()
            while (hasNext()) values.add(value(depth + 1))
            endArray()
            values
        }
        JsonToken.STRING -> nextString()
        JsonToken.NUMBER -> JsonNumber(nextString())
        JsonToken.BOOLEAN -> nextBoolean()
        JsonToken.NULL -> { nextNull(); null }
        else -> throw InvalidBackup()
    }
}

private fun verify(valid: Boolean) {
    if (!valid) throw InvalidBackup()
}

private fun Any?.objectValue(): Map<*, *> = this as? Map<*, *> ?: throw InvalidBackup()
private fun Any?.asNumber(): Long = (this as? JsonNumber)?.value?.toLongOrNull() ?: throw InvalidBackup()
private fun Any?.asId(): Long = asNumber().also { verify(it in 1 until Long.MAX_VALUE) }
private fun Any?.asDate(): Long {
    val date = LocalDate.parse(this as? String ?: throw InvalidBackup())
    verify(date.year in CALENDAR_YEARS)
    return date.toEpochDay()
}
private fun Map<*, *>.required(key: String): Any? {
    verify(containsKey(key))
    return this[key]
}
private fun Map<*, *>.string(key: String): String = required(key) as? String ?: throw InvalidBackup()
private fun Map<*, *>.title(key: String, max: Int): String = string(key).also { verify(it.isNotBlank() && it.length <= max) }
private fun Map<*, *>.number(key: String): Long = required(key).asNumber()
private fun Map<*, *>.optionalNumber(key: String): Long? = this[key]?.asNumber()
private fun Map<*, *>.int(key: String, range: IntRange): Int = number(key).checkedInt(range)
private fun Map<*, *>.optionalInt(key: String, range: IntRange): Int? = optionalNumber(key)?.checkedInt(range)
private fun Long.checkedInt(range: IntRange): Int {
    verify(this in range.first.toLong()..range.last.toLong())
    return toInt()
}
private fun Map<*, *>.id(key: String): Long = required(key).asId()
private fun Map<*, *>.optionalId(key: String): Long? = this[key]?.asId()
private fun Map<*, *>.date(key: String): Long = required(key).asDate()
private fun Map<*, *>.optionalDate(key: String): Long? = this[key]?.asDate()
private fun Map<*, *>.items(key: String): List<*> = required(key) as? List<*> ?: throw InvalidBackup()
private fun Map<*, *>.objects(key: String): List<Map<*, *>> = items(key).map { it.objectValue() }
private fun Long.relatedTo(values: Set<Long>): Long = also { verify(it in values) }
private fun <T> unique(values: List<T>): Set<T> = values.toSet().also { verify(it.size == values.size) }

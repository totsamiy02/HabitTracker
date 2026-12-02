package com.yaroslav.habittracker.timer

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import androidx.room.withTransaction
import com.yaroslav.habittracker.tasks.TASK_TITLE_LIMIT
import com.yaroslav.habittracker.habits.HabitDatabase
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

internal const val MAX_SESSION_MINUTES = 24 * 60

internal class TimerRepository(
    private val database: HabitDatabase,
    private val clock: () -> TimerMoment,
) {
    private val timer = database.timer()
    private val habits = database.habits()
    val active = timer.observeActive()
    val history = timer.observeHistory()

    fun now(): TimerMoment = clock()

    suspend fun start(
        limitMillis: Long?,
        habitIds: Set<Long>,
        planId: Long? = null,
        pomodoro: PomodoroSettings? = null,
        taskTitle: String? = null,
    ): ActiveTimer = database.withTransaction {
        timer.active()?.let { return@withTransaction it }
        require(limitMillis == null || limitMillis in 1..MAX_SESSION_MINUTES * 60_000L)
        require(pomodoro == null || pomodoro.isValid())
        require(taskTitle == null || (taskTitle.isNotBlank() && taskTitle.length <= TASK_TITLE_LIMIT))
        val now = now()
        val zone = ZoneId.systemDefault()
        val day = Instant.ofEpochMilli(now.wallMillis).atZone(zone).toLocalDate().toEpochDay()
        val selected = habitIds.filter { id ->
            habits.find(id)?.let { !it.archived && it.targetMinutes != null } == true && !habits.isPaused(id, day)
        }.toMutableSet()
        val plan = planId?.let { requireNotNull(database.calendar().find(it)) }
        if (plan != null && plan.focusTaskId == null) {
            val habitId = requireNotNull(plan.habitId)
            require(habits.find(habitId)?.archived == false && !habits.isPaused(habitId, day))
            selected.add(habitId)
        }
        val title = plan?.takeIf { it.focusTaskId != null }?.title ?: taskTitle
        val draft = ActiveTimer(
            id = UUID.randomUUID().toString(),
            limitMillis = pomodoro?.limit(PomodoroPhase.Work) ?: limitMillis,
            selectedHabitIds = selected.joinToString(","),
            startedAtMillis = now.wallMillis,
            zoneId = zone.id,
            accumulatedMillis = 0L,
            runningSinceElapsed = now.elapsedMillis,
            runningSinceWall = now.wallMillis,
            bootCount = now.bootCount,
            planId = planId,
            taskTitle = title,
            pomodoro = pomodoro?.let { PomodoroProgress(it.workMinutes, it.shortMinutes, it.longMinutes, it.rounds) },
        )
        timer.insertActive(draft)
        draft
    }

    suspend fun togglePause(id: String, pause: Boolean) = database.withTransaction {
        val draft = timer.active()?.takeIf { it.id == id } ?: return@withTransaction
        if (draft.running != pause || draft.pomodoro?.ready == true) return@withTransaction
        val now = now()
        if (draft.running && draft.remainingAt(now) == 0L) return@withTransaction
        timer.updateActive(draft.copy(
            accumulatedMillis = draft.elapsedAt(now),
            runningSinceElapsed = if (pause) null else now.elapsedMillis,
            runningSinceWall = now.wallMillis,
            bootCount = now.bootCount,
        ))
    }

    suspend fun advance(id: String): ActiveTimer? = database.withTransaction {
        val draft = timer.active()?.takeIf { it.id == id } ?: return@withTransaction null
        val progress = draft.pomodoro?.takeIf { it.ready } ?: return@withTransaction null
        val phase = progress.next() ?: return@withTransaction null
        val now = now()
        val updated = draft.copy(
            limitMillis = progress.settings().limit(phase),
            accumulatedMillis = 0,
            runningSinceElapsed = now.elapsedMillis,
            runningSinceWall = now.wallMillis,
            bootCount = now.bootCount,
            pomodoro = progress.copy(phase = phase, ready = false),
        )
        timer.updateActive(updated)
        updated
    }

    suspend fun expire(id: String): TimerExpiration? = database.withTransaction {
        val draft = timer.active()?.takeIf { it.id == id } ?: return@withTransaction null
        val now = now()
        if (!draft.running || draft.remainingAt(now) != 0L) return@withTransaction null
        val end = draft.expiryWallMillis()
        val progress = draft.pomodoro
        if (progress == null) return@withTransaction persist(draft, now, end)?.let { TimerExpiration.Saved(it) }

        val complete = progress.phase == PomodoroPhase.Work
        val updated = draft.copy(
            accumulatedMillis = draft.elapsedAt(now),
            runningSinceElapsed = null,
            pomodoro = progress.copy(
                completedRounds = progress.completedRounds + if (complete) 1 else 0,
                workMillis = draft.workAt(now),
                lastWorkEnd = if (complete) end else progress.lastWorkEnd,
                ready = true,
            ),
        )
        timer.updateActive(updated)
        TimerExpiration.Ready(updated)
    }

    suspend fun finish(id: String, expiredOnly: Boolean): FocusSession? {
        if (expiredOnly) return (expire(id) as? TimerExpiration.Saved)?.session
        return database.withTransaction {
            val draft = timer.active()?.takeIf { it.id == id } ?: return@withTransaction null
            val now = now()
            val expired = draft.running && draft.remainingAt(now) == 0L
            val progress = draft.pomodoro
            val end = when {
                progress != null && (progress.phase != PomodoroPhase.Work || progress.ready || draft.elapsedAt(now) == 0L) ->
                    progress.lastWorkEnd ?: now.wallMillis
                expired -> draft.expiryWallMillis()
                else -> now.wallMillis
            }
            persist(draft, now, end)
        }
    }

    private suspend fun persist(draft: ActiveTimer, now: TimerMoment, end: Long): FocusSession? {
        val elapsed = draft.workAt(now)
        timer.clearActive(draft.id)
        if (elapsed <= 0L) return null
        val progress = draft.pomodoro
        val session = FocusSession(
            id = draft.id,
            day = Instant.ofEpochMilli(end).atZone(ZoneId.of(draft.zoneId)).toLocalDate().toEpochDay(),
            durationMillis = elapsed,
            startedAtMillis = draft.startedAtMillis,
            endedAtMillis = end,
            planId = draft.planId,
            taskTitle = draft.taskTitle,
            pomodoroRounds = progress?.let { state ->
                state.completedRounds + if (!state.ready && state.phase == PomodoroPhase.Work &&
                    draft.remainingAt(now) == 0L) 1 else 0
            },
        )
        val linked = draft.habitIds.filter { habits.find(it) != null }
        return if (timer.insertSession(session) != -1L) {
            timer.linkHabits(linked.map { SessionHabit(session.id, it) })
            session
        } else {
            null
        }
    }

    suspend fun saveNote(id: String, value: String): FocusSession = database.withTransaction {
        val note = value.trim()
        require(note.length <= FOCUS_NOTE_LIMIT)
        check(timer.updateNote(id, note.ifEmpty { null }) == 1)
        requireNotNull(timer.session(id))
    }

    suspend fun saveManual(habitId: Long, date: LocalDate, durationMillis: Long, sessionId: String?) =
        database.withTransaction {
            require(durationMillis in 1..MAX_SESSION_MINUTES * 60_000L && !date.isAfter(LocalDate.now()))
            if (sessionId != null) {
                val record = requireNotNull(habits.record(habitId))
                check(!record.habit.archived)
                val current = requireNotNull(record.sessions.firstOrNull { it.id == sessionId })
                timer.updateSession(current.copy(day = date.toEpochDay(), durationMillis = durationMillis))
            } else {
                val habit = requireNotNull(habits.find(habitId))
                require(!habit.archived && habit.targetMinutes != null && !habits.isPaused(habitId, date.toEpochDay()))
                val id = UUID.randomUUID().toString()
                timer.insertSession(FocusSession(id, date.toEpochDay(), durationMillis, null, now().wallMillis))
                timer.linkHabits(listOf(SessionHabit(id, habitId)))
            }
        }

    suspend fun deleteSession(habitId: Long, id: String) = database.withTransaction {
        val record = requireNotNull(habits.record(habitId))
        require(!record.habit.archived && record.sessions.any { it.id == id })
        timer.deleteSession(id)
    }
}

internal fun deviceTimerClock(context: Context): TimerMoment =
    TimerMoment(
        wallMillis = System.currentTimeMillis(),
        elapsedMillis = SystemClock.elapsedRealtime(),
        bootCount = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1),
    )

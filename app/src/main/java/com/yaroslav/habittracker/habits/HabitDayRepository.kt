package com.yaroslav.habittracker.habits

import androidx.room.withTransaction

internal class HabitDayRepository(private val database: HabitDatabase) {
    private val dao = database.habits()

    suspend fun markPast(id: Long, day: Long, today: Long) = database.withTransaction {
        require(day in habitEntryDays && day < today)
        val record = requireNotNull(dao.record(id))
        check(!record.habit.archived && record.habit.canMarkSimply && record.pauses.none { it.covers(day) })
        if (day in record.completedDates()) return@withTransaction false
        dao.mark(HabitCompletion(id, day)) != -1L
    }

    suspend fun recordQuantity(id: Long, day: Long, count: Int, confirmLimit: Boolean) = database.withTransaction {
        require(day in habitEntryDays && count in 0..MAX_HABIT_QUANTITY)
        val habit = activeHabit(id, day)
        val goal = requireNotNull(habit.quantityGoal)
        val log = dao.dayLog(id, day) ?: HabitDayLog(id, day)
        val met = if (!goal.upperLimit || confirmLimit) goal.metBy(count) else null
        dao.putDayLog(log.copy(quantity = count, quantityUnit = goal.unit, quantityMet = met, limitConfirmed = goal.upperLimit && confirmLimit))
    }

    suspend fun recordFallback(id: Long, day: Long, mark: Boolean) = database.withTransaction {
        require(day in habitEntryDays)
        val habit = activeHabit(id, day)
        val rule = if (mark) requireNotNull(habit.fallbackRule) else null
        val log = dao.dayLog(id, day) ?: HabitDayLog(id, day)
        val updated = log.copy(fallback = rule?.action, fallbackMet = rule?.counts == true)
        if (updated.isEmpty()) dao.deleteDayLog(log) else dao.putDayLog(updated)
    }

    suspend fun savePause(pause: HabitPause, today: Long, replacing: Long?) = database.withTransaction {
        require(pause.isValid() && pause.endDay >= today)
        check(dao.find(pause.habitId)?.archived == false)
        val before = dao.pauses(pause.habitId)
        val original = before.firstOrNull { it.startDay == replacing }
        require(replacing == null || original != null && original.endDay >= today)
        require(pause.startDay >= today || pause.startDay == original?.startDay)
        val retained = before.filterNot { it == original }.toMutableList()
        if (original != null && original.startDay < today && original.startDay != pause.startDay) {
            retained += original.copy(endDay = today - 1)
        }
        dao.clearPauses(pause.habitId)
        dao.insertPauses(retained.withPause(pause))
    }

    suspend fun cancelPause(id: Long, start: Long, day: Long) = database.withTransaction {
        check(dao.find(id)?.archived == false)
        val current = dao.pauses(id)
        val updated = current.mapNotNull {
            when {
                it.startDay != start -> it
                it.endDay < day -> it
                it.startDay < day -> it.copy(endDay = day - 1)
                else -> null
            }
        }
        dao.clearPauses(id)
        dao.insertPauses(updated)
    }

    suspend fun placeCell(
        id: Long,
        day: Long,
        pattern: MosaicTemplate,
        source: Long?,
        destination: Long,
    ) = database.withTransaction {
        val record = requireNotNull(dao.record(id))
        check(!record.habit.archived && record.habit.mosaicPattern == pattern)
        val habit = record.habit
        val progress = record.progress(day)
        val layout = progress.mosaicLayout(allowNext = true)
        val completed = progress.completedDays.toLong()
        require(destination in 1..layout.capacity && layout.earningAt(destination) > completed)
        val from = if (source == null) {
            check(habit.canMarkSimply && progress.pauseToday == null && !progress.completedToday)
            check(dao.mark(HabitCompletion(id, day)) != -1L)
            layout.cellFor(completed + 1)
        } else {
            require(source in 1..layout.capacity && layout.earningAt(source) <= completed)
            source
        }
        if (from != destination) {
            check(dao.setMosaicOrder(id, habit.cellOrder().swap(pattern, from, destination).encode()) == 1)
        }
    }

    private suspend fun activeHabit(id: Long, day: Long): Habit {
        val habit = requireNotNull(dao.find(id))
        check(!habit.archived && !dao.isPaused(id, day))
        return habit
    }
}

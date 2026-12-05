package com.yaroslav.habittracker.habits

import androidx.room.withTransaction

internal class HabitDayRepository(private val database: HabitDatabase) {
    private val dao = database.habits()

    suspend fun markPast(id: Long, day: Long, today: Long) = database.withTransaction {
        require(day in habitEntryDays && day < today)
        val record = requireNotNull(dao.record(id))
        check(!record.habit.archived && record.habit.canMarkSimply && record.pauses.none { it.covers(day) })
        if (day in record.completedDates()) return@withTransaction false
        val changed = dao.mark(HabitCompletion(id, day)) != -1L
        if (changed) {
            record.logs.firstOrNull { it.day == day && it.missed }?.let {
                dao.putDayLog(it.copy(missed = false))
            }
        }
        changed
    }

    suspend fun recordQuantity(id: Long, day: Long, count: Int, confirmLimit: Boolean) = database.withTransaction {
        require(day in habitEntryDays && count in 0..MAX_HABIT_QUANTITY)
        val habit = activeHabit(id, day)
        val goal = requireNotNull(habit.quantityGoal)
        val log = dao.dayLog(id, day) ?: HabitDayLog(id, day)
        val met = if (!goal.upperLimit || confirmLimit) goal.metBy(count) else null
        dao.putDayLog(log.copy(
            quantity = count,
            quantityUnit = goal.unit,
            quantityMet = met,
            limitConfirmed = goal.upperLimit && confirmLimit,
            missed = log.missed && met != true,
        ))
    }

    suspend fun recordFallback(id: Long, day: Long, mark: Boolean) = database.withTransaction {
        require(day in habitEntryDays)
        val habit = activeHabit(id, day)
        val rule = if (mark) requireNotNull(habit.fallbackRule) else null
        val log = dao.dayLog(id, day) ?: HabitDayLog(id, day)
        putLog(log.copy(
            fallback = rule?.action,
            fallbackMet = rule?.counts == true,
            missed = log.missed && rule?.counts != true,
        ))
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

    suspend fun setMissed(id: Long, day: Long, today: Long, missed: Boolean) = database.withTransaction {
        require(day in habitEntryDays && day <= today)
        val progress = requireNotNull(dao.record(id)).progress(day)
        check(!progress.habit.archived)
        if (progress.completedToday || progress.missedToday == missed) return@withTransaction
        if (missed) {
            check(progress.pauseToday == null)
            bindMosaicDays(progress)
            val layout = progress.mosaicLayout(allowNext = true)
            saveMosaicDay(id, day, layout.nextSlot, missed = true)
        } else {
            saveMosaicDay(id, day, null, missed = false)
        }
    }

    suspend fun editMosaicCell(
        id: Long,
        day: Long,
        pattern: MosaicTemplate,
        cell: Long,
        displayedDay: Long?,
        missed: Boolean,
    ) = database.withTransaction {
        val progress = mosaicProgress(id, day, pattern)
        val layout = progress.mosaicLayout(allowNext = true)
        require(cell in 1..layout.capacity)
        val existing = layout.markAt(cell)
        if (existing?.day != displayedDay) return@withTransaction
        if (existing != null) {
            if (!progress.canClearMosaicDay(existing)) return@withTransaction
            bindMosaicDays(progress)
            if (!existing.missed) dao.removeMark(HabitCompletion(id, existing.day))
            saveMosaicDay(id, existing.day, null, missed = false)
        } else {
            if (progress.pauseToday != null || progress.completedToday || progress.missedToday) return@withTransaction
            if (!missed && !progress.habit.canMarkSimply) return@withTransaction
            placeNewDay(progress, layout, cell, missed)
        }
    }

    suspend fun placeCell(
        id: Long,
        day: Long,
        pattern: MosaicTemplate,
        source: Long?,
        destination: Long,
    ) = database.withTransaction {
        val progress = mosaicProgress(id, day, pattern)
        val layout = progress.mosaicLayout(allowNext = true)
        require(destination in 1..layout.capacity && !layout.isOccupied(destination))
        if (source == null) {
            check(progress.habit.canMarkSimply && progress.pauseToday == null &&
                !progress.completedToday && !progress.missedToday)
            placeNewDay(progress, layout, destination, missed = false)
        } else {
            require(source in 1..layout.capacity && layout.isOccupied(source))
            bindMosaicDays(progress)
            swapCells(progress.habit, source, destination)
        }
    }

    private suspend fun placeNewDay(progress: HabitProgress, layout: MosaicLayout, cell: Long, missed: Boolean) {
        bindMosaicDays(progress)
        val id = progress.habit.id
        if (!missed) check(dao.mark(HabitCompletion(id, progress.today)) != -1L)
        saveMosaicDay(id, progress.today, layout.nextSlot, missed)
        swapCells(progress.habit, layout.nextCell, cell)
    }

    private suspend fun mosaicProgress(id: Long, day: Long, pattern: MosaicTemplate): HabitProgress {
        require(day in habitEntryDays)
        val record = requireNotNull(dao.record(id))
        check(!record.habit.archived && record.habit.mosaicPattern == pattern)
        return record.progress(day)
    }

    // Bind legacy and automatic completions before editing a cell so its neighbors stay put.
    private suspend fun bindMosaicDays(progress: HabitProgress) {
        val byDay = progress.mosaicDays.orEmpty().associateBy(MosaicDay::day)
        for (log in progress.logs) {
            if (log.mosaicSlot != null && log.day !in byDay) putLog(log.copy(mosaicSlot = null, missed = false))
        }
        val logs = progress.logs.associateBy(HabitDayLog::day)
        for (mark in byDay.values) {
            val log = logs[mark.day] ?: HabitDayLog(progress.habit.id, mark.day)
            if (log.mosaicSlot != mark.slot || log.missed != mark.missed) {
                dao.putDayLog(log.copy(mosaicSlot = mark.slot, missed = mark.missed))
            }
        }
    }

    private suspend fun saveMosaicDay(id: Long, day: Long, slot: Long?, missed: Boolean) {
        val log = dao.dayLog(id, day) ?: HabitDayLog(id, day)
        putLog(log.copy(mosaicSlot = slot, missed = missed))
    }

    private suspend fun putLog(log: HabitDayLog) {
        if (log.isEmpty()) dao.deleteDayLog(log) else dao.putDayLog(log)
    }

    private suspend fun swapCells(habit: Habit, from: Long, to: Long) {
        if (from != to) {
            check(dao.setMosaicOrder(habit.id, habit.cellOrder().swap(habit.mosaicPattern, from, to).encode()) == 1)
        }
    }

    private suspend fun activeHabit(id: Long, day: Long): Habit {
        val habit = requireNotNull(dao.find(id))
        check(!habit.archived && !dao.isPaused(id, day))
        return habit
    }
}

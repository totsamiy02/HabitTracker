package com.yaroslav.habittracker.work

import androidx.room.withTransaction
import com.yaroslav.habittracker.habits.HabitDatabase
import kotlinx.coroutines.flow.map

internal class WorkRepository(private val database: HabitDatabase) {
    private val dao = database.work()

    fun observe() = database.invalidationTracker.createFlow("work_shifts", "work_cycles")
        .map { dao.schedule() }

    suspend fun save(cycle: WorkCycle, expected: List<WorkCycle>) = database.withTransaction {
        require(cycle.isValid())
        val current = dao.allCycles()
        if (cycle in current) return@withTransaction
        check(current == expected)
        require(current.isEmpty() || cycle.startDay >= current.first().startDay)
        dao.clearCyclesFrom(cycle.startDay)
        dao.insertCycle(cycle)
    }

    suspend fun save(shift: WorkShift) = database.withTransaction {
        require(shift.isValid() && !shift.cancelled)
        when {
            shift.id < 0 -> saveOccurrence(shift)
            shift.id == 0L -> {
                require(shift.cycleDay == null)
                dao.insertShift(shift)
            }
            else -> check(dao.updateShift(shift) == 1)
        }
    }

    suspend fun delete(shift: WorkShift) = database.withTransaction {
        if (shift.cycleDay == null) {
            dao.deleteShift(shift)
        } else {
            val skip = shift.copy(actual = null, cancelled = true)
            if (shift.id < 0) saveOccurrence(skip) else check(dao.updateShift(skip) == 1)
        }
    }

    private suspend fun saveOccurrence(shift: WorkShift) {
        val origin = requireNotNull(shift.cycleDay)
        val saved = dao.overrideAt(origin)
        if (saved != null) {
            check(saved == shift.copy(id = saved.id))
            return
        }
        val generated = dao.cycleAt(origin)?.shiftOn(origin)
        check(generated?.id == shift.id)
        dao.insertShift(shift.copy(id = 0))
    }
}

package com.yaroslav.habittracker.timer

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yaroslav.habittracker.habits.Habit
import com.yaroslav.habittracker.habits.HabitDatabase
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TimerRepositoryTest {
    @Test
    fun pomodoroWaitsBetweenStagesAndOnlySavesWorkOnce() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, HabitDatabase::class.java).build()
        try {
            val day = LocalDate.of(2026, 12, 3)
            val start = day.atTime(23, 57, 30).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            var now = TimerMoment(start, 10_000, 1)
            val repository = TimerRepository(database) { now }
            val id = repository.start(null, emptySet(), pomodoro = PomodoroSettings(1, 1, 1, 2)).id
            fun advanceClock(milliseconds: Long) {
                now = now.copy(wallMillis = now.wallMillis + milliseconds, elapsedMillis = now.elapsedMillis + milliseconds)
            }

            advanceClock(60_000)
            val expirations = List(2) { async { repository.expire(id) } }.awaitAll()
            val first = expirations.filterIsInstance<TimerExpiration.Ready>().single().timer
            assertEquals(60_000L, first.workAt(now))
            assertEquals(1, first.pomodoro?.completedRounds)
            assertTrue(first.pomodoro?.ready == true)
            advanceClock(10_000)
            repository.togglePause(id, pause = false)
            assertEquals(first, database.timer().active())
            assertNull(database.timer().session(id))

            val restarted = TimerRepository(database) { now }
            val rest = checkNotNull(restarted.advance(id))
            assertEquals(PomodoroPhase.ShortBreak, rest.pomodoro?.phase)
            assertNull(restarted.advance(id))
            advanceClock(80_000)
            val ready = checkNotNull(restarted.expire(id) as? TimerExpiration.Ready)
            assertEquals(60_000L, ready.timer.workAt(now))
            assertEquals(PomodoroPhase.Work, restarted.advance(id)?.pomodoro?.phase)
            advanceClock(60_000)
            assertTrue(restarted.expire(id) is TimerExpiration.Ready)
            val lastWorkEnd = now.wallMillis
            assertEquals(PomodoroPhase.LongBreak, restarted.advance(id)?.pomodoro?.phase)
            advanceClock(60_000)
            assertTrue(restarted.expire(id) is TimerExpiration.Ready)

            val saved = checkNotNull(restarted.finish(id, expiredOnly = false))
            assertEquals(120_000L, saved.durationMillis)
            assertEquals(2, saved.pomodoroRounds)
            assertEquals(lastWorkEnd, saved.endedAtMillis)
            assertEquals(day.plusDays(1).toEpochDay(), saved.day)
            assertNull(restarted.finish(id, expiredOnly = false))
            assertEquals("Финиш", restarted.saveNote(id, "  Финиш  ").note)
            assertEquals(1, database.habits().snapshot().sessions.size)
        } finally {
            database.close()
        }
    }

    @Test
    fun pausedTimerSavesExactlyOneSessionLinkedToBothHabits() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, HabitDatabase::class.java).build()
        try {
            val habits = database.habits()
            val first = habits.insert(Habit(name = "Учёба", description = "", targetMinutes = 1))
            val second = habits.insert(Habit(name = "Чтение", description = "", targetMinutes = 1))
            var now = TimerMoment(wallMillis = 100_000L, elapsedMillis = 10_000L, bootCount = 1)
            val repository = TimerRepository(database) { now }
            val draft = repository.start(60_000L, setOf(first, second))
            assertEquals(draft.id, repository.start(null, emptySet()).id)

            now = TimerMoment(130_000L, 40_000L, 1)
            repository.togglePause(draft.id, pause = true)
            now = TimerMoment(250_000L, 160_000L, 1)
            assertNull(repository.finish(draft.id, expiredOnly = true))
            repository.togglePause(draft.id, pause = false)
            now = TimerMoment(300_000L, 210_000L, 1)

            val attempts = List(2) { async { repository.finish(draft.id, expiredOnly = true) } }.awaitAll()
            assertEquals(1, attempts.count { it != null })
            val snapshot = habits.snapshot()
            assertEquals(60_000L, snapshot.sessions.single().durationMillis)
            assertEquals(setOf(first, second), snapshot.links.map { it.habitId }.toSet())
            assertNull(database.timer().active())
            assertNotNull(database.timer().session(draft.id))
        } finally {
            database.close()
        }
    }
}

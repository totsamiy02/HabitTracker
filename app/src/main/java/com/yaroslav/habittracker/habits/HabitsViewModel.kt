package com.yaroslav.habittracker.habits

import android.app.Application
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.yaroslav.habittracker.HabitTrackerApplication
import com.yaroslav.habittracker.R
import com.yaroslav.habittracker.calendar.DayPlan
import com.yaroslav.habittracker.journal.JournalEntry
import com.yaroslav.habittracker.journal.JournalLoad
import com.yaroslav.habittracker.planning.WeekReviewRepository
import com.yaroslav.habittracker.today.FocusPreset
import com.yaroslav.habittracker.today.DayFocusRepository
import com.yaroslav.habittracker.timer.MAX_SESSION_MINUTES
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal enum class Tab { Today, Calendar, Tasks, Settings }

internal sealed interface Screen {
    data object Home : Screen
    data class HabitEditor(val id: Long? = null) : Screen
    data class HabitDetails(val id: Long) : Screen
    data class MosaicPicker(val id: Long) : Screen
    data class MosaicArrange(val id: Long) : Screen
    data class HabitFlex(val id: Long) : Screen
    data class HabitPauseEditor(val id: Long, val start: Long? = null) : Screen
    data class HabitReminder(val id: Long) : Screen
    data class TaskDetails(val id: Long) : Screen
    data class TaskEditor(val id: Long? = null, val projectId: Long? = null) : Screen
    data object TaskProjects : Screen
    data class TaskProject(val id: Long) : Screen
    data class History(val id: Long) : Screen
    data class PastHabitDay(val id: Long, val day: Long) : Screen
    data class EditTime(val habitId: Long, val sessionId: String? = null, val pastDay: Long? = null) : Screen
    data object AllHabits : Screen
    data object BulkMark : Screen
    data class Timer(val habitId: Long? = null, val plan: DayPlan? = null) : Screen
    data object Updates : Screen
    data object ReminderStatus : Screen
    data object Export : Screen
    data object Restore : Screen
    data object Week : Screen
    data class WeekOverview(val start: Long) : Screen
    data class ReviewTasks(val start: Long, val completed: Boolean) : Screen
    data class ReviewGoal(val start: Long, val habitId: Long) : Screen
    data object Journal : Screen
    data class JournalDay(val day: Long) : Screen
    data object AutomaticBackup : Screen
    data object FocusHistory : Screen
    data object FocusPins : Screen
    data object FocusTemplates : Screen
    data class PlanTaskFocus(val taskId: Long) : Screen
    data class FocusEntry(val id: String) : Screen
}

internal sealed interface HabitsState {
    data object Loading : HabitsState
    data object Failed : HabitsState
    data class Loaded(val date: LocalDate, val habits: List<HabitProgress>) : HabitsState {
        val active: List<HabitProgress> get() = habits.filterNot { it.habit.archived }
        val scheduled: List<HabitProgress> get() = active.filter { it.pauseToday == null && it.habit.isScheduled(date.dayOfWeek) }
    }
}

internal class HabitsViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as HabitTrackerApplication
    private val dao = app.database.habits()
    private val habitDays = HabitDayRepository(app.database)
    private val dayFocus = DayFocusRepository(app.database)
    private val weekReview = WeekReviewRepository(app.database)
    private val journalDao = app.database.journal()
    private val journalRetry = MutableStateFlow(0)

    @OptIn(ExperimentalCoroutinesApi::class)
    val journal = journalRetry.flatMapLatest {
        journalDao.observe().map<List<JournalEntry>, JournalLoad> { JournalLoad.Ready(it) }
            .catch { emit(JournalLoad.Failed) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), JournalLoad.Loading)

    fun retryJournal() { journalRetry.update { it + 1 } }

    fun observeReview(start: LocalDate, today: LocalDate) = weekReview.observe(start, today)

    var quickTaskRequested by mutableStateOf(false)
        private set

    fun openQuickTask() {
        selectTab(Tab.Today)
        quickTaskRequested = true
    }

    fun consumeQuickTask() { quickTaskRequested = false }

    fun selectReviewWeek(start: Long) {
        if (screen is Screen.WeekOverview) stack = stack.dropLast(1) + Screen.WeekOverview(start)
    }

    fun moveReviewedTasks(start: LocalDate, day: Long, ids: Set<Long>) = write(R.string.review_save_error) {
        val moved = weekReview.moveTasks(start, LocalDate.now(), day, ids)
        if (moved > 0) {
            if (screen == Screen.ReviewTasks(start.toEpochDay(), false)) goBack()
            showNotice(R.string.review_move_saved)
        } else showNotice(R.string.review_nothing_moved)
    }

    fun changeReviewGoal(id: Long, target: Int?, start: LocalDate) = write(R.string.habit_save_error) {
        weekReview.setGoal(id, target, start, LocalDate.now())
        if ((screen as? Screen.ReviewGoal)?.habitId == id) goBack()
        showNotice(R.string.review_goal_saved)
    }

    fun saveJournal(entry: JournalEntry) = write(R.string.journal_save_error) {
        require(entry.isValid() && entry.day <= LocalDate.now().toEpochDay())
        journalDao.save(entry)
        if (screen == Screen.JournalDay(entry.day)) goBack()
        showNotice(R.string.journal_saved)
    }

    fun deleteJournal(day: Long) = write(R.string.journal_save_error) {
        journalDao.delete(day)
        if (screen == Screen.JournalDay(day)) goBack()
        showNotice(R.string.journal_deleted)
    }

    fun observeDayFocus(day: Long) = dayFocus.observe(day)
    private data class DayQuery(val date: LocalDate = LocalDate.now(), val attempt: Int = 0)
    private val dayQuery = MutableStateFlow(DayQuery())

    @OptIn(ExperimentalCoroutinesApi::class)
    val habits = dayQuery.flatMapLatest { (date) ->
        dao.observeProgress(date.toEpochDay())
            .map<List<HabitProgress>, HabitsState> { HabitsState.Loaded(date, it) }
            .catch { emit(HabitsState.Failed) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HabitsState.Loading)

    fun observeHabitRecord(id: Long) = dao.observeRecord(id)
        .map { Result.success(requireNotNull(it)) }
        .catch { emit(Result.failure(it)) }

    var tab by mutableStateOf(Tab.Today)
        private set
    private var stack by mutableStateOf(listOf<Screen>(Screen.Home))
    val screen: Screen get() = stack.last()

    var writing by mutableStateOf(false)
        private set
    var notice by mutableStateOf<Int?>(null)
        private set

    fun selectTab(tab: Tab) {
        quickTaskRequested = false
        this.tab = tab
        stack = listOf(Screen.Home)
    }

    fun open(screen: Screen) {
        if (this.screen != screen) stack = stack + screen
    }

    fun openPastHabitDay(id: Long) {
        open(Screen.PastHabitDay(id, LocalDate.now().minusDays(1).toEpochDay()))
    }

    fun selectPastHabitDay(date: LocalDate) {
        val current = screen as? Screen.PastHabitDay ?: return
        stack = stack.dropLast(1) + current.copy(day = date.toEpochDay())
    }

    var showArchived by mutableStateOf(false)
        private set

    fun openHabitList() {
        showArchived = false
        open(Screen.AllHabits)
    }

    fun filterHabits(archived: Boolean) {
        showArchived = archived
    }

    fun setArchived(id: Long, archived: Boolean) = write(R.string.habit_save_error) {
        check(dao.setArchived(id, archived) == 1)
        if (screen == Screen.HabitDetails(id)) {
            goBack()
            openHabitList()
            showNotice(if (archived) R.string.habit_archive_saved else R.string.habit_archive_restored)
        }
    }

    fun setWeeklyGoal(id: Long, goal: Int?, saved: () -> Unit) = write(R.string.habit_save_error) {
        require(goal == null || goal in 1..7)
        val today = LocalDate.now()
        weekReview.setGoal(id, goal, today.weekStart(), today)
        saved()
    }

    fun setMosaicTemplate(id: Long, template: MosaicTemplate) = write(R.string.habit_save_error) {
        check(dao.setMosaicTemplate(id, template.id) == 1)
        if (screen == Screen.MosaicPicker(id)) {
            goBack()
            showNotice(R.string.mosaic_saved)
        }
    }

    fun editMosaicCell(id: Long, day: Long, pattern: MosaicTemplate, cell: Long, displayedDay: Long?, missed: Boolean) =
        write(R.string.habit_mark_error) {
            check(day == LocalDate.now().toEpochDay())
            habitDays.editMosaicCell(id, day, pattern, cell, displayedDay, missed)
        }

    fun setMissed(id: Long, day: Long, missed: Boolean) = write(R.string.habit_mark_error) {
        habitDays.setMissed(id, day, LocalDate.now().toEpochDay(), missed)
    }

    fun placeMosaicCell(id: Long, day: Long, pattern: MosaicTemplate, from: Long?, to: Long) =
        write(R.string.habit_save_error) {
            check(day == LocalDate.now().toEpochDay())
            habitDays.placeCell(id, day, pattern, from, to)
        }

    fun saveFlexibleSettings(id: Long, quantity: QuantityGoal?, fallback: FallbackRule?) =
        write(R.string.habit_save_error) {
            require(quantity == null || quantity.isValid())
            require(fallback == null || fallback.isValid())
            app.database.withTransaction {
                val previous = requireNotNull(dao.record(id))
                check(!previous.habit.archived)
                if (quantity != null && previous.habit.targetMinutes != null) {
                    for (completed in previous.completedDates()) dao.mark(HabitCompletion(id, completed))
                }
                dao.update(previous.habit.copy(
                    quantityGoal = quantity,
                    fallbackRule = fallback,
                    targetMinutes = if (quantity == null) previous.habit.targetMinutes else null,
                ))
            }
            if (screen == Screen.HabitFlex(id)) goBack()
        }

    fun setQuantity(id: Long, day: Long, count: Int, confirm: Boolean, past: Boolean = false) =
        write(R.string.habit_save_error) {
            check(writableHabitDay(day, past))
            habitDays.recordQuantity(id, day, count, confirm)
        }

    fun setFallback(id: Long, day: Long, mark: Boolean, past: Boolean = false) =
        write(R.string.habit_save_error) {
            check(writableHabitDay(day, past))
            habitDays.recordFallback(id, day, mark)
        }

    private fun writableHabitDay(day: Long, past: Boolean): Boolean {
        val today = LocalDate.now().toEpochDay()
        return if (past) day < today else day == today
    }

    fun markPast(id: Long, day: Long) = write(R.string.habit_mark_error) {
        if (!habitDays.markPast(id, day, LocalDate.now().toEpochDay())) showNotice(R.string.habit_mark_exists)
    }

    fun savePause(pause: HabitPause, replacing: Long?) = write(R.string.habit_save_error) {
        habitDays.savePause(pause, LocalDate.now().toEpochDay(), replacing)
        if (screen == Screen.HabitPauseEditor(pause.habitId, replacing)) goBack()
    }

    fun cancelPause(id: Long, start: Long) = write(R.string.habit_save_error) {
        habitDays.cancelPause(id, start, LocalDate.now().toEpochDay())
    }

    fun saveFocusPins(day: Long, ids: List<Long>) = write(R.string.day_focus_save_error) {
        check(day == LocalDate.now().toEpochDay())
        dayFocus.savePins(day, ids)
        if (screen == Screen.FocusPins) goBack()
    }

    fun saveFocusTemplates(presets: List<FocusPreset>) = write(R.string.day_focus_save_error) {
        dayFocus.saveTemplates(presets)
        if (screen == Screen.FocusTemplates) goBack()
    }

    fun scheduleTaskFocus(taskId: Long, day: Long, minute: Int) = write(R.string.day_focus_save_error) {
        check(day >= LocalDate.now().toEpochDay())
        dayFocus.schedule(taskId, day, minute)
        if (screen == Screen.PlanTaskFocus(taskId)) goBack()
        showNotice(R.string.day_focus_planned)
    }

    fun setReminder(id: Long, minute: Int?) = write(R.string.habit_save_error) {
        require(minute == null || minute in 0..1439)
        check(dao.setReminder(id, minute) == 1)
        if (screen == Screen.HabitReminder(id)) goBack()
    }

    fun goBack() {
        if (stack.size > 1) stack = stack.dropLast(1)
    }

    fun refreshDate() {
        dayQuery.update { it.copy(date = LocalDate.now()) }
    }

    fun retry() {
        dayQuery.update { it.copy(date = LocalDate.now(), attempt = it.attempt + 1) }
    }

    fun saveHabit(id: Long?, name: String, description: String, weekdays: Int, goal: Int?) {
        val title = name.trim()
        if (title.isEmpty() || weekdays !in 1..ALL_WEEKDAYS ||
            (goal != null && goal !in 1..MAX_SESSION_MINUTES)
        ) return

        write(R.string.habit_save_error) {
            val editor = Screen.HabitEditor(id)
            val habit = Habit(id ?: 0L, title, description.trim(), weekdays, goal)
            if (id == null) {
                val created = dao.insert(habit)
                if (screen == editor) stack = stack.dropLast(1) + Screen.HabitDetails(created)
            } else {
                app.database.withTransaction {
                    val previous = requireNotNull(dao.record(id))
                    check(!previous.habit.archived)
                    val oldGoal = previous.habit.targetMinutes
                    if (oldGoal != null && goal == null) {
                        val byDay = previous.sessions.groupingBy { it.day }.fold(0L) { sum, session ->
                            sum + session.durationMillis
                        }
                        for ((day, duration) in byDay) {
                            if (duration >= oldGoal * 60_000L) dao.mark(HabitCompletion(id, day))
                        }
                    }
                    dao.update(previous.habit.copy(
                        name = habit.name,
                        description = habit.description,
                        weekdays = habit.weekdays,
                        targetMinutes = habit.targetMinutes,
                        quantityGoal = if (habit.targetMinutes == null) previous.habit.quantityGoal else null,
                    ))
                }
                if (screen == editor) goBack()
            }
        }
    }

    fun markToday(habitId: Long) = markToday(setOf(habitId), closeBulk = false)

    fun markToday(ids: Set<Long>, closeBulk: Boolean) {
        if (ids.isEmpty()) return
        val day = LocalDate.now()
        refreshDate()
        write(R.string.habit_mark_error) {
            dao.markSeveral(ids, day.toEpochDay())
            if (closeBulk && screen == Screen.BulkMark) goBack()
        }
    }

    fun setMark(habitId: Long, date: LocalDate, complete: Boolean, previousDay: Long? = null) {
        if (date.isAfter(LocalDate.now())) return
        val day = date.toEpochDay()
        write(R.string.habit_mark_error) {
            app.database.withTransaction {
                check(dao.find(habitId)?.archived == false)
                check(!complete || !dao.isPaused(habitId, day))
                if (!complete) {
                    dao.removeMark(HabitCompletion(habitId, day))
                } else if (previousDay != null) {
                    if (!dao.moveMark(habitId, previousDay, day)) showNotice(R.string.habit_mark_exists)
                } else if (dao.mark(HabitCompletion(habitId, day)) == -1L) {
                    showNotice(R.string.habit_mark_exists)
                }
            }
        }
    }

    fun saveManualTime(editor: Screen.EditTime, date: LocalDate, durationMillis: Long, sessionId: String?) {
        write(R.string.time_save_error) {
            editor.pastDay?.let { check(date.toEpochDay() == it && writableHabitDay(it, past = true)) }
            app.timers.saveManual(editor.habitId, date, durationMillis, sessionId)
            if (screen == editor) goBack()
        }
    }

    fun removeSession(habitId: Long, sessionId: String) {
        write(R.string.time_save_error) {
            app.timers.deleteSession(habitId, sessionId)
            if (screen == Screen.EditTime(habitId, sessionId)) goBack()
        }
    }

    fun showNotice(@StringRes message: Int) {
        notice = message
    }

    fun clearNotice() {
        notice = null
    }

    private fun write(@StringRes error: Int, task: suspend () -> Unit) {
        if (writing) return
        writing = true
        viewModelScope.launch {
            try {
                task()
                app.refreshReminders()
            } catch (exception: CancellationException) {
                throw exception
            } catch (_: Exception) {
                showNotice(error)
            } finally {
                writing = false
            }
        }
    }
}

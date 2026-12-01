package com.yaroslav.habittracker.work

import android.app.Application
import android.net.Uri
import com.yaroslav.habittracker.R
import kotlinx.coroutines.withContext
import java.io.IOException
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.time.LocalDate
import java.time.ZonedDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import com.yaroslav.habittracker.HabitTrackerApplication
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal sealed interface WorkLoad<out T> {
    data object Loading : WorkLoad<Nothing>
    data object Failed : WorkLoad<Nothing>
    data class Ready<T>(val value: T) : WorkLoad<T>
}

internal class WorkViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as HabitTrackerApplication
    private val database = app.database
    private val resolver = application.contentResolver
    private var csv: List<WorkShift>? = null
    var csvWriting by mutableStateOf(false)
        private set
    var csvNotice by mutableStateOf<Int?>(null)
        private set
    private val dao = database.work()
    private val repository = WorkRepository(database)
    private val attempt = MutableStateFlow(0)

    @OptIn(ExperimentalCoroutinesApi::class)
    val templates = attempt.flatMapLatest { dao.observeTemplates().asLoad() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WorkLoad.Loading)

    @OptIn(ExperimentalCoroutinesApi::class)
    val shiftReminders = attempt.flatMapLatest { dao.observeReminders().asLoad() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WorkLoad.Loading)

    @OptIn(ExperimentalCoroutinesApi::class)
    val schedule = attempt.flatMapLatest { repository.observe().asLoad() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WorkLoad.Loading)

    fun observe(period: WorkPeriod, includeOvernight: Boolean = false) = schedule.map { state ->
        state.mapReady { data ->
            val first = period.from.toEpochDay() - if (includeOvernight) 1L else 0L
            data.shifts(first, period.through.toEpochDay())
        }
    }.flowOn(Dispatchers.Default)

    val upcoming = combine(schedule, localClock()) { state, now ->
        state.mapReady { it.upcoming(now) }
    }.flowOn(Dispatchers.Default)

    var todayTarget by mutableStateOf<LocalDate?>(null)

    var reportChoice by mutableStateOf(ReportChoice())

    var writing by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set

    fun prepareCsv(shifts: List<WorkShift>) {
        csvNotice = null
        csv = shifts
    }

    fun csvDestination(destination: Uri?) {
        val shifts = csv
        csv = null
        if (destination == null) return
        if (shifts.isNullOrEmpty() || csvWriting) {
            csvNotice = R.string.work_csv_failed
            return
        }
        csvWriting = true
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val output = resolver.openOutputStream(destination, "wt") ?: throw IOException()
                    output.bufferedWriter(Charsets.UTF_8).use { shifts.writeCsv(it) }
                }
                csvNotice = R.string.work_csv_saved
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                csvNotice = R.string.work_csv_failed
            } finally {
                csvWriting = false
            }
        }
    }

    fun csvPickerFailed() {
        csv = null
        csvNotice = R.string.work_csv_failed
    }

    fun retry() { attempt.update { it + 1 } }

    fun beginEdit() { failed = false }

    fun save(shift: WorkShift, finished: () -> Unit) = write(finished) {
        repository.save(shift)
    }

    fun save(template: ShiftTemplate, finished: () -> Unit) = write(finished) {
        require(template.isValid())
        if (template.id == 0L) dao.insertTemplate(template) else check(dao.updateTemplate(template) == 1)
    }

    fun save(cycle: WorkCycle, expected: List<WorkCycle>, finished: () -> Unit) = write(finished) {
        repository.save(cycle, expected)
    }

    fun setReminder(shift: WorkShift, minutes: Int?, finished: () -> Unit) = write(finished) {
        repository.setReminder(shift, minutes)
    }

    fun delete(shift: WorkShift, finished: () -> Unit) = write(finished) { repository.delete(shift) }
    fun delete(template: ShiftTemplate, finished: () -> Unit) = write(finished) { dao.deleteTemplate(template) }

    private fun write(finished: () -> Unit, block: suspend () -> Unit) {
        if (writing) return
        failed = false
        writing = true
        viewModelScope.launch {
            try {
                block()
                app.refreshReminders()
                finished()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                failed = true
            } finally {
                writing = false
            }
        }
    }
}

private fun <T> Flow<T>.asLoad() = map<T, WorkLoad<T>> { WorkLoad.Ready(it) }
    .onStart { emit(WorkLoad.Loading) }
    .catch { emit(WorkLoad.Failed) }

private inline fun <T, R> WorkLoad<T>.mapReady(transform: (T) -> R): WorkLoad<R> = when (this) {
    WorkLoad.Loading -> WorkLoad.Loading
    WorkLoad.Failed -> WorkLoad.Failed
    is WorkLoad.Ready -> WorkLoad.Ready(transform(value))
}

private fun localClock() = flow {
    while (true) {
        val now = ZonedDateTime.now()
        emit(now)
        delay(60_000L - now.second * 1_000L - now.nano / 1_000_000L)
    }
}

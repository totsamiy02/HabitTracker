package com.yaroslav.habittracker.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.RemoteViews
import androidx.room.withTransaction
import com.yaroslav.habittracker.HabitTrackerApplication
import com.yaroslav.habittracker.MainActivity
import com.yaroslav.habittracker.R
import com.yaroslav.habittracker.calendar.planClockLabel
import com.yaroslav.habittracker.habits.Habit
import com.yaroslav.habittracker.work.UpcomingWork
import com.yaroslav.habittracker.work.workDays
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal const val WIDGET_OPEN_SHIFT = "com.yaroslav.habittracker.widget.OPEN_SHIFT"
internal const val WIDGET_QUICK_TASK = "com.yaroslav.habittracker.widget.QUICK_TASK"
private const val OPEN_HABITS = "com.yaroslav.habittracker.widget.OPEN_HABITS"
private const val MARK_HABIT = "com.yaroslav.habittracker.widget.MARK"
private const val EXTRA_DAY = "widget_day"
private const val EXTRA_HABIT = "widget_habit"
private val widgetUpdateLock = Mutex()
private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
private val widgetDayFormat = DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("ru"))

internal fun Intent.widgetDay(): LocalDate? =
    getLongExtra(EXTRA_DAY, Long.MIN_VALUE).takeIf { it in workDays }?.let(LocalDate::ofEpochDay)

internal fun Intent.opensWidgetHabits(): Boolean = action == OPEN_HABITS

class HabitWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        background { refreshHabitWidget(context.applicationContext as HabitTrackerApplication) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != MARK_HABIT) {
            super.onReceive(context, intent)
            return
        }
        val date = intent.widgetDay() ?: return
        if (date != LocalDate.now()) {
            background { refreshHabitWidget(context.applicationContext as HabitTrackerApplication) }
            return
        }
        val id = intent.getLongExtra(EXTRA_HABIT, 0).takeIf { it > 0 } ?: return
        background {
            val app = context.applicationContext as HabitTrackerApplication
            app.database.withTransaction {
                val dao = app.database.habits()
                val habit = dao.find(id)
                if (habit?.isScheduled(date.dayOfWeek) == true && dao.dayLog(id, date.toEpochDay())?.completed != true) {
                    dao.markSeveral(setOf(id), date.toEpochDay())
                }
            }
            refreshHabitWidget(app)
            app.refreshReminders()
        }
    }

    private fun background(work: suspend () -> Unit) {
        val pending = goAsync()
        widgetScope.launch {
            try {
                work()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                android.util.Log.w("HabitTracker", "Could not update widget", error)
            } finally {
                pending.finish()
            }
        }
    }
}

private data class WidgetData(val shift: UpcomingWork?, val habit: Habit?, val checked: Boolean)

internal suspend fun refreshHabitWidget(app: HabitTrackerApplication) = widgetUpdateLock.withLock {
    val manager = AppWidgetManager.getInstance(app)
    val ids = manager.getAppWidgetIds(ComponentName(app, HabitWidget::class.java))
    if (ids.isEmpty()) return@withLock
    val now = ZonedDateTime.now()
    val today = now.toLocalDate()
    val day = today.toEpochDay()
    val data = app.database.withTransaction {
        val dao = app.database.habits()
        val habit = dao.widgetHabits().firstOrNull {
            it.isScheduled(today.dayOfWeek) && !dao.isPaused(it.id, day)
        }
        val checked = habit != null && (dao.hasMark(habit.id, day) || dao.dayLog(habit.id, day)?.completed == true)
        WidgetData(app.database.work().schedule().upcoming(now), habit, checked)
    }
    val views = RemoteViews(app.packageName, R.layout.habit_widget)
    val shift = data.shift
    if (shift == null) {
        views.setTextViewText(R.id.widget_shift_title, app.getString(R.string.widget_no_shift))
        views.setViewVisibility(R.id.widget_shift_details, android.view.View.GONE)
    } else {
        views.setTextViewText(R.id.widget_shift_title,
            app.getString(if (shift.ongoing) R.string.widget_current_shift else R.string.widget_next_shift))
        views.setViewVisibility(R.id.widget_shift_details, android.view.View.VISIBLE)
        val work = shift.shift
        val date = LocalDate.ofEpochDay(work.day)
        val hours = work.hours
        val start = planClockLabel(hours.startMinute)
        val end = planClockLabel(hours.endMinute)
        views.setTextViewText(R.id.widget_shift_details, if (hours.crossesMidnight) {
            app.getString(R.string.review_shift_night_time, date.format(widgetDayFormat), start,
                date.plusDays(1).format(widgetDayFormat), end)
        } else app.getString(R.string.review_shift_time, date.format(widgetDayFormat), start, end))
    }
    val picked = data.habit
    val launchHabits = openApp(app, OPEN_HABITS)
    val label = when {
        picked == null -> app.getString(R.string.widget_habits)
        data.checked -> app.getString(R.string.widget_habit_done, picked.name)
        else -> app.getString(R.string.widget_mark_habit, picked.name)
    }
    views.setTextViewText(R.id.widget_habit, label)
    views.setOnClickPendingIntent(R.id.widget_habit,
        if (picked == null || data.checked) launchHabits else markIntent(app, picked.id, day))
    views.setOnClickPendingIntent(R.id.widget_shift, openApp(app, WIDGET_OPEN_SHIFT, shift?.openDay ?: today))
    views.setOnClickPendingIntent(R.id.widget_task, openApp(app, WIDGET_QUICK_TASK))
    manager.updateAppWidget(ids, views)
}

private fun openApp(context: Context, action: String, date: LocalDate? = null): PendingIntent {
    val intent = Intent(context, MainActivity::class.java).setAction(action)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    if (date != null) {
        intent.setData(Uri.fromParts("habittracker-widget", date.toString(), null))
        intent.putExtra(EXTRA_DAY, date.toEpochDay())
    }
    return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
}

private fun markIntent(context: Context, id: Long, day: Long): PendingIntent {
    val intent = Intent(context, HabitWidget::class.java).setAction(MARK_HABIT)
        .setData(Uri.fromParts("habittracker-widget", id.toString() + "/" + day, null))
        .putExtra(EXTRA_HABIT, id).putExtra(EXTRA_DAY, day)
    return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
}

package com.yaroslav.habittracker.planning

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import androidx.room.withTransaction
import com.yaroslav.habittracker.MainActivity
import com.yaroslav.habittracker.R
import com.yaroslav.habittracker.calendar.calendarDateLabel
import com.yaroslav.habittracker.calendar.planClockLabel
import com.yaroslav.habittracker.habits.Habit
import com.yaroslav.habittracker.habits.HabitCompletion
import com.yaroslav.habittracker.habits.HabitDatabase
import com.yaroslav.habittracker.tasks.ChecklistTask
import com.yaroslav.habittracker.tasks.TaskRepository
import com.yaroslav.habittracker.tasks.taskDays
import com.yaroslav.habittracker.work.ShiftReminder
import com.yaroslav.habittracker.work.WorkShift
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

internal const val ENTRY_REMINDER_CHANNEL = "entry_reminders"
internal const val OPEN_ENTRY_REMINDER = "com.yaroslav.habittracker.OPEN_ENTRY_REMINDER"
internal const val MARK_ENTRY_REMINDER = "com.yaroslav.habittracker.MARK_ENTRY_REMINDER"
internal const val SNOOZE_ENTRY_REMINDER = "com.yaroslav.habittracker.SNOOZE_ENTRY_REMINDER"
private const val NOTICE_ID = 24
internal val SNOOZE_MINUTES = listOf(10, 30, 60)

internal enum class EntryKind(val segment: String, val label: Int) {
    Habit("habit", R.string.reminders_habit_notice),
    Task("task", R.string.reminders_task_notice),
    Shift("shift", R.string.reminders_shift_notice),
}

internal data class ReminderRef(val kind: EntryKind, val itemId: Long, val day: Long, val originalAt: Long) {
    val date: LocalDate get() = LocalDate.ofEpochDay(day)

    fun uri(): Uri = Uri.Builder().scheme("habittracker").authority("reminder")
        .appendPath(kind.segment).appendPath(itemId.toString())
        .appendPath(day.toString()).appendPath(originalAt.toString()).build()

    fun snoozeAllowed(minutes: Int, now: ZonedDateTime): Boolean =
        minutes in SNOOZE_MINUTES &&
            (kind != EntryKind.Habit || now.plusMinutes(minutes.toLong()).toLocalDate() == date)

    companion object {
        fun parse(uri: Uri?): ReminderRef? {
            if (uri?.scheme != "habittracker" || uri.authority != "reminder") return null
            val parts = uri.pathSegments
            if (parts.size != 4) return null
            val kind = EntryKind.entries.firstOrNull { it.segment == parts[0] } ?: return null
            val id = parts[1].toLongOrNull() ?: return null
            val day = parts[2].toLongOrNull()?.takeIf { it in taskDays } ?: return null
            val at = parts[3].toLongOrNull() ?: return null
            if (id == 0L || (id < 0 && kind != EntryKind.Shift)) return null
            if (at !in (taskDays.first - 2) * 86_400_000L..(taskDays.last + 2) * 86_400_000L) return null
            return ReminderRef(kind, id, day, at)
        }
    }
}

internal fun Intent.entryReminder(): ReminderRef? =
    if (action == OPEN_ENTRY_REMINDER) ReminderRef.parse(data) else null

internal data class EntryAlert(
    val ref: ReminderRef,
    val title: String,
    val actionable: Boolean,
    val atMillis: Long = ref.originalAt,
    val subtitle: String? = null,
)

internal class EntryReminders(private val context: Context, private val database: HabitDatabase) {
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val habits = database.habits()
    private val tasks = database.tasks()
    private val snoozes = database.snoozes()

    suspend fun upcoming(after: ZonedDateTime, now: ZonedDateTime): List<EntryAlert> = database.withTransaction {
        val deferred = snoozes.all().associateBy { Triple(it.kind, it.itemId, it.day) }
        fun applySnooze(alert: EntryAlert): EntryAlert {
            val ref = alert.ref
            val saved = deferred[Triple(ref.kind.segment, ref.itemId, ref.day)]
            return if (saved?.originalAt == ref.originalAt) alert.copy(atMillis = saved.atMillis) else alert
        }

        val cutoff = after.toInstant().toEpochMilli()
        val date = maxOf(after.toLocalDate(), now.toLocalDate())
        val alerts = mutableListOf<EntryAlert>()
        for (habit in habits.reminderHabits()) {
            val pauses = habits.pauses(habit.id)
            var day = date.toEpochDay()
            while (day in taskDays) {
                val pause = pauses.firstOrNull { it.covers(day) }
                if (pause != null) {
                    day = pause.endDay + 1
                    continue
                }
                val entry = habit.alert(LocalDate.ofEpochDay(day), now.zone)?.let(::applySnooze)
                if (entry != null && entry.atMillis > cutoff && !completed(habit, day)) {
                    alerts += entry
                    break
                }
                day++
            }
        }
        alerts += tasks.reminderTasks().mapNotNull { it.alert(now.zone)?.let(::applySnooze) }
        val choices = habits.allShiftReminders()
        if (choices.isNotEmpty()) {
            val schedule = database.work().schedule()
            alerts += choices.mapNotNull { setting ->
                schedule.forReminder(setting)?.alert(setting, now)
            }
        }
        alerts.filter { it.atMillis > cutoff }
    }

    private fun Habit.alert(date: LocalDate, zone: ZoneId): EntryAlert? {
        val minute = reminderMinute ?: return null
        if (archived || date.toEpochDay() !in taskDays || !isScheduled(date.dayOfWeek)) return null
        val at = date.millisAt(minute, zone)
        return EntryAlert(ReminderRef(EntryKind.Habit, id, date.toEpochDay(), at), name, canMarkSimply)
    }

    private fun ChecklistTask.alert(zone: ZoneId): EntryAlert? {
        val setting = reminder ?: return null
        if (done || !setting.isValid()) return null
        val at = LocalDate.ofEpochDay(setting.day).millisAt(setting.minute, zone)
        val due = deadlineDay?.let {
            context.getString(R.string.task_deadline, calendarDateLabel(LocalDate.ofEpochDay(it)))
        }
        return EntryAlert(ReminderRef(EntryKind.Task, id, setting.day, at), title, true, subtitle = due)
    }

    private fun WorkShift.alert(setting: ShiftReminder, now: ZonedDateTime): EntryAlert? {
        if (actual != null || cancelled) return null
        val start = LocalDate.ofEpochDay(day).millisAt(planned.startMinute, now.zone)
        if (start <= now.toInstant().toEpochMilli()) return null
        val at = start - setting.minutesBefore * 60_000L
        return EntryAlert(
            ReminderRef(EntryKind.Shift, id, day, at), title, false,
            subtitle = context.getString(R.string.reminders_shift_start, planClockLabel(planned.startMinute)),
        )
    }

    private suspend fun completed(habit: Habit, day: Long): Boolean {
        val log = habits.dayLog(habit.id, day)
        return log?.missed == true || log?.completed == true ||
            (habit.quantityGoal?.upperLimit == true && log?.limitConfirmed == true) ||
            habits.hasMark(habit.id, day) || habit.targetMinutes?.let {
                habits.trackedMillis(habit.id, day) >= it * 60_000L
            } == true
    }

    private suspend fun existing(ref: ReminderRef, now: ZonedDateTime): EntryAlert? {
        val candidate = when (ref.kind) {
            EntryKind.Habit -> habits.find(ref.itemId)?.let { habit ->
                habit.alert(ref.date, now.zone)?.takeIf {
                    ref.date == now.toLocalDate() && !habits.isPaused(habit.id, ref.day) && !completed(habit, ref.day)
                }
            }
            EntryKind.Task -> tasks.find(ref.itemId)?.alert(now.zone)
            EntryKind.Shift -> {
                val settings = habits.allShiftReminders()
                if (settings.isEmpty()) return null
                val schedule = database.work().schedule()
                settings.firstNotNullOfOrNull { setting ->
                    schedule.forReminder(setting)?.alert(setting, now)?.takeIf { it.ref == ref }
                }
            }
        }
        return candidate?.takeIf { it.ref == ref }
    }

    private suspend fun effectiveTime(alert: EntryAlert): Long {
        val ref = alert.ref
        val snoozed = snoozes.find(ref.kind.segment, ref.itemId, ref.day)
        return if (snoozed?.originalAt == ref.originalAt) snoozed.atMillis else alert.atMillis
    }

    suspend fun mark(ref: ReminderRef, now: ZonedDateTime): Boolean {
        val changed = database.withTransaction {
            val alert = existing(ref, now) ?: return@withTransaction false
            if (!alert.actionable || effectiveTime(alert) > now.toInstant().toEpochMilli()) return@withTransaction false
            when (ref.kind) {
                EntryKind.Habit -> habits.mark(HabitCompletion(ref.itemId, ref.day)) != -1L
                EntryKind.Task -> TaskRepository(database).setDone(ref.itemId, false, now.toLocalDate())
                EntryKind.Shift -> false
            }
        }
        if (changed) discard(ref)
        return changed
    }

    suspend fun snooze(ref: ReminderRef, minutes: Int, now: ZonedDateTime): Boolean {
        if (ref.kind == EntryKind.Shift || !ref.snoozeAllowed(minutes, now)) return false
        val changed = database.withTransaction {
            val alert = existing(ref, now) ?: return@withTransaction false
            val current = now.toInstant().toEpochMilli()
            if (effectiveTime(alert) > current) return@withTransaction false
            snoozes.put(ReminderSnooze(
                ref.kind.segment, ref.itemId, ref.day, ref.originalAt, current + minutes * 60_000L,
            ))
            if (ref.kind == EntryKind.Task) tasks.touch(ref.itemId)
            true
        }
        if (changed) cancel(ref)
        return changed
    }

    suspend fun clean(now: ZonedDateTime) {
        for (notice in notifications.activeNotifications) {
            if (notice.id != NOTICE_ID) continue
            val ref = ReminderRef.parse(notice.tag?.let(Uri::parse)) ?: continue
            if (existing(ref, now) == null) discard(ref)
        }
        snoozes.removeBefore(now.minusDays(1).toInstant().toEpochMilli())
    }

    fun clearNotices() {
        for (notice in notifications.activeNotifications) {
            if (notice.id == NOTICE_ID) notifications.cancel(notice.tag, NOTICE_ID)
        }
    }

    private suspend fun discard(ref: ReminderRef) {
        snoozes.remove(ref.kind.segment, ref.itemId, ref.day, ref.originalAt)
        cancel(ref)
    }

    private fun cancel(ref: ReminderRef) = notifications.cancel(ref.uri().toString(), NOTICE_ID)

    fun notify(alert: EntryAlert) {
        notifications.createNotificationChannel(NotificationChannel(
            ENTRY_REMINDER_CHANNEL, context.getString(R.string.reminders_channel), NotificationManager.IMPORTANCE_DEFAULT,
        ).apply { lockscreenVisibility = Notification.VISIBILITY_PRIVATE })
        val ref = alert.ref
        val smallIcon = if (ref.kind == EntryKind.Shift) R.drawable.ic_calendar else R.drawable.ic_timer_status
        val open = pending(ref, MainActivity::class.java, OPEN_ENTRY_REMINDER)
        val generic = Notification.Builder(context, ENTRY_REMINDER_CHANNEL)
            .setSmallIcon(smallIcon)
            .setContentTitle(context.getString(ref.kind.label))
            .setContentIntent(open).build()
        val builder = Notification.Builder(context, ENTRY_REMINDER_CHANNEL)
            .setSmallIcon(smallIcon).setContentTitle(alert.title)
            .setContentText(alert.subtitle ?: context.getString(ref.kind.label))
            .setContentIntent(open).setAutoCancel(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(generic)
        if (alert.actionable) {
            builder.addAction(action(R.string.reminders_mark, pending(ref, PlanReminderReceiver::class.java, MARK_ENTRY_REMINDER), true))
        } else {
            builder.addAction(action(
                if (ref.kind == EntryKind.Shift) R.string.plan_reminder_open else R.string.reminders_open_habit,
                open, false,
            ))
        }
        if (ref.kind != EntryKind.Shift) {
            builder.addAction(action(
                R.string.reminders_snooze, pending(ref, ReminderSnoozeActivity::class.java, SNOOZE_ENTRY_REMINDER), true,
            ))
        }
        try {
            notifications.notify(ref.uri().toString(), NOTICE_ID, builder.build())
        } catch (_: SecurityException) {
            // Notification permission can change between scheduling and delivery.
        }
    }

    private fun action(label: Int, pending: PendingIntent, authenticated: Boolean): Notification.Action {
        return Notification.Action.Builder(
            Icon.createWithResource(context, R.drawable.ic_timer_status), context.getString(label), pending,
        ).apply {
            if (Build.VERSION.SDK_INT >= 31) setAuthenticationRequired(authenticated)
        }.build()
    }

    private fun pending(ref: ReminderRef, component: Class<*>, action: String): PendingIntent {
        val request = Intent(context, component).setAction(action).setData(ref.uri())
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        return if (action == MARK_ENTRY_REMINDER) PendingIntent.getBroadcast(context, 0, request, flags) else
            PendingIntent.getActivity(
                context, 0, request.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP), flags,
            )
    }
}

private fun LocalDate.millisAt(minute: Int, zone: ZoneId): Long =
    atTime(minute / 60, minute % 60).atZone(zone).toInstant().toEpochMilli()

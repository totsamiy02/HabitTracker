package com.yaroslav.habittracker

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.yaroslav.habittracker.calendar.CalendarScreen
import com.yaroslav.habittracker.calendar.CalendarViewModel
import com.yaroslav.habittracker.calendar.DayPlan
import com.yaroslav.habittracker.habits.AllHabitsScreen
import com.yaroslav.habittracker.habits.BulkMarkScreen
import com.yaroslav.habittracker.habits.HabitActions
import com.yaroslav.habittracker.habits.HabitDetailsScreen
import com.yaroslav.habittracker.habits.HabitEditorScreen
import com.yaroslav.habittracker.habits.MosaicPickerScreen
import com.yaroslav.habittracker.habits.MosaicArrangeScreen
import com.yaroslav.habittracker.habits.HabitFlexibleSettings
import com.yaroslav.habittracker.habits.HabitPauseScreen
import com.yaroslav.habittracker.habits.HabitProgress
import com.yaroslav.habittracker.habits.HabitsState
import com.yaroslav.habittracker.habits.HabitsViewModel
import com.yaroslav.habittracker.habits.HistoryScreen
import com.yaroslav.habittracker.habits.ManualTimeScreen
import com.yaroslav.habittracker.habits.PastHabitDayScreen
import com.yaroslav.habittracker.habits.Screen
import com.yaroslav.habittracker.habits.Tab
import com.yaroslav.habittracker.planning.EntryKind
import com.yaroslav.habittracker.planning.HabitReminderScreen
import com.yaroslav.habittracker.planning.ReminderStatusScreen
import com.yaroslav.habittracker.planning.OPEN_PLAN_CALENDAR
import com.yaroslav.habittracker.planning.OPEN_ENTRY_REMINDER
import com.yaroslav.habittracker.planning.entryReminder
import com.yaroslav.habittracker.planning.WeekScreen
import com.yaroslav.habittracker.planning.WeekOverviewScreen
import com.yaroslav.habittracker.planning.ReviewTasksScreen
import com.yaroslav.habittracker.planning.ReviewGoalScreen
import com.yaroslav.habittracker.planning.WithWeekReview
import com.yaroslav.habittracker.journal.JournalScreen
import com.yaroslav.habittracker.journal.JournalDayScreen
import com.yaroslav.habittracker.journal.JournalLoad
import com.yaroslav.habittracker.settings.AutomaticBackupScreen
import com.yaroslav.habittracker.widget.WIDGET_OPEN_SHIFT
import com.yaroslav.habittracker.widget.WIDGET_QUICK_TASK
import com.yaroslav.habittracker.widget.widgetDay
import com.yaroslav.habittracker.widget.opensWidgetHabits
import com.yaroslav.habittracker.planning.WeekViewModel
import com.yaroslav.habittracker.planning.reminderDate
import com.yaroslav.habittracker.settings.ExportScreen
import com.yaroslav.habittracker.settings.RestoreScreen
import com.yaroslav.habittracker.settings.RestoreViewModel
import com.yaroslav.habittracker.settings.SettingsScreen
import com.yaroslav.habittracker.settings.SettingsViewModel
import com.yaroslav.habittracker.settings.UpdateScreen
import com.yaroslav.habittracker.tasks.TaskDetailsScreen
import com.yaroslav.habittracker.tasks.TaskEditorScreen
import com.yaroslav.habittracker.tasks.TaskLoaded
import com.yaroslav.habittracker.tasks.TaskProjectScreen
import com.yaroslav.habittracker.tasks.TaskProjectsScreen
import com.yaroslav.habittracker.tasks.TaskScreen
import com.yaroslav.habittracker.tasks.TaskViewModel
import com.yaroslav.habittracker.timer.ActiveTimerBar
import com.yaroslav.habittracker.timer.OPEN_TIMER
import com.yaroslav.habittracker.timer.OPEN_TIMER_FINISH
import com.yaroslav.habittracker.timer.FocusEntryScreen
import com.yaroslav.habittracker.timer.FocusHistoryScreen
import com.yaroslav.habittracker.timer.TimerScreen
import com.yaroslav.habittracker.timer.TimerViewModel
import com.yaroslav.habittracker.timer.rememberTimerStarter
import com.yaroslav.habittracker.today.TodayScreen
import com.yaroslav.habittracker.today.FocusPinsScreen
import com.yaroslav.habittracker.today.FocusTemplatesScreen
import com.yaroslav.habittracker.today.PlanTaskFocusScreen
import com.yaroslav.habittracker.today.dayFocusState
import com.yaroslav.habittracker.today.taskFocusRequest
import com.yaroslav.habittracker.ui.AppIcon
import com.yaroslav.habittracker.ui.ErrorScreen
import com.yaroslav.habittracker.ui.LoadingScreen
import com.yaroslav.habittracker.ui.theme.HabitTrackerTheme
import com.yaroslav.habittracker.work.WorkViewModel
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val habits by viewModels<HabitsViewModel>()
    private val settings by viewModels<SettingsViewModel>()
    private val calendar by viewModels<CalendarViewModel>()
    private val work by viewModels<WorkViewModel>()
    private val timer by viewModels<TimerViewModel>()
    private val tasks by viewModels<TaskViewModel>()
    private val week by viewModels<WeekViewModel>()
    private val restore by viewModels<RestoreViewModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    habits.refreshDate()
                    val now = ZonedDateTime.now()
                    val midnight = now.toLocalDate().plusDays(1).atStartOfDay(now.zone)
                    delay(Duration.between(now, midnight).toMillis().coerceIn(1L, 60_000L))
                }
            }
        }
        routeNotification(intent)
        setContent {
            HabitTrackerTheme {
                HabitTrackerApp(habits, calendar, settings, timer, tasks, week, restore, work)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        habits.refreshDate()
        timer.reconcile()
        (application as HabitTrackerApplication).refreshReminders()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        routeNotification(intent)
    }

    private fun routeNotification(intent: Intent?) {
        val action = intent?.action ?: return
        if (action == WIDGET_OPEN_SHIFT) {
            val date = intent.widgetDay() ?: return
            work.todayTarget = date
            calendar.select(date)
            habits.selectTab(Tab.Calendar)
            intent.action = null
            return
        }
        if (action == WIDGET_QUICK_TASK || intent.opensWidgetHabits()) {
            if (action == WIDGET_QUICK_TASK) habits.openQuickTask()
            else {
                habits.selectTab(Tab.Today)
                habits.openHabitList()
            }
            intent.action = null
            return
        }
        if (action == OPEN_ENTRY_REMINDER) {
            val ref = intent.entryReminder() ?: return
            when (ref.kind) {
                EntryKind.Habit -> {
                    habits.selectTab(Tab.Today)
                    habits.open(Screen.HabitDetails(ref.itemId))
                }
                EntryKind.Task -> {
                    tasks.showInbox = false
                    habits.selectTab(Tab.Tasks)
                    habits.open(Screen.TaskDetails(ref.itemId))
                }
                EntryKind.Shift -> {
                    work.todayTarget = ref.date
                    calendar.select(ref.date)
                    habits.selectTab(Tab.Calendar)
                }
            }
            intent.action = null
            return
        }
        if (action == OPEN_PLAN_CALENDAR) {
            val date = intent.reminderDate() ?: return
            calendar.select(date)
            habits.selectTab(Tab.Calendar)
            intent.action = null
            return
        }
        if (action != OPEN_TIMER && action != OPEN_TIMER_FINISH) return
        // External intents only select a screen and cannot control a timer.
        habits.open(Screen.Timer())
        timer.requestFromNotification(action == OPEN_TIMER_FINISH)
        intent.action = null
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HabitTrackerApp(
    habits: HabitsViewModel,
    calendar: CalendarViewModel,
    settings: SettingsViewModel,
    timer: TimerViewModel,
    tasks: TaskViewModel,
    week: WeekViewModel,
    restore: RestoreViewModel,
    work: WorkViewModel,
) {
    val dailyState by habits.habits.collectAsStateWithLifecycle()
    val active by timer.active.collectAsStateWithLifecycle()
    val startTimer = rememberTimerStarter(timer)
    val sessionCount by settings.sessionCount.collectAsStateWithLifecycle()
    val planCount by settings.planCount.collectAsStateWithLifecycle()
    val shiftCount by settings.shiftCount.collectAsStateWithLifecycle()
    val templateCount by settings.templateCount.collectAsStateWithLifecycle()
    val allHabits = (dailyState as? HabitsState.Loaded)?.habits.orEmpty()
    val journalState = rememberSaveableStateHolder()
    val screen = habits.screen
    val today = (dailyState as? HabitsState.Loaded)?.date ?: LocalDate.now()
    val snackbar = remember { SnackbarHostState() }
    val notice = habits.notice?.let { stringResource(it) }
    LaunchedEffect(notice) {
        if (notice != null) {
            snackbar.showSnackbar(notice)
            habits.clearNotice()
        }
    }

    fun openTimer(habitId: Long? = null, plan: DayPlan? = null) {
        timer.clearFeedback()
        habits.open(Screen.Timer(habitId, plan))
    }

    val timerBar: (@Composable () -> Unit)? = active?.let { running ->
        { ActiveTimerBar(timer, running, allHabits, open = { openTimer() }) }
    }

    BackHandler(enabled = screen != Screen.Home || habits.tab != Tab.Today) {
        if (screen == Screen.Home) habits.selectTab(Tab.Today) else habits.goBack()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            val title = when (screen) {
                Screen.Home -> null
                is Screen.HabitEditor -> if (screen.id == null) R.string.new_habit else R.string.edit_habit
                is Screen.HabitDetails -> R.string.habit
                is Screen.MosaicPicker -> R.string.mosaic_picker
                is Screen.MosaicArrange -> R.string.mosaic_arrange
                is Screen.HabitFlex -> R.string.habit_flex_title
                is Screen.HabitPauseEditor -> R.string.habit_pause_title
                is Screen.HabitReminder -> R.string.reminders_title
                is Screen.TaskDetails -> R.string.task_detail_title
                is Screen.TaskEditor -> if (screen.id == null) R.string.task_new else R.string.task_edit
                is Screen.TaskProject -> R.string.task_project
                Screen.TaskProjects -> R.string.task_projects
                is Screen.History -> R.string.habit_history
                is Screen.PastHabitDay -> R.string.habit_mark_past
                is Screen.EditTime -> if (screen.sessionId == null) R.string.add_time else R.string.edit_time
                Screen.AllHabits -> R.string.all_habits
                Screen.BulkMark -> R.string.bulk_mark
                is Screen.Timer -> if (active == null && timer.saved == null) R.string.timer_new else R.string.timer
                Screen.Updates -> R.string.app_update
                Screen.ReminderStatus -> R.string.reminders_status_title
                Screen.Export -> R.string.export_data
                Screen.Restore -> R.string.restore_title
                Screen.Week -> R.string.stats_title
                is Screen.WeekOverview -> R.string.review_title
                is Screen.ReviewTasks -> if (screen.completed) R.string.review_completed_title else R.string.review_open_title
                is Screen.ReviewGoal -> R.string.review_goal_title
                Screen.Journal -> R.string.journal_title
                is Screen.JournalDay -> R.string.journal_day_title
                Screen.AutomaticBackup -> R.string.auto_backup_title
                Screen.FocusHistory -> R.string.focus_history
                Screen.FocusPins -> R.string.day_focus_pin
                Screen.FocusTemplates -> R.string.day_focus_templates
                is Screen.PlanTaskFocus -> R.string.day_focus_plan
                is Screen.FocusEntry -> R.string.focus_entry
            }
            if (title != null) {
                Column {
                    TopAppBar(
                        title = { Text(stringResource(title)) },
                        navigationIcon = {
                            IconButton(onClick = habits::goBack) {
                                AppIcon(R.drawable.ic_back, description = stringResource(R.string.back))
                            }
                        },
                        actions = {
                            if (screen is Screen.HabitDetails &&
                                allHabits.any { it.habit.id == screen.id && !it.habit.archived }
                            ) {
                                HabitActions(
                                    writing = habits.writing,
                                    edit = { habits.open(Screen.HabitEditor(screen.id)) },
                                    archive = { habits.setArchived(screen.id, true) },
                                )
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.background,
                        ),
                    )
                    if (screen !is Screen.Timer && active != null) {
                        ActiveTimerBar(timer, requireNotNull(active), allHabits, { openTimer() },
                            Modifier.padding(horizontal = 20.dp))
                    }
                }
            }
        },
        bottomBar = {
            if (screen == Screen.Home) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    NavigationBarItem(
                        selected = habits.tab == Tab.Today,
                        onClick = { habits.selectTab(Tab.Today) },
                        icon = { AppIcon(R.drawable.ic_today) },
                        label = { Text(stringResource(R.string.today)) },
                    )
                    NavigationBarItem(
                        selected = habits.tab == Tab.Calendar,
                        onClick = { habits.selectTab(Tab.Calendar) },
                        icon = { AppIcon(R.drawable.ic_calendar) },
                        label = { Text(stringResource(R.string.work_tab)) },
                    )
                    NavigationBarItem(
                        selected = habits.tab == Tab.Tasks,
                        onClick = { habits.selectTab(Tab.Tasks) },
                        icon = { AppIcon(R.drawable.ic_check) },
                        label = { Text(stringResource(R.string.task_tab)) },
                    )
                    NavigationBarItem(
                        selected = habits.tab == Tab.Settings,
                        onClick = { habits.selectTab(Tab.Settings) },
                        icon = { AppIcon(R.drawable.ic_settings) },
                        label = { Text(stringResource(R.string.settings)) },
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
            when (screen) {
                Screen.Home -> when (habits.tab) {
                    Tab.Today -> WhenHabitsLoaded(dailyState, habits::retry) { state ->
                        TodayScreen(
                            state = state,
                            habits = habits,
                            calendar = calendar,
                            work = work,
                            tasks = tasks,
                            snackbar = snackbar,
                            timer = timer,
                            active = active,
                            openTimer = { openTimer() },
                            startTimer = startTimer,
                        )
                    }
                    Tab.Calendar -> {
                        val selectedDay by calendar.state.collectAsStateWithLifecycle()
                        CalendarScreen(
                            model = calendar,
                            state = selectedDay,
                            work = work,
                            activeTimer = timerBar,
                            launchTimer = { plan ->
                                if (plan.focusTaskId == null) openTimer(plan.habitId, plan)
                                else startTimer(taskFocusRequest(plan.title, plan.durationMinutes ?: 25, plan.id))
                            },
                        )
                    }
                    Tab.Tasks -> {
                        val taskState by tasks.tasks.collectAsStateWithLifecycle()
                        TaskScreen(
                            tasks, taskState, timerBar, (dailyState as? HabitsState.Loaded)?.date ?: LocalDate.now(),
                            openTask = { tasks.clearError(); habits.open(Screen.TaskDetails(it)) },
                            openProjects = { tasks.clearError(); habits.open(Screen.TaskProjects) },
                            create = { tasks.clearError(); habits.open(Screen.TaskEditor()) },
                        )
                    }
                    Tab.Settings -> SettingsScreen(
                        openUpdates = { habits.open(Screen.Updates) },
                        openReminders = { habits.open(Screen.ReminderStatus) },
                        openExport = { habits.open(Screen.Export) },
                        openRestore = { habits.open(Screen.Restore) },
                        openAutomatic = { habits.open(Screen.AutomaticBackup) },
                        activeTimer = timerBar,
                    )
                }
                is Screen.HabitEditor -> {
                    if (screen.id == null) {
                        HabitEditorScreen(null, habits.writing) { name, description, days, goal ->
                            habits.saveHabit(null, name, description, days, goal)
                        }
                    } else {
                        WhenHabitLoaded(dailyState, screen.id, habits) { _, progress ->
                            HabitEditorScreen(progress.habit, habits.writing) { name, description, days, goal ->
                                habits.saveHabit(screen.id, name, description, days, goal)
                            }
                        }
                    }
                }
                is Screen.HabitDetails -> WhenHabitLoaded(dailyState, screen.id, habits) { date, progress ->
                    HabitDetailsScreen(
                        progress = progress,
                        date = date,
                        writing = habits.writing,
                        restore = { habits.setArchived(screen.id, false) },
                        saveWeekly = { goal, saved -> habits.setWeeklyGoal(screen.id, goal, saved) },
                        changeMosaic = { habits.open(Screen.MosaicPicker(screen.id)) },
                        arrangeMosaic = { habits.open(Screen.MosaicArrange(screen.id)) },
                        editCell = { cell, displayedDay, missed ->
                            habits.editMosaicCell(screen.id, progress.today, progress.habit.mosaicPattern, cell, displayedDay, missed)
                        },
                        flexibleSettings = { habits.open(Screen.HabitFlex(screen.id)) },
                        editPause = { habits.open(Screen.HabitPauseEditor(screen.id, it)) },
                        cancelPause = { habits.cancelPause(screen.id, it) },
                        recordQuantity = { count, confirm -> habits.setQuantity(screen.id, progress.today, count, confirm) },
                        markFallback = { habits.setFallback(screen.id, progress.today, it) },
                        changeReminder = { habits.open(Screen.HabitReminder(screen.id)) },
                        markToday = { habits.markToday(screen.id) },
                        undoToday = { habits.setMark(screen.id, LocalDate.now(), complete = false) },
                        setMissed = { habits.setMissed(screen.id, progress.today, it) },
                        markPast = { habits.openPastHabitDay(screen.id) },
                        openTimer = { openTimer(screen.id) },
                        addTime = { habits.open(Screen.EditTime(screen.id)) },
                        history = { habits.open(Screen.History(screen.id)) },
                    )
                }
                Screen.ReminderStatus -> ReminderStatusScreen()
                is Screen.HabitReminder -> WhenHabitLoaded(dailyState, screen.id, habits) { _, progress ->
                    HabitReminderScreen(progress.habit, habits.writing) { habits.setReminder(screen.id, it) }
                }
                is Screen.MosaicArrange -> WhenHabitLoaded(dailyState, screen.id, habits) { _, progress ->
                    MosaicArrangeScreen(progress, habits.writing) { from, to ->
                        habits.placeMosaicCell(screen.id, progress.today, progress.habit.mosaicPattern, from, to)
                    }
                }
                is Screen.HabitFlex -> WhenHabitLoaded(dailyState, screen.id, habits) { _, progress ->
                    HabitFlexibleSettings(progress, habits.writing) { quantity, fallback ->
                        habits.saveFlexibleSettings(screen.id, quantity, fallback)
                    }
                }
                is Screen.HabitPauseEditor -> WhenHabitLoaded(dailyState, screen.id, habits) { _, progress ->
                    HabitPauseScreen(progress, screen.start, habits.writing) { habits.savePause(it, screen.start) }
                }
                Screen.FocusPins, Screen.FocusTemplates -> WhenHabitsLoaded(dailyState, habits::retry) { state ->
                    val day = state.date.toEpochDay()
                    val focus = dayFocusState(habits, day)
                    if (focus == null) LoadingScreen()
                    else if (screen == Screen.FocusTemplates) {
                        FocusTemplatesScreen(focus, habits.writing, habits::saveFocusTemplates)
                    } else {
                        val taskState by tasks.tasks.collectAsStateWithLifecycle()
                        TaskLoaded(taskState, tasks) { loaded ->
                            FocusPinsScreen(focus, loaded.items, day, habits.writing) { habits.saveFocusPins(day, it) }
                        }
                    }
                }
                is Screen.PlanTaskFocus -> {
                    val taskState by tasks.tasks.collectAsStateWithLifecycle()
                    val today = (dailyState as? HabitsState.Loaded)?.date ?: LocalDate.now()
                    TaskLoaded(taskState, tasks) { loaded ->
                        val task = loaded.items.firstOrNull { it.id == screen.taskId }
                        if (task == null) ErrorScreen(R.string.task_missing, habits::goBack)
                        else PlanTaskFocusScreen(task, today, habits) { day, minute ->
                            habits.scheduleTaskFocus(task.id, day, minute)
                        }
                    }
                }
                is Screen.TaskDetails, is Screen.TaskEditor, is Screen.TaskProject, Screen.TaskProjects -> {
                    val taskState by tasks.tasks.collectAsStateWithLifecycle()
                    val today = (dailyState as? HabitsState.Loaded)?.date ?: LocalDate.now()
                    TaskLoaded(taskState, tasks) { loaded ->
                        when (screen) {
                            is Screen.TaskDetails -> {
                                val record = loaded.records.firstOrNull { it.task.id == screen.id }
                                if (record == null) ErrorScreen(R.string.task_missing, habits::goBack)
                                else {
                                    val focus = dayFocusState(habits, today.toEpochDay())
                                    TaskDetailsScreen(
                                        record, loaded, tasks, today,
                                        startFocus = focus?.let { day -> { startTimer(taskFocusRequest(record.task.title, day.preset.workMinutes)) } },
                                        planFocus = { habits.open(Screen.PlanTaskFocus(screen.id)) },
                                        canStartFocus = active == null && !timer.busy,
                                    ) {
                                    tasks.clearError()
                                        habits.open(Screen.TaskEditor(id = screen.id))
                                    }
                                }
                            }
                            is Screen.TaskEditor -> {
                                val record = loaded.records.firstOrNull { it.task.id == screen.id }
                                if (screen.id != null && record == null) ErrorScreen(R.string.task_missing, habits::goBack)
                                else TaskEditorScreen(record, screen.projectId, loaded.projects, tasks, today, habits::goBack)
                            }
                            Screen.TaskProjects -> TaskProjectsScreen(loaded, tasks) {
                                habits.open(Screen.TaskProject(it))
                            }
                            is Screen.TaskProject -> {
                                val project = loaded.projects.firstOrNull { it.id == screen.id }
                                if (project == null) ErrorScreen(R.string.task_project_missing, habits::goBack)
                                else TaskProjectScreen(project, loaded, tasks, today,
                                    openTask = { tasks.clearError(); habits.open(Screen.TaskDetails(it)) },
                                    create = { tasks.clearError(); habits.open(Screen.TaskEditor(projectId = screen.id)) },
                                )
                            }
                            else -> Unit
                        }
                    }
                }
                is Screen.MosaicPicker -> WhenHabitLoaded(dailyState, screen.id, habits) { _, progress ->
                    MosaicPickerScreen(progress, habits.writing) { template ->
                        habits.setMosaicTemplate(screen.id, template)
                    }
                }
                is Screen.PastHabitDay -> {
                    var attempt by remember(screen.id) { mutableIntStateOf(0) }
                    val query = remember(screen.id, attempt) { habits.observeHabitRecord(screen.id) }
                    val result by query.collectAsStateWithLifecycle(initialValue = null)
                    val record = result?.getOrNull()
                    when {
                        result == null -> LoadingScreen()
                        record == null -> ErrorScreen(R.string.habits_load_error) { attempt++ }
                        else -> PastHabitDayScreen(
                            record = record,
                            selectedDay = screen.day,
                            today = today,
                            selectDate = habits::selectPastHabitDay,
                            writing = habits.writing,
                            mark = { habits.markPast(screen.id, it) },
                            setMissed = { day, missed -> habits.setMissed(screen.id, day, missed) },
                            recordQuantity = { day, count, confirm ->
                                habits.setQuantity(screen.id, day, count, confirm, past = true)
                            },
                            markFallback = { day, mark -> habits.setFallback(screen.id, day, mark, past = true) },
                            addTime = { habits.open(Screen.EditTime(screen.id, pastDay = it)) },
                        )
                    }
                }
                is Screen.History -> WhenHabitLoaded(dailyState, screen.id, habits) { date, progress ->
                    HistoryScreen(progress, date, habits.writing,
                        changeMark = { day, checked, previous -> habits.setMark(screen.id, day, checked, previous) },
                        addTime = { habits.open(Screen.EditTime(screen.id)) },
                        editTime = { habits.open(Screen.EditTime(screen.id, it)) })
                }
                is Screen.EditTime -> WhenHabitLoaded(dailyState, screen.habitId, habits) { date, progress ->
                    val session = progress.sessions.firstOrNull { it.id == screen.sessionId }
                    ManualTimeScreen(progress.habit, session, date, habits.writing,
                        save = { day, duration -> habits.saveManualTime(screen, day, duration, session?.id) },
                        remove = session?.let { { habits.removeSession(screen.habitId, it.id) } },
                        pastDay = screen.pastDay,
                    )
                }
                Screen.AllHabits -> WhenHabitsLoaded(dailyState, habits::retry) { state ->
                    AllHabitsScreen(
                        state = state,
                        archived = habits.showArchived,
                        select = habits::filterHabits,
                        create = { habits.open(Screen.HabitEditor()) },
                    ) {
                        habits.open(Screen.HabitDetails(it))
                    }
                }
                Screen.BulkMark -> WhenHabitsLoaded(dailyState, habits::retry) { state ->
                    BulkMarkScreen(state, habits.writing) { habits.markToday(it, closeBulk = true) }
                }
                is Screen.Timer -> {
                    val activePlan by timer.activePlan.collectAsStateWithLifecycle()
                    val returnToCalendar = habits.tab == Tab.Calendar
                    TimerScreen(
                        model = timer,
                        active = active,
                        habits = allHabits,
                        initialHabit = screen.habitId,
                        initialPlan = screen.plan,
                        activePlan = activePlan,
                        returnToCalendar = returnToCalendar,
                        startTimer = startTimer,
                        openHistory = { habits.open(Screen.FocusHistory) },
                    ) { session ->
                        if (returnToCalendar && session.planId != null) {
                            timer.clearFeedback()
                            calendar.select(LocalDate.ofEpochDay(session.day))
                            habits.selectTab(Tab.Calendar)
                        } else {
                            if (session.planId == null) timer.clearFeedback()
                            habits.selectTab(Tab.Today)
                        }
                    }
                }
                Screen.Updates -> UpdateScreen(settings)
                Screen.Restore -> RestoreScreen(restore)
                Screen.Week -> {
                    val report by week.state.collectAsStateWithLifecycle()
                    WeekScreen(
                        report, week,
                        openShift = { day ->
                            work.todayTarget = day
                            calendar.select(day)
                            habits.selectTab(Tab.Calendar)
                        },
                        openFocus = { habits.open(Screen.FocusEntry(it)) },
                        openReview = { habits.open(Screen.WeekOverview(it.toEpochDay())) },
                    )
                }
                is Screen.WeekOverview -> WithWeekReview(habits, screen.start, today) { review ->
                    WeekOverviewScreen(review, today, habits::selectReviewWeek,
                        openTasks = { habits.open(Screen.ReviewTasks(screen.start, it)) },
                        openGoal = { habits.open(Screen.ReviewGoal(screen.start, it)) },
                        openShift = { date ->
                            work.todayTarget = date
                            calendar.select(date)
                            habits.selectTab(Tab.Calendar)
                        },
                    )
                }
                is Screen.ReviewTasks -> WithWeekReview(habits, screen.start, today) { review ->
                    ReviewTasksScreen(review, screen.completed, today, habits.writing,
                        openTask = { tasks.clearError(); habits.open(Screen.TaskDetails(it)) },
                        move = { day, ids -> habits.moveReviewedTasks(review.start, day, ids) },
                    )
                }
                is Screen.ReviewGoal -> WithWeekReview(habits, screen.start, today) { review ->
                    ReviewGoalScreen(review, screen.habitId, today, habits.writing) { target, starts ->
                        habits.changeReviewGoal(screen.habitId, target, starts)
                    }
                }
                Screen.Journal, is Screen.JournalDay -> {
                    val journal by habits.journal.collectAsStateWithLifecycle()
                    when (val loaded = journal) {
                        JournalLoad.Loading -> LoadingScreen()
                        JournalLoad.Failed -> ErrorScreen(R.string.journal_load_error, habits::retryJournal)
                        is JournalLoad.Ready -> if (screen is Screen.JournalDay) {
                            JournalDayScreen(loaded.entries.firstOrNull { it.day == screen.day }, screen.day, habits.writing,
                                save = habits::saveJournal, delete = { habits.deleteJournal(screen.day) })
                        } else journalState.SaveableStateProvider("journal-list") {
                            JournalScreen(loaded.entries, today,
                                open = { habits.open(Screen.JournalDay(it)) },
                                backup = { habits.open(Screen.AutomaticBackup) },
                            )
                        }
                    }
                }
                Screen.AutomaticBackup -> {
                    val app = LocalContext.current.applicationContext as HabitTrackerApplication
                    AutomaticBackupScreen(app.automaticBackup)
                }
                Screen.FocusHistory -> {
                    val history by timer.history.collectAsStateWithLifecycle()
                    FocusHistoryScreen(history, timer::retryHistory) { habits.open(Screen.FocusEntry(it)) }
                }
                is Screen.FocusEntry -> {
                    val history by timer.history.collectAsStateWithLifecycle()
                    FocusEntryScreen(history, screen.id, timer)
                }
                Screen.Export -> WhenHabitsLoaded(dailyState, habits::retry) { state ->
                    ExportScreen(
                        settings, state.habits.size, state.habits.sumOf { it.marks.size.toLong() },
                        sessionCount, planCount, shiftCount, templateCount,
                    )
                }
            }
        }
    }
}

@Composable
private fun WhenHabitLoaded(
    state: HabitsState,
    id: Long,
    habits: HabitsViewModel,
    content: @Composable (LocalDate, HabitProgress) -> Unit,
) {
    WhenHabitsLoaded(state, habits::retry) { loaded ->
        val target = loaded.habits.firstOrNull { it.habit.id == id }
        if (target == null) LoadingScreen()
        else content(loaded.date, target)
    }
}

@Composable
private fun WhenHabitsLoaded(
    state: HabitsState,
    retry: () -> Unit,
    loaded: @Composable (HabitsState.Loaded) -> Unit,
) {
    when (state) {
        HabitsState.Loading -> LoadingScreen()
        HabitsState.Failed -> ErrorScreen(R.string.habits_load_error, retry)
        is HabitsState.Loaded -> loaded(state)
    }
}

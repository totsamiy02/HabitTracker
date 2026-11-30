package com.yaroslav.habittracker.timer

internal const val FOCUS_NOTE_LIMIT = 300
internal const val POMODORO_MAX_ROUNDS = 8

internal enum class PomodoroPhase { Work, ShortBreak, LongBreak }

internal data class PomodoroSettings(
    val workMinutes: Int,
    val shortMinutes: Int,
    val longMinutes: Int,
    val rounds: Int,
) {
    fun isValid() = workMinutes in 1..120 && shortMinutes in 1..60 &&
        longMinutes in 1..60 && rounds in 1..POMODORO_MAX_ROUNDS

    fun limit(phase: PomodoroPhase): Long = when (phase) {
        PomodoroPhase.Work -> workMinutes
        PomodoroPhase.ShortBreak -> shortMinutes
        PomodoroPhase.LongBreak -> longMinutes
    } * 60_000L
}

internal data class PomodoroProgress(
    val workMinutes: Int,
    val shortMinutes: Int,
    val longMinutes: Int,
    val rounds: Int,
    val phase: PomodoroPhase = PomodoroPhase.Work,
    val completedRounds: Int = 0,
    val workMillis: Long = 0,
    val lastWorkEnd: Long? = null,
    val ready: Boolean = false,
) {
    fun settings() = PomodoroSettings(workMinutes, shortMinutes, longMinutes, rounds)

    fun next(): PomodoroPhase? = when (phase) {
        PomodoroPhase.Work -> if (completedRounds == rounds) PomodoroPhase.LongBreak else PomodoroPhase.ShortBreak
        PomodoroPhase.ShortBreak -> PomodoroPhase.Work
        PomodoroPhase.LongBreak -> null
    }
}

internal sealed interface TimerExpiration {
    data class Saved(val session: FocusSession) : TimerExpiration
    data class Ready(val timer: ActiveTimer) : TimerExpiration
}

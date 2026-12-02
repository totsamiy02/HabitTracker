package com.yaroslav.habittracker.today

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import com.yaroslav.habittracker.R
import com.yaroslav.habittracker.tasks.ChecklistTask
import com.yaroslav.habittracker.work.WorkSchedule

internal const val MAX_FOCUS_PINS = 3

internal enum class FocusDayType(val key: String, val label: Int, private val tasks: Int, private val minutes: Int) {
    AfterNight("after-night", R.string.day_focus_after_night, 1, 15),
    Work("work", R.string.day_focus_work, 2, 25),
    Off("off", R.string.day_focus_off, 3, 45);

    fun default() = FocusPreset(key, tasks, minutes)
}

internal fun WorkSchedule.focusType(day: Long): FocusDayType {
    val shifts = shifts(day - 1, day)
    return when {
        shifts.any { it.day == day } -> FocusDayType.Work
        shifts.any { it.day == day - 1 && it.night && it.hours.crossesMidnight } -> FocusDayType.AfterNight
        else -> FocusDayType.Off
    }
}

@Entity(tableName = "focus_presets")
data class FocusPreset(@PrimaryKey val dayType: String, val taskCount: Int, val workMinutes: Int) {
    internal fun isValid(): Boolean =
        FocusDayType.entries.any { it.key == dayType } && taskCount in 1..MAX_FOCUS_PINS && workMinutes in 1..120
}

@Entity(
    tableName = "focus_pins",
    primaryKeys = ["day", "taskId"],
    indices = [Index("taskId"), Index(value = ["day", "position"], unique = true)],
    foreignKeys = [ForeignKey(entity = ChecklistTask::class, parentColumns = ["id"],
        childColumns = ["taskId"], onDelete = ForeignKey.CASCADE)],
)
data class FocusPin(val day: Long, val taskId: Long, val position: Int)

@Dao
internal interface DayFocusDao {
    @Query("SELECT * FROM focus_presets")
    suspend fun presets(): List<FocusPreset>

    @Query("SELECT * FROM focus_pins WHERE day = :day ORDER BY position")
    suspend fun pins(day: Long): List<FocusPin>

    @Query("DELETE FROM focus_pins WHERE day = :day")
    suspend fun clearPins(day: Long)

    @Insert
    suspend fun insertPins(pins: List<FocusPin>)

    @Upsert
    suspend fun putPresets(presets: List<FocusPreset>)
}

package com.yaroslav.habittracker.planning

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Entity(tableName = "reminder_snoozes", primaryKeys = ["kind", "itemId", "day"])
internal data class ReminderSnooze(
    val kind: String,
    val itemId: Long,
    val day: Long,
    val originalAt: Long,
    val atMillis: Long,
)

@Dao
internal interface ReminderSnoozeDao {
    @Query("SELECT * FROM reminder_snoozes")
    suspend fun all(): List<ReminderSnooze>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(snooze: ReminderSnooze)

    @Query("SELECT * FROM reminder_snoozes WHERE kind = :kind AND itemId = :itemId AND day = :day")
    suspend fun find(kind: String, itemId: Long, day: Long): ReminderSnooze?

    @Query("DELETE FROM reminder_snoozes WHERE kind = :kind AND itemId = :itemId AND day = :day AND originalAt = :originalAt")
    suspend fun remove(kind: String, itemId: Long, day: Long, originalAt: Long)

    @Query("DELETE FROM reminder_snoozes WHERE atMillis < :millis")
    suspend fun removeBefore(millis: Long)
}

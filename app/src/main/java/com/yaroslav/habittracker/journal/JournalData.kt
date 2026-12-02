package com.yaroslav.habittracker.journal

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import com.yaroslav.habittracker.habits.habitEntryDays
import kotlinx.coroutines.flow.Flow

internal const val JOURNAL_NOTE_LIMIT = 600

@Entity(tableName = "journal_entries")
data class JournalEntry(@PrimaryKey val day: Long, val note: String, val energy: Int?) {
    internal fun isValid(): Boolean =
        day in habitEntryDays && note.length <= JOURNAL_NOTE_LIMIT && (note.isNotBlank() || energy != null) &&
            (energy == null || energy in 1..5)
}

@Dao
internal interface JournalDao {
    @Query("SELECT * FROM journal_entries ORDER BY day DESC")
    fun observe(): Flow<List<JournalEntry>>

    @Query("SELECT * FROM journal_entries WHERE day = :day")
    fun observe(day: Long): Flow<JournalEntry?>

    @Upsert
    suspend fun save(entry: JournalEntry)

    @Query("DELETE FROM journal_entries WHERE day = :day")
    suspend fun delete(day: Long)
}

internal sealed interface JournalLoad {
    data object Loading : JournalLoad
    data object Failed : JournalLoad
    data class Ready(val entries: List<JournalEntry>) : JournalLoad
}

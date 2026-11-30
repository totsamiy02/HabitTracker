package com.yaroslav.habittracker.work

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkCsvTest {
    @Test
    fun exportUsesActualHoursAndBothDatesAndEscapesSpreadsheetCells() {
        val night = WorkShift(
            id = 1, day = LocalDate.of(2026, 12, 31).toEpochDay(), title = "=Смена; \"Ночь\"", night = true,
            planned = ShiftHours(1320, 360, 30), hourlyKopecks = 46_000,
            actual = ShiftHours(1320, 345, 30),
        )
        val planned = night.copy(id = 2, day = night.day + 1, title = "Дневная", night = false,
            planned = ShiftHours(480, 990, 30), actual = null, hourlyKopecks = null)
        val text = buildString { listOf(planned, night).writeCsv(this) }
        val lines = text.trimEnd().split("\r\n")
        assertEquals('\uFEFF', text.first())
        assertEquals(3, lines.size)
        assertTrue(lines[1].contains("\"2026-12-31\";\"2027-01-01\";\"'=Смена; \"\"Ночь\"\"\";\"Отработано\""))
        assertTrue(lines[1].endsWith("\"30\";\"7,25\";\"460,00\";\"3335,00\""))
        assertTrue(lines[2].contains("\"2027-01-01\";\"2027-01-01\";\"Дневная\";\"По плану\""))
        assertTrue(lines[2].endsWith("\"8,00\";\"\";\"\""))
    }
}

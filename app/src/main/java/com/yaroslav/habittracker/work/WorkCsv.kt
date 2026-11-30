package com.yaroslav.habittracker.work

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val csvClock = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

internal fun List<WorkShift>.writeCsv(output: Appendable) {
    output.append('\uFEFF')
    output.csvRow(
        "Дата начала", "Дата окончания", "Смена", "Статус", "Начало", "Окончание",
        "Перерыв, мин", "Оплачено, ч", "Ставка, ₽/ч", "Сумма, ₽",
    )
    for (shift in sortedWith(compareBy<WorkShift> { it.day }.thenBy { it.hours.startMinute }.thenBy { it.id })) {
        val hours = shift.hours
        val start = LocalDate.ofEpochDay(shift.day)
        val end = if (hours.crossesMidnight) start.plusDays(1) else start
        val paidHours = BigDecimal.valueOf(hours.paidMinutes.toLong())
            .divide(BigDecimal.valueOf(60), 2, RoundingMode.HALF_UP)
        output.csvRow(
            start.toString(), end.toString(), shift.title.literalCsvText(),
            if (shift.actual == null) "По плану" else "Отработано",
            LocalTime.ofSecondOfDay(hours.startMinute * 60L).format(csvClock),
            LocalTime.ofSecondOfDay(hours.endMinute * 60L).format(csvClock),
            hours.breakMinutes.toString(), paidHours.csvDecimal(),
            shift.hourlyKopecks?.let { BigDecimal.valueOf(it, 2).csvDecimal() }.orEmpty(),
            shift.earnings()?.let { BigDecimal.valueOf(it, 2).csvDecimal() }.orEmpty(),
        )
    }
}

private fun BigDecimal.csvDecimal() = toPlainString().replace('.', ',')

private fun String.literalCsvText(): String =
    if (firstOrNull() in listOf('\t', '\n', '\r') || trimStart().firstOrNull() in listOf('=', '+', '-', '@', '＝', '＋', '－', '＠'))
        "'" + this
    else this

private fun Appendable.csvRow(vararg cells: String) {
    append(cells.joinToString(";") { "\"" + it.replace("\"", "\"\"") + "\"" })
    append("\r\n")
}

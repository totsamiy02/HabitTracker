package com.yaroslav.habittracker.habits

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.yaroslav.habittracker.R
import com.yaroslav.habittracker.ui.ScreenContent

@Composable
internal fun MosaicArrangeScreen(progress: HabitProgress, writing: Boolean, place: (Long?, Long) -> Unit) {
    val id = progress.habit.id
    val layout = remember(progress) { progress.mosaicLayout(allowNext = true) }
    val completed = progress.completedDays.toLong()
    var picked by rememberSaveable(id, progress.habit.mosaicTemplate) { mutableStateOf<Long?>(null) }
    var showPicker by rememberSaveable { mutableStateOf(false) }
    var numberText by rememberSaveable { mutableStateOf("") }
    fun selectedSource() = picked?.takeIf { it <= layout.capacity && layout.earningAt(it) <= completed }
    val source = selectedSource()
    val canMark = progress.habit.canMarkSimply && progress.pauseToday == null && !progress.completedToday
    val enabled = !writing && !progress.habit.archived
    val hint = when {
        source != null -> R.string.mosaic_arrange_target
        canMark -> R.string.mosaic_arrange_mark
        completed > 0 -> R.string.mosaic_arrange_move
        else -> R.string.mosaic_arrange_earn
    }

    fun select(cell: Long) {
        if (!enabled) return
        val selected = selectedSource()
        if (layout.earningAt(cell) <= completed) {
            picked = cell.takeUnless { it == selected }
        } else if (selected != null || canMark) {
            place(selected, cell)
            picked = null
        }
    }

    ScreenContent {
        Text(progress.habit.name, style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.mosaic_progress, completed, layout.capacity),
            style = MaterialTheme.typography.titleMedium)
        Mosaic(
            completedDays = progress.completedDays,
            modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
            layout = layout, selectedCell = source,
            onCellTap = if (enabled) { cell -> select(cell) } else null,
        )
        Text(stringResource(hint))
        source?.let { Text(stringResource(R.string.mosaic_arrange_selection, it)) }
        OutlinedButton({ numberText = ""; showPicker = true }, Modifier.fillMaxWidth(),
            enabled = enabled && (completed > 0 || canMark)) {
            Text(stringResource(R.string.mosaic_arrange_picker))
        }
    }
    if (showPicker) {
        val cell = numberText.toLongOrNull()?.takeIf { it in 1..layout.capacity }
        AlertDialog(
            onDismissRequest = { showPicker = false },
            title = { Text(stringResource(R.string.mosaic_arrange_pick)) },
            text = {
                OutlinedTextField(numberText, { if (it.length <= 8 && it.all(Char::isDigit)) numberText = it },
                    label = { Text(stringResource(R.string.mosaic_arrange_cell, layout.capacity)) },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            },
            confirmButton = {
                TextButton({ cell?.let(::select); showPicker = false }, enabled = enabled && cell != null &&
                    (layout.earningAt(cell) <= completed || source != null || canMark)) {
                    Text(stringResource(R.string.day_focus_choose))
                }
            },
            dismissButton = { TextButton({ showPicker = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

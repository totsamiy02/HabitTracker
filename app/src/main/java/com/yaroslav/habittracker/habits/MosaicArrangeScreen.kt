package com.yaroslav.habittracker.habits

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.yaroslav.habittracker.R
import com.yaroslav.habittracker.ui.ScreenContent

@Composable
internal fun MosaicArrangeScreen(progress: HabitProgress, writing: Boolean, place: (Long, Long) -> Unit) {
    val habit = progress.habit
    val layout = remember(progress) { progress.mosaicLayout(allowNext = true) }
    var picked by rememberSaveable(habit.id, habit.mosaicTemplate) { mutableStateOf<Long?>(null) }
    val source = picked?.takeIf { it <= layout.capacity && layout.isOccupied(it) }
    val enabled = !writing && !habit.archived

    ScreenContent {
        Text(habit.name, style = MaterialTheme.typography.titleLarge)
        Text(stringResource(if (source == null) R.string.mosaic_arrange_move else R.string.mosaic_arrange_target))
        Mosaic(
            completedDays = progress.completedDays,
            modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
            layout = layout,
            selectedCell = source,
            onCellTap = if (enabled) { cell ->
                if (layout.isOccupied(cell)) {
                    picked = cell.takeUnless { it == source }
                } else if (source != null) {
                    place(source, cell)
                    picked = null
                }
            } else null,
        )
    }
}

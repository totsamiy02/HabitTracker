package com.yaroslav.habittracker.habits

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yaroslav.habittracker.R
import com.yaroslav.habittracker.ui.Panel
import com.yaroslav.habittracker.ui.ScreenContent

@Composable
internal fun MosaicPickerScreen(
    progress: HabitProgress,
    writing: Boolean,
    save: (MosaicTemplate) -> Unit,
) {
    val current = progress.habit.mosaicPattern
    var selectedId by rememberSaveable(progress.habit.id) { mutableStateOf(current.id) }
    val selected = MosaicTemplate.fromId(selectedId) ?: current
    val enabled = !writing && !progress.habit.archived
    val layout = mosaicLayout(progress.completedDays, selected)
    val colors = MaterialTheme.colorScheme

    Column(Modifier.fillMaxSize()) {
        ScreenContent(Modifier.weight(1f)) {
            Panel(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
                liveRegion = LiveRegionMode.Polite
            }) {
                Row(
                    Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(color = colors.surfaceVariant, shape = RoundedCornerShape(14.dp)) {
                        Mosaic(
                            progress.completedDays,
                            Modifier.padding(8.dp).size(64.dp),
                            highlightNext = true,
                            layout = layout,
                        )
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            stringResource(R.string.mosaic_preview),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurfaceVariant,
                        )
                        Text(
                            stringResource(selected.title),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            stringResource(R.string.mosaic_progress, progress.completedDays, layout.capacity),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.primary,
                        )
                        Text(
                            stringResource(R.string.mosaic_grid_size, layout.side, layout.side),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            }

            val count = pluralStringResource(
                R.plurals.mosaic_completed_days, progress.completedDays, progress.completedDays,
            )
            Text(
                stringResource(R.string.mosaic_history_preserved, count),
                color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )

            Column(
                Modifier.selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    stringResource(R.string.mosaic_gallery),
                    Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                for (pair in MosaicTemplate.entries.chunked(2)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (template in pair) {
                            MosaicOption(
                                template,
                                modifier = Modifier.weight(1f),
                                selected = template == selected,
                                current = template == current,
                                enabled = enabled,
                                select = { selectedId = template.id },
                            )
                        }
                    }
                }
            }
        }

        Surface(color = colors.background) {
            Box(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Button(
                    onClick = { save(selected) },
                    modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth(),
                    enabled = enabled && selected != current,
                ) {
                    Text(stringResource(R.string.mosaic_save))
                }
            }
        }
    }
}

@Composable
private fun MosaicOption(
    template: MosaicTemplate,
    modifier: Modifier,
    selected: Boolean,
    current: Boolean,
    enabled: Boolean,
    select: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    val colors = MaterialTheme.colorScheme
    val color = if (selected) colors.primaryContainer else colors.surface
    val border = if (selected) colors.primary else colors.outlineVariant

    Surface(
        modifier = modifier.clip(shape).selectable(
            selected = selected, enabled = enabled, role = Role.RadioButton, onClick = select,
        ),
        shape = shape,
        color = color,
        contentColor = if (selected) colors.onPrimaryContainer else colors.onSurface,
        border = BorderStroke(1.dp, border),
    ) {
        Column(
            Modifier.padding(10.dp).defaultMinSize(minHeight = 62.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Mosaic(
                    template.initialCapacity,
                    Modifier.size(36.dp),
                    layout = mosaicLayout(template.initialCapacity, template),
                )
                RadioButton(selected = selected, onClick = null, enabled = enabled)
            }
            Text(
                stringResource(template.title),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                if (current) stringResource(R.string.mosaic_current)
                else stringResource(R.string.mosaic_starts_at, template.initialCapacity),
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

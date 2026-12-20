package dev.echo.app

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

internal fun LazyListScope.idleStandbySettings(
    settings: StageStandbySettings,
    update: (StageStandbySettings) -> Unit,
    wallpaper: WallpaperActions,
    canvasControls: @Composable () -> Unit,
) {
    val styles = IdleStyle.entries.filter { it != IdleStyle.WALLPAPER || wallpaper.available }
    item {
        Text("When music is paused or stopped, Standby shows your chosen layout. While locked, it shows only the clock.",
            style = MaterialTheme.typography.bodySmall)
    }
    item {
        StandbyChoices("Portrait", "portrait", settings.portrait, styles, ::styleLabel) {
            update(settings.copy(portrait = it))
        }
    }
    item {
        StandbyChoices("Landscape", "landscape", settings.landscape, styles, ::styleLabel) {
            update(settings.copy(landscape = it))
        }
    }
    item { canvasControls() }
    item {
        Column {
            Text("Custom wallpaper", style = MaterialTheme.typography.titleMedium)
            Text(wallpaper.message ?: "Choose a picture to add the Photo layout. Echo keeps a private copy and shows the time and date over it.", style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(wallpaper.choose, enabled = !wallpaper.busy, modifier = Modifier.testTag("standby-photo-pick")) {
                    Text(if (wallpaper.busy) "Importing…" else if (wallpaper.available) "Replace photo" else "Choose photo")
                }
                if (wallpaper.available) TextButton(wallpaper.remove, enabled = !wallpaper.busy) { Text("Remove photo") }
            }
        }
    }
    item {
        StandbyChoices("Artwork source", "source", settings.source, IdleSource.entries, {
            when (it) {
                IdleSource.FAVORITES -> "Favorites"
                IdleSource.MOST_LISTENED -> "Most listened"
            }
        }) { update(settings.copy(source = it)) }
    }
    item {
        Text("If Favorites has no artwork, Echo automatically tries Most listened. If no artwork is available, it shows the clock.",
            style = MaterialTheme.typography.bodySmall)
    }
    item {
        StandbyChoices("Change artwork every", "rotation", settings.rotationSeconds,
            StageStandbySettings.rotationOptions, { "$it sec" }) { update(settings.copy(rotationSeconds = it)) }
    }
    item {
        Row(
            Modifier.testTag("standby-night").toggleable(settings.nightMode, role = Role.Switch) {
                update(settings.copy(nightMode = it))
            },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Night mode")
                Text("Dim Standby and use warmer colors until you turn it off.", style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = settings.nightMode, onCheckedChange = null)
        }
    }
}

private fun styleLabel(style: IdleStyle) = when (style) {
    IdleStyle.SLEEVE -> "Sleeve"
    IdleStyle.MURAL -> "Mural"
    IdleStyle.CLOCK -> "Clock"
    IdleStyle.WALLPAPER -> "Photo"
    IdleStyle.CANVAS -> "Canvas"
}

@Composable
private fun <T> StandbyChoices(
    title: String,
    tag: String,
    selected: T,
    options: List<T>,
    label: (T) -> String,
    onSelect: (T) -> Unit,
) {
    Column {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { option ->
                FilterChip(
                    selected = selected == option,
                    onClick = { onSelect(option) },
                    label = { Text(label(option)) },
                    modifier = Modifier.testTag("standby-$tag-${option.toString().lowercase()}"),
                )
            }
        }
    }
}

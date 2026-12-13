package com.convertapity.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.QuestionAnswer
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.convertapity.app.Engine
import com.convertapity.app.UiState
import kotlinx.coroutines.launch

/** Gear that does a springy half-turn when tapped. */
@Composable
fun SpinOnPressIconButton(onClick: () -> Unit) {
    val angle = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    IconButton(onClick = {
        scope.launch { angle.animateTo(angle.value + 180f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow)) }
        onClick()
    }) {
        Icon(Icons.Rounded.Settings, "Settings", Modifier.rotate(angle.value))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    s: UiState,
    onDismiss: () -> Unit,
    onChangeFolder: () -> Unit,
    onAskEveryTime: (Boolean) -> Unit,
    onReinstall: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) {
            Row(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                SpinningLogo(44.dp)
                Spacer(Modifier.size(16.dp))
                Column {
                    Text("Settings", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    Text("Convertapity", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(8.dp))

            Row(
                Modifier.fillMaxWidth().clickable(onClick = onChangeFolder).padding(horizontal = 24.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconBadge(Icons.Rounded.Folder)
                Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                    Text("Export folder", style = MaterialTheme.typography.bodyLarge)
                    Text(s.exportFolder ?: "Not chosen yet", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                FilledTonalButton(onClick = onChangeFolder) { Text(if (s.exportFolder == null) "Choose" else "Change") }
            }
            SwitchRow(
                Icons.Rounded.QuestionAnswer, "Ask where to save every time",
                "Pick a file or folder for each export instead", s.askEveryTime, onAskEveryTime,
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconBadge(Icons.Rounded.Memory)
                Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                    Text("Converter engine", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        when (s.engine) {
                            Engine.Ready -> "ffmpeg installed"
                            Engine.Unsupported -> "Not supported on this device"
                            is Engine.Downloading -> "Downloading…"
                            is Engine.Missing -> "Not installed"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (s.engine == Engine.Ready) TextButton(onClick = onReinstall) { Text("Re-download") }
            }
        }
    }
}

/** Shown before the first export: pick the folder once, then exports are one tap. */
@Composable
fun FolderIntroDialog(onPick: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
                SpinningShape(MaterialTheme.colorScheme.primaryContainer, Modifier.size(64.dp))
                Icon(Icons.Rounded.FolderOpen, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        },
        title = { Text("Choose an export folder", textAlign = TextAlign.Center) },
        text = {
            Text(
                "Pick it once and every export lands there with a single tap. You can change it any time in Settings.",
                textAlign = TextAlign.Center,
            )
        },
        confirmButton = { TextButton(onClick = onPick) { Text("Choose folder") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Not now") } },
        modifier = Modifier,
    )
}


package com.example.musicplayer.presentation.settings

import androidx.compose.foundation.selection.toggleable
import com.example.musicplayer.BuildConfig
import com.example.musicplayer.navigation.TopLevelDestination
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.musicplayer.presentation.library.MainScreenTitle
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.tooling.preview.Preview
import com.example.musicplayer.domain.model.SelectedFolder
import com.example.musicplayer.ui.theme.DoReMeDoReDoTheme
import com.example.musicplayer.presentation.library.LibraryUiState
import com.example.musicplayer.presentation.library.LibraryViewModel
import com.example.musicplayer.presentation.library.TracksUiState
import com.example.musicplayer.presentation.library.rememberFolderPicker

@Composable
fun SettingsScreen(
    viewModel: LibraryViewModel,
    modifier: Modifier = Modifier,
) {
    val startupAnimation by viewModel.isStartupAnimationEnabled.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val tracksState by viewModel.tracksUiState.collectAsStateWithLifecycle()
    val isVolumeNormalizationEnabled by viewModel.isVolumeNormalizationEnabled.collectAsStateWithLifecycle()

    val selectFolder = rememberFolderPicker(remember(viewModel) { viewModel::onFolderSelected })

    SettingsContent(
        state = uiState,
        indexedTracks = (tracksState as? TracksUiState.Ready)?.totalTracks ?: 0,
        normalization = isVolumeNormalizationEnabled,
        startupAnimation = startupAnimation,
        onNormalizationChange = viewModel::setVolumeNormalizationEnabled,
        onStartupChange = viewModel::setStartupAnimationEnabled,
        selectFolder = selectFolder,
        clearFolder = viewModel::onClearFolder,
        rescan = viewModel::rescanCurrentFolder,
        modifier = modifier,
    )
}

@Composable
private fun SettingsContent(
    state: LibraryUiState,
    indexedTracks: Int,
    normalization: Boolean,
    startupAnimation: Boolean,
    onNormalizationChange: (Boolean) -> Unit,
    onStartupChange: (Boolean) -> Unit,
    selectFolder: () -> Unit,
    clearFolder: () -> Unit,
    rescan: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                MainScreenTitle(
                    destination = TopLevelDestination.SETTINGS,
                    modifier = Modifier.semantics(mergeDescendants = true) { heading() },
                )
                Text(
                    text = "Version ${BuildConfig.VERSION_NAME} · Build ${BuildConfig.VERSION_CODE}",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = colors.surfaceContainer),
            ) {
                SettingSwitch(
                    icon = Icons.Rounded.GraphicEq,
                    title = "Volume normalization",
                    description = "Use loudness tags to keep track volume consistent.",
                    checked = normalization,
                    onCheckedChange = onNormalizationChange,
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 20.dp),
                    color = colors.onSurface.copy(alpha = 0.1f),
                )
                SettingSwitch(
                    icon = Icons.Rounded.Animation,
                    title = "Startup animation",
                    description = "Show the animated logo when the app opens.",
                    checked = startupAnimation,
                    onCheckedChange = onStartupChange,
                )
            }

            FolderCard(state, selectFolder, clearFolder, rescan)
            if (state is LibraryUiState.Ready && !state.isScanning) {
                LibraryCard(state, indexedTracks)
            }
        }
    }
}

@Composable
private fun SettingSwitch(
    icon: ImageVector,
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(horizontal = 20.dp, vertical = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun FolderCard(
    state: LibraryUiState,
    selectFolder: () -> Unit,
    clearFolder: () -> Unit,
    rescan: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    SettingsCard(icon = Icons.Rounded.Folder, title = "Music folder") {
        val ready = state as? LibraryUiState.Ready
        val revoked = state as? LibraryUiState.FolderAccessRevoked
        val name = ready?.folder?.displayName ?: revoked?.displayName
        if (name != null) {
            Text(
                text = name,
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
        }
        Text(
            text = when (state) {
                LibraryUiState.Loading -> "Checking folder access…"
                LibraryUiState.NoFolderSelected -> "Choose the folder that contains your music."
                is LibraryUiState.FolderAccessRevoked -> "Access lost. Choose the folder again to restore your library."
                is LibraryUiState.Ready -> if (state.isScanning) "Scanning music folder…" else folderStatusLine(state)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = if (revoked != null || ready?.failure != null) colors.error else colors.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        if (state is LibraryUiState.Loading || ready?.isScanning == true) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (ready != null) {
                    Button(onClick = rescan) { Text("Rescan") }
                    OutlinedButton(onClick = selectFolder) { Text("Change folder") }
                } else {
                    Button(onClick = selectFolder) {
                        Text(if (revoked != null) "Choose Folder Again" else "Select Folder")
                    }
                    if (revoked != null) {
                        OutlinedButton(onClick = clearFolder) { Text("Clear Selection") }
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryCard(
    state: LibraryUiState.Ready,
    indexedTracks: Int,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val result = state.scanSummary
    val persistence = state.persistence

    SettingsCard(
        icon = Icons.Rounded.LibraryMusic,
        title = "Library",
        modifier = modifier,
    ) {
        StatLine(label = "Indexed tracks", value = indexedTracks.toString())

        result?.let { scan ->
            StatLine(label = "Audio files found", value = scan.audioFileCount.toString())
            StatLine(label = "Files scanned", value = scan.totalFilesScanned.toString())
            scan.warnings.forEach { warning ->
                Text(
                    text = warning,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
            }
        }

        persistence?.let { change ->
            Spacer(Modifier.height(12.dp))
            Text("Last update", style = MaterialTheme.typography.labelLarge)
            Text(
                style = MaterialTheme.typography.bodyMedium,
                text = "${change.added} new · ${change.updated} updated · ${change.removed} removed",
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = "Android can transfer your library index and settings during device setup. " +
                "They’re excluded from cloud backups. You may need to grant folder access again.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun SettingsCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainer),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = colors.primary,
                )

                Spacer(modifier = Modifier.width(10.dp))

                Text(
                    text = title,
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurfaceVariant,
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            content()
        }
    }
}

@Composable
private fun StatLine(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )

        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

private fun folderStatusLine(state: LibraryUiState.Ready): String {
    val failure = state.failure
    return when {
        failure != null -> "Last scan failed: ${failure.message}"
        state.scanSummary != null -> "Folder indexed and up to date"
        else -> "Folder ready"
    }
}

@Preview(widthDp = 390, heightDp = 820)
@Preview(widthDp = 320, heightDp = 760, fontScale = 1.4f)
@Composable
private fun SettingsPreview() {
    DoReMeDoReDoTheme {
        Surface {
            SettingsContent(
                state = LibraryUiState.Ready(SelectedFolder("preview", "Music")),
                indexedTracks = 1248,
                normalization = true,
                startupAnimation = false,
                onNormalizationChange = {},
                onStartupChange = {},
                selectFolder = {},
                clearFolder = {},
                rescan = {},
            )
        }
    }
}

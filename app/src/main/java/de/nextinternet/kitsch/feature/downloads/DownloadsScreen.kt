package de.nextinternet.kitsch.feature.downloads

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import de.nextinternet.kitsch.core.database.DownloadTaskEntity
import de.nextinternet.kitsch.core.designsystem.SmoothCollapsingTopAppBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun DownloadsScreen(
    onGameClick: (url: String, gameId: Long, title: String, coverUrl: String?) -> Unit,
    onRequestUnknownSources: () -> Unit,
    viewModel: DownloadsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var showClearConfirmDialog by remember { mutableStateOf(false) }

    val hasActiveDownloads = uiState.tasks.any { task ->
        task.status == "QUEUED" ||
            task.status == "RESOLVING" ||
            task.status == "DOWNLOADING" ||
            task.status == "PAUSED" ||
            task.status == "UNPACKING" ||
            task.status == "INSTALLING"
    }
    val hasPendingInstalls by produceState(
        initialValue = false,
        key1 = uiState.tasks
    ) {
        val completedPaths = uiState.tasks
            .asSequence()
            .filter { it.status == "COMPLETED" }
            .mapNotNull { it.apkFilePath?.takeIf { path -> path.isNotBlank() } }
            .toList()
        value = if (completedPaths.isEmpty()) {
            false
        } else {
            withContext(Dispatchers.IO) {
                completedPaths.any { File(it).exists() }
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.effects.collect { effect ->
            when (effect) {
                DownloadsEffect.RequestUnknownSourcesPermission -> onRequestUnknownSources()
            }
        }
    }

    LaunchedEffect(uiState.snackbarMessage) {
        val msg = uiState.snackbarMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.onEvent(DownloadsUiEvent.ClearSnackbar)
        }
    }

    if (showClearConfirmDialog) {
        val warningText = when {
            hasActiveDownloads && hasPendingInstalls ->
                "This will cancel active downloads, delete downloaded files that haven't been installed yet, and clear the downloads list."
            hasActiveDownloads ->
                "This will cancel active downloads and remove all items from the downloads list."
            else ->
                "This will delete downloaded files that haven't been installed yet and clear the downloads list."
        }
        AlertDialog(
            onDismissRequest = { showClearConfirmDialog = false },
            title = { Text("Clear all downloads?") },
            text = { Text(warningText) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearConfirmDialog = false
                        viewModel.onEvent(DownloadsUiEvent.ClearAll)
                    }
                ) {
                    Text("Clear all")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirmDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            AnimatedVisibility(
                visible = uiState.tasks.isNotEmpty(),
                enter = scaleIn() + fadeIn(),
                exit = scaleOut() + fadeOut()
            ) {
                ExtendedFloatingActionButton(
                    onClick = {
                        if (hasActiveDownloads || hasPendingInstalls) {
                            showClearConfirmDialog = true
                        } else {
                            viewModel.onEvent(DownloadsUiEvent.ClearAll)
                        }
                    },
                    icon = { Icon(Icons.Default.DeleteSweep, contentDescription = null) },
                    text = { Text("Clear all") }
                )
            }
        },
        topBar = {
            val subtitleText = uiState.tasks.takeIf { it.isNotEmpty() }?.let { "${it.size} items" }
            SmoothCollapsingTopAppBar(
                title = "Downloads",
                subtitle = subtitleText,
                scrollBehavior = scrollBehavior
            )
        }
    ) { innerPadding ->
        if (uiState.tasks.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = innerPadding.calculateTopPadding())
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No downloads yet.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = innerPadding.calculateTopPadding() + 8.dp,
                    bottom = 88.dp
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(uiState.tasks, key = { it.workId }) { task ->
                    DownloadTaskCard(
                        task = task,
                        onClick = {
                            if (task.gameUrl.isNotBlank()) {
                                onGameClick(task.gameUrl, task.gameId, task.title, task.coverUrl)
                            }
                        },
                        onInstall = { viewModel.onEvent(DownloadsUiEvent.InstallTask(task)) },
                        onPause = { viewModel.onEvent(DownloadsUiEvent.PauseTask(task.workId)) },
                        onResume = { viewModel.onEvent(DownloadsUiEvent.ResumeTask(task)) },
                        onCancel = { viewModel.onEvent(DownloadsUiEvent.CancelTask(task.workId)) },
                        onRemove = { viewModel.onEvent(DownloadsUiEvent.RemoveTask(task.workId)) },
                        modifier = Modifier.animateItem()
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DownloadTaskCard(
    task: DownloadTaskEntity,
    onClick: () -> Unit,
    onInstall: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isInProgress = task.status == "QUEUED" ||
        task.status == "RESOLVING" ||
        task.status == "DOWNLOADING" ||
        task.status == "PAUSED" ||
        task.status == "UNPACKING" ||
        task.status == "INSTALLING"
    val apkExists by produceState(
        initialValue = false,
        key1 = task.apkFilePath,
        key2 = task.status
    ) {
        val path = task.apkFilePath
        value = if (path.isNullOrBlank()) {
            false
        } else {
            withContext(Dispatchers.IO) { File(path).exists() }
        }
    }

    Card(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .padding(16.dp)
                .animateContentSize(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMedium
                    )
                ),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AsyncImage(
                    model = task.coverUrl,
                    contentDescription = task.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(64.dp, 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = task.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = task.filename,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!isInProgress) {
                    IconButton(onClick = onRemove) {
                        Icon(Icons.Default.Delete, contentDescription = "Remove download")
                    }
                }
            }

            if (isInProgress) {
                DownloadProgressSection(
                    status = task.status,
                    bytesDownloaded = task.bytesDownloaded,
                    totalBytes = task.totalBytes,
                    statusMessage = task.errorMessage,
                    onPause = onPause,
                    onResume = onResume,
                    onCancel = onCancel
                )
            } else if (task.status == "INSTALLED") {
                Text(
                    text = "Installed",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else if (task.status == "COMPLETED" && apkExists) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Ready to install (${formatMegabytes(task.totalBytes)})",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    Button(onClick = onInstall) {
                        Icon(Icons.Default.InstallMobile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Install")
                    }
                }
            } else if (task.status == "COMPLETED") {
                Text(
                    text = "Installed / cleaned up",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = task.errorMessage ?: task.status,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.weight(1f)
                    )
                    if (task.status == "FAILED" || task.status == "CANCELLED") {
                        FilledTonalButton(onClick = onResume) {
                            Icon(
                                Icons.Default.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Retry")
                        }
                    }
                }
            }
        }
    }
}

private fun formatMegabytes(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return "${"%.1f".format(mb)} MB"
}

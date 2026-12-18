package de.nextinternet.kitsch.feature.navigation

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.nextinternet.kitsch.data.update.AppReleaseInfo
import de.nextinternet.kitsch.data.update.AppUpdateState
import java.util.Locale

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AppUpdateDialog(
    state: AppUpdateState,
    currentVersion: String,
    canInstallUnknownApps: Boolean,
    onDownloadUpdate: (AppReleaseInfo) -> Unit,
    onInstallUpdate: () -> Unit,
    onCancelDownload: () -> Unit,
    onRequestUnknownSources: () -> Unit,
    onOpenReleasePage: (String) -> Unit,
    onSkipVersion: () -> Unit,
    onDismiss: () -> Unit
) {
    val release = when (state) {
        is AppUpdateState.UpdateAvailable -> state.release
        is AppUpdateState.Downloading -> state.release
        is AppUpdateState.ReadyToInstall -> state.release
        is AppUpdateState.Installing -> state.release
        is AppUpdateState.Error -> state.release
        else -> null
    } ?: return

    val titleText = when (state) {
        is AppUpdateState.Downloading -> "Downloading update"
        is AppUpdateState.ReadyToInstall -> "Ready to install"
        is AppUpdateState.Installing -> "Installing update"
        is AppUpdateState.Error -> "Update failed"
        else -> "Update available"
    }

    val versionSummary = buildString {
        append("v$currentVersion → ${release.versionTag}")
        if (release.apkSizeBytes > 0L) {
            append(" · ")
            append(formatMb(release.apkSizeBytes))
        }
    }

    AlertDialog(
        onDismissRequest = {
            if (state !is AppUpdateState.Downloading && state !is AppUpdateState.Installing) {
                onDismiss()
            }
        },
        icon = {
            Icon(
                imageVector = Icons.Default.SystemUpdate,
                contentDescription = null
            )
        },
        title = { Text(titleText) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = versionSummary,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )

                if (release.releaseNotes.isNotBlank() && state !is AppUpdateState.Error) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 200.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .verticalScroll(rememberScrollState())
                                .padding(12.dp)
                        ) {
                            Text(
                                text = release.releaseNotes,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                when (state) {
                    is AppUpdateState.Downloading -> {
                        val animatedProgress by animateFloatAsState(
                            targetValue = state.progress,
                            label = "appUpdateProgress"
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (state.totalBytes > 0L) {
                                LinearWavyProgressIndicator(
                                    progress = { animatedProgress },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text(
                                    text = "${formatMb(state.downloadedBytes)} / ${formatMb(state.totalBytes)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
                                Text(
                                    text = formatMb(state.downloadedBytes),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    is AppUpdateState.ReadyToInstall -> {
                        if (!canInstallUnknownApps) {
                            Text(
                                text = "Allow Kitsch to install unknown apps to finish updating.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    is AppUpdateState.Installing -> {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text(
                                text = "Opening system installer…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    is AppUpdateState.Error -> {
                        Text(
                            text = state.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    else -> Unit
                }

                if (state is AppUpdateState.UpdateAvailable) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Start
                    ) {
                        TextButton(onClick = onSkipVersion) {
                            Text("Skip this version")
                        }
                    }
                } else {
                    Spacer(modifier = Modifier.height(0.dp))
                }
            }
        },
        confirmButton = {
            when (state) {
                is AppUpdateState.UpdateAvailable -> {
                    if (!release.apkDownloadUrl.isNullOrBlank()) {
                        Button(onClick = { onDownloadUpdate(release) }) {
                            Text("Update")
                        }
                    } else if (release.releaseUrl.isNotBlank()) {
                        Button(onClick = {
                            onOpenReleasePage(release.releaseUrl)
                            onDismiss()
                        }) {
                            Text("Open release")
                        }
                    }
                }

                is AppUpdateState.ReadyToInstall -> {
                    if (canInstallUnknownApps) {
                        Button(onClick = onInstallUpdate) {
                            Text("Install")
                        }
                    } else {
                        Button(onClick = onRequestUnknownSources) {
                            Text("Allow installs")
                        }
                    }
                }

                is AppUpdateState.Error -> {
                    if (!release.apkDownloadUrl.isNullOrBlank()) {
                        Button(onClick = { onDownloadUpdate(release) }) {
                            Text("Retry")
                        }
                    } else if (release.releaseUrl.isNotBlank()) {
                        Button(onClick = {
                            onOpenReleasePage(release.releaseUrl)
                            onDismiss()
                        }) {
                            Text("Open release")
                        }
                    }
                }

                else -> Unit
            }
        },
        dismissButton = {
            when (state) {
                is AppUpdateState.Downloading -> {
                    TextButton(onClick = onCancelDownload) {
                        Text("Cancel")
                    }
                }

                is AppUpdateState.Installing -> Unit

                else -> {
                    TextButton(onClick = onDismiss) {
                        Text(if (state is AppUpdateState.Error) "Close" else "Later")
                    }
                }
            }
        }
    )
}

internal fun formatMb(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.1f MB", mb)
}

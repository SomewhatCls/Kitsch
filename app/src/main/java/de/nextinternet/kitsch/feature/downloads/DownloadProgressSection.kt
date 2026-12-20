package de.nextinternet.kitsch.feature.downloads

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Shared Material 3 Expressive download progress indicator, status label, and
 * pause/resume/cancel controls used by both the Downloads tab and the Game Detail screen.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DownloadProgressSection(
    status: String,
    bytesDownloaded: Long,
    totalBytes: Long,
    modifier: Modifier = Modifier,
    statusMessage: String? = null,
    onPause: (() -> Unit)? = null,
    onResume: (() -> Unit)? = null,
    onCancel: (() -> Unit)? = null
) {
    val isPausable = status == "DOWNLOADING" || status == "QUEUED" || status == "RESOLVING"
    val isCancellable = isPausable || status == "PAUSED"
    val determinateProgress = if (totalBytes > 0L) {
        (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
    } else {
        null
    }

    val statusLabel = when (status) {
        "UNPACKING" -> "Unpacking archive..."
        "INSTALLING" -> "Preparing install..."
        "QUEUED" -> "Queued"
        "RESOLVING" -> "Starting download..."
        "PAUSED" -> {
            val prefix = when {
                totalBytes > 0L -> "${formatDownloadMegabytes(bytesDownloaded)} / ${formatDownloadMegabytes(totalBytes)} · "
                bytesDownloaded > 0L -> "${formatDownloadMegabytes(bytesDownloaded)} · "
                else -> ""
            }
            "$prefix${statusMessage ?: "Paused"}"
        }
        "DOWNLOADING" -> when {
            totalBytes > 0L -> "${formatDownloadMegabytes(bytesDownloaded)} / ${formatDownloadMegabytes(totalBytes)}"
            bytesDownloaded > 0L -> formatDownloadMegabytes(bytesDownloaded)
            else -> "Starting download..."
        }
        else -> statusMessage ?: "Starting download..."
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 32.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = statusLabel,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            AnimatedVisibility(
                visible = (status == "PAUSED" && onResume != null) || (isPausable && onPause != null),
                enter = fadeIn(tween(200)) +
                    expandHorizontally(tween(240, easing = FastOutSlowInEasing)),
                exit = fadeOut(tween(160)) +
                    shrinkHorizontally(tween(240, easing = FastOutSlowInEasing))
            ) {
                val isPaused = status == "PAUSED"
                FilledTonalIconButton(
                    onClick = { if (isPaused) onResume?.invoke() else onPause?.invoke() },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                        contentDescription = if (isPaused) "Resume download" else "Pause download",
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            AnimatedVisibility(
                visible = isCancellable && onCancel != null,
                enter = fadeIn(tween(200)) +
                    expandHorizontally(tween(240, easing = FastOutSlowInEasing)),
                exit = fadeOut(tween(160)) +
                    shrinkHorizontally(tween(240, easing = FastOutSlowInEasing))
            ) {
                IconButton(
                    onClick = { onCancel?.invoke() },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Cancel download",
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        when {
            status == "DOWNLOADING" && determinateProgress != null -> {
                val smoothProgress by animateFloatAsState(
                    targetValue = determinateProgress,
                    animationSpec = tween(durationMillis = 450, easing = LinearEasing),
                    label = "unifiedDownloadProgress"
                )
                LinearWavyProgressIndicator(
                    progress = { smoothProgress },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            status == "PAUSED" -> {
                LinearProgressIndicator(
                    progress = { determinateProgress ?: 0f },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            status == "QUEUED" -> {
                LinearProgressIndicator(
                    progress = { 0f },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            else -> {
                LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

internal fun formatDownloadMegabytes(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return "${"%.1f".format(mb)} MB"
}

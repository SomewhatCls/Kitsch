package com.example.kitsch.core.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp

/**
 * A collapsing top app bar that smoothly scales and repositions a single title
 * (instead of crossfading between separate expanded and collapsed titles) while
 * matching the screen's background color.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmoothCollapsingTopAppBar(
    title: String,
    scrollBehavior: TopAppBarScrollBehavior,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    navigationIcon: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    collapsedEndPadding: Dp = 16.dp,
    expandedHeight: Dp = if (subtitle != null) 124.dp else 112.dp,
    collapsedHeight: Dp = 64.dp,
    expandedTitleFontSize: TextUnit = 30.sp,
    collapsedTitleFontSize: TextUnit = 20.sp,
    maxLinesExpanded: Int = 1,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    contentColor: Color = MaterialTheme.colorScheme.onSurface
) {
    val density = LocalDensity.current
    val heightOffsetLimit = with(density) { -(expandedHeight - collapsedHeight).toPx() }

    SideEffect {
        if (scrollBehavior.state.heightOffsetLimit != heightOffsetLimit) {
            scrollBehavior.state.heightOffsetLimit = heightOffsetLimit
        }
    }

    val fraction = scrollBehavior.state.collapsedFraction.coerceIn(0f, 1f)
    val currentHeight = lerp(expandedHeight, collapsedHeight, fraction)
    val titleFontSize = lerp(expandedTitleFontSize, collapsedTitleFontSize, fraction)
    val titleLineHeight = lerp(
        expandedTitleFontSize * 1.2f,
        collapsedTitleFontSize * 1.2f,
        fraction
    )
    val subtitleFontSize = lerp(14.sp, 12.sp, fraction)
    val startPadding = lerp(16.dp, if (navigationIcon != null) 56.dp else 16.dp, fraction)
    val endPadding = lerp(16.dp, collapsedEndPadding, fraction)
    val bottomPadding = lerp(12.dp, 0.dp, fraction)
    val verticalBias = 1f - fraction

    Surface(
        color = containerColor,
        contentColor = contentColor,
        modifier = modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .windowInsetsPadding(TopAppBarDefaults.windowInsets)
                .fillMaxWidth()
                .height(currentHeight)
        ) {
            // Pinned top row for navigation icon and action buttons
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(collapsedHeight)
                    .padding(horizontal = 4.dp)
                    .align(Alignment.TopCenter),
                verticalAlignment = Alignment.CenterVertically
            ) {
                navigationIcon?.invoke()
                Spacer(modifier = Modifier.weight(1f))
                actions()
            }

            // Single smoothly scaling and translating title + optional subtitle
            Column(
                modifier = Modifier
                    .align(BiasAlignment(horizontalBias = -1f, verticalBias = verticalBias))
                    .fillMaxWidth()
                    .padding(
                        start = startPadding,
                        end = endPadding,
                        bottom = bottomPadding
                    )
            ) {
                Text(
                    text = title,
                    fontSize = titleFontSize,
                    lineHeight = titleLineHeight,
                    fontWeight = FontWeight.Normal,
                    color = contentColor,
                    maxLines = if (fraction > 0.5f) 1 else maxLinesExpanded,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        fontSize = subtitleFontSize,
                        lineHeight = subtitleFontSize * 1.3f,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

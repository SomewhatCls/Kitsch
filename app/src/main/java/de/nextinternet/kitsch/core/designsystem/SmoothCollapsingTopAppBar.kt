package de.nextinternet.kitsch.core.designsystem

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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import kotlin.math.roundToInt

/**
 * A collapsing top app bar that smoothly scales and repositions a single title
 * using Layout-phase sizing and Draw-phase GPU transforms (zero recompositions
 * and zero text re-layouts per scroll frame) while matching the screen background.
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
    val expandedHeightPx = with(density) { expandedHeight.toPx() }
    val collapsedHeightPx = with(density) { collapsedHeight.toPx() }
    val heightOffsetLimit = -(expandedHeightPx - collapsedHeightPx)
    val startExpandedPx = with(density) { 16.dp.toPx() }
    val startCollapsedPx = with(density) { (if (navigationIcon != null) 56.dp else 16.dp).toPx() }
    val bottomExpandedPx = with(density) { 12.dp.toPx() }
    val collapsedScale = (collapsedTitleFontSize.value / expandedTitleFontSize.value).coerceIn(0.4f, 1f)

    SideEffect {
        if (scrollBehavior.state.heightOffsetLimit != heightOffsetLimit) {
            scrollBehavior.state.heightOffsetLimit = heightOffsetLimit
        }
    }

    Surface(
        color = containerColor,
        contentColor = contentColor,
        modifier = modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .windowInsetsPadding(TopAppBarDefaults.windowInsets)
                .fillMaxWidth()
                .layout { measurable, constraints ->
                    val currentHeightPx = (expandedHeightPx + scrollBehavior.state.heightOffset)
                        .roundToInt()
                        .coerceIn(collapsedHeightPx.roundToInt(), expandedHeightPx.roundToInt())
                    val placeable = measurable.measure(
                        constraints.copy(
                            minHeight = currentHeightPx,
                            maxHeight = currentHeightPx
                        )
                    )
                    layout(placeable.width, currentHeightPx) {
                        placeable.placeRelative(0, 0)
                    }
                }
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

            // Single title + optional subtitle scaled & translated purely in the Draw phase
            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .padding(end = collapsedEndPadding)
                    .graphicsLayer {
                        val fraction = scrollBehavior.state.collapsedFraction.coerceIn(0f, 1f)
                        val scale = lerp(1f, collapsedScale, fraction)
                        transformOrigin = TransformOrigin(0f, 0.5f)
                        scaleX = scale
                        scaleY = scale
                        translationX = lerp(startExpandedPx, startCollapsedPx, fraction)
                        val expandedY = (expandedHeightPx - bottomExpandedPx - size.height).coerceAtLeast(0f)
                        val collapsedY = (collapsedHeightPx - size.height) / 2f
                        translationY = lerp(expandedY, collapsedY, fraction)
                    }
            ) {
                Text(
                    text = title,
                    fontSize = expandedTitleFontSize,
                    lineHeight = expandedTitleFontSize * 1.2f,
                    fontWeight = FontWeight.Normal,
                    color = contentColor,
                    maxLines = maxLinesExpanded,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        fontSize = 14.sp,
                        lineHeight = 18.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

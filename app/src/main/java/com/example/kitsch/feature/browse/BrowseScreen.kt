package com.example.kitsch.feature.browse

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberSearchBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.example.kitsch.domain.model.AndroidTag
import com.example.kitsch.domain.model.BrowseSort
import com.example.kitsch.domain.model.GameSummary
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class
)
@Composable
fun BrowseScreen(
    externalTagFilter: String? = null,
    onConsumeExternalTag: () -> Unit = {},
    resetToDefault: Boolean = false,
    onConsumeReset: () -> Unit = {},
    onGameClick: (GameSummary) -> Unit,
    viewModel: BrowseViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val searchFieldState = rememberTextFieldState(initialText = uiState.searchQuery)
    val searchBarState = rememberSearchBarState()
    val pullToRefreshState = rememberPullToRefreshState()
    val gridState = rememberLazyGridState()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val coroutineScope = rememberCoroutineScope()
    val showScrollToTop by remember {
        derivedStateOf {
            gridState.firstVisibleItemIndex > 1 || gridState.firstVisibleItemScrollOffset > 300
        }
    }
    val resetScroll: () -> Unit = {
        scrollBehavior.state.heightOffset = 0f
        coroutineScope.launch { gridState.scrollToItem(0) }
    }

    LaunchedEffect(resetToDefault) {
        if (resetToDefault) {
            onConsumeReset()
            searchFieldState.clearText()
            viewModel.onEvent(BrowseUiEvent.ResetToDefault)
            resetScroll()
        }
    }

    LaunchedEffect(externalTagFilter) {
        if (!externalTagFilter.isNullOrBlank()) {
            searchFieldState.clearText()
            viewModel.onEvent(BrowseUiEvent.SetSingleTag(externalTagFilter))
            onConsumeExternalTag()
            resetScroll()
        }
    }

    LaunchedEffect(searchFieldState) {
        snapshotFlow { searchFieldState.text.toString() }
            .distinctUntilChanged()
            .collect { text ->
                if (text.trim() != uiState.searchQuery) {
                    resetScroll()
                }
                viewModel.onEvent(BrowseUiEvent.SearchQueryChanged(text))
            }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        floatingActionButton = {
            AnimatedVisibility(
                visible = showScrollToTop,
                enter = scaleIn() + fadeIn(),
                exit = scaleOut() + fadeOut()
            ) {
                FloatingActionButton(
                    onClick = {
                        coroutineScope.launch {
                            gridState.animateScrollToItem(0)
                            scrollBehavior.state.heightOffset = 0f
                        }
                    },
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                ) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowUp,
                        contentDescription = "Scroll to top"
                    )
                }
            }
        },
        topBar = {
            MediumFlexibleTopAppBar(
                title = { Text("Discover") },
                scrollBehavior = scrollBehavior
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding())
        ) {
            // M3E filled pill Search Bar using TextFieldState
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                SearchBarDefaults.InputField(
                    textFieldState = searchFieldState,
                    searchBarState = searchBarState,
                    onSearch = { viewModel.onEvent(BrowseUiEvent.SearchQueryChanged(it)) },
                    placeholder = { Text("Search games...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (searchFieldState.text.isNotEmpty()) {
                                IconButton(onClick = { searchFieldState.clearText() }) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear search")
                                }
                            }
                            IconButton(onClick = { viewModel.onEvent(BrowseUiEvent.OpenTagSheet) }) {
                                Icon(
                                    imageVector = Icons.Default.Tune,
                                    contentDescription = "Filter by tag",
                                    tint = if (uiState.selectedTags.isNotEmpty()) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // M3E Connected ButtonGroup for sort options
            val sorts = listOf(
                BrowseSort.POPULAR,
                BrowseSort.NEWEST,
                BrowseSort.FREE,
                BrowseSort.ON_SALE
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                verticalAlignment = Alignment.CenterVertically
            ) {
                sorts.forEachIndexed { index, sort ->
                    val shapes = when (index) {
                        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                        sorts.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                    }
                    ToggleButton(
                        checked = uiState.selectedSort == sort && uiState.selectedTags.isEmpty() && !uiState.isSearching,
                        onCheckedChange = { checked ->
                            if (checked) {
                                searchFieldState.clearText()
                                viewModel.onEvent(BrowseUiEvent.SelectSort(sort))
                                resetScroll()
                            }
                        },
                        shapes = shapes,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = sort.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (uiState.selectedTags.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    uiState.selectedTags.forEach { tagSlug ->
                        val label = AndroidTag.PopularTags
                            .firstOrNull { it.slug == tagSlug }?.label
                            ?: "#$tagSlug"
                        InputChip(
                            selected = true,
                            onClick = {
                                viewModel.onEvent(BrowseUiEvent.ToggleTag(tagSlug))
                                resetScroll()
                            },
                            label = { Text(label) },
                            trailingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Remove $label",
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        )
                    }
                }
            }

            PullToRefreshBox(
                isRefreshing = uiState.isRefreshing,
                onRefresh = { viewModel.onEvent(BrowseUiEvent.Refresh) },
                state = pullToRefreshState,
                indicator = {
                    PullToRefreshDefaults.LoadingIndicator(
                        state = pullToRefreshState,
                        isRefreshing = uiState.isRefreshing,
                        modifier = Modifier.align(Alignment.TopCenter)
                    )
                },
                modifier = Modifier.fillMaxSize()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .nestedScroll(scrollBehavior.nestedScrollConnection)
                ) {
                when {
                    uiState.isLoading && uiState.games.isEmpty() -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            ContainedLoadingIndicator()
                        }
                    }
                    uiState.errorMessage != null && uiState.games.isEmpty() -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = uiState.errorMessage.orEmpty(),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.error
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Button(onClick = { viewModel.onEvent(BrowseUiEvent.Refresh) }) {
                                Text("Retry")
                            }
                        }
                    }
                    uiState.games.isEmpty() -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (uiState.isSearching) {
                                    "No Android games found for \"${uiState.searchQuery}\""
                                } else {
                                    "No games found"
                                },
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    else -> {
                        LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Adaptive(minSize = 172.dp),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = 8.dp,
                                bottom = 88.dp
                            ),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            itemsIndexed(
                                items = uiState.games,
                                key = { index, item -> "${item.url}_$index" }
                            ) { index, game ->
                                if (index >= uiState.games.lastIndex - 4 && uiState.hasMorePages) {
                                    LaunchedEffect(index, uiState.currentPage) {
                                        viewModel.onEvent(BrowseUiEvent.LoadNextPage)
                                    }
                                }
                                GameGridCard(
                                    game = game,
                                    isInstalled = uiState.isInstalled(game),
                                    isOwned = uiState.isOwned(game),
                                    onClick = { onGameClick(game) }
                                )
                            }

                            if (uiState.isLoadingMore) {
                                item(span = { GridItemSpan(maxLineSpan) }) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(16.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        LoadingIndicator()
                                    }
                                }
                            }
                        }
                    }
                }
                }
            }
        }
    }

    if (uiState.showTagSheet) {
        val tagFilterState = rememberTextFieldState()
        val rawTagInput = tagFilterState.text.toString().trim()
        val customSlug = rawTagInput
            .lowercase()
            .removePrefix("#")
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
        val availableTags = if (uiState.allowNsfwContent) {
            (AndroidTag.PopularTags + AndroidTag("nsfw", "NSFW"))
                .sortedBy { it.label.lowercase() }
        } else {
            AndroidTag.PopularTags
        }
        val filteredTags = if (rawTagInput.isBlank()) {
            availableTags
        } else {
            availableTags.filter {
                it.label.contains(rawTagInput, ignoreCase = true) ||
                    it.slug.contains(customSlug, ignoreCase = true)
            }
        }
        val toggleTag: (String) -> Unit = { slug ->
            searchFieldState.clearText()
            viewModel.onEvent(BrowseUiEvent.ToggleTag(slug))
            resetScroll()
        }
        val sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.PartiallyExpanded, SheetValue.Expanded)
        )

        ModalBottomSheet(
            onDismissRequest = { viewModel.onEvent(BrowseUiEvent.DismissTagSheet) },
            sheetState = sheetState,
            dragHandle = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        modifier = Modifier.size(width = 32.dp, height = 4.dp),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                    ) {}
                }
            }
        ) {
            val density = LocalDensity.current
            val isImeVisible = WindowInsets.ime.getBottom(density) > 0
            LaunchedEffect(isImeVisible) {
                if (isImeVisible) {
                    sheetState.expand()
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.88f)
                    .imePadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Tags",
                    style = MaterialTheme.typography.titleLargeEmphasized
                )
                OutlinedTextField(
                    state = tagFilterState,
                    placeholder = { Text("Enter any tag...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (rawTagInput.isNotEmpty()) {
                            IconButton(onClick = { tagFilterState.clearText() }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear")
                            }
                        }
                    },
                    lineLimits = TextFieldLineLimits.SingleLine,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    onKeyboardAction = {
                        if (customSlug.isNotBlank()) {
                            toggleTag(customSlug)
                            tagFilterState.clearText()
                        }
                    },
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth()
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                ) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val activeTags = uiState.selectedTags
                        activeTags.forEach { activeTag ->
                            val activeLabel = availableTags
                                .firstOrNull { it.slug == activeTag }?.label
                                ?: "#$activeTag"
                            FilterChip(
                                selected = true,
                                onClick = { toggleTag(activeTag) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                label = { Text(activeLabel) }
                            )
                        }
                        if (customSlug.isNotBlank() &&
                            customSlug !in activeTags &&
                            filteredTags.none { it.slug == customSlug }
                        ) {
                            FilterChip(
                                selected = false,
                                onClick = {
                                    toggleTag(customSlug)
                                    tagFilterState.clearText()
                                },
                                label = { Text("#$customSlug") }
                            )
                        }
                        filteredTags
                            .filter { it.slug !in activeTags }
                            .forEach { tag ->
                                FilterChip(
                                    selected = false,
                                    onClick = { toggleTag(tag.slug) },
                                    label = { Text(tag.label) }
                                )
                            }
                    }
                }
            }
        }
    }
}

@Composable
private fun GameGridCard(
    game: GameSummary,
    isInstalled: Boolean,
    isOwned: Boolean,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.26f)
            ) {
                AsyncImage(
                    model = game.coverUrl,
                    contentDescription = game.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                )
                if (isInstalled || isOwned) {
                    Surface(
                        color = if (isInstalled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer
                        },
                        contentColor = if (isInstalled) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        },
                        shape = CircleShape,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = if (isInstalled) Icons.Default.CheckCircle else Icons.Default.Check,
                                contentDescription = null,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = if (isInstalled) "Installed" else "Owned",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }
                Surface(
                    color = when {
                        game.isOnSale -> MaterialTheme.colorScheme.tertiaryContainer
                        game.isFree -> MaterialTheme.colorScheme.secondaryContainer
                        else -> MaterialTheme.colorScheme.primaryContainer
                    },
                    contentColor = when {
                        game.isOnSale -> MaterialTheme.colorScheme.onTertiaryContainer
                        game.isFree -> MaterialTheme.colorScheme.onSecondaryContainer
                        else -> MaterialTheme.colorScheme.onPrimaryContainer
                    },
                    shape = CircleShape,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                ) {
                    Text(
                        text = game.priceLabel,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = game.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (game.author.isNotBlank()) {
                    Text(
                        text = game.author,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

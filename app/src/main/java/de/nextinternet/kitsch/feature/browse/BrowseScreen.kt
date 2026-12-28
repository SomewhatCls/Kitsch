package de.nextinternet.kitsch.feature.browse

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import de.nextinternet.kitsch.core.designsystem.SmoothCollapsingTopAppBar
import de.nextinternet.kitsch.domain.model.AndroidTag
import de.nextinternet.kitsch.domain.model.BrowsePriceFilter
import de.nextinternet.kitsch.domain.model.BrowseSort
import de.nextinternet.kitsch.domain.model.GameSummary
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.abs

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class
)
@Composable
fun BrowseScreen(
    isTopEntry: Boolean = true,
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
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val orientation = LocalConfiguration.current.orientation
    var searchFocusEnabled by remember { mutableStateOf(false) }

    LaunchedEffect(orientation) {
        searchFocusEnabled = false
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
    }
    val pullToRefreshState = rememberPullToRefreshState()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val coroutineScope = rememberCoroutineScope()

    val sorts = remember {
        listOf(
            BrowseSort.POPULAR,
            BrowseSort.NEWEST,
            BrowseSort.FREE,
            BrowseSort.ON_SALE
        )
    }
    val isCategoryMode = uiState.isCategoryMode
    val pagerState = rememberPagerState(
        initialPage = sorts.indexOf(uiState.selectedSort).coerceAtLeast(0),
        pageCount = { sorts.size }
    )
    val popularGridState = rememberLazyGridState()
    val newestGridState = rememberLazyGridState()
    val freeGridState = rememberLazyGridState()
    val onSaleGridState = rememberLazyGridState()
    val filteredGridState = rememberLazyGridState()

    fun gridStateFor(sort: BrowseSort): LazyGridState = when (sort) {
        BrowseSort.POPULAR -> popularGridState
        BrowseSort.NEWEST -> newestGridState
        BrowseSort.FREE -> freeGridState
        BrowseSort.ON_SALE -> onSaleGridState
        else -> popularGridState
    }

    val activeGridState = if (isCategoryMode) gridStateFor(uiState.selectedSort) else filteredGridState

    val showScrollToTop by remember(activeGridState) {
        derivedStateOf {
            activeGridState.firstVisibleItemIndex > 0 || activeGridState.firstVisibleItemScrollOffset > 300
        }
    }

    val scrollToTopSmooth: (LazyGridState) -> Unit = { targetGridState ->
        coroutineScope.launch {
            launch { targetGridState.animateScrollToItem(0) }
            launch {
                animate(
                    initialValue = scrollBehavior.state.heightOffset,
                    targetValue = 0f,
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow)
                ) { value, _ ->
                    scrollBehavior.state.heightOffset = value
                }
            }
        }
    }

    val resetFilteredScroll: () -> Unit = {
        scrollBehavior.state.heightOffset = 0f
        coroutineScope.launch { filteredGridState.scrollToItem(0) }
    }

    BackHandler(enabled = isTopEntry && (uiState.isSearching || uiState.hasActiveFilters)) {
        if (uiState.isSearching) {
            searchFocusEnabled = false
            focusManager.clearFocus()
            keyboardController?.hide()
            searchFieldState.clearText()
            viewModel.onEvent(BrowseUiEvent.SearchQueryChanged(""))
            resetFilteredScroll()
        } else if (uiState.hasActiveFilters) {
            viewModel.onEvent(BrowseUiEvent.ClearFilters)
            resetFilteredScroll()
        }
    }

    var pendingProgrammaticPage by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(pagerState, isCategoryMode) {
        if (!isCategoryMode) return@LaunchedEffect
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .drop(1)
            .collectLatest { page ->
                val pending = pendingProgrammaticPage
                if (pending != null && pending != page) return@collectLatest
                val targetSort = sorts[page]
                if (uiState.selectedSort != targetSort) {
                    viewModel.onEvent(BrowseUiEvent.SelectSort(targetSort))
                }
                val destGrid = gridStateFor(targetSort)
                val limit = scrollBehavior.state.heightOffsetLimit
                val targetOffset = if (destGrid.firstVisibleItemIndex > 0) {
                    limit
                } else {
                    (-destGrid.firstVisibleItemScrollOffset.toFloat()).coerceIn(limit, 0f)
                }
                if (abs(scrollBehavior.state.heightOffset - targetOffset) > 0.5f) {
                    animate(
                        initialValue = scrollBehavior.state.heightOffset,
                        targetValue = targetOffset,
                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow)
                    ) { value, _ ->
                        scrollBehavior.state.heightOffset = value
                    }
                }
            }
    }

    LaunchedEffect(uiState.selectedSort, isCategoryMode) {
        if (isCategoryMode) {
            val targetPage = sorts.indexOf(uiState.selectedSort)
            if (targetPage >= 0 &&
                (pagerState.currentPage != targetPage || pagerState.currentPageOffsetFraction != 0f)
            ) {
                pendingProgrammaticPage = targetPage
                try {
                    pagerState.animateScrollToPage(targetPage)
                } finally {
                    if (pendingProgrammaticPage == targetPage) {
                        pendingProgrammaticPage = null
                    }
                }
            } else {
                pendingProgrammaticPage = null
            }
        } else {
            pendingProgrammaticPage = null
        }
    }

    LaunchedEffect(resetToDefault) {
        if (resetToDefault) {
            onConsumeReset()
            searchFieldState.clearText()
            pendingProgrammaticPage = 0
            viewModel.onEvent(BrowseUiEvent.ResetToDefault)
            if (pagerState.currentPage != 0 || pagerState.currentPageOffsetFraction != 0f) {
                pagerState.animateScrollToPage(0)
            }
            pendingProgrammaticPage = null
            scrollToTopSmooth(popularGridState)
        }
    }

    LaunchedEffect(externalTagFilter) {
        if (!externalTagFilter.isNullOrBlank()) {
            searchFieldState.clearText()
            viewModel.onEvent(BrowseUiEvent.SetSingleTag(externalTagFilter))
            onConsumeExternalTag()
            resetFilteredScroll()
        }
    }

    LaunchedEffect(searchFieldState) {
        snapshotFlow { searchFieldState.text.toString() }
            .distinctUntilChanged()
            .collect { text ->
                if (text.trim() != uiState.searchQuery) {
                    resetFilteredScroll()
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
                    onClick = { scrollToTopSmooth(activeGridState) },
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
            SmoothCollapsingTopAppBar(
                title = "Discover",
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
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(
                                requireUnconsumed = false,
                                pass = PointerEventPass.Initial
                            )
                            searchFocusEnabled = true
                        }
                    }
            ) {
                SearchBarDefaults.InputField(
                    textFieldState = searchFieldState,
                    searchBarState = searchBarState,
                    onSearch = {
                        searchFocusEnabled = false
                        focusManager.clearFocus()
                        keyboardController?.hide()
                        viewModel.onEvent(BrowseUiEvent.SearchQueryChanged(it))
                    },
                    placeholder = { Text("Search games...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (searchFieldState.text.isNotEmpty()) {
                                IconButton(onClick = { searchFieldState.clearText() }) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear search")
                                }
                            }
                            IconButton(
                                onClick = {
                                    searchFocusEnabled = false
                                    focusManager.clearFocus()
                                    keyboardController?.hide()
                                    viewModel.onEvent(BrowseUiEvent.OpenTagSheet)
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Tune,
                                    contentDescription = "Filter games",
                                    tint = if (uiState.hasActiveFilters) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusProperties { canFocus = searchFocusEnabled }
                        .onFocusChanged { focusState ->
                            if (!focusState.isFocused) {
                                searchFocusEnabled = false
                            }
                        }
                )
            }

            // M3E Connected ButtonGroup for sort options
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
                        checked = uiState.selectedSort == sort && isCategoryMode,
                        onCheckedChange = { checked ->
                            if (checked) {
                                focusManager.clearFocus()
                                keyboardController?.hide()
                                searchFieldState.clearText()
                                pendingProgrammaticPage = index
                                viewModel.onEvent(BrowseUiEvent.SelectSort(sort))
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

            if (uiState.hasActiveFilters) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (uiState.priceFilter != BrowsePriceFilter.ALL) {
                        InputChip(
                            selected = true,
                            onClick = {
                                viewModel.onEvent(BrowseUiEvent.SelectPriceFilter(BrowsePriceFilter.ALL))
                                resetFilteredScroll()
                            },
                            label = { Text(uiState.priceFilter.label) },
                            trailingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Remove ${uiState.priceFilter.label} filter",
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        )
                    }
                    uiState.selectedTags.forEach { tagSlug ->
                        val label = AndroidTag.PopularTags
                            .firstOrNull { it.slug == tagSlug }?.label
                            ?: "#$tagSlug"
                        InputChip(
                            selected = true,
                            onClick = {
                                viewModel.onEvent(BrowseUiEvent.ToggleTag(tagSlug))
                                resetFilteredScroll()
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

            val isRefreshing = if (isCategoryMode) {
                uiState.feedFor(uiState.selectedSort).isRefreshing
            } else {
                uiState.isRefreshing
            }
            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = { viewModel.onEvent(BrowseUiEvent.Refresh) },
                state = pullToRefreshState,
                indicator = {
                    PullToRefreshDefaults.LoadingIndicator(
                        state = pullToRefreshState,
                        isRefreshing = isRefreshing,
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
                    if (isCategoryMode) {
                        val defaultViewConfig = LocalViewConfiguration.current
                        val pagerViewConfig = remember(defaultViewConfig) {
                            object : ViewConfiguration by defaultViewConfig {
                                override val touchSlop: Float
                                    get() = defaultViewConfig.touchSlop * 2.8f
                            }
                        }
                        CompositionLocalProvider(LocalViewConfiguration provides pagerViewConfig) {
                            HorizontalPager(
                                state = pagerState,
                                beyondViewportPageCount = 0,
                                flingBehavior = PagerDefaults.flingBehavior(
                                    state = pagerState,
                                    snapPositionalThreshold = 0.55f
                                ),
                                modifier = Modifier.fillMaxSize()
                            ) { pageIndex ->
                                CompositionLocalProvider(LocalViewConfiguration provides defaultViewConfig) {
                                    val pageSort = sorts[pageIndex]
                                    val feed = uiState.feedFor(pageSort)
                                    BrowseGamesGridContent(
                                        games = feed.games,
                                        isLoading = feed.isLoading || (!feed.hasLoaded && feed.errorMessage == null),
                                        isLoadingMore = feed.isLoadingMore,
                                        hasMorePages = feed.hasMorePages,
                                        currentPage = feed.currentPage,
                                        errorMessage = feed.errorMessage,
                                        emptyMessage = "No games found",
                                        gridState = gridStateFor(pageSort),
                                        isInstalled = uiState::isInstalled,
                                        isOwned = uiState::isOwned,
                                        onGameClick = onGameClick,
                                        onRetry = { viewModel.onEvent(BrowseUiEvent.Refresh) },
                                        onLoadNextPage = { viewModel.onEvent(BrowseUiEvent.LoadNextPage(pageSort)) }
                                    )
                                }
                            }
                        }
                    } else {
                        BrowseGamesGridContent(
                            games = uiState.games,
                            isLoading = uiState.isLoading,
                            isLoadingMore = uiState.isLoadingMore,
                            hasMorePages = uiState.hasMorePages,
                            currentPage = uiState.currentPage,
                            errorMessage = uiState.errorMessage,
                            emptyMessage = if (uiState.isSearching) {
                                "No Android games found for \"${uiState.searchQuery}\""
                            } else {
                                "No games found"
                            },
                            gridState = filteredGridState,
                            isInstalled = uiState::isInstalled,
                            isOwned = uiState::isOwned,
                            onGameClick = onGameClick,
                            onRetry = { viewModel.onEvent(BrowseUiEvent.Refresh) },
                            onLoadNextPage = { viewModel.onEvent(BrowseUiEvent.LoadNextPage()) }
                        )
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
            resetFilteredScroll()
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
                    text = "Price",
                    style = MaterialTheme.typography.titleLargeEmphasized
                )
                val priceOptions = BrowsePriceFilter.entries
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    priceOptions.forEachIndexed { index, option ->
                        val shapes = when (index) {
                            0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                            priceOptions.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                            else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                        }
                        ToggleButton(
                            checked = uiState.priceFilter == option,
                            onCheckedChange = { checked ->
                                if (checked) {
                                    viewModel.onEvent(BrowseUiEvent.SelectPriceFilter(option))
                                    resetFilteredScroll()
                                }
                            },
                            shapes = shapes,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = option.label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BrowseGamesGridContent(
    games: List<GameSummary>,
    isLoading: Boolean,
    isLoadingMore: Boolean,
    hasMorePages: Boolean,
    currentPage: Int,
    errorMessage: String?,
    emptyMessage: String,
    gridState: LazyGridState,
    isInstalled: (GameSummary) -> Boolean,
    isOwned: (GameSummary) -> Boolean,
    onGameClick: (GameSummary) -> Unit,
    onRetry: () -> Unit,
    onLoadNextPage: () -> Unit
) {
    when {
        isLoading && games.isEmpty() -> {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                ContainedLoadingIndicator()
            }
        }
        errorMessage != null && games.isEmpty() -> {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = errorMessage,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(12.dp))
                Button(onClick = onRetry) {
                    Text("Retry")
                }
            }
        }
        games.isEmpty() -> {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = emptyMessage,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        else -> {
            LaunchedEffect(gridState, hasMorePages, currentPage, games.size) {
                if (!hasMorePages || games.isEmpty()) return@LaunchedEffect
                snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
                    .distinctUntilChanged()
                    .collect { lastVisible ->
                        if (lastVisible >= games.lastIndex - 4) {
                            onLoadNextPage()
                        }
                    }
            }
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
                items(
                    items = games,
                    key = { it.url },
                    contentType = { "game_card" }
                ) { game ->
                    GameGridCard(
                        game = game,
                        isInstalled = isInstalled(game),
                        isOwned = isOwned(game),
                        onClick = { onGameClick(game) }
                    )
                }

                if (isLoadingMore) {
                    item(span = { GridItemSpan(maxLineSpan) }, contentType = "loading_more") {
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
                    modifier = Modifier.fillMaxSize()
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

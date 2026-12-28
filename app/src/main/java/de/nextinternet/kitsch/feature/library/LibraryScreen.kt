package de.nextinternet.kitsch.feature.library

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberSearchBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import de.nextinternet.kitsch.core.database.DownloadTaskEntity
import de.nextinternet.kitsch.core.designsystem.SmoothCollapsingTopAppBar
import de.nextinternet.kitsch.core.designsystem.withGamePageTheme
import de.nextinternet.kitsch.data.repository.AvailableGameUpdate
import de.nextinternet.kitsch.data.repository.CachedGameThemes
import de.nextinternet.kitsch.domain.model.AndroidTag
import de.nextinternet.kitsch.domain.model.GameSummary
import de.nextinternet.kitsch.domain.model.InstalledGameItem

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LibraryScreen(
    isTopEntry: Boolean = true,
    onGameClick: (gameUrl: String, gameId: Long, title: String, coverUrl: String?) -> Unit,
    onLaunchPackage: (String) -> Unit,
    onRequestUnknownSources: () -> Unit = {},
    onNavigateToAuth: () -> Unit,
    viewModel: LibraryViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val pullToRefreshState = rememberPullToRefreshState()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val snackbarHostState = remember { SnackbarHostState() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val orientation = LocalConfiguration.current.orientation
    val searchFieldState = rememberTextFieldState(initialText = uiState.searchQuery)
    val searchBarState = rememberSearchBarState()
    val tabs = LibraryTab.entries
    val pagerState = rememberPagerState(
        initialPage = tabs.indexOf(uiState.selectedTab).coerceAtLeast(0),
        pageCount = { tabs.size }
    )
    val installedListState = rememberLazyListState()
    val ownedListState = rememberLazyListState()
    val collectionsListState = rememberLazyListState()
    val collectionGamesListState = rememberLazyListState()

    val activeListState = when {
        uiState.selectedCollection != null -> collectionGamesListState
        uiState.selectedTab == LibraryTab.INSTALLED -> installedListState
        uiState.selectedTab == LibraryTab.OWNED -> ownedListState
        else -> collectionsListState
    }
    val showScrollToTop by remember(activeListState) {
        derivedStateOf {
            activeListState.firstVisibleItemIndex > 0 || activeListState.firstVisibleItemScrollOffset > 300
        }
    }
    val scrollToTopSmooth: (LazyListState) -> Unit = { targetListState ->
        coroutineScope.launch {
            launch { targetListState.animateScrollToItem(0) }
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

    var searchFocusEnabled by remember { mutableStateOf(false) }
    var showDeleteCollectionsDialog by remember { mutableStateOf(false) }
    var showDeleteOpenCollectionDialog by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current

    LaunchedEffect(orientation) {
        searchFocusEnabled = false
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
    }

    LaunchedEffect(searchFieldState) {
        snapshotFlow { searchFieldState.text.toString() }
            .distinctUntilChanged()
            .collectLatest { text ->
                if (text != uiState.searchQuery) {
                    viewModel.onEvent(LibraryUiEvent.SearchQueryChanged(text))
                }
            }
    }

    var pendingProgrammaticPage by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .drop(1)
            .collectLatest { page ->
                val pending = pendingProgrammaticPage
                if (pending != null && pending != page) return@collectLatest
                val settledTab = tabs[page]
                if (settledTab != uiState.selectedTab) {
                    viewModel.onEvent(LibraryUiEvent.SelectTab(settledTab))
                }
                val destList = when (settledTab) {
                    LibraryTab.INSTALLED -> installedListState
                    LibraryTab.OWNED -> ownedListState
                    LibraryTab.COLLECTIONS -> collectionsListState
                }
                val limit = scrollBehavior.state.heightOffsetLimit
                val targetOffset = if (destList.firstVisibleItemIndex > 0) {
                    limit
                } else {
                    (-destList.firstVisibleItemScrollOffset.toFloat()).coerceIn(limit, 0f)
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

    LaunchedEffect(uiState.selectedTab, uiState.selectedCollection) {
        if (uiState.selectedCollection == null) {
            val targetIndex = tabs.indexOf(uiState.selectedTab).coerceAtLeast(0)
            if (pagerState.currentPage != targetIndex || pagerState.currentPageOffsetFraction != 0f) {
                pendingProgrammaticPage = targetIndex
                try {
                    pagerState.animateScrollToPage(targetIndex)
                } finally {
                    if (pendingProgrammaticPage == targetIndex) {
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

    var uninstallQueue by remember { mutableStateOf<List<String>>(emptyList()) }
    var uninstallBatchSizes by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
    val uninstallLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.onEvent(LibraryUiEvent.SyncInstalled)
        val remaining = uninstallQueue.drop(1)
        uninstallQueue = remaining
        if (remaining.isEmpty() && uninstallBatchSizes.isNotEmpty()) {
            val completedBatch = uninstallBatchSizes
            uninstallBatchSizes = emptyMap()
            viewModel.onEvent(LibraryUiEvent.ReportUninstallBatchResult(completedBatch))
        }
    }

    LaunchedEffect(uninstallQueue) {
        val nextPackage = uninstallQueue.firstOrNull() ?: return@LaunchedEffect
        val intent = Intent(Intent.ACTION_DELETE, "package:$nextPackage".toUri())
        runCatching { uninstallLauncher.launch(intent) }.onFailure {
            val remaining = uninstallQueue.drop(1)
            uninstallQueue = remaining
            if (remaining.isEmpty() && uninstallBatchSizes.isNotEmpty()) {
                val completedBatch = uninstallBatchSizes
                uninstallBatchSizes = emptyMap()
                viewModel.onEvent(LibraryUiEvent.ReportUninstallBatchResult(completedBatch))
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onEvent(LibraryUiEvent.SyncInstalled)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val hasInternalBackState = uiState.isSelectionMode ||
        uiState.searchQuery.isNotBlank() ||
        uiState.selectedTags.isNotEmpty() ||
        uiState.selectedCollection != null

    BackHandler(enabled = isTopEntry && hasInternalBackState) {
        when {
            uiState.isSelectionMode -> viewModel.onEvent(LibraryUiEvent.ClearSelection)
            uiState.searchQuery.isNotBlank() -> {
                searchFocusEnabled = false
                focusManager.clearFocus()
                keyboardController?.hide()
                searchFieldState.clearText()
                viewModel.onEvent(LibraryUiEvent.SearchQueryChanged(""))
            }
            uiState.selectedTags.isNotEmpty() -> viewModel.onEvent(LibraryUiEvent.ClearTags)
            uiState.selectedCollection != null -> viewModel.onEvent(LibraryUiEvent.CloseCollection)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.effects.collect { effect ->
            when (effect) {
                LibraryEffect.RequestUnknownSourcesPermission -> onRequestUnknownSources()
                LibraryEffect.NavigateToAuth -> onNavigateToAuth()
            }
        }
    }

    LaunchedEffect(uiState.snackbarMessage) {
        val msg = uiState.snackbarMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.onEvent(LibraryUiEvent.ClearSnackbar)
        }
    }

    val pendingUpdateCount = uiState.availableUpdates.count { (gameId, _) ->
        val task = uiState.activeUpdateTasks[gameId]
        task == null || task.status == "COMPLETED"
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { SnackbarHost(snackbarHostState) },
            floatingActionButton = {
                if (uiState.isCollectionSelectionMode) {
                    val count = uiState.selectedCollectionIds.size
                    ExtendedFloatingActionButton(
                        onClick = {
                            if (!uiState.isDeletingCollections) {
                                showDeleteCollectionsDialog = true
                            }
                        },
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        icon = {
                            if (uiState.isDeletingCollections) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            } else {
                                Icon(Icons.Default.DeleteOutline, contentDescription = null)
                            }
                        },
                        text = {
                            Text(
                                text = if (uiState.isDeletingCollections) {
                                    "Deleting..."
                                } else {
                                    "Delete ($count)"
                                },
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.animateContentSize(
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioNoBouncy,
                                        stiffness = Spring.StiffnessMediumLow
                                    )
                                )
                            )
                        }
                    )
                } else if (uiState.isSelectionMode) {
                    val count = uiState.selectedPackageNames.size
                    val bytes = uiState.selectedStorageBytes
                    val label = if (bytes > 0L) {
                        "Uninstall ($count) · ${formatStorageSize(bytes)}"
                    } else {
                        "Uninstall ($count)"
                    }
                    ExtendedFloatingActionButton(
                        onClick = {
                            val selectedGames = uiState.installedGames.filter {
                                it.packageName in uiState.selectedPackageNames
                            }
                            viewModel.onEvent(LibraryUiEvent.ClearSelection)
                            if (selectedGames.isNotEmpty()) {
                                uninstallBatchSizes = selectedGames.associate {
                                    it.packageName to it.installedSizeBytes
                                }
                                uninstallQueue = selectedGames.map { it.packageName }
                            }
                        },
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        icon = { Icon(Icons.Default.DeleteOutline, contentDescription = null) },
                        text = {
                            Text(
                                text = label,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.animateContentSize(
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioNoBouncy,
                                        stiffness = Spring.StiffnessMediumLow
                                    )
                                )
                            )
                        }
                    )
                } else {
                    Column(
                        horizontalAlignment = Alignment.End
                    ) {
                        val isUpdatesSectionScrolledOff by remember(installedListState) {
                            derivedStateOf { installedListState.firstVisibleItemIndex > 0 }
                        }
                        val showUpdateAllFab = pendingUpdateCount > 0 &&
                            uiState.selectedCollection == null &&
                            uiState.selectedTab == LibraryTab.INSTALLED &&
                            isUpdatesSectionScrolledOff
                        AnimatedVisibility(
                            visible = showUpdateAllFab,
                            enter = fadeIn(tween(180)) +
                                expandVertically(
                                    animationSpec = tween(240, easing = FastOutSlowInEasing),
                                    clip = false
                                ),
                            exit = fadeOut(tween(140)) +
                                shrinkVertically(
                                    animationSpec = tween(200, easing = FastOutSlowInEasing),
                                    clip = false
                                )
                        ) {
                            ExtendedFloatingActionButton(
                                onClick = { viewModel.onEvent(LibraryUiEvent.UpdateAll) },
                                modifier = Modifier.padding(bottom = 12.dp),
                                icon = { Icon(Icons.Default.SystemUpdate, contentDescription = null) },
                                text = {
                                    Text(
                                        text = if (pendingUpdateCount > 1) {
                                            "Update all ($pendingUpdateCount)"
                                        } else {
                                            "Update (1)"
                                        },
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.animateContentSize(
                                            animationSpec = tween(240, easing = FastOutSlowInEasing)
                                        )
                                    )
                                }
                            )
                        }
                        val showAddToCollectionFab = uiState.selectedCollection != null &&
                            uiState.isAuthenticated
                        AnimatedVisibility(
                            visible = showAddToCollectionFab,
                            enter = fadeIn(tween(180)) +
                                expandVertically(
                                    animationSpec = tween(240, easing = FastOutSlowInEasing),
                                    clip = false
                                ),
                            exit = fadeOut(tween(140)) +
                                shrinkVertically(
                                    animationSpec = tween(200, easing = FastOutSlowInEasing),
                                    clip = false
                                )
                        ) {
                            ExtendedFloatingActionButton(
                                onClick = {
                                    viewModel.onEvent(LibraryUiEvent.OpenAddGamesSheet)
                                },
                                modifier = Modifier.padding(bottom = 12.dp),
                                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                                text = { Text("Add games", maxLines = 1, softWrap = false) }
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AnimatedVisibility(
                                visible = showScrollToTop,
                                enter = fadeIn(tween(180)) +
                                    expandHorizontally(
                                        animationSpec = tween(240, easing = FastOutSlowInEasing),
                                        expandFrom = Alignment.End,
                                        clip = false
                                    ),
                                exit = fadeOut(tween(140)) +
                                    shrinkHorizontally(
                                        animationSpec = tween(200, easing = FastOutSlowInEasing),
                                        shrinkTowards = Alignment.End,
                                        clip = false
                                    )
                            ) {
                                FloatingActionButton(
                                    onClick = { scrollToTopSmooth(activeListState) },
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(end = 10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.KeyboardArrowUp,
                                        contentDescription = "Scroll to top"
                                    )
                                }
                            }
                            val isCollectionsRoot = uiState.selectedTab == LibraryTab.COLLECTIONS &&
                                uiState.selectedCollection == null
                            AnimatedContent(
                                targetState = isCollectionsRoot to uiState.isAuthenticated,
                                contentAlignment = Alignment.CenterEnd,
                                transitionSpec = {
                                    (
                                        fadeIn(tween(180)) +
                                            scaleIn(
                                                initialScale = 0.92f,
                                                animationSpec = tween(180, easing = FastOutSlowInEasing)
                                            )
                                        ) togetherWith (
                                        fadeOut(tween(120)) +
                                            scaleOut(
                                                targetScale = 0.92f,
                                                animationSpec = tween(120, easing = FastOutSlowInEasing)
                                            )
                                        ) using SizeTransform(clip = false)
                                },
                                label = "libraryPrimaryFloatingAction"
                            ) { (collectionsRoot, authed) ->
                                if (collectionsRoot) {
                                    if (authed) {
                                        ExtendedFloatingActionButton(
                                            onClick = {
                                                viewModel.onEvent(LibraryUiEvent.OpenCreateCollectionDialog)
                                            },
                                            icon = {
                                                Icon(
                                                    imageVector = Icons.Default.Add,
                                                    contentDescription = null
                                                )
                                            },
                                            text = {
                                                Text(
                                                    text = "New collection",
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                            }
                                        )
                                    }
                                } else {
                                    LibrarySortFloatingPill(
                                        selectedSort = uiState.selectedSort,
                                        sortAscending = uiState.sortAscending,
                                        onSelectSort = { viewModel.onEvent(LibraryUiEvent.SelectSort(it)) },
                                        onToggleDirection = {
                                            viewModel.onEvent(LibraryUiEvent.ToggleSortDirection)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            },
        topBar = {
            val topBarSubtitle = when {
                uiState.isSelectionMode && !uiState.isCollectionSelectionMode && uiState.selectedStorageBytes > 0L ->
                    "Frees ${formatStorageSize(uiState.selectedStorageBytes)}"
                !uiState.isSelectionMode -> uiState.selectedCollection?.let { "${it.gamesCount} games" }
                else -> null
            }
            val titleText = when {
                uiState.isSelectionMode -> "${uiState.selectedCount} selected"
                uiState.selectedCollection != null -> uiState.selectedCollection!!.title
                else -> "Library"
            }
            val navIcon: (@Composable () -> Unit)? = when {
                uiState.isSelectionMode -> {
                    {
                        IconButton(onClick = { viewModel.onEvent(LibraryUiEvent.ClearSelection) }) {
                            Icon(Icons.Default.Close, contentDescription = "Cancel selection")
                        }
                    }
                }
                uiState.selectedCollection != null -> {
                    {
                        IconButton(onClick = { viewModel.onEvent(LibraryUiEvent.CloseCollection) }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to collections")
                        }
                    }
                }
                else -> null
            }
            SmoothCollapsingTopAppBar(
                title = titleText,
                subtitle = topBarSubtitle,
                navigationIcon = navIcon,
                actions = {
                    if (uiState.isSelectionMode) {
                        IconButton(
                            onClick = {
                                if (uiState.isCollectionSelectionMode) {
                                    viewModel.onEvent(LibraryUiEvent.SelectAllCollections)
                                } else {
                                    viewModel.onEvent(LibraryUiEvent.SelectAllInstalled)
                                }
                            },
                            modifier = Modifier.padding(end = 4.dp)
                        ) {
                            Icon(Icons.Default.SelectAll, contentDescription = "Select all")
                        }
                    } else if (uiState.selectedCollection != null && uiState.isAuthenticated) {
                        IconButton(
                            onClick = { showDeleteOpenCollectionDialog = true },
                            enabled = !uiState.isDeletingCollections,
                            modifier = Modifier.padding(end = 4.dp)
                        ) {
                            if (uiState.isDeletingCollections) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    Icons.Default.DeleteOutline,
                                    contentDescription = "Delete collection"
                                )
                            }
                        }
                    }
                },
                collapsedEndPadding = if (uiState.isSelectionMode || uiState.selectedCollection != null) {
                    56.dp
                } else {
                    16.dp
                },
                scrollBehavior = scrollBehavior
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding())
        ) {
            if (!uiState.isSelectionMode) {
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
                            viewModel.onEvent(LibraryUiEvent.SearchQueryChanged(it))
                        },
                        placeholder = { Text("Search library...") },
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
                                        viewModel.onEvent(LibraryUiEvent.OpenFilterSheet)
                                    }
                                ) {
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

                if (uiState.selectedTags.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        uiState.selectedTags.forEach { tag ->
                            FilterChip(
                                selected = true,
                                onClick = { viewModel.onEvent(LibraryUiEvent.ToggleTag(tag)) },
                                label = { Text(formatTagLabel(tag)) },
                                trailingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Remove ${formatTagLabel(tag)}",
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            )
                        }
                    }
                }
            }

            if (uiState.selectedCollection == null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)
                ) {
                    tabs.forEachIndexed { index, tab ->
                        val shapes = when (index) {
                            0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                            tabs.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                            else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                        }
                        ToggleButton(
                            checked = uiState.selectedTab == tab,
                            onCheckedChange = { checked ->
                                if (checked) {
                                    focusManager.clearFocus()
                                    keyboardController?.hide()
                                    viewModel.onEvent(LibraryUiEvent.SelectTab(tab))
                                    coroutineScope.launch {
                                        pagerState.animateScrollToPage(index)
                                    }
                                }
                            },
                            shapes = shapes,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(tab.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }

            PullToRefreshBox(
                isRefreshing = uiState.isRefreshing,
                onRefresh = { viewModel.onEvent(LibraryUiEvent.Refresh) },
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
                    val isFiltering = uiState.searchQuery.isNotBlank() || uiState.selectedTags.isNotEmpty()
                    if (uiState.selectedCollection != null) {
                        if (uiState.errorMessage != null && uiState.collectionGames.isEmpty() && !uiState.isLoading) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Text(
                                        text = uiState.errorMessage ?: "Could not load collection games.",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.error,
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                    )
                                    FilledTonalButton(
                                        onClick = { viewModel.onEvent(LibraryUiEvent.Refresh) }
                                    ) {
                                        Text("Retry")
                                    }
                                }
                            }
                        } else {
                            val installedById = remember(uiState.installedGames) {
                                uiState.installedGames.associateBy { it.gameId }
                            }
                            GameListContent(
                                games = uiState.displayedCollectionGames,
                                isLoading = uiState.isLoading,
                                emptyMessage = if (isFiltering && uiState.collectionGames.isNotEmpty()) {
                                    "No matching games in this collection."
                                } else {
                                    "No games in this collection yet."
                                },
                                expandedView = uiState.expandedLibraryView,
                                enableCardRecoloring = uiState.enableLibraryCardRecoloring,
                                cachedGameThemes = uiState.cachedGameThemes,
                                listState = collectionGamesListState,
                                bottomContentPadding = 148.dp,
                                installedGamesById = installedById,
                                availableUpdates = uiState.availableUpdates,
                                activeUpdateTasks = uiState.activeUpdateTasks,
                                checkingUpdateGameIds = uiState.checkingUpdateGameIds,
                                selectedPackageNames = uiState.selectedPackageNames,
                                onGameClick = { g -> onGameClick(g.url, g.id, g.title, g.coverUrl) },
                                onLaunchPackage = onLaunchPackage,
                                onCheckGameUpdate = { g -> viewModel.onEvent(LibraryUiEvent.CheckGameUpdate(g)) },
                                onUpdateGame = { g -> viewModel.onEvent(LibraryUiEvent.UpdateGame(g)) },
                                onInstallTask = { t -> viewModel.onEvent(LibraryUiEvent.InstallUpdateTask(t)) },
                                onDeleteGame = { g ->
                                    uninstallBatchSizes = mapOf(g.packageName to g.installedSizeBytes)
                                    uninstallQueue = listOf(g.packageName)
                                },
                                onToggleSelectPackage = { pkg ->
                                    viewModel.onEvent(LibraryUiEvent.ToggleSelectPackage(pkg))
                                }
                            )
                        }
                    } else {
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
                                userScrollEnabled = !uiState.isSelectionMode,
                                beyondViewportPageCount = 0,
                                flingBehavior = PagerDefaults.flingBehavior(
                                    state = pagerState,
                                    snapPositionalThreshold = 0.55f
                                ),
                                modifier = Modifier.fillMaxSize()
                            ) { pageIndex ->
                                CompositionLocalProvider(LocalViewConfiguration provides defaultViewConfig) {
                                    when (tabs[pageIndex]) {
                                        LibraryTab.INSTALLED -> {
                                            InstalledGamesList(
                                                games = uiState.displayedInstalledGames,
                                                emptyMessage = if (isFiltering && uiState.installedGames.isNotEmpty()) {
                                                    "No matching installed games."
                                                } else {
                                                    "No installed games yet."
                                                },
                                                availableUpdates = uiState.availableUpdates,
                                                activeUpdateTasks = uiState.activeUpdateTasks,
                                                checkingUpdateGameIds = uiState.checkingUpdateGameIds,
                                                selectedPackageNames = uiState.selectedPackageNames,
                                                expandedView = uiState.expandedLibraryView,
                                                enableCardRecoloring = uiState.enableLibraryCardRecoloring,
                                                cachedGameThemes = uiState.cachedGameThemes,
                                                listState = installedListState,
                                                onGameClick = { g ->
                                                    onGameClick(g.gameUrl, g.gameId, g.title, g.coverUrl)
                                                },
                                                onToggleSelect = { pkg ->
                                                    viewModel.onEvent(LibraryUiEvent.ToggleSelectPackage(pkg))
                                                },
                                                onLaunchPackage = onLaunchPackage,
                                                onCheckGameUpdate = { g ->
                                                    viewModel.onEvent(LibraryUiEvent.CheckGameUpdate(g))
                                                },
                                                onUpdateGame = { g ->
                                                    viewModel.onEvent(LibraryUiEvent.UpdateGame(g))
                                                },
                                                onUpdateAll = {
                                                    viewModel.onEvent(LibraryUiEvent.UpdateAll)
                                                },
                                                onDeleteGame = { g ->
                                                    uninstallBatchSizes = mapOf(
                                                        g.packageName to g.installedSizeBytes
                                                    )
                                                    uninstallQueue = listOf(g.packageName)
                                                },
                                                onInstallTask = { task ->
                                                    viewModel.onEvent(LibraryUiEvent.InstallUpdateTask(task))
                                                }
                                            )
                                        }
                                        LibraryTab.OWNED -> {
                                            if (!uiState.isAuthenticated) {
                                                SignInPrompt(onNavigateToAuth = onNavigateToAuth)
                                            } else {
                                                GameListContent(
                                                    games = uiState.displayedOwnedGames.map { it.game },
                                                    isLoading = uiState.isLoading,
                                                    emptyMessage = if (isFiltering && uiState.ownedGames.isNotEmpty()) {
                                                        "No matching owned games."
                                                    } else {
                                                        "No owned games."
                                                    },
                                                    expandedView = uiState.expandedLibraryView,
                                                    enableCardRecoloring = uiState.enableLibraryCardRecoloring,
                                                    cachedGameThemes = uiState.cachedGameThemes,
                                                    listState = ownedListState,
                                                    onGameClick = { g ->
                                                        onGameClick(g.url, g.id, g.title, g.coverUrl)
                                                    }
                                                )
                                            }
                                        }
                                        LibraryTab.COLLECTIONS -> {
                                            if (!uiState.isAuthenticated) {
                                                SignInPrompt(onNavigateToAuth = onNavigateToAuth)
                                            } else if (uiState.isLoading && uiState.collections.isEmpty()) {
                                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                                    ContainedLoadingIndicator()
                                                }
                                            } else if (uiState.errorMessage != null && uiState.collections.isEmpty()) {
                                                Box(
                                                    Modifier
                                                        .fillMaxSize()
                                                        .padding(24.dp),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Column(
                                                        horizontalAlignment = Alignment.CenterHorizontally,
                                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                                    ) {
                                                        Text(
                                                            text = uiState.errorMessage ?: "Could not load collections.",
                                                            style = MaterialTheme.typography.bodyLarge,
                                                            color = MaterialTheme.colorScheme.error
                                                        )
                                                        FilledTonalButton(
                                                            onClick = { viewModel.onEvent(LibraryUiEvent.Refresh) }
                                                        ) {
                                                            Text("Retry")
                                                        }
                                                    }
                                                }
                                            } else if (uiState.collections.isEmpty()) {
                                                Box(
                                                    Modifier
                                                        .fillMaxSize()
                                                        .padding(24.dp),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Text(
                                                        text = "No collections yet.",
                                                        style = MaterialTheme.typography.bodyLarge,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            } else {
                                                LazyColumn(
                                                    state = collectionsListState,
                                                    contentPadding = PaddingValues(
                                                        start = 16.dp,
                                                        end = 16.dp,
                                                        top = 16.dp,
                                                        bottom = 88.dp
                                                    ),
                                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                                    modifier = Modifier.fillMaxSize()
                                                ) {
                                                    items(uiState.collections, key = { it.id }) { collection ->
                                                        val isSelected = collection.id in uiState.selectedCollectionIds
                                                        Card(
                                                            shape = RoundedCornerShape(24.dp),
                                                            colors = CardDefaults.cardColors(
                                                                containerColor = if (isSelected) {
                                                                    MaterialTheme.colorScheme.secondaryContainer
                                                                } else {
                                                                    MaterialTheme.colorScheme.surfaceContainerLow
                                                                }
                                                            ),
                                                            border = if (isSelected) {
                                                                BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                                                            } else {
                                                                null
                                                            },
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .clip(RoundedCornerShape(24.dp))
                                                                .combinedClickable(
                                                                    onClick = {
                                                                        if (uiState.isCollectionSelectionMode) {
                                                                            viewModel.onEvent(
                                                                                LibraryUiEvent.ToggleSelectCollection(
                                                                                    collection.id
                                                                                )
                                                                            )
                                                                        } else {
                                                                            viewModel.onEvent(
                                                                                LibraryUiEvent.OpenCollection(collection)
                                                                            )
                                                                        }
                                                                    },
                                                                    onLongClick = {
                                                                        haptics.performHapticFeedback(
                                                                            HapticFeedbackType.LongPress
                                                                        )
                                                                        viewModel.onEvent(
                                                                            LibraryUiEvent.ToggleSelectCollection(
                                                                                collection.id
                                                                            )
                                                                        )
                                                                    }
                                                                )
                                                        ) {
                                                            Row(
                                                                modifier = Modifier.padding(18.dp),
                                                                verticalAlignment = Alignment.CenterVertically,
                                                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                                                            ) {
                                                                Icon(
                                                                    imageVector = Icons.Default.CollectionsBookmark,
                                                                    contentDescription = null,
                                                                    tint = MaterialTheme.colorScheme.primary
                                                                )
                                                                Column(modifier = Modifier.weight(1f)) {
                                                                    Text(
                                                                        text = collection.title,
                                                                        style = MaterialTheme.typography.titleMedium
                                                                    )
                                                                    Text(
                                                                        text = "${collection.gamesCount} games",
                                                                        style = MaterialTheme.typography.bodySmall,
                                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                                    )
                                                                }
                                                                if (uiState.isCollectionSelectionMode) {
                                                                    Icon(
                                                                        imageVector = if (isSelected) {
                                                                            Icons.Default.CheckCircle
                                                                        } else {
                                                                            Icons.Default.RadioButtonUnchecked
                                                                        },
                                                                        contentDescription = if (isSelected) {
                                                                            "Selected"
                                                                        } else {
                                                                            "Not selected"
                                                                        },
                                                                        tint = if (isSelected) {
                                                                            MaterialTheme.colorScheme.primary
                                                                        } else {
                                                                            MaterialTheme.colorScheme.onSurfaceVariant
                                                                        }
                                                                    )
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
                        }
                    }
                }
            }
        }
        }

        AnimatedVisibility(
            visible = uiState.showPullToRefreshHint && !uiState.isSelectionMode,
            enter = fadeIn(tween(240)),
            exit = fadeOut(tween(180))
        ) {
            PullToRefreshSpotlightOverlay(
                onDismiss = { viewModel.onEvent(LibraryUiEvent.DismissPullToRefreshHint) }
            )
        }
    }

    if (uiState.showFilterSheet) {
        LibraryFilterBottomSheet(
            availableTags = uiState.availableLibraryTags,
            selectedTags = uiState.selectedTags,
            onToggleTag = { viewModel.onEvent(LibraryUiEvent.ToggleTag(it)) },
            onClearTags = { viewModel.onEvent(LibraryUiEvent.ClearTags) },
            onDismiss = { viewModel.onEvent(LibraryUiEvent.DismissFilterSheet) }
        )
    }

    if (uiState.showCreateCollectionDialog) {
        CreateCollectionDialog(
            confirmLabel = "Create",
            availableGames = uiState.availableGamesForCollection,
            isCreating = uiState.isCreatingCollection,
            errorMessage = uiState.createCollectionError,
            onDismiss = { viewModel.onEvent(LibraryUiEvent.DismissCreateCollectionDialog) },
            onConfirm = { title, isPrivate, gameIds ->
                viewModel.onEvent(LibraryUiEvent.CreateCollection(title, isPrivate, gameIds))
            }
        )
    }

    val activeCollection = uiState.selectedCollection
    if (uiState.showAddGamesSheet && activeCollection != null) {
        AddGamesToCollectionSheet(
            collectionTitle = activeCollection.title,
            availableGames = uiState.availableGamesForCollection,
            existingGameIds = uiState.collectionGames.map { it.id }.toSet(),
            isSubmitting = uiState.isAddingGamesToCollection,
            errorMessage = uiState.addGamesError,
            onDismiss = { viewModel.onEvent(LibraryUiEvent.DismissAddGamesSheet) },
            onConfirm = { gameIds ->
                viewModel.onEvent(LibraryUiEvent.AddGamesToSelectedCollection(gameIds))
            }
        )
    }

    if (showDeleteCollectionsDialog && uiState.isCollectionSelectionMode) {
        val count = uiState.selectedCollectionIds.size
        AlertDialog(
            onDismissRequest = { showDeleteCollectionsDialog = false },
            icon = { Icon(Icons.Default.DeleteOutline, contentDescription = null) },
            title = {
                Text(if (count == 1) "Delete collection?" else "Delete $count collections?")
            },
            text = {
                Text(
                    "This permanently deletes the selected " +
                        "${if (count == 1) "collection" else "collections"} from your itch.io account. " +
                        "Installed games on your device will not be uninstalled."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteCollectionsDialog = false
                        viewModel.onEvent(LibraryUiEvent.DeleteSelectedCollections)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteCollectionsDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showDeleteOpenCollectionDialog && activeCollection != null) {
        AlertDialog(
            onDismissRequest = { showDeleteOpenCollectionDialog = false },
            icon = { Icon(Icons.Default.DeleteOutline, contentDescription = null) },
            title = { Text("Delete collection?") },
            text = {
                Text(
                    "This permanently deletes \"${activeCollection.title}\" from your itch.io account. " +
                        "Installed games on your device will not be uninstalled."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteOpenCollectionDialog = false
                        viewModel.onEvent(LibraryUiEvent.DeleteOpenCollection)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteOpenCollectionDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    val pendingExternal = uiState.pendingExternalUpdate
    if (pendingExternal != null) {
        AlertDialog(
            onDismissRequest = { viewModel.onEvent(LibraryUiEvent.DismissExternalUpdate) },
            icon = { Icon(Icons.Default.Warning, contentDescription = null) },
            title = { Text("External download") },
            text = {
                Text(
                    "The update for ${pendingExternal.game.title} is hosted outside itch.io. " +
                        "Only continue if you trust the developer."
                )
            },
            confirmButton = {
                Button(onClick = { viewModel.onEvent(LibraryUiEvent.ConfirmExternalUpdate) }) {
                    Text("Update anyway")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.onEvent(LibraryUiEvent.DismissExternalUpdate) }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun SignInPrompt(onNavigateToAuth: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "Sign in to view your library",
            style = MaterialTheme.typography.titleLargeEmphasized
        )
        Spacer(modifier = Modifier.height(16.dp))
        Button(onClick = onNavigateToAuth) {
            Text("Sign in")
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun GameListContent(
    games: List<GameSummary>,
    isLoading: Boolean,
    emptyMessage: String,
    expandedView: Boolean = false,
    enableCardRecoloring: Boolean = false,
    cachedGameThemes: CachedGameThemes = CachedGameThemes(),
    listState: LazyListState = rememberLazyListState(),
    bottomContentPadding: Dp = 88.dp,
    installedGamesById: Map<Long, InstalledGameItem> = emptyMap(),
    availableUpdates: Map<Long, AvailableGameUpdate> = emptyMap(),
    activeUpdateTasks: Map<Long, DownloadTaskEntity> = emptyMap(),
    checkingUpdateGameIds: Set<Long> = emptySet(),
    selectedPackageNames: Set<String> = emptySet(),
    onGameClick: (GameSummary) -> Unit,
    onLaunchPackage: (String) -> Unit = {},
    onCheckGameUpdate: (InstalledGameItem) -> Unit = {},
    onUpdateGame: (InstalledGameItem) -> Unit = {},
    onDeleteGame: (InstalledGameItem) -> Unit = {},
    onInstallTask: (DownloadTaskEntity) -> Unit = {},
    onToggleSelectPackage: (String) -> Unit = {}
) {
    when {
        isLoading && games.isEmpty() -> {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                ContainedLoadingIndicator()
            }
        }
        games.isEmpty() -> {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(
                    text = emptyMessage,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        else -> {
            val baseColorScheme = MaterialTheme.colorScheme
            val isSelectionMode = selectedPackageNames.isNotEmpty()
            val haptics = LocalHapticFeedback.current
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 16.dp,
                    bottom = bottomContentPadding
                ),
                verticalArrangement = Arrangement.spacedBy(if (expandedView) 14.dp else 12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(games, key = { "${it.id}_${it.url}" }) { game ->
                    val installed = installedGamesById[game.id]
                    if (installed != null) {
                        InstalledGameCard(
                            game = installed,
                            hasUpdate = installed.gameId in availableUpdates,
                            isCheckingUpdate = installed.gameId in checkingUpdateGameIds,
                            activeTask = activeUpdateTasks[installed.gameId],
                            isSelected = installed.packageName in selectedPackageNames,
                            isSelectionMode = isSelectionMode,
                            expandedView = expandedView,
                            enableCardRecoloring = enableCardRecoloring,
                            cachedGameThemes = cachedGameThemes,
                            baseColorScheme = baseColorScheme,
                            onGameClick = { onGameClick(game) },
                            onToggleSelect = onToggleSelectPackage,
                            onLaunchPackage = onLaunchPackage,
                            onCheckGameUpdate = onCheckGameUpdate,
                            onUpdateGame = onUpdateGame,
                            onDeleteGame = onDeleteGame,
                            onInstallTask = onInstallTask,
                            onLongPressHaptic = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            }
                        )
                    } else {
                        val effectiveTheme = if (enableCardRecoloring) {
                            cachedGameThemes.resolve(game.id, game.url)
                        } else {
                            null
                        }
                        val cardColorScheme = remember(baseColorScheme, effectiveTheme) {
                            baseColorScheme.withGamePageTheme(effectiveTheme)
                        }
                        MaterialTheme(colorScheme = cardColorScheme) {
                            Card(
                                onClick = { onGameClick(game) },
                                shape = RoundedCornerShape(24.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = cardColorScheme.surfaceContainerLow
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(if (expandedView) 16.dp else 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    AsyncImage(
                                        model = game.coverUrl,
                                        contentDescription = game.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = if (expandedView) {
                                            Modifier
                                                .size(104.dp, 80.dp)
                                                .clip(RoundedCornerShape(16.dp))
                                        } else {
                                            Modifier
                                                .size(76.dp, 58.dp)
                                                .clip(RoundedCornerShape(14.dp))
                                        }
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = game.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            maxLines = if (expandedView) 2 else 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (game.author.isNotBlank()) {
                                            Text(
                                                text = game.author,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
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
}

@Composable
private fun InstalledGamesList(
    games: List<InstalledGameItem>,
    emptyMessage: String = "No installed games yet.",
    availableUpdates: Map<Long, AvailableGameUpdate>,
    activeUpdateTasks: Map<Long, DownloadTaskEntity>,
    checkingUpdateGameIds: Set<Long>,
    selectedPackageNames: Set<String>,
    expandedView: Boolean,
    enableCardRecoloring: Boolean,
    cachedGameThemes: CachedGameThemes,
    listState: LazyListState = rememberLazyListState(),
    onGameClick: (InstalledGameItem) -> Unit,
    onToggleSelect: (String) -> Unit,
    onLaunchPackage: (String) -> Unit,
    onCheckGameUpdate: (InstalledGameItem) -> Unit,
    onUpdateGame: (InstalledGameItem) -> Unit,
    onUpdateAll: () -> Unit,
    onDeleteGame: (InstalledGameItem) -> Unit,
    onInstallTask: (DownloadTaskEntity) -> Unit
) {
    if (games.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text(
                text = emptyMessage,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    val isSelectionMode = selectedPackageNames.isNotEmpty()
    val haptics = LocalHapticFeedback.current
    val baseColorScheme = MaterialTheme.colorScheme
    val (gamesWithUpdates, otherGames) = remember(games, availableUpdates, activeUpdateTasks) {
        games.partition { game ->
            game.gameId in availableUpdates || game.gameId in activeUpdateTasks
        }
    }
    val pendingSectionUpdates = remember(gamesWithUpdates, availableUpdates, activeUpdateTasks) {
        gamesWithUpdates.count { game ->
            if (game.gameId !in availableUpdates) return@count false
            val task = activeUpdateTasks[game.gameId]
            task == null || task.status == "COMPLETED"
        }
    }
    val hasUpdates = gamesWithUpdates.isNotEmpty()
    var displayedUpdates by remember { mutableStateOf(gamesWithUpdates) }
    if (gamesWithUpdates.isNotEmpty()) {
        displayedUpdates = gamesWithUpdates
    }
    val itemSpacing = if (expandedView) 14.dp else 12.dp
    val baseTopPadding = 16.dp - itemSpacing

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = baseTopPadding, bottom = 88.dp),
        verticalArrangement = Arrangement.spacedBy(itemSpacing),
        modifier = Modifier.fillMaxSize()
    ) {
        item(key = "updates_section") {
            AnimatedVisibility(
                visible = hasUpdates,
                enter = expandVertically(
                    animationSpec = tween(260, easing = FastOutSlowInEasing),
                    expandFrom = Alignment.Top
                ) + fadeIn(animationSpec = tween(200)),
                exit = shrinkVertically(
                    animationSpec = tween(220, easing = FastOutSlowInEasing),
                    shrinkTowards = Alignment.Top
                ) + fadeOut(animationSpec = tween(150))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = itemSpacing),
                    verticalArrangement = Arrangement.spacedBy(itemSpacing)
                ) {
                    Surface(
                        shape = RoundedCornerShape(28.dp),
                        color = baseColorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .animateContentSize(
                                    animationSpec = tween(240, easing = FastOutSlowInEasing)
                                )
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(if (expandedView) 12.dp else 10.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = baseColorScheme.primaryContainer,
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.SystemUpdate,
                                            contentDescription = null,
                                            tint = baseColorScheme.onPrimaryContainer,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Updates available",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = baseColorScheme.onSurface
                                    )
                                    val countLabel = if (displayedUpdates.size == 1) {
                                        "1 game"
                                    } else {
                                        "${displayedUpdates.size} games"
                                    }
                                    Text(
                                        text = countLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = baseColorScheme.onSurfaceVariant
                                    )
                                }
                                if (pendingSectionUpdates > 1) {
                                    Button(
                                        onClick = onUpdateAll,
                                        shape = CircleShape,
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                        modifier = Modifier.heightIn(min = 36.dp)
                                    ) {
                                        Text(
                                            text = "Update all",
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                    }
                                }
                            }

                            displayedUpdates.forEach { game ->
                                key(game.gameId) {
                                    InstalledGameCard(
                                        game = game,
                                        hasUpdate = game.gameId in availableUpdates,
                                        isCheckingUpdate = game.gameId in checkingUpdateGameIds,
                                        activeTask = activeUpdateTasks[game.gameId],
                                        isSelected = game.packageName in selectedPackageNames,
                                        isSelectionMode = isSelectionMode,
                                        expandedView = expandedView,
                                        enableCardRecoloring = enableCardRecoloring,
                                        cachedGameThemes = cachedGameThemes,
                                        baseColorScheme = baseColorScheme,
                                        onGameClick = { onGameClick(game) },
                                        onToggleSelect = onToggleSelect,
                                        onLaunchPackage = onLaunchPackage,
                                        onCheckGameUpdate = onCheckGameUpdate,
                                        onUpdateGame = onUpdateGame,
                                        onDeleteGame = onDeleteGame,
                                        onInstallTask = onInstallTask,
                                        onLongPressHaptic = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) }
                                    )
                                }
                            }
                        }
                    }

                    if (otherGames.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            HorizontalDivider(
                                color = baseColorScheme.outlineVariant.copy(alpha = 0.6f)
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Installed",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = baseColorScheme.onSurfaceVariant
                                )
                                Surface(
                                    shape = CircleShape,
                                    color = baseColorScheme.surfaceContainerHigh
                                ) {
                                    Text(
                                        text = otherGames.size.toString(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = baseColorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        items(otherGames, key = { it.gameId }) { game ->
            Box(modifier = Modifier.animateItem()) {
                InstalledGameCard(
                    game = game,
                    hasUpdate = game.gameId in availableUpdates,
                    isCheckingUpdate = game.gameId in checkingUpdateGameIds,
                    activeTask = activeUpdateTasks[game.gameId],
                    isSelected = game.packageName in selectedPackageNames,
                    isSelectionMode = isSelectionMode,
                    expandedView = expandedView,
                    enableCardRecoloring = enableCardRecoloring,
                    cachedGameThemes = cachedGameThemes,
                    baseColorScheme = baseColorScheme,
                    onGameClick = { onGameClick(game) },
                    onToggleSelect = onToggleSelect,
                    onLaunchPackage = onLaunchPackage,
                    onCheckGameUpdate = onCheckGameUpdate,
                    onUpdateGame = onUpdateGame,
                    onDeleteGame = onDeleteGame,
                    onInstallTask = onInstallTask,
                    onLongPressHaptic = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) }
                )
            }
        }
    }
}

@Composable
private fun InstalledGameCard(
    game: InstalledGameItem,
    hasUpdate: Boolean,
    isCheckingUpdate: Boolean,
    activeTask: DownloadTaskEntity?,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    expandedView: Boolean,
    enableCardRecoloring: Boolean,
    cachedGameThemes: CachedGameThemes,
    baseColorScheme: androidx.compose.material3.ColorScheme,
    onGameClick: () -> Unit,
    onToggleSelect: (String) -> Unit,
    onLaunchPackage: (String) -> Unit,
    onCheckGameUpdate: (InstalledGameItem) -> Unit,
    onUpdateGame: (InstalledGameItem) -> Unit,
    onDeleteGame: (InstalledGameItem) -> Unit,
    onInstallTask: (DownloadTaskEntity) -> Unit,
    onLongPressHaptic: () -> Unit
) {
    val isUpdating = activeTask != null && activeTask.status in setOf(
        "QUEUED",
        "RESOLVING",
        "DOWNLOADING",
        "PAUSED",
        "UNPACKING",
        "INSTALLING"
    )
    val readyApkExists by produceState(
        initialValue = false,
        key1 = activeTask?.apkFilePath,
        key2 = activeTask?.status
    ) {
        val path = activeTask?.apkFilePath
        value = if (activeTask?.status != "COMPLETED" || path.isNullOrBlank()) {
            false
        } else {
            withContext(Dispatchers.IO) { File(path).exists() }
        }
    }
    val effectiveTheme = if (enableCardRecoloring) {
        game.pageTheme ?: cachedGameThemes.resolve(game.gameId, game.gameUrl)
    } else {
        null
    }
    val cardColorScheme = remember(baseColorScheme, effectiveTheme) {
        baseColorScheme.withGamePageTheme(effectiveTheme)
    }
    MaterialTheme(colorScheme = if (isSelected) baseColorScheme else cardColorScheme) {
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (isSelected) {
                    baseColorScheme.secondaryContainer
                } else {
                    cardColorScheme.surfaceContainerLow
                }
            ),
            border = if (isSelected) {
                BorderStroke(2.dp, baseColorScheme.primary)
            } else {
                null
            },
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .combinedClickable(
                    onClick = {
                        if (isSelectionMode) {
                            onToggleSelect(game.packageName)
                        } else {
                            onGameClick()
                        }
                    },
                    onLongClick = {
                        onLongPressHaptic()
                        onToggleSelect(game.packageName)
                    }
                )
        ) {
                Column(
                    modifier = Modifier.padding(if (expandedView) 16.dp else 14.dp),
                    verticalArrangement = Arrangement.spacedBy(if (expandedView) 12.dp else 10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        AsyncImage(
                            model = game.coverUrl,
                            contentDescription = game.title,
                            contentScale = ContentScale.Crop,
                            modifier = if (expandedView) {
                                Modifier
                                    .size(104.dp, 80.dp)
                                    .clip(RoundedCornerShape(16.dp))
                            } else {
                                Modifier
                                    .size(76.dp, 58.dp)
                                    .clip(RoundedCornerShape(14.dp))
                            }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = game.title,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = if (expandedView) 2 else 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val versionLabel = game.installedVersion?.let { "v$it" } ?: game.packageName
                            val subtitleText = if (expandedView && game.installedSizeBytes > 0L) {
                                "$versionLabel · ${formatStorageSize(game.installedSizeBytes)}"
                            } else {
                                versionLabel
                            }
                            Text(
                                text = subtitleText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (hasUpdate && !isUpdating && !readyApkExists) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Surface(
                                    color = MaterialTheme.colorScheme.tertiaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = "Update available",
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                        if (isSelectionMode) {
                            Icon(
                                imageVector = if (isSelected) {
                                    Icons.Default.CheckCircle
                                } else {
                                    Icons.Default.RadioButtonUnchecked
                                },
                                contentDescription = if (isSelected) "Selected" else "Not selected",
                                tint = if (isSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        } else if (!expandedView) {
                            if (isUpdating) {
                                // Progress indicator shown below the row
                            } else if (readyApkExists && activeTask != null) {
                                Button(onClick = { onInstallTask(activeTask) }) {
                                    Icon(
                                        Icons.Default.InstallMobile,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text("Install")
                                }
                            } else if (hasUpdate) {
                                Button(onClick = { onUpdateGame(game) }) {
                                    Icon(
                                        Icons.Default.SystemUpdate,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text("Update")
                                }
                            } else {
                                FilledTonalButton(onClick = { onLaunchPackage(game.packageName) }) {
                                    Icon(
                                        Icons.Default.PlayArrow,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text("Play")
                                }
                            }
                        }
                    }

                    if (isUpdating) {
                        if (activeTask.status == "PAUSED") {
                            val progress = if (activeTask.totalBytes > 0L) {
                                (activeTask.bytesDownloaded.toFloat() / activeTask.totalBytes.toFloat()).coerceIn(0f, 1f)
                            } else {
                                0f
                            }
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth()
                            )
                            val pausedText = if (activeTask.totalBytes > 0L) {
                                "Update paused · ${formatLibraryMb(activeTask.bytesDownloaded)} / ${formatLibraryMb(activeTask.totalBytes)}"
                            } else {
                                "Update paused · Waiting for connection"
                            }
                            Text(
                                text = pausedText,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else if (activeTask.status == "DOWNLOADING" && activeTask.totalBytes > 0L) {
                            val progress = (activeTask.bytesDownloaded.toFloat() / activeTask.totalBytes.toFloat())
                                .coerceIn(0f, 1f)
                            val smoothProgress by animateFloatAsState(
                                targetValue = progress,
                                animationSpec = tween(durationMillis = 450, easing = LinearEasing),
                                label = "libraryUpdateProgress"
                            )
                            LinearWavyProgressIndicator(
                                progress = { smoothProgress },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = "Updating · ${formatLibraryMb(activeTask.bytesDownloaded)} / ${formatLibraryMb(activeTask.totalBytes)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
                            val statusLabel = when (activeTask.status) {
                                "UNPACKING" -> "Unpacking update..."
                                "INSTALLING" -> "Preparing install..."
                                "RESOLVING" -> "Starting update..."
                                else -> "Queued..."
                            }
                            Text(
                                text = statusLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (expandedView && !isSelectionMode) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedIconButton(
                                onClick = { onDeleteGame(game) },
                                enabled = !isUpdating,
                                border = ButtonDefaults.outlinedButtonBorder(enabled = !isUpdating),
                                colors = IconButtonDefaults.outlinedIconButtonColors(
                                    contentColor = ButtonDefaults.outlinedButtonColors().contentColor
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = "Uninstall ${game.title}"
                                )
                            }

                            when {
                                readyApkExists && activeTask != null -> {
                                    Button(
                                        onClick = { onInstallTask(activeTask) },
                                        modifier = Modifier.weight(1.1f),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.InstallMobile,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Install",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                hasUpdate -> {
                                    Button(
                                        onClick = { onUpdateGame(game) },
                                        enabled = !isUpdating,
                                        modifier = Modifier.weight(1.1f),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.SystemUpdate,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Update",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                else -> {
                                    OutlinedButton(
                                        onClick = { onCheckGameUpdate(game) },
                                        enabled = !isCheckingUpdate && !isUpdating,
                                        modifier = Modifier.weight(1.1f),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                                    ) {
                                        if (isCheckingUpdate) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "Checking...",
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        } else {
                                            Icon(
                                                Icons.Default.Refresh,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "Check update",
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }

                            FilledTonalButton(
                                onClick = { onLaunchPackage(game.packageName) },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Icon(
                                    Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Play", maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibraryFilterBottomSheet(
    availableTags: List<String>,
    selectedTags: List<String>,
    onToggleTag: (String) -> Unit,
    onClearTags: () -> Unit,
    onDismiss: () -> Unit
) {
    val tagFilterState = rememberTextFieldState()
    val rawTagInput = tagFilterState.text.toString().trim()
    val customSlug = rawTagInput
        .lowercase()
        .removePrefix("#")
        .replace(Regex("[^a-z0-9]+"), "-")
        .trim('-')
    val sortedAvailableTags = remember(availableTags) {
        availableTags.sortedBy { formatTagLabel(it).lowercase() }
    }
    val filteredTags = if (rawTagInput.isBlank()) {
        sortedAvailableTags
    } else {
        sortedAvailableTags.filter { slug ->
            formatTagLabel(slug).contains(rawTagInput, ignoreCase = true) ||
                slug.contains(customSlug, ignoreCase = true)
        }
    }
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.PartiallyExpanded, SheetValue.Expanded)
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Tags",
                    style = MaterialTheme.typography.titleLargeEmphasized
                )
                if (selectedTags.isNotEmpty()) {
                    TextButton(onClick = onClearTags) {
                        Text("Clear")
                    }
                }
            }

            OutlinedTextField(
                state = tagFilterState,
                placeholder = { Text("Filter tags...") },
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
                        onToggleTag(customSlug)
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
                if (selectedTags.isEmpty() && filteredTags.isEmpty() && customSlug.isBlank()) {
                    Text(
                        text = "Tags appear here once your games' store pages have been loaded.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                } else {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        selectedTags.forEach { activeTag ->
                            FilterChip(
                                selected = true,
                                onClick = { onToggleTag(activeTag) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                label = { Text(formatTagLabel(activeTag)) }
                            )
                        }

                        if (customSlug.isNotBlank() &&
                            customSlug !in selectedTags &&
                            filteredTags.none { it == customSlug }
                        ) {
                            FilterChip(
                                selected = false,
                                onClick = {
                                    onToggleTag(customSlug)
                                    tagFilterState.clearText()
                                },
                                label = { Text("Filter #$customSlug") }
                            )
                        }

                        filteredTags
                            .filter { it !in selectedTags }
                            .forEach { slug ->
                                FilterChip(
                                    selected = false,
                                    onClick = { onToggleTag(slug) },
                                    label = { Text(formatTagLabel(slug)) }
                                )
                            }
                    }
                }
            }
        }
    }
}

private val popularTagLabels: Map<String, String> by lazy {
    buildMap {
        AndroidTag.PopularTags.forEach { put(it.slug, it.label) }
        put("nsfw", "NSFW")
    }
}

private fun formatTagLabel(slug: String): String {
    popularTagLabels[slug]?.let { return it }
    return slug.split("-")
        .filter { it.isNotBlank() }
        .joinToString(" ") { part ->
            part.replaceFirstChar { ch -> ch.uppercaseChar() }
        }
        .ifBlank { "#$slug" }
}

private fun formatLibraryMb(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return "${"%.1f".format(mb)} MB"
}

@Composable
private fun LibrarySortFloatingPill(
    selectedSort: LibrarySort,
    sortAscending: Boolean,
    onSelectSort: (LibrarySort) -> Unit,
    onToggleDirection: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Box {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            shadowElevation = 6.dp,
            tonalElevation = 3.dp
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.height(56.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxHeight()
                        .clickable { menuExpanded = true }
                        .padding(start = 16.dp, end = 12.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Sort,
                        contentDescription = "Sort by",
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = selectedSort.label,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1
                    )
                }

                VerticalDivider(
                    modifier = Modifier.height(22.dp),
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.2f)
                )

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxHeight()
                        .clickable(onClick = onToggleDirection)
                        .padding(start = 10.dp, end = 14.dp)
                ) {
                    Icon(
                        imageVector = if (sortAscending) {
                            Icons.Default.ArrowUpward
                        } else {
                            Icons.Default.ArrowDownward
                        },
                        contentDescription = if (sortAscending) {
                            "Sort ascending"
                        } else {
                            "Sort descending"
                        },
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false }
        ) {
            LibrarySort.entries.forEach { sort ->
                val isSelected = sort == selectedSort
                DropdownMenuItem(
                    text = { Text(sort.label) },
                    leadingIcon = {
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    },
                    onClick = {
                        menuExpanded = false
                        if (!isSelected) {
                            onSelectSort(sort)
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun PullToRefreshSpotlightOverlay(
    onDismiss: () -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "pull_hint_bounce")
    val arrowOffsetDp by infiniteTransition.animateFloat(
        initialValue = -6f,
        targetValue = 10f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pull_hint_offset"
    )
    val spotlightCenterY = 220.dp
    val spotlightRadius = 64.dp
    val scrimColor = Color.Black.copy(alpha = 0.64f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
        ) {
            drawRect(color = scrimColor)
            val center = Offset(size.width / 2f, spotlightCenterY.toPx())
            val radiusPx = spotlightRadius.toPx()
            drawCircle(
                brush = Brush.radialGradient(
                    0f to Color.Black,
                    0.72f to Color.Black,
                    1f to Color.Transparent,
                    center = center,
                    radius = radiusPx * 1.35f
                ),
                radius = radiusPx * 1.35f,
                center = center,
                blendMode = BlendMode.Clear
            )
        }

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = spotlightCenterY - 24.dp)
                .size(48.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                shadowElevation = 6.dp,
                modifier = Modifier.graphicsLayer {
                    translationY = arrowOffsetDp.dp.toPx()
                }
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ArrowDownward,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
            shadowElevation = 8.dp,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = spotlightCenterY + spotlightRadius + 24.dp)
                .padding(horizontal = 24.dp)
                .fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Pull to check for updates",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Swipe down from the top of your library anytime to check all installed games for updates.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    FilledTonalButton(onClick = onDismiss) {
                        Text("Got it")
                    }
                }
            }
        }
    }
}

internal fun formatStorageSize(bytes: Long): String {
    val gb = bytes / (1024.0 * 1024.0 * 1024.0)
    if (gb >= 1.0) return String.format(java.util.Locale.US, "%.2f GB", gb)
    val mb = bytes / (1024.0 * 1024.0)
    if (mb >= 1.0) return String.format(java.util.Locale.US, "%.1f MB", mb)
    val kb = (bytes / 1024.0).coerceAtLeast(1.0)
    return String.format(java.util.Locale.US, "%.0f KB", kb)
}

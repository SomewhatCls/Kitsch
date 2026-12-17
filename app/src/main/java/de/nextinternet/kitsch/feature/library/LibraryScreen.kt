package de.nextinternet.kitsch.feature.library

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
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
import de.nextinternet.kitsch.domain.model.GameSummary
import de.nextinternet.kitsch.domain.model.InstalledGameItem

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LibraryScreen(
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
    val tabs = LibraryTab.entries
    val pagerState = rememberPagerState(
        initialPage = tabs.indexOf(uiState.selectedTab).coerceAtLeast(0),
        pageCount = { tabs.size }
    )
    val installedListState = rememberLazyListState()
    val ownedListState = rememberLazyListState()
    val collectionsListState = rememberLazyListState()

    LaunchedEffect(pagerState.settledPage) {
        val settledTab = tabs[pagerState.settledPage]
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

    LaunchedEffect(uiState.selectedTab) {
        val targetIndex = tabs.indexOf(uiState.selectedTab).coerceAtLeast(0)
        if (!pagerState.isScrollInProgress && pagerState.currentPage != targetIndex) {
            pagerState.animateScrollToPage(targetIndex)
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

    BackHandler(enabled = uiState.isSelectionMode) {
        viewModel.onEvent(LibraryUiEvent.ClearSelection)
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

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            val showFab = uiState.isSelectionMode || (
                uiState.selectedCollection == null &&
                    uiState.selectedTab == LibraryTab.INSTALLED &&
                    uiState.installedGames.isNotEmpty()
                )
            AnimatedVisibility(
                visible = showFab,
                enter = scaleIn() + fadeIn(),
                exit = scaleOut() + fadeOut()
            ) {
                if (uiState.isSelectionMode) {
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
                        text = { Text(label) }
                    )
                } else {
                    ExtendedFloatingActionButton(
                        onClick = {
                            if (pendingUpdateCount > 0) {
                                viewModel.onEvent(LibraryUiEvent.UpdateAll)
                            } else {
                                viewModel.onEvent(LibraryUiEvent.CheckUpdates)
                            }
                        },
                        icon = { Icon(Icons.Default.SystemUpdate, contentDescription = null) },
                        text = {
                            Text(
                                if (pendingUpdateCount > 1) {
                                    "Update all ($pendingUpdateCount)"
                                } else if (pendingUpdateCount == 1) {
                                    "Update (1)"
                                } else {
                                    "Check updates"
                                }
                            )
                        }
                    )
                }
            }
        },
        topBar = {
            val topBarSubtitle = when {
                uiState.isSelectionMode && uiState.selectedStorageBytes > 0L ->
                    "Frees ${formatStorageSize(uiState.selectedStorageBytes)}"
                !uiState.isSelectionMode -> uiState.selectedCollection?.let { "${it.gamesCount} games" }
                else -> null
            }
            val titleText = when {
                uiState.isSelectionMode -> "${uiState.selectedPackageNames.size} selected"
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
                            onClick = { viewModel.onEvent(LibraryUiEvent.SelectAllInstalled) },
                            modifier = Modifier.padding(end = 4.dp)
                        ) {
                            Icon(Icons.Default.SelectAll, contentDescription = "Select all")
                        }
                    }
                },
                collapsedEndPadding = if (uiState.isSelectionMode) 56.dp else 16.dp,
                scrollBehavior = scrollBehavior
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding())
        ) {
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
                    if (uiState.selectedCollection != null) {
                        GameListContent(
                            games = uiState.collectionGames,
                            isLoading = uiState.isLoading,
                            emptyMessage = "No games in this collection yet.",
                            expandedView = uiState.expandedLibraryView,
                            enableCardRecoloring = uiState.enableLibraryCardRecoloring,
                            cachedGameThemes = uiState.cachedGameThemes,
                            onGameClick = { g -> onGameClick(g.url, g.id, g.title, g.coverUrl) }
                        )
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
                                                games = uiState.installedGames,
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
                                                    games = uiState.ownedGames.map { it.game },
                                                    isLoading = uiState.isLoading,
                                                    emptyMessage = "No owned games.",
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
                                                    contentPadding = PaddingValues(16.dp),
                                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                                    modifier = Modifier.fillMaxSize()
                                                ) {
                                                    items(uiState.collections, key = { it.id }) { collection ->
                                                        Card(
                                                            onClick = {
                                                                viewModel.onEvent(
                                                                    LibraryUiEvent.OpenCollection(collection)
                                                                )
                                                            },
                                                            shape = RoundedCornerShape(24.dp),
                                                            colors = CardDefaults.cardColors(
                                                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                                            ),
                                                            modifier = Modifier.fillMaxWidth()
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
    onGameClick: (GameSummary) -> Unit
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
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(if (expandedView) 14.dp else 12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(games, key = { "${it.id}_${it.url}" }) { game ->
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

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun InstalledGamesList(
    games: List<InstalledGameItem>,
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
    onDeleteGame: (InstalledGameItem) -> Unit,
    onInstallTask: (DownloadTaskEntity) -> Unit
) {
    if (games.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text(
                text = "No installed games yet.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    val isSelectionMode = selectedPackageNames.isNotEmpty()
    val haptics = LocalHapticFeedback.current
    val baseColorScheme = MaterialTheme.colorScheme

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 88.dp),
        verticalArrangement = Arrangement.spacedBy(if (expandedView) 14.dp else 12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        items(games, key = { it.gameId }) { game ->
            val hasUpdate = game.gameId in availableUpdates
            val isCheckingUpdate = game.gameId in checkingUpdateGameIds
            val activeTask = activeUpdateTasks[game.gameId]
            val isUpdating = activeTask != null && activeTask.status in setOf(
                "QUEUED",
                "RESOLVING",
                "DOWNLOADING",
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
            val isSelected = game.packageName in selectedPackageNames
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
                                    onGameClick(game)
                                }
                            },
                            onLongClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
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
                        if (activeTask.status == "DOWNLOADING" && activeTask.totalBytes > 0L) {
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
                            FilledTonalIconButton(
                                onClick = { onDeleteGame(game) },
                                enabled = !isUpdating,
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.errorContainer,
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer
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
    }
}

private fun formatLibraryMb(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return "${"%.1f".format(mb)} MB"
}

internal fun formatStorageSize(bytes: Long): String {
    val gb = bytes / (1024.0 * 1024.0 * 1024.0)
    if (gb >= 1.0) return String.format(java.util.Locale.US, "%.2f GB", gb)
    val mb = bytes / (1024.0 * 1024.0)
    if (mb >= 1.0) return String.format(java.util.Locale.US, "%.1f MB", mb)
    val kb = (bytes / 1024.0).coerceAtLeast(1.0)
    return String.format(java.util.Locale.US, "%.0f KB", kb)
}

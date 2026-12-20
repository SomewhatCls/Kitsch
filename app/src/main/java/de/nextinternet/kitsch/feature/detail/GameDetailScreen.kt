package de.nextinternet.kitsch.feature.detail

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.carousel.HorizontalMultiBrowseCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import de.nextinternet.kitsch.core.designsystem.SmoothCollapsingTopAppBar
import de.nextinternet.kitsch.core.network.CustomTabsLauncher
import de.nextinternet.kitsch.domain.model.DescriptionBlock
import de.nextinternet.kitsch.domain.model.GamePageTheme
import de.nextinternet.kitsch.domain.model.InstallState
import de.nextinternet.kitsch.feature.downloads.DownloadProgressSection
import de.nextinternet.kitsch.feature.library.CreateCollectionDialog
import de.nextinternet.kitsch.domain.model.TextRun

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class
)
@Composable
fun GameDetailScreen(
    gameUrl: String,
    gameId: Long,
    title: String,
    coverUrl: String?,
    onBack: () -> Unit,
    onTagClick: (String) -> Unit,
    onPageThemeChanged: (GamePageTheme?) -> Unit = {},
    onInstallApkRequest: (GameDetailEffect.RequestInstallApk) -> Unit = {},
    onRequestUnknownSources: () -> Unit = {},
    onLaunchPackage: (String) -> Unit = {},
    onNavigateToAuth: () -> Unit = {},
    onOpenGame: (gameUrl: String, gameId: Long, title: String, coverUrl: String?, pageTheme: GamePageTheme?) -> Unit = { _, _, _, _, _ -> },
    viewModel: GameDetailViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    LaunchedEffect(gameUrl, gameId) {
        viewModel.onEvent(
            GameDetailUiEvent.Load(
                gameUrl = gameUrl,
                gameId = gameId,
                title = title,
                coverUrl = coverUrl
            )
        )
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onEvent(GameDetailUiEvent.ResumeRefreshOwnership)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var captureWebViewUrl by remember { mutableStateOf<String?>(null) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }
    val uninstallLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.onEvent(GameDetailUiEvent.ResumeRefreshOwnership)
    }

    LaunchedEffect(Unit) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is GameDetailEffect.OpenCustomTab -> CustomTabsLauncher.launch(context, effect.url)
                is GameDetailEffect.OpenDownloadCaptureWebView -> captureWebViewUrl = effect.url
                is GameDetailEffect.LaunchPackage -> onLaunchPackage(effect.packageName)
                is GameDetailEffect.UninstallPackage -> {
                    val intent = Intent(
                        Intent.ACTION_DELETE,
                        "package:${effect.packageName}".toUri()
                    )
                    runCatching { uninstallLauncher.launch(intent) }
                }
                is GameDetailEffect.RequestInstallApk -> onInstallApkRequest(effect)
                GameDetailEffect.RequestUnknownSourcesPermission -> onRequestUnknownSources()
                GameDetailEffect.RequestNotificationPermission -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.POST_NOTIFICATIONS
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
                GameDetailEffect.NavigateToAuth -> onNavigateToAuth()
                is GameDetailEffect.NavigateToGame -> onOpenGame(
                    effect.gameUrl,
                    effect.gameId,
                    effect.title,
                    effect.coverUrl,
                    effect.pageTheme
                )
            }
        }
    }

    LaunchedEffect(uiState.snackbarMessage) {
        val msg = uiState.snackbarMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.onEvent(GameDetailUiEvent.ClearSnackbar)
        }
    }

    LaunchedEffect(uiState.detail) {
        uiState.detail?.let { loaded ->
            onPageThemeChanged(loaded.pageTheme)
        }
    }

    val displayTitle = uiState.detail?.title ?: uiState.fallbackTitle.ifBlank { "Game Details" }
    var viewerImages by remember { mutableStateOf<Pair<List<String>, Int>?>(null) }

    Scaffold(
            modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            containerColor = MaterialTheme.colorScheme.surface,
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.padding(bottom = 84.dp)
                )
            },
            topBar = {
                SmoothCollapsingTopAppBar(
                    title = displayTitle,
                    subtitle = uiState.detail?.author?.takeIf { it.isNotBlank() }?.let { "by $it" },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    actions = {
                        IconButton(onClick = { viewModel.onEvent(GameDetailUiEvent.Refresh) }) {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh game details")
                        }
                    },
                    collapsedEndPadding = 56.dp,
                    expandedHeight = 136.dp,
                    expandedTitleFontSize = 28.sp,
                    maxLinesExpanded = 2,
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrollBehavior = scrollBehavior
                )
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = innerPadding.calculateTopPadding())
            ) {
                when {
                    uiState.isLoading && uiState.detail == null -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            ContainedLoadingIndicator()
                        }
                    }
                    uiState.errorMessage != null && uiState.detail == null -> {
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
                            Button(onClick = { viewModel.onEvent(GameDetailUiEvent.Refresh) }) {
                                Text("Retry")
                            }
                        }
                    }
                    else -> {
                        val detail = uiState.detail
                        val heroImage = detail?.coverUrl ?: uiState.fallbackCoverUrl
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(top = 8.dp, bottom = 104.dp),
                            verticalArrangement = Arrangement.spacedBy(18.dp)
                        ) {
                            if (!heroImage.isNullOrBlank()) {
                                item(key = "hero", contentType = "hero") {
                                    AsyncImage(
                                        model = heroImage,
                                        contentDescription = displayTitle,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp)
                                            .aspectRatio(16f / 9f)
                                            .clip(RoundedCornerShape(28.dp))
                                            .clickable { viewerImages = listOf(heroImage) to 0 }
                                    )
                                }
                            }

                            if (detail != null) {
                                item(key = "header_meta_and_screenshots", contentType = "meta") {
                                    Column(
                                        verticalArrangement = Arrangement.spacedBy(18.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                // Metadata row (Price, Rating, Genre, Status) with uniform 32.dp pill alignment
                                FlowRow(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    itemVerticalAlignment = Alignment.CenterVertically
                                ) {
                                    val priceLabel = if (detail.isFree) {
                                        "Free"
                                    } else {
                                        val amount = detail.priceAmount ?: 0.0
                                        "${detail.priceCurrency ?: "USD"} ${"%.2f".format(amount)}"
                                    }
                                    Surface(
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        shape = CircleShape,
                                        modifier = Modifier.height(32.dp)
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier.padding(horizontal = 14.dp)
                                        ) {
                                            Text(
                                                text = priceLabel,
                                                style = MaterialTheme.typography.labelLarge
                                            )
                                        }
                                    }
                                    if (detail.ratingValue != null) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.tertiaryContainer,
                                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                            shape = CircleShape,
                                            modifier = Modifier.height(32.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 12.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Star,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                val countText = detail.ratingCount?.let { " ($it)" }.orEmpty()
                                                Text(
                                                    text = "${"%.1f".format(detail.ratingValue)}$countText",
                                                    style = MaterialTheme.typography.labelLarge
                                                )
                                            }
                                        }
                                    }
                                    val isShowingInstalledSize = uiState.installedSizeBytes != null
                                    val displaySizeBytes = uiState.installedSizeBytes ?: uiState.downloadSizeBytes
                                    displaySizeBytes?.let { bytes ->
                                        Surface(
                                            color = MaterialTheme.colorScheme.secondaryContainer,
                                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                            shape = CircleShape,
                                            modifier = Modifier.height(32.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 12.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    imageVector = if (isShowingInstalledSize) {
                                                        Icons.Default.Storage
                                                    } else {
                                                        Icons.Default.Download
                                                    },
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Text(
                                                    text = formatFileSize(bytes),
                                                    style = MaterialTheme.typography.labelLarge
                                                )
                                            }
                                        }
                                    }
                                    detail.genre?.let { genre ->
                                        Surface(
                                            color = MaterialTheme.colorScheme.surface,
                                            contentColor = MaterialTheme.colorScheme.onSurface,
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                            modifier = Modifier.height(32.dp)
                                        ) {
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier.padding(horizontal = 12.dp)
                                            ) {
                                                Text(
                                                    text = genre,
                                                    style = MaterialTheme.typography.labelLarge
                                                )
                                            }
                                        }
                                    }
                                    detail.status?.let { status ->
                                        Surface(
                                            color = MaterialTheme.colorScheme.surface,
                                            contentColor = MaterialTheme.colorScheme.onSurface,
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                            modifier = Modifier.height(32.dp)
                                        ) {
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier.padding(horizontal = 12.dp)
                                            ) {
                                                Text(
                                                    text = status,
                                                    style = MaterialTheme.typography.labelLarge
                                                )
                                            }
                                        }
                                    }
                                }

                                val activeProgressInstall = when (val s = uiState.installState) {
                                    is InstallState.Downloading -> s
                                    InstallState.Installing -> InstallState.Downloading(
                                        status = "INSTALLING",
                                        progress = null,
                                        bytesDownloaded = 0L,
                                        totalBytes = 0L
                                    )
                                    else -> null
                                }
                                var lastProgressInstall by remember {
                                    mutableStateOf<InstallState.Downloading?>(null)
                                }
                                if (activeProgressInstall != null) {
                                    lastProgressInstall = activeProgressInstall
                                }
                                AnimatedVisibility(
                                    visible = activeProgressInstall != null,
                                    enter = fadeIn(tween(220)) +
                                        expandVertically(
                                            tween(durationMillis = 280, easing = FastOutSlowInEasing)
                                        ),
                                    exit = fadeOut(tween(180)) +
                                        shrinkVertically(
                                            tween(durationMillis = 260, easing = FastOutSlowInEasing)
                                        )
                                ) {
                                    lastProgressInstall?.let { progressState ->
                                        Surface(
                                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                            shape = RoundedCornerShape(20.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(start = 16.dp, end = 16.dp, top = 18.dp)
                                        ) {
                                            DownloadProgressSection(
                                                status = progressState.status,
                                                bytesDownloaded = progressState.bytesDownloaded,
                                                totalBytes = progressState.totalBytes,
                                                statusMessage = progressState.statusMessage,
                                                onPause = if (progressState.status != "INSTALLING") {
                                                    { viewModel.onEvent(GameDetailUiEvent.PauseDownload) }
                                                } else {
                                                    null
                                                },
                                                onResume = if (progressState.status != "INSTALLING") {
                                                    { viewModel.onEvent(GameDetailUiEvent.ResumeDownload) }
                                                } else {
                                                    null
                                                },
                                                onCancel = if (progressState.status != "INSTALLING") {
                                                    { viewModel.onEvent(GameDetailUiEvent.CancelDownload) }
                                                } else {
                                                    null
                                                },
                                                modifier = Modifier.padding(16.dp)
                                            )
                                        }
                                    }
                                }
                                }

                                if (detail.screenshots.isNotEmpty()) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            text = "Screenshots",
                                            style = MaterialTheme.typography.titleMediumEmphasized,
                                            modifier = Modifier.padding(horizontal = 16.dp)
                                        )
                                        val carouselState = rememberCarouselState { detail.screenshots.size }
                                        HorizontalMultiBrowseCarousel(
                                            state = carouselState,
                                            preferredItemWidth = 280.dp,
                                            itemSpacing = 12.dp,
                                            contentPadding = PaddingValues(horizontal = 16.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(180.dp)
                                        ) { index ->
                                            AsyncImage(
                                                model = detail.screenshots[index],
                                                contentDescription = "Screenshot ${index + 1}",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .maskClip(MaterialTheme.shapes.extraLarge)
                                                    .clickable {
                                                        viewerImages = detail.screenshots to index
                                                    }
                                            )
                                        }
                                    }
                                }
                                    }
                                }

                                // Rich Formatted Description lazily rendered per block
                                if (detail.descriptionBlocks.isNotEmpty()) {
                                    itemsIndexed(
                                        items = detail.descriptionBlocks,
                                        key = { index, _ -> "desc_$index" },
                                        contentType = { _, block -> block::class.simpleName ?: "block" }
                                    ) { _, block ->
                                        DescriptionBlockItem(
                                            block = block,
                                            onOpenLink = { url ->
                                                viewModel.onEvent(GameDetailUiEvent.OpenDescriptionLink(url))
                                            },
                                            onImageClick = { url -> viewerImages = listOf(url) to 0 },
                                            modifier = Modifier.padding(horizontal = 16.dp)
                                        )
                                    }
                                } else if (detail.description.isNotBlank()) {
                                    item(key = "plain_description", contentType = "plain_description") {
                                        Column(
                                            modifier = Modifier.padding(horizontal = 16.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = "About",
                                                style = MaterialTheme.typography.titleMediumEmphasized
                                            )
                                            Text(
                                                text = detail.description,
                                                style = MaterialTheme.typography.bodyLarge,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                    }
                                }

                                if (detail.tags.isNotEmpty()) {
                                    item(key = "tags", contentType = "tags") {
                                        Column(
                                            modifier = Modifier.padding(horizontal = 16.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text(
                                                text = "Tags",
                                                style = MaterialTheme.typography.titleMediumEmphasized
                                            )
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                detail.tags.forEach { tag ->
                                                    AssistChip(
                                                        onClick = { onTagClick(tag) },
                                                        label = { Text("#$tag") }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // FloatingToolbar positioned cleanly above NavigationSuiteScaffold bottom bar.
                        // Inner Button (animateContentSize) and conditional IconButtons (AnimatedVisibility)
                        // drive smooth width changes directly without nested-spring clipping.
                        HorizontalFloatingToolbar(
                            expanded = true,
                            colors = FloatingToolbarDefaults.standardFloatingToolbarColors(
                                toolbarContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                toolbarContentColor = MaterialTheme.colorScheme.onSurface
                            ),
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = FloatingToolbarDefaults.ScreenOffset)
                                .pointerInput(Unit) {}
                        ) {
                            val (ctaLabel, ctaIcon, ctaEnabled) = when (val s = uiState.installState) {
                                InstallState.Checking -> Triple("Checking...", Icons.Default.Download, false)
                                InstallState.SignInRequired -> Triple("Sign in to Download", Icons.Default.Download, true)
                                is InstallState.NotOwned -> Triple("Buy (${s.priceLabel})", Icons.Default.ShoppingCart, true)
                                InstallState.NoAndroidApk -> Triple("Open on itch.io", Icons.AutoMirrored.Filled.OpenInNew, true)
                                is InstallState.DownloadAvailable -> Triple("Download", Icons.Default.Download, true)
                                is InstallState.Downloading -> when (s.status) {
                                    "PAUSED" -> Triple("Resume", Icons.Default.PlayArrow, true)
                                    "UNPACKING" -> Triple("Unpacking...", Icons.Default.Download, false)
                                    else -> Triple("Pause", Icons.Default.Pause, true)
                                }
                                InstallState.Installing -> Triple("Installing...", Icons.Default.InstallMobile, false)
                                is InstallState.ReadyToInstall -> Triple("Install", Icons.Default.InstallMobile, true)
                                is InstallState.UpdateAvailable -> Triple("Update", Icons.Default.SystemUpdate, true)
                                is InstallState.Installed -> Triple("Play", Icons.Default.PlayArrow, true)
                            }

                            Button(
                                onClick = { viewModel.onEvent(GameDetailUiEvent.PrimaryAction) },
                                enabled = ctaEnabled
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.animateContentSize(
                                        animationSpec = tween(
                                            durationMillis = 280,
                                            easing = FastOutSlowInEasing
                                        )
                                    )
                                ) {
                                    Icon(ctaIcon, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(ctaLabel, maxLines = 1, softWrap = false)
                                }
                            }

                            val activeDownloadState = uiState.installState as? InstallState.Downloading
                            val showCancelButton = activeDownloadState != null &&
                                activeDownloadState.status != "UNPACKING"
                            val showUninstallButton = uiState.installState is InstallState.Installed ||
                                uiState.installState is InstallState.UpdateAvailable

                            AnimatedVisibility(
                                visible = showCancelButton,
                                enter = fadeIn(tween(220)) +
                                    expandHorizontally(
                                        tween(durationMillis = 280, easing = FastOutSlowInEasing)
                                    ),
                                exit = fadeOut(tween(180)) +
                                    shrinkHorizontally(
                                        tween(durationMillis = 280, easing = FastOutSlowInEasing)
                                    )
                            ) {
                                IconButton(onClick = { viewModel.onEvent(GameDetailUiEvent.CancelDownload) }) {
                                    Icon(
                                        Icons.Default.Close,
                                        contentDescription = "Cancel download"
                                    )
                                }
                            }

                            AnimatedVisibility(
                                visible = showUninstallButton,
                                enter = fadeIn(tween(220)) +
                                    expandHorizontally(
                                        tween(durationMillis = 280, easing = FastOutSlowInEasing)
                                    ),
                                exit = fadeOut(tween(180)) +
                                    shrinkHorizontally(
                                        tween(durationMillis = 280, easing = FastOutSlowInEasing)
                                    )
                            ) {
                                IconButton(onClick = { viewModel.onEvent(GameDetailUiEvent.Uninstall) }) {
                                    Icon(
                                        Icons.Default.DeleteOutline,
                                        contentDescription = "Uninstall"
                                    )
                                }
                            }

                            IconButton(onClick = { viewModel.onEvent(GameDetailUiEvent.OpenCollectionSheet) }) {
                                Icon(Icons.Default.BookmarkAdd, contentDescription = "Add to collection")
                            }

                            IconButton(onClick = { viewModel.onEvent(GameDetailUiEvent.OpenInCustomTab) }) {
                                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "Open on itch.io")
                            }
                        }
                    }
                }
                AnimatedVisibility(
                    visible = uiState.isResolvingLink,
                    enter = fadeIn(tween(200)) +
                        expandVertically(
                            tween(durationMillis = 240, easing = FastOutSlowInEasing)
                        ),
                    exit = fadeOut(tween(160)) +
                        shrinkVertically(
                            tween(durationMillis = 220, easing = FastOutSlowInEasing)
                        ),
                    modifier = Modifier.align(Alignment.TopCenter)
                ) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        if (uiState.showCollectionSheet) {
            val collectionSheetState = rememberBottomSheetState(
                initialValue = SheetValue.Hidden,
                enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
            )
            ModalBottomSheet(
                onDismissRequest = { viewModel.onEvent(GameDetailUiEvent.DismissCollectionSheet) },
                sheetState = collectionSheetState,
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Add to collection",
                                style = MaterialTheme.typography.titleLargeEmphasized
                            )
                            if (uiState.isAuthenticated && uiState.collections.isNotEmpty()) {
                                val count = uiState.collections.size
                                Text(
                                    text = if (count == 1) "1 collection" else "$count collections",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (uiState.isAuthenticated) {
                            FilledTonalButton(
                                onClick = {
                                    viewModel.onEvent(GameDetailUiEvent.OpenCreateCollectionDialog)
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("New")
                            }
                        }
                    }
                    when {
                        !uiState.isAuthenticated -> {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Text(
                                        text = "Sign in to use collections.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Button(
                                        onClick = {
                                            viewModel.onEvent(GameDetailUiEvent.DismissCollectionSheet)
                                            onNavigateToAuth()
                                        }
                                    ) {
                                        Text("Sign in")
                                    }
                                }
                            }
                        }
                        uiState.isLoadingCollections && uiState.collections.isEmpty() -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                ContainedLoadingIndicator()
                            }
                        }
                        uiState.collectionsError != null && uiState.collections.isEmpty() -> {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = uiState.collectionsError ?: "Could not load collections.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                    FilledTonalButton(
                                        onClick = { viewModel.onEvent(GameDetailUiEvent.OpenCollectionSheet) }
                                    ) {
                                        Text("Retry")
                                    }
                                }
                            }
                        }
                        uiState.collections.isEmpty() -> {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "No collections yet. Tap New to create one and save this game.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(16.dp)
                                )
                            }
                        }
                        else -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                val lastIndex = uiState.collections.lastIndex
                                uiState.collections.forEachIndexed { index, collection ->
                                    val itemShape = when {
                                        lastIndex == 0 -> RoundedCornerShape(20.dp)
                                        index == 0 -> RoundedCornerShape(
                                            topStart = 20.dp,
                                            topEnd = 20.dp,
                                            bottomStart = 6.dp,
                                            bottomEnd = 6.dp
                                        )
                                        index == lastIndex -> RoundedCornerShape(
                                            topStart = 6.dp,
                                            topEnd = 6.dp,
                                            bottomStart = 20.dp,
                                            bottomEnd = 20.dp
                                        )
                                        else -> RoundedCornerShape(6.dp)
                                    }
                                    Surface(
                                        onClick = {
                                            viewModel.onEvent(GameDetailUiEvent.AddToCollection(collection.id))
                                        },
                                        shape = itemShape,
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 16.dp, vertical = 14.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            Column(
                                                modifier = Modifier.weight(1f),
                                                verticalArrangement = Arrangement.spacedBy(2.dp)
                                            ) {
                                                Text(
                                                    text = collection.title,
                                                    style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = if (collection.gamesCount == 1) {
                                                        "1 game"
                                                    } else {
                                                        "${collection.gamesCount} games"
                                                    },
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Text(
                                                text = "Add",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = MaterialTheme.colorScheme.primary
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
        if (uiState.showCreateCollectionDialog) {
            CreateCollectionDialog(
                confirmLabel = if ((uiState.detail?.gameId ?: 0L) > 0L) "Create & add" else "Create",
                isCreating = uiState.isCreatingCollection,
                errorMessage = uiState.createCollectionError,
                onDismiss = { viewModel.onEvent(GameDetailUiEvent.DismissCreateCollectionDialog) },
                onConfirm = { title, isPrivate, _ ->
                    viewModel.onEvent(GameDetailUiEvent.CreateCollectionAndAdd(title, isPrivate))
                }
            )
        }
        uiState.uploadPicker?.let { picker ->
            val uploadSheetState = rememberBottomSheetState(
                initialValue = SheetValue.Hidden,
                enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
            )
            ModalBottomSheet(
                onDismissRequest = { viewModel.onEvent(GameDetailUiEvent.DismissUploadPicker) },
                sheetState = uploadSheetState,
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Choose download",
                            style = MaterialTheme.typography.titleLargeEmphasized
                        )
                        Text(
                            text = "${picker.uploads.size} files found",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        val lastIndex = picker.uploads.lastIndex
                        picker.uploads.forEachIndexed { index, upload ->
                            val isRecommended = upload.id == picker.recommendedUploadId
                            val itemShape = when {
                                lastIndex == 0 -> RoundedCornerShape(20.dp)
                                index == 0 -> RoundedCornerShape(
                                    topStart = 20.dp,
                                    topEnd = 20.dp,
                                    bottomStart = 6.dp,
                                    bottomEnd = 6.dp
                                )
                                index == lastIndex -> RoundedCornerShape(
                                    topStart = 6.dp,
                                    topEnd = 6.dp,
                                    bottomStart = 20.dp,
                                    bottomEnd = 20.dp
                                )
                                else -> RoundedCornerShape(6.dp)
                            }
                            val containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                            val contentColor = MaterialTheme.colorScheme.onSurface
                            val secondaryTextColor = MaterialTheme.colorScheme.onSurfaceVariant

                            val detailParts = buildList {
                                upload.userVersion?.takeIf { it.isNotBlank() }?.let { version ->
                                    add(if (version.startsWith("v", ignoreCase = true)) version else "v$version")
                                }
                                if (upload.isExternal) {
                                    val hostLabel = upload.externalHost?.let { "External · $it" } ?: "External"
                                    add(hostLabel)
                                }
                            }
                            val showFilename = upload.filename.isNotBlank() &&
                                !upload.filename.equals(upload.displayName, ignoreCase = true) &&
                                !upload.isExternal

                            Surface(
                                onClick = {
                                    viewModel.onEvent(GameDetailUiEvent.SelectUpload(upload))
                                },
                                shape = itemShape,
                                color = containerColor,
                                contentColor = contentColor,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = upload.displayName,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (showFilename) {
                                            Text(
                                                text = upload.filename,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = secondaryTextColor,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        if (isRecommended || upload.isDemo || detailParts.isNotEmpty()) {
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                                itemVerticalAlignment = Alignment.CenterVertically
                                            ) {
                                                if (isRecommended) {
                                                    Surface(
                                                        shape = CircleShape,
                                                        color = MaterialTheme.colorScheme.primaryContainer,
                                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                                    ) {
                                                        Text(
                                                            text = "Recommended",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            modifier = Modifier.padding(
                                                                horizontal = 8.dp,
                                                                vertical = 2.dp
                                                            )
                                                        )
                                                    }
                                                }
                                                if (upload.isDemo) {
                                                    Surface(
                                                        shape = CircleShape,
                                                        color = MaterialTheme.colorScheme.tertiaryContainer,
                                                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                                                    ) {
                                                        Text(
                                                            text = "Demo",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            modifier = Modifier.padding(
                                                                horizontal = 8.dp,
                                                                vertical = 2.dp
                                                            )
                                                        )
                                                    }
                                                }
                                                if (detailParts.isNotEmpty()) {
                                                    Text(
                                                        text = detailParts.joinToString(" · "),
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = secondaryTextColor,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    if (upload.sizeBytes > 0L) {
                                        Text(
                                            text = formatFileSize(upload.sizeBytes),
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            color = secondaryTextColor,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        viewerImages?.let { (images, startIndex) ->
            FullScreenImageViewerDialog(
                images = images,
                initialIndex = startIndex,
                onDismiss = { viewerImages = null }
            )
        }
        captureWebViewUrl?.let { targetUrl ->
            DownloadCaptureWebViewDialog(
                url = targetUrl,
                onDownloadCaptured = { downloadUrl, cookie, userAgent, filename, contentLength ->
                    captureWebViewUrl = null
                    viewModel.onEvent(
                        GameDetailUiEvent.CapturedExternalDownload(
                            url = downloadUrl,
                            cookie = cookie,
                            userAgent = userAgent,
                            filename = filename,
                            contentLength = contentLength
                        )
                    )
                },
                onDismiss = { captureWebViewUrl = null }
            )
        }
        uiState.pendingExternalDownload?.let { pending ->
            val hostNote = pending.host?.let { " ($it)" }.orEmpty()
            AlertDialog(
                onDismissRequest = { viewModel.onEvent(GameDetailUiEvent.DismissExternalDownload) },
                title = { Text("External download") },
                text = {
                    Text(
                        "This download is fetched from an external source outside itch.io$hostNote. " +
                            "Only continue if you trust the creator."
                    )
                },
                confirmButton = {
                    Button(
                        onClick = { viewModel.onEvent(GameDetailUiEvent.ConfirmExternalDownload) }
                    ) {
                        Text("Download")
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { viewModel.onEvent(GameDetailUiEvent.DismissExternalDownload) }
                    ) {
                        Text("Cancel")
                    }
                }
            )
        }
}

@Composable
private fun FullScreenImageViewerDialog(
    images: List<String>,
    initialIndex: Int,
    onDismiss: () -> Unit
) {
    if (images.isEmpty()) return
    val safeStart = initialIndex.coerceIn(0, images.lastIndex)
    val pagerState = rememberPagerState(initialPage = safeStart) { images.size }
    var isCurrentPageZoomed by remember { mutableStateOf(false) }

    LaunchedEffect(pagerState.currentPage) {
        isCurrentPageZoomed = false
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.96f))
        ) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = !isCurrentPageZoomed,
                modifier = Modifier.fillMaxSize()
            ) { page ->
                ZoomableImagePage(
                    imageUrl = images[page],
                    contentDescription = "Image ${page + 1}",
                    isActivePage = pagerState.currentPage == page,
                    onZoomChanged = { zoomed ->
                        if (pagerState.currentPage == page) {
                            isCurrentPageZoomed = zoomed
                        }
                    }
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                if (images.size > 1) {
                    Surface(
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.55f),
                        contentColor = Color.White
                    ) {
                        Text(
                            text = "${pagerState.currentPage + 1} / ${images.size}",
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.width(1.dp))
                }

                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.55f),
                    contentColor = Color.White
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close image viewer"
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomableImagePage(
    imageUrl: String,
    contentDescription: String,
    isActivePage: Boolean,
    onZoomChanged: (Boolean) -> Unit
) {
    val scope = rememberCoroutineScope()
    val scale = remember { Animatable(1f) }
    val offset = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(isActivePage) {
        if (!isActivePage && scale.value != 1f) {
            scale.snapTo(1f)
            offset.snapTo(Offset.Zero)
        }
    }

    fun clampOffset(candidate: Offset, targetScale: Float): Offset {
        if (targetScale <= 1f) return Offset.Zero
        val maxX = ((containerSize.width * targetScale) - containerSize.width) / 2f
        val maxY = ((containerSize.height * targetScale) - containerSize.height) / 2f
        return Offset(
            x = candidate.x.coerceIn(-maxX.coerceAtLeast(0f), maxX.coerceAtLeast(0f)),
            y = candidate.y.coerceIn(-maxY.coerceAtLeast(0f), maxY.coerceAtLeast(0f))
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = { tapOffset ->
                        val animSpec = tween<Float>(durationMillis = 220, easing = FastOutSlowInEasing)
                        val offsetSpec = tween<Offset>(durationMillis = 220, easing = FastOutSlowInEasing)
                        if (scale.value > 1.05f) {
                            onZoomChanged(false)
                            scope.launch { scale.animateTo(1f, animationSpec = animSpec) }
                            scope.launch { offset.animateTo(Offset.Zero, animationSpec = offsetSpec) }
                        } else {
                            val targetScale = 2.5f
                            val centerX = containerSize.width / 2f
                            val centerY = containerSize.height / 2f
                            val focusOffset = Offset(
                                x = (centerX - tapOffset.x) * (targetScale - 1f),
                                y = (centerY - tapOffset.y) * (targetScale - 1f)
                            )
                            val clamped = clampOffset(focusOffset, targetScale)
                            onZoomChanged(true)
                            scope.launch { scale.animateTo(targetScale, animationSpec = animSpec) }
                            scope.launch { offset.animateTo(clamped, animationSpec = offsetSpec) }
                        }
                    }
                )
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var panExceededSlop = false
                    var accumulatedPan = Offset.Zero
                    do {
                        val event = awaitPointerEvent()
                        val pointerCount = event.changes.count { it.pressed }
                        val panChange = event.calculatePan()
                        if (pointerCount == 1 && scale.value > 1.01f && !panExceededSlop) {
                            accumulatedPan += panChange
                            if (accumulatedPan.getDistance() > viewConfiguration.touchSlop) {
                                panExceededSlop = true
                            }
                        }
                        if (pointerCount > 1 || (scale.value > 1.01f && panExceededSlop)) {
                            val zoomChange = event.calculateZoom()
                            val newScale = (scale.value * zoomChange).coerceIn(1f, 5f)
                            val newOffset = if (newScale > 1.01f) {
                                clampOffset(offset.value + panChange, newScale)
                            } else {
                                Offset.Zero
                            }
                            scope.launch {
                                scale.snapTo(newScale)
                                offset.snapTo(newOffset)
                            }
                            onZoomChanged(newScale > 1.01f)
                            event.changes.forEach { change ->
                                if (change.pressed) change.consume()
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center
    ) {
        AsyncImage(
            model = imageUrl,
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                    translationX = offset.value.x
                    translationY = offset.value.y
                }
        )
    }
}

@Composable
private fun DescriptionBlockItem(
    block: DescriptionBlock,
    onOpenLink: (String) -> Unit,
    onImageClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val linkColor = MaterialTheme.colorScheme.primary

    when (block) {
        is DescriptionBlock.Heading -> {
            val style = when (block.level) {
                1 -> MaterialTheme.typography.headlineSmallEmphasized
                2 -> MaterialTheme.typography.titleLargeEmphasized
                else -> MaterialTheme.typography.titleMediumEmphasized
            }
            val annotated = remember(block.runs, linkColor) {
                buildRunsAnnotatedString(block.runs, linkColor, onOpenLink)
            }
            Text(
                text = annotated,
                style = style,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = modifier.padding(top = 6.dp)
            )
        }

        is DescriptionBlock.Paragraph -> {
            val annotated = remember(block.runs, linkColor) {
                buildRunsAnnotatedString(block.runs, linkColor, onOpenLink)
            }
            Text(
                text = annotated,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = if (block.centered) TextAlign.Center else TextAlign.Start,
                modifier = modifier.fillMaxWidth()
            )
        }

        is DescriptionBlock.BulletList -> {
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = modifier.padding(start = 6.dp)
            ) {
                block.items.forEach { itemRuns ->
                    val annotated = remember(itemRuns, linkColor) {
                        buildRunsAnnotatedString(itemRuns, linkColor, onOpenLink)
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "•",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = annotated,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        is DescriptionBlock.Quote -> {
            val annotated = remember(block.runs, linkColor) {
                buildRunsAnnotatedString(block.runs, linkColor, onOpenLink)
            }
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(16.dp),
                modifier = modifier.fillMaxWidth()
            ) {
                Row(modifier = Modifier.height(IntrinsicSize.Min)) {
                    Box(
                        modifier = Modifier
                            .width(4.dp)
                            .fillMaxHeight()
                            .background(MaterialTheme.colorScheme.primary)
                    )
                    Text(
                        text = annotated,
                        style = MaterialTheme.typography.bodyLarge.copy(fontStyle = FontStyle.Italic),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        }

        is DescriptionBlock.InlineImage -> {
            Box(
                modifier = modifier.fillMaxWidth(),
                contentAlignment = if (block.centered) Alignment.Center else Alignment.CenterStart
            ) {
                DescriptionInlineImage(
                    block = block,
                    inRow = false,
                    onOpenLink = onOpenLink,
                    onImageClick = onImageClick
                )
            }
        }

        is DescriptionBlock.ImageRow -> {
            FlowRow(
                horizontalArrangement = if (block.centered) {
                    Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)
                } else {
                    Arrangement.spacedBy(12.dp)
                },
                verticalArrangement = Arrangement.spacedBy(12.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
                modifier = modifier.fillMaxWidth()
            ) {
                block.images.forEach { imageBlock ->
                    DescriptionInlineImage(
                        block = imageBlock,
                        inRow = true,
                        onOpenLink = onOpenLink,
                        onImageClick = onImageClick
                    )
                }
            }
        }

        DescriptionBlock.Divider -> {
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant,
                modifier = modifier.padding(vertical = 4.dp)
            )
        }
    }
}

private const val COMPACT_ICON_MAX_DP = 48

@Composable
private fun DescriptionInlineImage(
    block: DescriptionBlock.InlineImage,
    inRow: Boolean,
    onOpenLink: (String) -> Unit,
    onImageClick: (String) -> Unit
) {
    var decodedSize by remember(block.url) { mutableStateOf<IntSize?>(null) }

    val maxWidthDp = remember(block.widthPx, block.heightPx, block.isCompactIcon, decodedSize) {
        val decoded = decodedSize
        val htmlWidth = block.widthPx?.takeIf { it > 0 }
        val htmlHeight = block.heightPx?.takeIf { it > 0 }
        val aspectFromDecoded = if (decoded != null && decoded.width > 0 && decoded.height > 0) {
            decoded.width.toFloat() / decoded.height.toFloat()
        } else {
            null
        }

        val decodedIsWideBanner = decoded != null && decoded.width >= 160 && decoded.height > 0 &&
            decoded.width.toFloat() / decoded.height.toFloat() >= 2.0f
        val htmlIsWideBanner = (htmlWidth != null && htmlWidth > 200) ||
            (htmlWidth != null && htmlHeight != null && htmlWidth >= htmlHeight * 2 && htmlWidth >= 120)
        val capAsCompactIcon = block.isCompactIcon && !decodedIsWideBanner && !htmlIsWideBanner

        val rawTargetPx = when {
            htmlWidth != null && decoded != null && decoded.width > 0 ->
                minOf(htmlWidth, decoded.width)
            htmlWidth != null -> htmlWidth
            htmlHeight != null && aspectFromDecoded != null && decoded != null ->
                minOf((htmlHeight * aspectFromDecoded).toInt().coerceAtLeast(1), decoded.width)
            decoded != null && decoded.width > 0 -> decoded.width
            else -> null
        }

        val effectiveTargetPx = if (capAsCompactIcon && rawTargetPx != null) {
            minOf(rawTargetPx, COMPACT_ICON_MAX_DP)
        } else {
            rawTargetPx
        }
        effectiveTargetPx?.dp ?: Dp.Unspecified
    }

    val maxHeightDp = block.heightPx?.takeIf { it > 0 }?.dp ?: Dp.Unspecified
    val cornerRadius = when {
        maxWidthDp != Dp.Unspecified && maxWidthDp < 64.dp -> 8.dp
        maxWidthDp != Dp.Unspecified && maxWidthDp < 200.dp -> 12.dp
        else -> 20.dp
    }

    val sizeModifier = if (inRow) {
        when {
            maxWidthDp != Dp.Unspecified -> Modifier
                .width(maxWidthDp.coerceAtMost(320.dp))
                .then(if (maxHeightDp != Dp.Unspecified) Modifier.heightIn(max = maxHeightDp) else Modifier)
            else -> Modifier
                .widthIn(max = 280.dp)
                .then(if (maxHeightDp != Dp.Unspecified) Modifier.heightIn(max = maxHeightDp) else Modifier)
        }
    } else {
        Modifier
            .then(if (maxWidthDp != Dp.Unspecified) Modifier.widthIn(max = maxWidthDp) else Modifier)
            .then(if (maxHeightDp != Dp.Unspecified) Modifier.heightIn(max = maxHeightDp) else Modifier)
            .fillMaxWidth()
    }

    AsyncImage(
        model = block.url,
        contentDescription = block.alt,
        contentScale = if (maxHeightDp != Dp.Unspecified) ContentScale.Fit else ContentScale.FillWidth,
        onSuccess = { state ->
            val image = state.result.image
            if (image.width > 0 && image.height > 0) {
                decodedSize = IntSize(image.width, image.height)
            }
        },
        modifier = sizeModifier
            .clip(RoundedCornerShape(cornerRadius))
            .let { base ->
                when {
                    !block.linkUrl.isNullOrBlank() ->
                        base.clickable { onOpenLink(block.linkUrl) }
                    maxWidthDp == Dp.Unspecified || maxWidthDp >= 64.dp ->
                        base.clickable { onImageClick(block.url) }
                    else -> base
                }
            }
    )
}

private fun buildRunsAnnotatedString(
    runs: List<TextRun>,
    linkColor: Color,
    onOpenLink: (String) -> Unit
): AnnotatedString = buildAnnotatedString {
    runs.forEach { run ->
        val decoration = when {
            run.underline && run.strikethrough -> TextDecoration.combine(
                listOf(TextDecoration.Underline, TextDecoration.LineThrough)
            )
            run.underline -> TextDecoration.Underline
            run.strikethrough -> TextDecoration.LineThrough
            run.linkUrl != null -> TextDecoration.Underline
            else -> TextDecoration.None
        }
        val spanStyle = SpanStyle(
            fontWeight = if (run.bold) FontWeight.Bold else null,
            fontStyle = if (run.italic) FontStyle.Italic else null,
            textDecoration = decoration,
            color = if (run.linkUrl != null) linkColor else Color.Unspecified
        )
        if (!run.linkUrl.isNullOrBlank()) {
            withLink(
                LinkAnnotation.Url(
                    url = run.linkUrl,
                    styles = TextLinkStyles(style = spanStyle),
                    linkInteractionListener = { onOpenLink(run.linkUrl) }
                )
            ) {
                append(run.text)
            }
        } else {
            withStyle(spanStyle) {
                append(run.text)
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun DownloadCaptureWebViewDialog(
    url: String,
    onDownloadCaptured: (
        downloadUrl: String,
        cookie: String?,
        userAgent: String?,
        filename: String,
        contentLength: Long
    ) -> Unit,
    onDismiss: () -> Unit
) {
    var currentUrl by remember(url) { mutableStateOf(url) }
    var captured by remember(url) { mutableStateOf(false) }
    var isLoadingPage by remember(url) { mutableStateOf(true) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = true
        )
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = currentUrl.substringAfter("://").substringBefore("/").ifBlank { "External download" },
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Tap the download link to download in Kitsch",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (isLoadingPage) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                    )
                } else {
                    HorizontalDivider()
                }

                var webViewRef by remember { mutableStateOf<WebView?>(null) }
                DisposableEffect(Unit) {
                    onDispose {
                        webViewRef?.apply {
                            stopLoading()
                            destroy()
                        }
                        webViewRef = null
                    }
                }

                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            webViewRef = this
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            settings.setSupportMultipleWindows(false)

                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): Boolean {
                                    val nextUrl = request?.url?.toString() ?: return false
                                    if (nextUrl.startsWith("http://") || nextUrl.startsWith("https://")) {
                                        currentUrl = nextUrl
                                        isLoadingPage = true
                                        return false
                                    }
                                    return true
                                }

                                override fun onPageFinished(view: WebView?, finishedUrl: String?) {
                                    isLoadingPage = false
                                    if (!finishedUrl.isNullOrBlank()) {
                                        currentUrl = finishedUrl
                                    }
                                }
                            }

                            setDownloadListener { downloadUrl, userAgent, contentDisposition, mimetype, contentLength ->
                                if (captured || downloadUrl.isNullOrBlank()) return@setDownloadListener
                                captured = true
                                val cookie = runCatching {
                                    CookieManager.getInstance().getCookie(downloadUrl)
                                }.getOrNull()
                                val guessedName = URLUtil.guessFileName(
                                    downloadUrl,
                                    contentDisposition,
                                    mimetype
                                ).ifBlank { "download.apk" }
                                post {
                                    stopLoading()
                                    onDownloadCaptured(
                                        downloadUrl,
                                        cookie,
                                        userAgent,
                                        guessedName,
                                        contentLength
                                    )
                                }
                            }

                            loadUrl(url)
                        }
                    }
                )
            }
        }
    }
}

private fun formatFileSize(bytes: Long): String {
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    val gb = mb / 1024.0
    return when {
        gb >= 1.0 -> "${"%.2f".format(gb)} GB"
        mb >= 100.0 -> "${"%.0f".format(mb)} MB"
        mb >= 1.0 -> "${"%.1f".format(mb)} MB"
        else -> "${"%.0f".format(kb.coerceAtLeast(1.0))} KB"
    }
}


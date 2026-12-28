package de.nextinternet.kitsch.feature.navigation

import android.app.Activity
import android.content.Intent
import android.provider.Settings
import androidx.core.net.toUri
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirective
import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import androidx.compose.material3.adaptive.navigation3.rememberListDetailSceneStrategy
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import de.nextinternet.kitsch.core.designsystem.animateColorSchemeAsState
import de.nextinternet.kitsch.core.designsystem.withGamePageTheme
import de.nextinternet.kitsch.core.network.CustomTabsLauncher
import de.nextinternet.kitsch.data.settings.AppThemeMode
import de.nextinternet.kitsch.domain.model.GamePageTheme
import de.nextinternet.kitsch.feature.auth.AuthScreen
import de.nextinternet.kitsch.feature.auth.LicensesScreen
import de.nextinternet.kitsch.feature.browse.BrowseScreen
import de.nextinternet.kitsch.feature.detail.GameDetailScreen
import de.nextinternet.kitsch.feature.downloads.DownloadsScreen
import de.nextinternet.kitsch.feature.library.LibraryScreen
import de.nextinternet.kitsch.feature.onboarding.PermissionsOnboardingScreen

@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun KitschApp(
    themeViewModel: AppThemeViewModel = hiltViewModel(),
    openDownloadsSignal: Int = 0
) {
    val context = LocalContext.current
    val view = LocalView.current
    val systemDark = isSystemInDarkTheme()
    val preferences by themeViewModel.preferences.collectAsStateWithLifecycle()
    val isPreferencesLoaded by themeViewModel.isPreferencesLoaded.collectAsStateWithLifecycle()
    val appUpdateState by themeViewModel.appUpdateState.collectAsStateWithLifecycle()
    val showUpdateDialog by themeViewModel.showUpdateDialog.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    var canInstallUnknownApps by remember { mutableStateOf(themeViewModel.canRequestPackageInstalls()) }

    val enableGamePageRecoloring = preferences.enableGamePageRecoloring
    val baseDark = when (preferences.themeMode) {
        AppThemeMode.SYSTEM -> systemDark
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }

    val topLevelBackStack = remember {
        TopLevelBackStack<NavKey>(KitschNavKey.Browse).apply {
            if (openDownloadsSignal > 0) {
                selectTopLevel(KitschNavKey.Downloads)
            }
        }
    }
    var pendingBrowseTag by remember { mutableStateOf<String?>(null) }
    var pendingBrowseReset by remember { mutableStateOf(false) }
    val gamePageThemes = remember { mutableStateMapOf<String, GamePageTheme?>() }

    var onboardingActive by rememberSaveable { mutableStateOf(false) }
    val needsOnboarding = isPreferencesLoaded && (
        onboardingActive || themeViewModel.shouldShowPermissionsOnboarding(preferences)
    )

    LaunchedEffect(isPreferencesLoaded, needsOnboarding, preferences.completedPermissionsVersion) {
        if (!isPreferencesLoaded) return@LaunchedEffect
        if (needsOnboarding) {
            onboardingActive = true
        } else {
            if (preferences.completedPermissionsVersion < de.nextinternet.kitsch.data.settings.UserPreferences.CURRENT_PERMISSIONS_ONBOARDING_VERSION) {
                themeViewModel.completeOnboarding()
            }
            themeViewModel.checkForAppUpdatesOnStartup()
        }
    }

    DisposableEffect(lifecycleOwner, showUpdateDialog) {
        if (!showUpdateDialog) return@DisposableEffect onDispose {}
        canInstallUnknownApps = themeViewModel.canRequestPackageInstalls()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                canInstallUnknownApps = themeViewModel.canRequestPackageInstalls()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(openDownloadsSignal) {
        if (openDownloadsSignal > 0) {
            topLevelBackStack.selectTopLevel(KitschNavKey.Downloads)
        }
    }

    val currentTopKey = topLevelBackStack.backStack.lastOrNull()
    val effectiveGameTheme = if (enableGamePageRecoloring && currentTopKey is KitschNavKey.Detail) {
        gamePageThemes[currentTopKey.gameUrl]
    } else {
        null
    }
    val baseColorScheme = MaterialTheme.colorScheme
    val targetColorScheme = remember(baseColorScheme, effectiveGameTheme) {
        baseColorScheme.withGamePageTheme(effectiveGameTheme)
    }
    val animatedColorScheme = animateColorSchemeAsState(targetColorScheme)

    // Keep system status bar & navigation bar icon contrast synced to the animated surface
    val isDarkSurface = targetColorScheme.surface.luminance() < 0.35f
    DisposableEffect(view, isDarkSurface, baseDark) {
        val window = (view.context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.isAppearanceLightStatusBars = !isDarkSurface
        controller?.isAppearanceLightNavigationBars = !isDarkSurface
        onDispose {
            controller?.isAppearanceLightStatusBars = !baseDark
            controller?.isAppearanceLightNavigationBars = !baseDark
        }
    }

    val configuration = LocalConfiguration.current
    val isLargeScreen = configuration.smallestScreenWidthDp >= 600
    val windowAdaptiveInfo = currentWindowAdaptiveInfoV2()
    val directive = remember(windowAdaptiveInfo, isLargeScreen) {
        val base = calculatePaneScaffoldDirective(windowAdaptiveInfo)
            .copy(horizontalPartitionSpacerSize = 0.dp)
        if (isLargeScreen) base else base.copy(maxHorizontalPartitions = 1)
    }
    val listDetailStrategy = rememberListDetailSceneStrategy<NavKey>(directive = directive)

    val openUnknownSourcesSettings: () -> Unit = remember(context) {
        {
            val manageIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                "package:${context.packageName}".toUri()
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(manageIntent) }.onFailure {
                val detailsIntent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    "package:${context.packageName}".toUri()
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching { context.startActivity(detailsIntent) }
            }
        }
    }

    val launchPackage: (String) -> Unit = remember(context) {
        { packageName ->
            val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName)
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launchIntent)
            }
        }
    }

    if (!isPreferencesLoaded) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface)
        )
        return
    }

    if (needsOnboarding) {
        PermissionsOnboardingScreen(
            canInstallUnknownAppsProvider = { themeViewModel.canRequestPackageInstalls() },
            onRequestUnknownSources = openUnknownSourcesSettings,
            onComplete = {
                onboardingActive = false
                themeViewModel.completeOnboarding()
            }
        )
        return
    }

    MaterialExpressiveTheme(
        colorScheme = animatedColorScheme,
        motionScheme = MaterialTheme.motionScheme
    ) {
        val navItemColors = NavigationSuiteDefaults.itemColors(
            navigationBarItemColors = NavigationBarItemDefaults.colors(
                selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                selectedTextColor = MaterialTheme.colorScheme.onSurface,
                indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
            ),
            navigationRailItemColors = NavigationRailItemDefaults.colors(
                selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                selectedTextColor = MaterialTheme.colorScheme.onSurface,
                indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
            )
        )
        NavigationSuiteScaffold(
            navigationSuiteColors = NavigationSuiteDefaults.colors(
                navigationBarContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                navigationBarContentColor = MaterialTheme.colorScheme.onSurface,
                navigationRailContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                navigationRailContentColor = MaterialTheme.colorScheme.onSurface
            ),
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            navigationSuiteItems = {
                TopLevelDestination.entries.forEach { destination ->
                    val selected = destination.route == topLevelBackStack.topLevelKey
                    item(
                        selected = selected,
                        onClick = {
                            if (selected) {
                                topLevelBackStack.popToRoot(destination.route)
                                if (destination.route == KitschNavKey.Browse) {
                                    pendingBrowseReset = true
                                }
                            } else {
                                topLevelBackStack.selectTopLevel(destination.route)
                            }
                        },
                        colors = navItemColors,
                        icon = {
                            Icon(
                                imageVector = if (selected) destination.selectedIcon else destination.unselectedIcon,
                                contentDescription = destination.label
                            )
                        },
                        label = { Text(destination.label) }
                    )
                }
            }
        ) {
            NavDisplay(
                backStack = topLevelBackStack.backStack,
                onBack = { topLevelBackStack.popBackStack() },
                entryDecorators = listOf(
                    rememberSaveableStateHolderNavEntryDecorator(),
                    rememberViewModelStoreNavEntryDecorator()
                ),
                sceneStrategies = if (isLargeScreen) listOf(listDetailStrategy) else emptyList(),
                transitionSpec = {
                    val targetKey = targetState.entries.lastOrNull()?.contentKey
                    val initialKey = initialState.entries.lastOrNull()?.contentKey
                    val isSubScreenTransition =
                        targetKey is KitschNavKey.Detail ||
                            initialKey is KitschNavKey.Detail ||
                            targetKey is KitschNavKey.Licenses ||
                            initialKey is KitschNavKey.Licenses
                    if (isSubScreenTransition) {
                        fadeIn(tween(120)) togetherWith fadeOut(tween(80))
                    } else {
                        EnterTransition.None togetherWith ExitTransition.None
                    }
                },
                popTransitionSpec = {
                    val targetKey = targetState.entries.lastOrNull()?.contentKey
                    val initialKey = initialState.entries.lastOrNull()?.contentKey
                    val isSubScreenTransition =
                        targetKey is KitschNavKey.Detail ||
                            initialKey is KitschNavKey.Detail ||
                            targetKey is KitschNavKey.Licenses ||
                            initialKey is KitschNavKey.Licenses
                    if (isSubScreenTransition) {
                        fadeIn(tween(120)) togetherWith fadeOut(tween(80))
                    } else {
                        EnterTransition.None togetherWith ExitTransition.None
                    }
                },
                entryProvider = entryProvider {
                    entry<KitschNavKey.Browse>(
                        metadata = ListDetailSceneStrategy.listPane(
                            detailPlaceholder = {
                                PlaceholderPane("Select a game to view details")
                            }
                        )
                    ) {
                        BrowseScreen(
                            isTopEntry = currentTopKey == KitschNavKey.Browse,
                            externalTagFilter = pendingBrowseTag,
                            onConsumeExternalTag = { pendingBrowseTag = null },
                            resetToDefault = pendingBrowseReset,
                            onConsumeReset = { pendingBrowseReset = false },
                            onGameClick = { game ->
                                topLevelBackStack.navigate(
                                    KitschNavKey.Detail(
                                        gameUrl = game.url,
                                        gameId = game.id,
                                        title = game.title,
                                        coverUrl = game.coverUrl
                                    )
                                )
                            }
                        )
                    }
                    entry<KitschNavKey.Detail>(
                        metadata = ListDetailSceneStrategy.detailPane()
                    ) { detail ->
                        GameDetailScreen(
                            gameUrl = detail.gameUrl,
                            gameId = detail.gameId,
                            title = detail.title,
                            coverUrl = detail.coverUrl,
                            onBack = { topLevelBackStack.popBackStack() },
                            onTagClick = { tag ->
                                pendingBrowseTag = tag
                                topLevelBackStack.popToRoot(KitschNavKey.Browse)
                            },
                            onPageThemeChanged = { theme ->
                                gamePageThemes[detail.gameUrl] = theme
                            },
                            onRequestUnknownSources = openUnknownSourcesSettings,
                            onLaunchPackage = launchPackage,
                            onNavigateToAuth = { topLevelBackStack.selectTopLevel(KitschNavKey.Settings) },
                            onOpenGame = { url, id, title, cover, pageTheme ->
                                gamePageThemes[url] = pageTheme
                                topLevelBackStack.push(
                                    KitschNavKey.Detail(
                                        gameUrl = url,
                                        gameId = id,
                                        title = title,
                                        coverUrl = cover
                                    )
                                )
                            }
                        )
                    }
                    entry<KitschNavKey.Library>(
                        metadata = ListDetailSceneStrategy.listPane(
                            detailPlaceholder = {
                                PlaceholderPane("Select a game from your library")
                            }
                        )
                    ) {
                        LibraryScreen(
                            isTopEntry = currentTopKey == KitschNavKey.Library,
                            onGameClick = { url, id, title, cover ->
                                topLevelBackStack.navigate(
                                    KitschNavKey.Detail(
                                        gameUrl = url,
                                        gameId = id,
                                        title = title,
                                        coverUrl = cover
                                    )
                                )
                            },
                            onLaunchPackage = launchPackage,
                            onRequestUnknownSources = openUnknownSourcesSettings,
                            onNavigateToAuth = { topLevelBackStack.selectTopLevel(KitschNavKey.Settings) }
                        )
                    }
                    entry<KitschNavKey.Downloads>(
                        metadata = ListDetailSceneStrategy.listPane(
                            detailPlaceholder = {
                                PlaceholderPane("Select a download to view details")
                            }
                        )
                    ) {
                        DownloadsScreen(
                            onGameClick = { url, id, title, cover ->
                                topLevelBackStack.navigate(
                                    KitschNavKey.Detail(
                                        gameUrl = url,
                                        gameId = id,
                                        title = title,
                                        coverUrl = cover
                                    )
                                )
                            },
                            onRequestUnknownSources = openUnknownSourcesSettings
                        )
                    }
                    entry<KitschNavKey.Settings> {
                        AuthScreen(
                            onOpenUnknownSourcesSettings = openUnknownSourcesSettings,
                            onOpenLicenses = {
                                topLevelBackStack.navigate(KitschNavKey.Licenses)
                            }
                        )
                    }
                    entry<KitschNavKey.Licenses> {
                        LicensesScreen(
                            onBack = { topLevelBackStack.popBackStack() }
                        )
                    }
                }
            )
        }

        if (showUpdateDialog) {
            AppUpdateDialog(
                state = appUpdateState,
                currentVersion = themeViewModel.currentAppVersion,
                canInstallUnknownApps = canInstallUnknownApps,
                onDownloadUpdate = { release -> themeViewModel.downloadAndInstallUpdate(release) },
                onInstallUpdate = { themeViewModel.installPendingUpdate() },
                onCancelDownload = { themeViewModel.cancelUpdateDownload() },
                onRequestUnknownSources = openUnknownSourcesSettings,
                onOpenReleasePage = { url -> CustomTabsLauncher.launch(context, url) },
                onSkipVersion = { themeViewModel.skipCurrentUpdate() },
                onDismiss = { themeViewModel.dismissUpdateDialog() }
            )
        }
    }
}

@Composable
private fun PlaceholderPane(title: String) {
    Scaffold { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

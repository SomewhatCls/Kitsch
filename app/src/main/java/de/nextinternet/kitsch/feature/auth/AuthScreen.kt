package de.nextinternet.kitsch.feature.auth

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixOff
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.NoAdultContent
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import de.nextinternet.kitsch.core.designsystem.SmoothCollapsingTopAppBar
import de.nextinternet.kitsch.core.network.CustomTabsLauncher
import de.nextinternet.kitsch.data.settings.AppThemeMode
import de.nextinternet.kitsch.data.update.AppUpdateState
import de.nextinternet.kitsch.feature.navigation.formatMb

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AuthScreen(
    onOpenUnknownSourcesSettings: () -> Unit = {},
    onOpenLicenses: () -> Unit = {},
    viewModel: AuthViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val apiKeyState = rememberTextFieldState()
    val snackbarHostState = remember { SnackbarHostState() }
    var showNsfwAgeDialog by remember { mutableStateOf(false) }

    val exportLibraryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            viewModel.onEvent(AuthUiEvent.ExportLibrary(uri))
        }
    }
    val importLibraryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.onEvent(AuthUiEvent.ImportLibrary(uri))
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onEvent(AuthUiEvent.RefreshInstallPermission)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        viewModel.launchAuthUrl.collect { authUrl ->
            CustomTabsLauncher.launch(context, authUrl)
        }
    }

    LaunchedEffect(uiState.snackbarMessage) {
        val msg = uiState.snackbarMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.onEvent(AuthUiEvent.ClearSnackbar)
        }
    }

    Scaffold(
        modifier = Modifier
            .nestedScroll(scrollBehavior.nestedScrollConnection)
            .imePadding(),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            val signedInSubtitle = uiState.user?.username?.takeIf { it.isNotBlank() }?.let { "@$it" }
            SmoothCollapsingTopAppBar(
                title = "Account",
                subtitle = signedInSubtitle,
                scrollBehavior = scrollBehavior,
                collapsedEndPadding = if (uiState.isAuthenticated) 64.dp else 16.dp,
                actions = {
                    if (uiState.isAuthenticated) {
                        FilledTonalIconButton(
                            onClick = { viewModel.onEvent(AuthUiEvent.RefreshProfile) },
                            modifier = Modifier.padding(end = 8.dp)
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh profile")
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding())
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (!uiState.errorMessage.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = uiState.errorMessage.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { viewModel.onEvent(AuthUiEvent.DismissError) }) {
                            Text("Dismiss")
                        }
                    }
                }
            }

            if (uiState.isAuthenticated) {
                Card(
                    shape = RoundedCornerShape(28.dp),
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            val avatarUrl = uiState.user?.resolvedAvatarUrl
                            var avatarLoadFailed by remember(avatarUrl) { mutableStateOf(false) }
                            if (!avatarUrl.isNullOrBlank() && !avatarLoadFailed) {
                                AsyncImage(
                                    model = avatarUrl,
                                    contentDescription = "Profile avatar",
                                    contentScale = ContentScale.Crop,
                                    onError = { avatarLoadFailed = true },
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(CircleShape)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.AccountCircle,
                                    contentDescription = null,
                                    modifier = Modifier.size(64.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = uiState.user?.displayName?.takeIf { it.isNotBlank() }
                                        ?: uiState.user?.username?.takeIf { it.isNotBlank() }
                                        ?: "Signed in",
                                    style = MaterialTheme.typography.titleLargeEmphasized
                                )
                                if (!uiState.user?.username.isNullOrBlank()) {
                                    Text(
                                        text = "@${uiState.user?.username}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (uiState.isProfileOffline) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier.padding(top = 4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.CloudOff,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = "Offline · Showing cached profile",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                            if (uiState.isLoading) {
                                LoadingIndicator(modifier = Modifier.size(32.dp))
                            }
                        }

                        OutlinedButton(
                            onClick = { viewModel.onEvent(AuthUiEvent.SignOut) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Logout,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.size(8.dp))
                            Text("Sign out")
                        }
                    }
                }
            } else {
                Card(
                    shape = RoundedCornerShape(28.dp),
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Sign in to itch.io",
                            style = MaterialTheme.typography.titleLargeEmphasized
                        )
                        Text(
                            text = "Access your owned games, collections, and downloads.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = { viewModel.onEvent(AuthUiEvent.SignInWithOAuth) },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !uiState.isLoading
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Login,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.size(8.dp))
                            Text("Sign in with itch.io")
                        }
                    }
                }

                Card(
                    shape = RoundedCornerShape(28.dp),
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Key,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary
                            )
                            Text(
                                text = "API Key",
                                style = MaterialTheme.typography.titleMediumEmphasized
                            )
                        }
                        Text(
                            text = "Generate one in itch.io Settings → API keys.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedSecureTextField(
                            state = apiKeyState,
                            label = { Text("API Key") },
                            textObfuscationMode = TextObfuscationMode.RevealLastTyped,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedButton(
                            onClick = {
                                val key = apiKeyState.text.toString()
                                apiKeyState.clearText()
                                viewModel.onEvent(AuthUiEvent.SignInWithApiKey(key))
                            },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !uiState.isLoading && apiKeyState.text.isNotBlank()
                        ) {
                            if (uiState.isLoading) {
                                LoadingIndicator(modifier = Modifier.size(24.dp))
                            } else {
                                Text("Connect with API Key")
                            }
                        }
                    }
                }
            }

            val prefs = uiState.preferences

            // Appearance Settings Card
            Text(
                text = "Appearance",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 8.dp, top = 4.dp)
            )
            Card(
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.DarkMode,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Theme",
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)
                        ) {
                            val modes = AppThemeMode.entries
                            modes.forEachIndexed { index, mode ->
                                val shapes = when (index) {
                                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                    modes.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                                }
                                ToggleButton(
                                    checked = prefs.themeMode == mode,
                                    onCheckedChange = { checked ->
                                        if (checked) {
                                            viewModel.onEvent(AuthUiEvent.SetThemeMode(mode))
                                        }
                                    },
                                    shapes = shapes,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(mode.label, maxLines = 1)
                                }
                            }
                        }
                    }

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                            modifier = Modifier.padding(horizontal = 20.dp)
                        )
                        SettingsSwitchRow(
                            icon = Icons.Default.AutoAwesome,
                            title = "Dynamic color",
                            subtitle = "Match your wallpaper colors",
                            checked = prefs.useDynamicColor,
                            onCheckedChange = { viewModel.onEvent(AuthUiEvent.SetUseDynamicColor(it)) }
                        )
                    }

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                    SettingsSwitchRow(
                        icon = Icons.Default.Palette,
                        title = "Game page colors",
                        subtitle = "Use each game's custom colors",
                        checked = prefs.enableGamePageRecoloring,
                        onCheckedChange = { viewModel.onEvent(AuthUiEvent.SetGamePageRecoloring(it)) }
                    )

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                    SettingsSwitchRow(
                        icon = Icons.Default.Palette,
                        title = "Library card colors",
                        subtitle = "Also use game page colors in Library",
                        checked = prefs.enableLibraryCardRecoloring,
                        onCheckedChange = { viewModel.onEvent(AuthUiEvent.SetLibraryCardRecoloring(it)) }
                    )

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                    SettingsSwitchRow(
                        icon = Icons.AutoMirrored.Filled.ViewList,
                        title = "Compact library view",
                        subtitle = "Smaller game cards without quick actions",
                        checked = prefs.compactLibraryView,
                        onCheckedChange = { viewModel.onEvent(AuthUiEvent.SetCompactLibraryView(it)) }
                    )
                }
            }

            // Content Settings Card
            Text(
                text = "Content",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 8.dp, top = 4.dp)
            )
            Card(
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            ) {
                Column {
                    SettingsSwitchRow(
                        icon = Icons.Default.NoAdultContent,
                        title = "Adult content (NSFW)",
                        subtitle = "Show 18+ games in Discover and search",
                        checked = prefs.allowNsfwContent,
                        onCheckedChange = { enabled ->
                            if (enabled) {
                                showNsfwAgeDialog = true
                            } else {
                                viewModel.onEvent(AuthUiEvent.SetAllowNsfwContent(false))
                            }
                        }
                    )

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                    SettingsSwitchRow(
                        icon = Icons.Default.AutoFixOff,
                        title = "No generative AI only",
                        subtitle = "Only show games declared as made without generative AI",
                        checked = prefs.noAiOnly,
                        onCheckedChange = { viewModel.onEvent(AuthUiEvent.SetNoAiOnly(it)) }
                    )
                }
            }

            // Downloads & Installs Settings Card
            Text(
                text = "Downloads & Installs",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 8.dp, top = 4.dp)
            )
            Card(
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onOpenUnknownSourcesSettings)
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.InstallMobile,
                            contentDescription = null,
                            tint = if (uiState.canInstallUnknownApps) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.error
                            }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Install unknown apps",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = if (uiState.canInstallUnknownApps) {
                                    "Allowed"
                                } else {
                                    "Required to install downloaded APKs"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (uiState.canInstallUnknownApps) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.error
                                }
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                    SettingsSwitchRow(
                        icon = Icons.Default.Wifi,
                        title = "Wi-Fi only downloads",
                        subtitle = "Pause downloads on mobile data",
                        checked = prefs.downloadOnWifiOnly,
                        onCheckedChange = { viewModel.onEvent(AuthUiEvent.SetDownloadOnWifiOnly(it)) }
                    )

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                    SettingsSwitchRow(
                        icon = Icons.Default.DeleteSweep,
                        title = "Delete APK after install",
                        subtitle = "Free up space once a game is installed",
                        checked = prefs.deleteApkAfterInstall,
                        onCheckedChange = { viewModel.onEvent(AuthUiEvent.SetDeleteApkAfterInstall(it)) }
                    )

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.onEvent(AuthUiEvent.ClearCache) }
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CleaningServices,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Clear game cache",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "Refresh cached game pages",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { exportLibraryLauncher.launch("kitsch-library.json") }
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Upload,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Export library",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "Save installed games list to a file",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                importLibraryLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                            }
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Import library",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "Restore installed games from a backup",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // App Updates Card
            Text(
                text = "App",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 8.dp, top = 4.dp)
            )
            Card(
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    val updateState = uiState.appUpdateState
                    val versionPrefix = "v${uiState.appVersionName}"
                    val updateSubtitle = when (updateState) {
                        AppUpdateState.Idle -> "$versionPrefix · Check GitHub releases"
                        AppUpdateState.Checking -> "Checking for updates…"
                        is AppUpdateState.UpToDate -> "$versionPrefix · Up to date"
                        is AppUpdateState.UpdateAvailable -> "Update available: ${updateState.release.versionTag}"
                        is AppUpdateState.Downloading -> {
                            if (updateState.totalBytes > 0L) {
                                "Downloading ${formatMb(updateState.downloadedBytes)} / ${formatMb(updateState.totalBytes)}"
                            } else {
                                "Downloading ${formatMb(updateState.downloadedBytes)}"
                            }
                        }
                        is AppUpdateState.ReadyToInstall -> "Ready to install ${updateState.release.versionTag}"
                        is AppUpdateState.Installing -> "Installing ${updateState.release.versionTag}…"
                        is AppUpdateState.Error -> "$versionPrefix · ${updateState.message}"
                    }
                    val hasActiveUpdate = updateState is AppUpdateState.UpdateAvailable ||
                        updateState is AppUpdateState.Downloading ||
                        updateState is AppUpdateState.ReadyToInstall ||
                        updateState is AppUpdateState.Installing
                    val subtitleColor = when (updateState) {
                        is AppUpdateState.UpdateAvailable,
                        is AppUpdateState.ReadyToInstall -> MaterialTheme.colorScheme.primary
                        is AppUpdateState.Error -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = updateState !is AppUpdateState.Checking) {
                                if (hasActiveUpdate) {
                                    viewModel.onEvent(AuthUiEvent.OpenAppUpdateDialog)
                                } else {
                                    viewModel.onEvent(AuthUiEvent.CheckForAppUpdates)
                                }
                            }
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.SystemUpdate,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "App updates",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = updateSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = subtitleColor
                            )
                        }
                        when (updateState) {
                            AppUpdateState.Checking -> {
                                LoadingIndicator(modifier = Modifier.size(24.dp))
                            }
                            is AppUpdateState.UpdateAvailable,
                            is AppUpdateState.ReadyToInstall -> {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            else -> Unit
                        }
                    }

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                    SettingsSwitchRow(
                        icon = Icons.Default.Refresh,
                        title = "Auto-check for updates",
                        subtitle = "Check GitHub releases on startup",
                        checked = prefs.checkForAppUpdatesOnStartup,
                        onCheckedChange = {
                            viewModel.onEvent(AuthUiEvent.SetCheckForAppUpdatesOnStartup(it))
                        }
                    )

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onOpenLicenses)
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Description,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Open source licenses",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "Third-party libraries and licenses",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    if (showNsfwAgeDialog) {
        AlertDialog(
            onDismissRequest = { showNsfwAgeDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Default.NoAdultContent,
                    contentDescription = null
                )
            },
            title = { Text("Confirm you are 18+") },
            text = {
                Text(
                    "Adult content on itch.io may include mature or sexually explicit themes. " +
                        "Please confirm you are at least 18 years old to enable this setting."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showNsfwAgeDialog = false
                        viewModel.onEvent(AuthUiEvent.SetAllowNsfwContent(true))
                    }
                ) {
                    Text("I'm 18 or older")
                }
            },
            dismissButton = {
                TextButton(onClick = { showNsfwAgeDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun SettingsSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

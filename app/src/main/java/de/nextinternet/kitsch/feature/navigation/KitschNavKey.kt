package de.nextinternet.kitsch.feature.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable
sealed interface KitschNavKey : NavKey {

    @Serializable
    data object Browse : KitschNavKey

    @Serializable
    data class Detail(
        val gameUrl: String,
        val gameId: Long = 0L,
        val title: String = "",
        val coverUrl: String? = null
    ) : KitschNavKey

    @Serializable
    data object Library : KitschNavKey

    @Serializable
    data object Downloads : KitschNavKey

    @Serializable
    data object Settings : KitschNavKey

    @Serializable
    data object Licenses : KitschNavKey
}

enum class TopLevelDestination(
    val route: KitschNavKey,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    BROWSE(
        route = KitschNavKey.Browse,
        label = "Discover",
        selectedIcon = Icons.Filled.Explore,
        unselectedIcon = Icons.Outlined.Explore
    ),
    LIBRARY(
        route = KitschNavKey.Library,
        label = "Library",
        selectedIcon = Icons.Filled.SportsEsports,
        unselectedIcon = Icons.Outlined.SportsEsports
    ),
    DOWNLOADS(
        route = KitschNavKey.Downloads,
        label = "Downloads",
        selectedIcon = Icons.Filled.Download,
        unselectedIcon = Icons.Outlined.Download
    ),
    SETTINGS(
        route = KitschNavKey.Settings,
        label = "Account",
        selectedIcon = Icons.Filled.AccountCircle,
        unselectedIcon = Icons.Outlined.AccountCircle
    )
}

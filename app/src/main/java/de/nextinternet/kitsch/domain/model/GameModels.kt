package de.nextinternet.kitsch.domain.model

import kotlinx.serialization.Serializable

enum class BrowseSort(val label: String, val pathSegment: String?) {
    POPULAR("Popular", null),
    NEWEST("Newest", "newest"),
    FREE("Free", "free"),
    ON_SALE("On Sale", "on-sale"),
    TOP_RATED("Top Rated", "top-rated")
}

enum class BrowsePriceFilter(val label: String, val pathSegment: String?) {
    ALL("All", null),
    FREE("Free", "free"),
    PAID("Paid", "store")
}

data class AndroidTag(
    val slug: String,
    val label: String
) {
    companion object {
        val PopularTags = listOf(
            AndroidTag("2d", "2D"),
            AndroidTag("3d", "3D"),
            AndroidTag("action", "Action"),
            AndroidTag("adventure", "Adventure"),
            AndroidTag("card-game", "Card Game"),
            AndroidTag("comedy", "Comedy"),
            AndroidTag("cozy", "Cozy"),
            AndroidTag("cyberpunk", "Cyberpunk"),
            AndroidTag("dating-sim", "Dating Sim"),
            AndroidTag("fantasy", "Fantasy"),
            AndroidTag("horror", "Horror"),
            AndroidTag("metroidvania", "Metroidvania"),
            AndroidTag("multiplayer", "Multiplayer"),
            AndroidTag("open-source", "Open Source"),
            AndroidTag("pixel-art", "Pixel Art"),
            AndroidTag("platformer", "Platformer"),
            AndroidTag("puzzle", "Puzzle"),
            AndroidTag("retro", "Retro"),
            AndroidTag("rhythm", "Rhythm"),
            AndroidTag("roguelike", "Roguelike"),
            AndroidTag("romance", "Romance"),
            AndroidTag("rpg", "RPG"),
            AndroidTag("simulation", "Simulation"),
            AndroidTag("singleplayer", "Singleplayer"),
            AndroidTag("story-rich", "Story Rich"),
            AndroidTag("strategy", "Strategy"),
            AndroidTag("survival", "Survival"),
            AndroidTag("visual-novel", "Visual Novel")
        )
    }
}

data class GameSummary(
    val id: Long,
    val title: String,
    val author: String,
    val url: String,
    val coverUrl: String?,
    val shortText: String?,
    val priceLabel: String,
    val isFree: Boolean,
    val isOnSale: Boolean = false,
    val isAndroid: Boolean = true
)

@Serializable
data class TextRun(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strikethrough: Boolean = false,
    val linkUrl: String? = null
)

@Serializable
sealed interface DescriptionBlock {
    @Serializable
    data class Heading(val level: Int, val runs: List<TextRun>) : DescriptionBlock

    @Serializable
    data class Paragraph(val runs: List<TextRun>, val centered: Boolean = false) : DescriptionBlock

    @Serializable
    data class BulletList(val items: List<List<TextRun>>) : DescriptionBlock

    @Serializable
    data class Quote(val runs: List<TextRun>) : DescriptionBlock

    @Serializable
    data class InlineImage(
        val url: String,
        val alt: String? = null,
        val widthPx: Int? = null,
        val heightPx: Int? = null,
        val linkUrl: String? = null,
        val centered: Boolean = false,
        val isCompactIcon: Boolean = false
    ) : DescriptionBlock

    @Serializable
    data class ImageRow(
        val images: List<InlineImage>,
        val centered: Boolean = false
    ) : DescriptionBlock

    @Serializable
    data object Divider : DescriptionBlock
}

@Serializable
data class GamePageTheme(
    val backgroundColorHex: String? = null,
    val surfaceColorHex: String? = null,
    val textColorHex: String? = null,
    val accentColorHex: String? = null
)

data class GameDetail(
    val gameId: Long,
    val url: String,
    val title: String,
    val author: String,
    val authorUrl: String?,
    val description: String,
    val descriptionBlocks: List<DescriptionBlock> = emptyList(),
    val pageTheme: GamePageTheme? = null,
    val coverUrl: String?,
    val screenshots: List<String>,
    val priceAmount: Double?,
    val priceCurrency: String?,
    val isFree: Boolean,
    val ratingValue: Double?,
    val ratingCount: Int?,
    val genre: String?,
    val status: String?,
    val tags: List<String>,
    val platforms: List<String>,
    val fetchedAtMillis: Long
)

@Serializable
data class GameUpload(
    val id: Long,
    val gameId: Long,
    val filename: String,
    val displayName: String,
    val sizeBytes: Long,
    val isAndroid: Boolean,
    val channelName: String?,
    val buildId: Long?,
    val userVersion: String?,
    val updatedAt: String?,
    val isExternal: Boolean = false,
    val externalHost: String? = null,
    val isDemo: Boolean = false
)

sealed interface InstallState {
    data object Checking : InstallState
    data class NotOwned(val purchaseUrl: String, val priceLabel: String) : InstallState
    data object SignInRequired : InstallState
    data object NoAndroidApk : InstallState
    data class DownloadAvailable(val upload: GameUpload, val downloadKeyId: Long?) : InstallState
    data class Downloading(
        val status: String = "DOWNLOADING",
        val progress: Float?,
        val bytesDownloaded: Long,
        val totalBytes: Long,
        val statusMessage: String? = null
    ) : InstallState
    data object Installing : InstallState
    data class ReadyToInstall(val upload: GameUpload, val apkFilePath: String) : InstallState
    data class UpdateAvailable(
        val upload: GameUpload,
        val downloadKeyId: Long?,
        val packageName: String,
        val installedBuildId: Long?
    ) : InstallState
    data class Installed(val packageName: String, val installedVersion: String?) : InstallState
}

data class CollectionSummary(
    val id: Long,
    val title: String,
    val gamesCount: Int
)

data class OwnedGameItem(
    val downloadKeyId: Long,
    val game: GameSummary
)

data class InstalledGameItem(
    val gameId: Long,
    val gameUrl: String,
    val title: String,
    val coverUrl: String?,
    val packageName: String,
    val uploadId: Long,
    val buildId: Long?,
    val channelName: String?,
    val installedVersion: String?,
    val installedSizeBytes: Long = 0L,
    val hasUpdate: Boolean = false,
    val pageTheme: GamePageTheme? = null
)

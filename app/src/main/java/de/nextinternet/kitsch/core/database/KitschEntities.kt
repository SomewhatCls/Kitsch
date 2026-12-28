package de.nextinternet.kitsch.core.database

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "game_details")
data class GameDetailEntity(
    @PrimaryKey val url: String,
    val gameId: Long,
    val title: String,
    val author: String,
    val authorUrl: String?,
    val description: String,
    val descriptionBlocksJson: String,
    val pageThemeJson: String?,
    val coverUrl: String?,
    val screenshotsJson: String,
    val priceAmount: Double?,
    val priceCurrency: String?,
    val isFree: Boolean,
    val ratingValue: Double?,
    val ratingCount: Int?,
    val genre: String?,
    val status: String?,
    val tagsJson: String,
    val platformsJson: String,
    val fetchedAtMillis: Long
)

@Entity(tableName = "installed_games")
data class InstalledGameEntity(
    @PrimaryKey val gameId: Long,
    val gameUrl: String,
    val title: String,
    val coverUrl: String?,
    val packageName: String,
    val uploadId: Long,
    val buildId: Long?,
    val channelName: String?,
    val installedVersion: String?,
    val installedAtMillis: Long,
    val pageThemeJson: String? = null
)

@Entity(tableName = "download_tasks")
data class DownloadTaskEntity(
    @PrimaryKey val workId: String,
    val gameId: Long,
    val gameUrl: String,
    val title: String,
    val coverUrl: String?,
    val uploadId: Long,
    val filename: String,
    val buildId: Long?,
    val channelName: String?,
    val status: String,
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val apkFilePath: String?,
    val errorMessage: String?,
    val updatedAtMillis: Long
)

@Entity(tableName = "cached_game_updates")
data class CachedGameUpdateEntity(
    @PrimaryKey val gameId: Long,
    val packageName: String,
    val uploadJson: String?,
    val downloadKeyId: Long?,
    val checkedAtMillis: Long,
    val installedVersionCodeAtCheck: Long,
    val installedLastUpdateTimeAtCheck: Long
)

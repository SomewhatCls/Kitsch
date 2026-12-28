package de.nextinternet.kitsch.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

data class CachedGameMetadataRow(
    val gameId: Long,
    val url: String,
    val pageThemeJson: String?,
    val tagsJson: String
)

@Dao
interface GameDetailDao {
    @Query("SELECT * FROM game_details WHERE url = :url LIMIT 1")
    suspend fun getByUrl(url: String): GameDetailEntity?

    @Query("SELECT gameId, url, pageThemeJson, tagsJson FROM game_details")
    fun observeCachedMetadata(): Flow<List<CachedGameMetadataRow>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: GameDetailEntity)

    @Query("DELETE FROM game_details WHERE fetchedAtMillis < :cutoffMillis")
    suspend fun deleteOlderThan(cutoffMillis: Long)

    @Query("DELETE FROM game_details")
    suspend fun deleteAll()
}

@Dao
interface InstalledGameDao {
    @Query("SELECT * FROM installed_games ORDER BY installedAtMillis DESC")
    fun observeAll(): Flow<List<InstalledGameEntity>>

    @Query("SELECT * FROM installed_games ORDER BY installedAtMillis DESC")
    suspend fun getAll(): List<InstalledGameEntity>

    @Query("SELECT * FROM installed_games WHERE gameId = :gameId LIMIT 1")
    suspend fun getByGameId(gameId: Long): InstalledGameEntity?

    @Query("SELECT * FROM installed_games WHERE gameUrl = :gameUrl LIMIT 1")
    suspend fun getByGameUrl(gameUrl: String): InstalledGameEntity?

    @Query("SELECT * FROM installed_games WHERE packageName = :packageName LIMIT 1")
    suspend fun getByPackageName(packageName: String): InstalledGameEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: InstalledGameEntity)

    @Query("DELETE FROM installed_games WHERE gameId = :gameId")
    suspend fun deleteByGameId(gameId: Long)

    @Query("UPDATE installed_games SET pageThemeJson = :pageThemeJson WHERE gameId = :gameId")
    suspend fun updatePageTheme(gameId: Long, pageThemeJson: String?)

    @Query("UPDATE installed_games SET installedVersion = :installedVersion WHERE gameId = :gameId")
    suspend fun updateInstalledVersion(gameId: Long, installedVersion: String?)

    @Query("SELECT * FROM installed_games WHERE pageThemeJson IS NULL")
    suspend fun getMissingThemes(): List<InstalledGameEntity>
}

@Dao
interface CachedGameUpdateDao {
    @Query("SELECT * FROM cached_game_updates")
    fun observeAll(): Flow<List<CachedGameUpdateEntity>>

    @Query("SELECT * FROM cached_game_updates")
    suspend fun getAll(): List<CachedGameUpdateEntity>

    @Query("SELECT * FROM cached_game_updates WHERE gameId = :gameId LIMIT 1")
    suspend fun getByGameId(gameId: Long): CachedGameUpdateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: CachedGameUpdateEntity)

    @Query("DELETE FROM cached_game_updates WHERE gameId = :gameId")
    suspend fun deleteByGameId(gameId: Long)

    @Query("DELETE FROM cached_game_updates")
    suspend fun deleteAll()
}

@Dao
interface DownloadTaskDao {
    @Query(
        "SELECT * FROM download_tasks " +
            "ORDER BY CASE " +
            "WHEN status IN ('RESOLVING', 'DOWNLOADING', 'PAUSED', 'UNPACKING', 'INSTALLING') THEN 0 " +
            "WHEN status = 'QUEUED' THEN 1 " +
            "ELSE 2 END ASC, " +
            "CASE WHEN status = 'QUEUED' THEN rowid ELSE -rowid END ASC"
    )
    fun observeAll(): Flow<List<DownloadTaskEntity>>

    @Query("SELECT * FROM download_tasks WHERE gameId = :gameId ORDER BY rowid DESC LIMIT 1")
    fun observeLatestByGameId(gameId: Long): Flow<DownloadTaskEntity?>

    @Query("SELECT * FROM download_tasks WHERE workId = :workId LIMIT 1")
    suspend fun getByWorkId(workId: String): DownloadTaskEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: DownloadTaskEntity)

    @Query(
        "UPDATE download_tasks SET status = :status, bytesDownloaded = :bytesDownloaded, " +
            "totalBytes = :totalBytes, updatedAtMillis = :updatedAtMillis WHERE workId = :workId"
    )
    suspend fun updateProgress(
        workId: String,
        status: String,
        bytesDownloaded: Long,
        totalBytes: Long,
        updatedAtMillis: Long
    )

    @Query(
        "UPDATE download_tasks SET status = 'PAUSED', bytesDownloaded = :bytesDownloaded, " +
            "totalBytes = :totalBytes, errorMessage = :errorMessage, updatedAtMillis = :updatedAtMillis " +
            "WHERE workId = :workId AND status != 'CANCELLED'"
    )
    suspend fun updatePaused(
        workId: String,
        bytesDownloaded: Long,
        totalBytes: Long,
        errorMessage: String?,
        updatedAtMillis: Long
    )

    @Query(
        "UPDATE download_tasks SET status = :status, apkFilePath = :apkFilePath, " +
            "errorMessage = :errorMessage, updatedAtMillis = :updatedAtMillis WHERE workId = :workId"
    )
    suspend fun updateResult(
        workId: String,
        status: String,
        apkFilePath: String?,
        errorMessage: String?,
        updatedAtMillis: Long
    )

    @Query(
        "UPDATE download_tasks SET status = 'INSTALLED', apkFilePath = :apkFilePathAfter, " +
            "updatedAtMillis = :updatedAtMillis WHERE apkFilePath = :apkFilePath"
    )
    suspend fun markInstalledByApkPath(
        apkFilePath: String,
        apkFilePathAfter: String?,
        updatedAtMillis: Long
    )

    @Query("SELECT * FROM download_tasks")
    suspend fun getAll(): List<DownloadTaskEntity>

    @Query("DELETE FROM download_tasks WHERE workId = :workId")
    suspend fun deleteByWorkId(workId: String)

    @Query("DELETE FROM download_tasks")
    suspend fun deleteAll()
}

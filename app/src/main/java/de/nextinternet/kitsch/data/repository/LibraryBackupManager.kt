package de.nextinternet.kitsch.data.repository

import de.nextinternet.kitsch.core.database.InstalledGameDao
import de.nextinternet.kitsch.core.database.InstalledGameEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class LibraryBackupPayload(
    val version: Int = 1,
    val games: List<LibraryBackupEntry> = emptyList()
)

@Serializable
data class LibraryBackupEntry(
    val gameId: Long,
    val gameUrl: String,
    val title: String,
    val coverUrl: String? = null,
    val packageName: String,
    val uploadId: Long = 0L,
    val buildId: Long? = null,
    val channelName: String? = null,
    val installedVersion: String? = null,
    val installedAtMillis: Long = 0L,
    val pageThemeJson: String? = null
)

@Singleton
class LibraryBackupManager @Inject constructor(
    private val installedGameDao: InstalledGameDao
) {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    suspend fun exportToJson(): Pair<String, Int> {
        val entities = installedGameDao.getAll()
        val payload = LibraryBackupPayload(
            version = 1,
            games = entities.map { entity ->
                LibraryBackupEntry(
                    gameId = entity.gameId,
                    gameUrl = entity.gameUrl,
                    title = entity.title,
                    coverUrl = entity.coverUrl,
                    packageName = entity.packageName,
                    uploadId = entity.uploadId,
                    buildId = entity.buildId,
                    channelName = entity.channelName,
                    installedVersion = entity.installedVersion,
                    installedAtMillis = entity.installedAtMillis,
                    pageThemeJson = entity.pageThemeJson
                )
            }
        )
        return json.encodeToString(LibraryBackupPayload.serializer(), payload) to entities.size
    }

    suspend fun importFromJson(rawJson: String): Int {
        val payload = json.decodeFromString(LibraryBackupPayload.serializer(), rawJson)
        var importedCount = 0
        for (entry in payload.games) {
            if (entry.gameId <= 0L || entry.packageName.isBlank() || entry.gameUrl.isBlank()) {
                continue
            }
            installedGameDao.upsert(
                InstalledGameEntity(
                    gameId = entry.gameId,
                    gameUrl = entry.gameUrl,
                    title = entry.title.ifBlank { entry.packageName },
                    coverUrl = entry.coverUrl,
                    packageName = entry.packageName,
                    uploadId = entry.uploadId,
                    buildId = entry.buildId,
                    channelName = entry.channelName,
                    installedVersion = entry.installedVersion,
                    installedAtMillis = entry.installedAtMillis.takeIf { it > 0L }
                        ?: System.currentTimeMillis(),
                    pageThemeJson = entry.pageThemeJson
                )
            )
            importedCount++
        }
        return importedCount
    }
}

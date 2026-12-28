package de.nextinternet.kitsch.data.repository

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import de.nextinternet.kitsch.core.database.CachedGameUpdateDao
import de.nextinternet.kitsch.core.database.CachedGameUpdateEntity
import de.nextinternet.kitsch.core.database.GameDetailDao
import de.nextinternet.kitsch.core.database.InstalledGameDao
import de.nextinternet.kitsch.core.network.ItchHttpException
import de.nextinternet.kitsch.core.network.runItchApiCatching
import de.nextinternet.kitsch.data.api.ItchApiService
import de.nextinternet.kitsch.data.api.ItchGameDto
import de.nextinternet.kitsch.data.scraper.RssCatalogParser
import de.nextinternet.kitsch.domain.model.CollectionSummary
import de.nextinternet.kitsch.domain.model.GamePageTheme
import de.nextinternet.kitsch.domain.model.GameSummary
import de.nextinternet.kitsch.domain.model.GameUpload
import de.nextinternet.kitsch.domain.model.InstalledGameItem
import de.nextinternet.kitsch.domain.model.OwnedGameItem
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

data class OwnedGamesSnapshot(
    val gameIds: Set<Long> = emptySet(),
    val normalizedUrls: Set<String> = emptySet()
)

data class AvailableGameUpdate(
    val gameId: Long,
    val upload: GameUpload?,
    val downloadKeyId: Long?,
    val checkedAtMillis: Long = System.currentTimeMillis()
)

internal data class PackageFingerprint(
    val versionCode: Long,
    val versionName: String?,
    val lastUpdateTime: Long
)

private fun normalizeGameUrl(url: String): String =
    url.trim().lowercase().trimEnd('/')

data class CachedGameThemes(
    val byGameId: Map<Long, GamePageTheme> = emptyMap(),
    val byNormalizedUrl: Map<String, GamePageTheme> = emptyMap()
) {
    fun resolve(gameId: Long, gameUrl: String): GamePageTheme? {
        if (gameId > 0L) {
            byGameId[gameId]?.let { return it }
        }
        val normalized = normalizeGameUrl(gameUrl)
        return if (normalized.isNotBlank()) byNormalizedUrl[normalized] else null
    }
}

data class CachedGameTags(
    val byGameId: Map<Long, List<String>> = emptyMap(),
    val byNormalizedUrl: Map<String, List<String>> = emptyMap()
) {
    fun resolve(gameId: Long, gameUrl: String): List<String> {
        if (gameId > 0L) {
            byGameId[gameId]?.let { return it }
        }
        val normalized = normalizeGameUrl(gameUrl)
        return if (normalized.isNotBlank()) byNormalizedUrl[normalized].orEmpty() else emptyList()
    }
}

data class CachedGameMetadata(
    val themes: CachedGameThemes = CachedGameThemes(),
    val tags: CachedGameTags = CachedGameTags()
)

@Singleton
class LibraryRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val apiService: ItchApiService,
    private val installedGameDao: InstalledGameDao,
    private val cachedGameUpdateDao: CachedGameUpdateDao,
    private val gameDetailDao: GameDetailDao,
    private val gameDetailRepository: GameDetailRepository,
    private val uploadResolver: UploadResolver,
    private val rssCatalogParser: RssCatalogParser,
    private val json: Json
) {
    private val ownedKeyByGameId = ConcurrentHashMap<Long, Long>()
    private val _ownedGamesFlow = MutableStateFlow(OwnedGamesSnapshot())
    val ownedGamesFlow: StateFlow<OwnedGamesSnapshot> = _ownedGamesFlow.asStateFlow()
    @Volatile
    private var ownedKeysLoaded: Boolean = false
    private val isBackfillingThemes = AtomicBoolean(false)
    private val stringListSerializer = ListSerializer(String.serializer())

    fun observeCachedGameMetadata(): Flow<CachedGameMetadata> {
        return gameDetailDao.observeCachedMetadata().map { rows ->
            val themesById = HashMap<Long, GamePageTheme>(rows.size)
            val themesByUrl = HashMap<String, GamePageTheme>(rows.size)
            val tagsById = HashMap<Long, List<String>>(rows.size)
            val tagsByUrl = HashMap<String, List<String>>(rows.size)
            for (row in rows) {
                val normalized = normalizeGameUrl(row.url)
                val parsedTheme = decodePageTheme(row.pageThemeJson)
                if (parsedTheme != null) {
                    if (row.gameId > 0L) themesById[row.gameId] = parsedTheme
                    if (normalized.isNotBlank()) themesByUrl[normalized] = parsedTheme
                }
                val parsedTags = decodeTagList(row.tagsJson)
                if (parsedTags.isNotEmpty()) {
                    if (row.gameId > 0L) tagsById[row.gameId] = parsedTags
                    if (normalized.isNotBlank()) tagsByUrl[normalized] = parsedTags
                }
            }
            CachedGameMetadata(
                themes = CachedGameThemes(byGameId = themesById, byNormalizedUrl = themesByUrl),
                tags = CachedGameTags(byGameId = tagsById, byNormalizedUrl = tagsByUrl)
            )
        }.flowOn(Dispatchers.IO)
    }

    private fun decodeTagList(raw: String): List<String> {
        if (raw.isBlank() || raw == "[]") return emptyList()
        return runCatching {
            json.decodeFromString(stringListSerializer, raw)
                .map { it.trim().lowercase() }
                .filter { it.isNotBlank() }
                .distinct()
        }.getOrDefault(emptyList())
    }

    suspend fun backfillMissingInstalledThemes() = withContext(Dispatchers.IO) {
        if (!isBackfillingThemes.compareAndSet(false, true)) return@withContext
        try {
            val missing = installedGameDao.getMissingThemes()
            for (entity in missing) {
                if (entity.gameUrl.isBlank()) {
                    installedGameDao.updatePageTheme(entity.gameId, "")
                    continue
                }
                val cached = gameDetailDao.getByUrl(entity.gameUrl)
                if (cached != null) {
                    installedGameDao.updatePageTheme(entity.gameId, cached.pageThemeJson ?: "")
                    continue
                }
                val result = gameDetailRepository.getGameDetail(
                    gameUrl = entity.gameUrl,
                    fallbackGameId = entity.gameId,
                    fallbackTitle = entity.title,
                    fallbackCoverUrl = entity.coverUrl
                )
                result.onSuccess { detail ->
                    val encoded = detail.pageTheme?.let {
                        json.encodeToString(GamePageTheme.serializer(), it)
                    } ?: ""
                    installedGameDao.updatePageTheme(entity.gameId, encoded)
                }
                // On network failure, leave pageThemeJson null so it falls back to default theme
                // and can retry on a future online session.
            }
        } finally {
            isBackfillingThemes.set(false)
        }
    }

    private fun decodePageTheme(raw: String?): GamePageTheme? {
        if (raw.isNullOrBlank()) return null
        return runCatching { json.decodeFromString(GamePageTheme.serializer(), raw) }.getOrNull()
    }

    fun observeInstalledGames(): Flow<List<InstalledGameItem>> {
        return installedGameDao.observeAll().map { entities ->
            entities.mapNotNull { entity ->
                if (!isPackageInstalled(entity.packageName)) {
                    null
                } else {
                    InstalledGameItem(
                        gameId = entity.gameId,
                        gameUrl = entity.gameUrl,
                        title = entity.title,
                        coverUrl = entity.coverUrl,
                        packageName = entity.packageName,
                        uploadId = entity.uploadId,
                        buildId = entity.buildId,
                        channelName = entity.channelName,
                        installedVersion = entity.installedVersion,
                        installedSizeBytes = getInstalledPackageSizeBytes(entity.packageName),
                        pageTheme = decodePageTheme(entity.pageThemeJson)
                    )
                }
            }
        }.flowOn(Dispatchers.IO)
    }

    fun observeCachedUpdates(): Flow<Map<Long, AvailableGameUpdate>> {
        return cachedGameUpdateDao.observeAll().map { entities ->
            val result = LinkedHashMap<Long, AvailableGameUpdate>(entities.size)
            for (entity in entities) {
                val live = getPackageFingerprint(entity.packageName)
                if (!isCachedUpdateStillValidForPackage(entity, live)) continue
                val upload = entity.uploadJson?.takeIf { it.isNotBlank() }?.let { raw ->
                    runCatching { json.decodeFromString(GameUpload.serializer(), raw) }.getOrNull()
                }
                result[entity.gameId] = AvailableGameUpdate(
                    gameId = entity.gameId,
                    upload = upload,
                    downloadKeyId = entity.downloadKeyId,
                    checkedAtMillis = entity.checkedAtMillis
                )
            }
            result
        }.flowOn(Dispatchers.IO)
    }

    suspend fun syncInstalledGames() = withContext(Dispatchers.IO) {
        val all = installedGameDao.getAll()
        val liveGameIds = HashSet<Long>(all.size)
        for (entity in all) {
            val live = getPackageFingerprint(entity.packageName)
            if (live == null) {
                installedGameDao.deleteByGameId(entity.gameId)
                cachedGameUpdateDao.deleteByGameId(entity.gameId)
            } else {
                liveGameIds.add(entity.gameId)
                if (!live.versionName.isNullOrBlank() && live.versionName != entity.installedVersion) {
                    installedGameDao.updateInstalledVersion(entity.gameId, live.versionName)
                }
                val cachedUpdate = cachedGameUpdateDao.getByGameId(entity.gameId)
                if (cachedUpdate != null && !isCachedUpdateStillValidForPackage(cachedUpdate, live)) {
                    // Package was updated or reinstalled outside Kitsch (e.g., Play Store / F-Droid).
                    cachedGameUpdateDao.deleteByGameId(entity.gameId)
                }
            }
        }
        for (cached in cachedGameUpdateDao.getAll()) {
            if (cached.gameId !in liveGameIds) {
                cachedGameUpdateDao.deleteByGameId(cached.gameId)
            }
        }
    }

    suspend fun getInstalledSnapshot(gameId: Long, gameUrl: String): InstalledSnapshot? = withContext(Dispatchers.IO) {
        val entity = (if (gameId > 0L) installedGameDao.getByGameId(gameId) else null)
            ?: installedGameDao.getByGameUrl(gameUrl)
            ?: return@withContext null
        val present = isPackageInstalled(entity.packageName)
        if (!present) {
            installedGameDao.deleteByGameId(entity.gameId)
        }
        InstalledSnapshot(
            packageName = entity.packageName,
            uploadId = entity.uploadId,
            buildId = entity.buildId,
            installedVersion = entity.installedVersion,
            isPresentOnDevice = present
        )
    }

    suspend fun fetchOwnedGames(page: Int = 1): Result<List<OwnedGameItem>> = withContext(Dispatchers.IO) {
        runItchApiCatching {
            val response = apiService.getOwnedKeys(page = page)
            if (!response.errors.isNullOrEmpty()) {
                error(response.errors.joinToString(", "))
            }
            ownedKeysLoaded = true
            val items = response.ownedKeys.mapNotNull { key ->
                val gameDto = key.game ?: return@mapNotNull null
                ownedKeyByGameId[gameDto.id] = key.id
                OwnedGameItem(
                    downloadKeyId = key.id,
                    game = gameDto.toGameSummary()
                )
            }
            val current = _ownedGamesFlow.value
            val updatedIds = if (page == 1) {
                items.map { it.game.id }.filter { it > 0L }.toSet()
            } else {
                current.gameIds + items.map { it.game.id }.filter { it > 0L }
            }
            val updatedUrls = if (page == 1) {
                items.map { normalizeGameUrl(it.game.url) }.filter { it.isNotBlank() }.toSet()
            } else {
                current.normalizedUrls + items.map { normalizeGameUrl(it.game.url) }.filter { it.isNotBlank() }
            }
            _ownedGamesFlow.value = OwnedGamesSnapshot(
                gameIds = updatedIds,
                normalizedUrls = updatedUrls
            )
            items
        }
    }

    suspend fun ensureOwnedKeysLoaded() {
        if (!ownedKeysLoaded) {
            fetchOwnedGames()
        }
    }

    fun clearOwnedKeysCache() {
        ownedKeysLoaded = false
        ownedKeyByGameId.clear()
        _ownedGamesFlow.value = OwnedGamesSnapshot()
    }

    fun getCachedDownloadKeyId(gameId: Long): Long? = ownedKeyByGameId[gameId]

    suspend fun fetchCollections(): Result<List<CollectionSummary>> = withContext(Dispatchers.IO) {
        runItchApiCatching {
            val response = apiService.getCollections()
            if (!response.errors.isNullOrEmpty()) {
                error(response.errors.joinToString(", "))
            }
            response.collections.map {
                CollectionSummary(
                    id = it.id,
                    title = it.title,
                    gamesCount = it.gamesCount
                )
            }
        }
    }

    suspend fun fetchCollectionGames(collectionId: Long, page: Int = 1): Result<List<GameSummary>> =
        withContext(Dispatchers.IO) {
            runItchApiCatching(
                permission403Message = "Couldn't view games in this collection (missing permission). " +
                    "Sign out and sign back in to refresh your itch.io permissions."
            ) {
                val response = apiService.getCollectionGames(collectionId = collectionId, page = page)
                if (!response.errors.isNullOrEmpty()) {
                    error(response.errors.joinToString(", "))
                }
                response.collectionGames.mapNotNull { it.game?.toGameSummary() }
            }
        }

    suspend fun createCollection(
        title: String,
        isPrivate: Boolean = false,
        gameId: Long? = null,
        gameIds: List<Long> = emptyList()
    ): Result<CollectionSummary> = withContext(Dispatchers.IO) {
        runItchApiCatching {
            val cleanTitle = title.trim()
            require(cleanTitle.isNotEmpty()) { "Collection name cannot be empty." }
            require(cleanTitle.length <= MAX_COLLECTION_TITLE_LENGTH) {
                "Collection name must be $MAX_COLLECTION_TITLE_LENGTH characters or fewer."
            }
            val validGameIds = buildList {
                gameId?.takeIf { it > 0L }?.let(::add)
                gameIds.filter { it > 0L }.forEach(::add)
            }.distinct()
            val firstGameId = validGameIds.firstOrNull()
            val response = apiService.createCollection(
                title = cleanTitle,
                isPrivate = isPrivate,
                gameId = firstGameId
            )
            if (!response.errors.isNullOrEmpty()) {
                error(response.errors.joinToString(", "))
            }
            val dto = response.collection ?: error("Collection was not returned by itch.io.")
            var addedCount = if (firstGameId != null) 1 else 0
            for (extraGameId in validGameIds.drop(1)) {
                val addResult = runCatching {
                    val addResp = apiService.addGameToCollection(
                        collectionId = dto.id,
                        gameId = extraGameId
                    )
                    if (addResp.errors.isNullOrEmpty()) 1 else 0
                }.getOrDefault(0)
                addedCount += addResult
            }
            CollectionSummary(
                id = dto.id,
                title = dto.title.ifBlank { cleanTitle },
                gamesCount = maxOf(dto.gamesCount, addedCount)
            )
        }
    }

    suspend fun addGameToCollection(collectionId: Long, gameId: Long): Result<Unit> =
        withContext(Dispatchers.IO) {
            runItchApiCatching {
                val response = apiService.addGameToCollection(collectionId = collectionId, gameId = gameId)
                if (!response.errors.isNullOrEmpty()) {
                    error(response.errors.joinToString(", "))
                }
                Unit
            }
        }

    suspend fun addGamesToCollection(collectionId: Long, gameIds: List<Long>): Result<Int> =
        withContext(Dispatchers.IO) {
            runItchApiCatching {
                val validIds = gameIds.filter { it > 0L }.distinct()
                if (validIds.isEmpty()) return@runItchApiCatching 0
                var addedCount = 0
                var lastError: Throwable? = null
                for (gameId in validIds) {
                    runItchApiCatching {
                        val response = apiService.addGameToCollection(
                            collectionId = collectionId,
                            gameId = gameId
                        )
                        if (!response.errors.isNullOrEmpty()) {
                            error(response.errors.joinToString(", "))
                        }
                    }.onSuccess {
                        addedCount++
                    }.onFailure { err ->
                        lastError = err
                        if ((err as? ItchHttpException)?.shouldAbortBatch == true) throw err
                    }
                }
                if (addedCount == 0) {
                    throw lastError ?: IllegalStateException("Could not add games to collection.")
                }
                addedCount
            }
        }

    suspend fun deleteCollections(collectionIds: Set<Long>): Result<Set<Long>> =
        withContext(Dispatchers.IO) {
            runItchApiCatching {
                val validIds = collectionIds.filter { it > 0L }
                if (validIds.isEmpty()) return@runItchApiCatching emptySet()
                val deleted = LinkedHashSet<Long>()
                var lastError: Throwable? = null
                for (collectionId in validIds) {
                    runItchApiCatching {
                        val response = apiService.deleteCollection(collectionId = collectionId)
                        if (!response.errors.isNullOrEmpty()) {
                            error(response.errors.joinToString(", "))
                        }
                        if (!response.success) {
                            error("itch.io did not confirm deletion.")
                        }
                    }.onSuccess {
                        deleted.add(collectionId)
                    }.onFailure { err ->
                        lastError = err
                        if ((err as? ItchHttpException)?.shouldAbortBatch == true) throw err
                    }
                }
                if (deleted.isEmpty()) {
                    throw lastError ?: IllegalStateException("Could not delete collection.")
                }
                deleted
            }
        }

    suspend fun fetchAndroidUploads(gameId: Long, downloadKeyId: Long? = null): Result<List<GameUpload>> =
        withContext(Dispatchers.IO) {
            runItchApiCatching {
                val response = apiService.getGameUploads(gameId = gameId, downloadKeyId = downloadKeyId)
                if (!response.errors.isNullOrEmpty()) {
                    error(response.errors.joinToString(", "))
                }
                uploadResolver.filterAndroidApkUploads(response.uploads)
            }
        }

    suspend fun checkForGameUpdate(
        installed: InstalledGameItem,
        isAuthenticated: Boolean
    ): Result<AvailableGameUpdate?> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        var uploadsFailure: Throwable? = null
        if (isAuthenticated && installed.gameId > 0L) {
            val downloadKeyId = getCachedDownloadKeyId(installed.gameId)
            val uploadsResult = fetchAndroidUploads(
                gameId = installed.gameId,
                downloadKeyId = downloadKeyId
            )
            if (uploadsResult.isSuccess) {
                val updateUpload = uploadResolver.findUpdateUpload(
                    androidUploads = uploadsResult.getOrThrow(),
                    installedUploadId = installed.uploadId,
                    installedBuildId = installed.buildId
                )
                val available = if (updateUpload != null) {
                    AvailableGameUpdate(
                        gameId = installed.gameId,
                        upload = updateUpload,
                        downloadKeyId = downloadKeyId,
                        checkedAtMillis = now
                    )
                } else {
                    null
                }
                persistUpdateCheckResult(installed, available)
                return@withContext Result.success(available)
            }
            uploadsFailure = uploadsResult.exceptionOrNull()
            if ((uploadsFailure as? ItchHttpException)?.shouldAbortBatch == true) {
                return@withContext Result.failure(uploadsFailure)
            }
        }

        val wharfResult = checkWharfUpdateResult(installed)
        if (wharfResult == null) {
            // No Wharf metadata available; if the authenticated uploads check failed, surface that error
            // instead of falsely claiming the game is up to date.
            return@withContext if (uploadsFailure != null) {
                Result.failure(uploadsFailure)
            } else {
                cachedGameUpdateDao.deleteByGameId(installed.gameId)
                Result.success(null)
            }
        }
        wharfResult.fold(
            onSuccess = { hasUpdate ->
                val available = if (hasUpdate) {
                    AvailableGameUpdate(
                        gameId = installed.gameId,
                        upload = null,
                        downloadKeyId = null,
                        checkedAtMillis = now
                    )
                } else {
                    null
                }
                persistUpdateCheckResult(installed, available)
                Result.success(available)
            },
            onFailure = { wharfError ->
                val error = if ((wharfError as? ItchHttpException)?.shouldAbortBatch == true) {
                    wharfError
                } else {
                    uploadsFailure ?: wharfError
                }
                Result.failure(error)
            }
        )
    }

    private suspend fun persistUpdateCheckResult(
        installed: InstalledGameItem,
        update: AvailableGameUpdate?
    ) {
        if (installed.gameId <= 0L) return
        if (update == null) {
            cachedGameUpdateDao.deleteByGameId(installed.gameId)
            return
        }
        val fingerprint = getPackageFingerprint(installed.packageName) ?: return
        val uploadJson = update.upload?.let {
            runCatching { json.encodeToString(GameUpload.serializer(), it) }.getOrNull()
        }
        cachedGameUpdateDao.upsert(
            CachedGameUpdateEntity(
                gameId = installed.gameId,
                packageName = installed.packageName,
                uploadJson = uploadJson,
                downloadKeyId = update.downloadKeyId,
                checkedAtMillis = update.checkedAtMillis,
                installedVersionCodeAtCheck = fingerprint.versionCode,
                installedLastUpdateTimeAtCheck = fingerprint.lastUpdateTime
            )
        )
    }

    private fun getPackageFingerprint(packageName: String): PackageFingerprint? {
        return try {
            val info = context.packageManager.getPackageInfo(packageName, 0)
            val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
            PackageFingerprint(
                versionCode = versionCode,
                versionName = info.versionName,
                lastUpdateTime = info.lastUpdateTime
            )
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
    }

    private suspend fun checkWharfUpdateResult(installed: InstalledGameItem): Result<Boolean>? =
        withContext(Dispatchers.IO) {
            val channel = installed.channelName ?: return@withContext null
            val target = extractWharfTarget(installed.gameUrl) ?: return@withContext null
            val installedBuildId = installed.buildId ?: return@withContext null
            runItchApiCatching {
                val response = apiService.getWharfLatest(target = target, channelName = channel)
                val latestLong = response.latest?.trim()?.toLongOrNull() ?: return@runItchApiCatching false
                latestLong > installedBuildId
            }
        }

    fun isPackageInstalled(packageName: String): Boolean {
        return try {
            context.packageManager.getPackageInfo(packageName, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    fun getInstalledPackageSizeBytes(packageName: String): Long {
        return runCatching {
            val appInfo = context.packageManager.getApplicationInfo(packageName, 0)
            val countedPaths = LinkedHashSet<String>()
            var totalBytes = 0L

            fun addFile(file: File) {
                if (!file.exists() || !file.isFile) return
                val key = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
                if (countedPaths.add(key)) {
                    totalBytes += file.length()
                }
            }

            fun addDirectoryRecursive(dir: File?) {
                if (dir == null || !dir.exists() || !dir.isDirectory) return
                dir.listFiles()?.forEach { child ->
                    if (child.isDirectory) {
                        addDirectoryRecursive(child)
                    } else {
                        addFile(child)
                    }
                }
            }

            appInfo.publicSourceDir?.takeIf { it.isNotBlank() }?.let { addFile(File(it)) }
            appInfo.sourceDir?.takeIf { it.isNotBlank() }?.let { addFile(File(it)) }
            appInfo.splitPublicSourceDirs?.forEach { if (it.isNotBlank()) addFile(File(it)) }
            appInfo.splitSourceDirs?.forEach { if (it.isNotBlank()) addFile(File(it)) }
            appInfo.nativeLibraryDir?.takeIf { it.isNotBlank() }?.let { addDirectoryRecursive(File(it)) }
            appInfo.sourceDir?.takeIf { it.isNotBlank() }?.let { src ->
                addDirectoryRecursive(File(File(src).parentFile, "oat"))
            }
            totalBytes
        }.getOrDefault(0L)
    }

    private fun extractWharfTarget(gameUrl: String): String? {
        val withoutScheme = gameUrl.substringAfter("://", "")
        val host = withoutScheme.substringBefore("/")
        val slug = withoutScheme.substringAfter("/", "").substringBefore("/").substringBefore("?")
        if (!host.endsWith(".itch.io") || slug.isBlank()) return null
        val author = host.removeSuffix(".itch.io")
        return "$author/$slug"
    }

    private fun ItchGameDto.toGameSummary(): GameSummary {
        val isFree = minPrice <= 0
        val priceLabel = if (isFree) "Free" else "$${"%.2f".format(minPrice / 100.0)}"
        return GameSummary(
            id = id,
            title = rssCatalogParser.sanitizeTitle(title),
            author = user?.displayName?.takeIf { it.isNotBlank() } ?: user?.username.orEmpty(),
            url = url,
            coverUrl = coverUrl,
            shortText = shortText,
            priceLabel = priceLabel,
            isFree = isFree,
            isAndroid = pAndroid
        )
    }

    companion object {
        const val MAX_COLLECTION_TITLE_LENGTH = 60
        const val UPDATE_REVERIFY_THRESHOLD_MS = 2L * 60L * 1000L

        internal fun isCachedUpdateStillValidForPackage(
            cached: CachedGameUpdateEntity,
            live: PackageFingerprint?
        ): Boolean {
            if (live == null) return false
            return live.versionCode == cached.installedVersionCodeAtCheck &&
                live.lastUpdateTime == cached.installedLastUpdateTimeAtCheck
        }
    }
}

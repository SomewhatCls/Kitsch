package de.nextinternet.kitsch.data.repository

import de.nextinternet.kitsch.core.database.GameDetailDao
import de.nextinternet.kitsch.core.network.ItchHttpErrors
import de.nextinternet.kitsch.core.database.GameDetailEntity
import de.nextinternet.kitsch.core.database.InstalledGameDao
import de.nextinternet.kitsch.data.scraper.GameDetailHtmlParser
import de.nextinternet.kitsch.domain.model.DescriptionBlock
import de.nextinternet.kitsch.domain.model.GameDetail
import de.nextinternet.kitsch.domain.model.GamePageTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class GameDetailRepository @Inject constructor(
    private val okHttpClient: OkHttpClient,
    private val gameDetailDao: GameDetailDao,
    private val installedGameDao: InstalledGameDao,
    private val htmlParser: GameDetailHtmlParser,
    private val json: Json
) {
    private val stringListSerializer = ListSerializer(String.serializer())
    private val blockListSerializer = ListSerializer(DescriptionBlock.serializer())

    suspend fun getGameDetail(
        gameUrl: String,
        fallbackGameId: Long = 0L,
        fallbackTitle: String = "",
        fallbackCoverUrl: String? = null,
        forceRefresh: Boolean = false
    ): Result<GameDetail> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            val cached = gameDetailDao.getByUrl(gameUrl)
            if (cached != null && (now - cached.fetchedAtMillis) < CACHE_TTL_MS) {
                val decoded = cached.toDomainOrNull()
                if (decoded != null) {
                    return@withContext Result.success(decoded)
                }
            }
        }

        runCatching {
            val request = Request.Builder()
                .url(gameUrl)
                .header("Accept", "text/html,application/xhtml+xml")
                .build()
            val html = okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw ItchHttpErrors.mapOkHttpResponseError(response, "Unable to load game page")
                }
                response.body.string()
            }
            val parsed = htmlParser.parse(
                html = html,
                canonicalUrl = gameUrl,
                fallbackGameId = fallbackGameId,
                fallbackTitle = fallbackTitle,
                fallbackCoverUrl = fallbackCoverUrl,
                nowMillis = now
            )
            val entity = parsed.toEntity()
            gameDetailDao.upsert(entity)
            if (parsed.gameId > 0L) {
                installedGameDao.updatePageTheme(
                    gameId = parsed.gameId,
                    pageThemeJson = entity.pageThemeJson ?: ""
                )
            }
            parsed
        }
    }

    private fun GameDetail.toEntity(): GameDetailEntity = GameDetailEntity(
        url = url,
        gameId = gameId,
        title = title,
        author = author,
        authorUrl = authorUrl,
        description = description,
        descriptionBlocksJson = json.encodeToString(blockListSerializer, descriptionBlocks),
        pageThemeJson = pageTheme?.let { json.encodeToString(GamePageTheme.serializer(), it) },
        coverUrl = coverUrl,
        screenshotsJson = json.encodeToString(stringListSerializer, screenshots),
        priceAmount = priceAmount,
        priceCurrency = priceCurrency,
        isFree = isFree,
        ratingValue = ratingValue,
        ratingCount = ratingCount,
        genre = genre,
        status = status,
        tagsJson = json.encodeToString(stringListSerializer, tags),
        platformsJson = json.encodeToString(stringListSerializer, platforms),
        fetchedAtMillis = fetchedAtMillis
    )

    private fun GameDetailEntity.toDomainOrNull(): GameDetail? {
        val blocks = decodeBlocksOrNull(descriptionBlocksJson) ?: return null
        val rawTheme = pageThemeJson
        val theme = if (rawTheme.isNullOrBlank()) {
            null
        } else {
            runCatching { json.decodeFromString(GamePageTheme.serializer(), rawTheme) }
                .getOrElse { return null }
        }
        return GameDetail(
            gameId = gameId,
            url = url,
            title = title,
            author = author,
            authorUrl = authorUrl,
            description = description,
            descriptionBlocks = blocks,
            pageTheme = theme,
            coverUrl = coverUrl,
            screenshots = decodeList(screenshotsJson),
            priceAmount = priceAmount,
            priceCurrency = priceCurrency,
            isFree = isFree,
            ratingValue = ratingValue,
            ratingCount = ratingCount,
            genre = genre,
            status = status,
            tags = decodeList(tagsJson),
            platforms = decodeList(platformsJson),
            fetchedAtMillis = fetchedAtMillis
        )
    }

    private fun decodeList(raw: String): List<String> =
        runCatching { json.decodeFromString(stringListSerializer, raw) }.getOrDefault(emptyList())

    private fun decodeBlocksOrNull(raw: String): List<DescriptionBlock>? {
        if (raw.isBlank() || raw == "[]") return emptyList()
        return runCatching { json.decodeFromString(blockListSerializer, raw) }.getOrNull()
    }

    companion object {
        const val CACHE_TTL_MS = 6L * 60L * 60L * 1000L // 6 hours
    }
}

package de.nextinternet.kitsch.data.repository

import de.nextinternet.kitsch.core.network.ItchHttpErrors
import de.nextinternet.kitsch.data.api.ItchApiService
import de.nextinternet.kitsch.data.auth.EncryptedAuthTokenStore
import de.nextinternet.kitsch.data.scraper.RssCatalogParser
import de.nextinternet.kitsch.domain.model.BrowsePriceFilter
import de.nextinternet.kitsch.domain.model.BrowseSort
import de.nextinternet.kitsch.domain.model.GameSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CatalogRepository @Inject constructor(
    private val okHttpClient: OkHttpClient,
    private val rssCatalogParser: RssCatalogParser,
    private val apiService: ItchApiService,
    private val tokenStore: EncryptedAuthTokenStore
) {
    suspend fun fetchBrowsePage(
        sort: BrowseSort,
        tagSlugs: List<String> = emptyList(),
        page: Int = 1,
        allowNsfw: Boolean = false,
        priceFilter: BrowsePriceFilter = BrowsePriceFilter.ALL,
        noAiOnly: Boolean = false
    ): Result<List<GameSummary>> = withContext(Dispatchers.IO) {
        runCatching {
            val normalizedTags = if (allowNsfw) {
                tagSlugs
            } else {
                tagSlugs.filterNot { it.equals("nsfw", ignoreCase = true) || it.equals("adult", ignoreCase = true) }
            }
            val explicitNsfwTag = normalizedTags.any { it.equals("nsfw", ignoreCase = true) }

            val games = if (!allowNsfw || explicitNsfwTag) {
                val url = rssCatalogParser.buildFeedUrl(
                    sort = sort,
                    tagSlugs = normalizedTags,
                    page = page,
                    nsfwOnly = explicitNsfwTag,
                    priceFilter = priceFilter,
                    noAiOnly = noAiOnly
                )
                fetchAndParseRss(url)
            } else {
                // When NSFW is allowed, fetch both standard and NSFW feeds in parallel and interleave.
                coroutineScope {
                    val sfwDeferred = async {
                        val url = rssCatalogParser.buildFeedUrl(
                            sort = sort,
                            tagSlugs = normalizedTags,
                            page = page,
                            nsfwOnly = false,
                            priceFilter = priceFilter,
                            noAiOnly = noAiOnly
                        )
                        fetchAndParseRss(url)
                    }
                    val nsfwDeferred = async {
                        runCatching {
                            val url = rssCatalogParser.buildFeedUrl(
                                sort = sort,
                                tagSlugs = normalizedTags,
                                page = page,
                                nsfwOnly = true,
                                priceFilter = priceFilter,
                                noAiOnly = noAiOnly
                            )
                            fetchAndParseRss(url)
                        }.getOrDefault(emptyList())
                    }
                    interleaveDeduplicated(sfwDeferred.await(), nsfwDeferred.await())
                }
            }
            applyPriceFilter(games, priceFilter)
        }
    }

    private fun fetchAndParseRss(url: String): List<GameSummary> {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/rss+xml, application/xml, text/xml")
            .build()
        return okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw ItchHttpErrors.mapOkHttpResponseError(response, "Failed to fetch catalog")
            }
            val body = response.body.string()
            rssCatalogParser.parseFeed(body)
        }
    }

    private fun interleaveDeduplicated(
        primary: List<GameSummary>,
        secondary: List<GameSummary>
    ): List<GameSummary> {
        if (secondary.isEmpty()) return primary
        if (primary.isEmpty()) return secondary
        val seen = HashSet<String>(primary.size + secondary.size)
        val merged = ArrayList<GameSummary>(primary.size + secondary.size)
        val maxLen = maxOf(primary.size, secondary.size)
        for (i in 0 until maxLen) {
            if (i < primary.size && seen.add(primary[i].url)) {
                merged.add(primary[i])
            }
            if (i < secondary.size && seen.add(secondary[i].url)) {
                merged.add(secondary[i])
            }
        }
        return merged
    }

    suspend fun searchAndroidGames(
        query: String,
        page: Int = 1,
        allowNsfw: Boolean = false,
        priceFilter: BrowsePriceFilter = BrowsePriceFilter.ALL
    ): Result<List<GameSummary>> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return@withContext Result.success(emptyList())
        runCatching {
            val isAuthed = tokenStore.currentTokens.value.isAuthenticated

            // itch.io's HTML search supports server-side Android filtering via facets=p.android
            // (and &nsfw=1 for NSFW-tagged Android games). Page > 1 repeats page 1 on HTML search.
            val ranked = if (page == 1) {
                coroutineScope {
                    val sfwHtmlDeferred = async {
                        fetchHtmlAndroidSearch(
                            query = trimmed,
                            allowNsfw = allowNsfw,
                            nsfwOnly = false
                        )
                    }
                    val nsfwHtmlDeferred = if (allowNsfw) {
                        async {
                            runCatching {
                                fetchHtmlAndroidSearch(
                                    query = trimmed,
                                    allowNsfw = true,
                                    nsfwOnly = true
                                )
                            }.getOrDefault(emptyList())
                        }
                    } else {
                        null
                    }
                    val apiDeferred = if (isAuthed) {
                        async {
                            runCatching {
                                fetchApiAndroidSearch(query = trimmed, page = 1)
                            }.getOrDefault(emptyList())
                        }
                    } else {
                        null
                    }

                    val pools = buildList {
                        add(sfwHtmlDeferred.await())
                        nsfwHtmlDeferred?.await()?.takeIf { it.isNotEmpty() }?.let { add(it) }
                        apiDeferred?.await()?.takeIf { it.isNotEmpty() }?.let { add(it) }
                    }
                    SearchRelevanceRanker.rank(query = trimmed, candidatePools = pools)
                }
            } else if (isAuthed) {
                val apiResults = runCatching {
                    fetchApiAndroidSearch(query = trimmed, page = page)
                }.getOrDefault(emptyList())
                SearchRelevanceRanker.rank(query = trimmed, candidatePools = listOf(apiResults))
            } else {
                emptyList()
            }
            applyPriceFilter(ranked, priceFilter)
        }
    }

    private fun applyPriceFilter(
        games: List<GameSummary>,
        priceFilter: BrowsePriceFilter
    ): List<GameSummary> = when (priceFilter) {
        BrowsePriceFilter.ALL -> games
        BrowsePriceFilter.FREE -> games.filter { it.isFree }
        BrowsePriceFilter.PAID -> games.filter { !it.isFree }
    }

    private fun fetchHtmlAndroidSearch(
        query: String,
        allowNsfw: Boolean,
        nsfwOnly: Boolean
    ): List<GameSummary> {
        val encodedQuery = URLEncoder.encode(query, "UTF-8")
        val nsfwParam = if (nsfwOnly) "&nsfw=1" else ""
        val searchUrl = "https://itch.io/search?q=$encodedQuery&type=games&facets=p.android$nsfwParam"
        val request = Request.Builder()
            .url(searchUrl)
            .header("Accept", "text/html,application/xhtml+xml")
            .build()
        return okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw ItchHttpErrors.mapOkHttpResponseError(response, "Search failed")
            }
            val html = response.body.string()
            parseHtmlSearchCards(html = html, allowNsfw = allowNsfw, assumeAndroid = true)
        }
    }

    private suspend fun fetchApiAndroidSearch(
        query: String,
        page: Int
    ): List<GameSummary> {
        val response = apiService.searchGames(query = query, page = page)
        return response.games
            .asSequence()
            .filter { it.pAndroid }
            .map { dto ->
                val isFree = dto.minPrice <= 0
                val priceLabel = if (isFree) "Free" else "$${"%.2f".format(dto.minPrice / 100.0)}"
                GameSummary(
                    id = dto.id,
                    title = rssCatalogParser.sanitizeTitle(dto.title),
                    author = dto.user?.displayName?.takeIf { it.isNotBlank() }
                        ?: dto.user?.username.orEmpty(),
                    url = dto.url,
                    coverUrl = dto.coverUrl,
                    shortText = dto.shortText,
                    priceLabel = priceLabel,
                    isFree = isFree,
                    isAndroid = dto.pAndroid
                )
            }
            .toList()
    }

    internal fun parseHtmlSearchCards(
        html: String,
        allowNsfw: Boolean = false,
        assumeAndroid: Boolean = false
    ): List<GameSummary> {
        val doc = Jsoup.parse(html)
        val elements = doc.select(".game_cell[data-game_id]").ifEmpty {
            doc.select("[data-game_id]")
        }
        val seenUrls = HashSet<String>()
        return elements.mapNotNull { card ->
            if (!allowNsfw) {
                val isNsfwCard = card.hasClass("nsfw") ||
                    card.selectFirst(".nsfw_flag, .adult_flag, .gif_overlay_nsfw") != null ||
                    card.attr("data-nsfw").equals("true", ignoreCase = true)
                if (isNsfwCard) return@mapNotNull null
            }
            val gameId = card.attr("data-game_id").toLongOrNull() ?: 0L
            val titleLink = card.selectFirst(".game_title a, a.title") ?: return@mapNotNull null
            val title = rssCatalogParser.sanitizeTitle(titleLink.text())
            val url = titleLink.attr("href").trim()
            if (title.isBlank() || url.isBlank() || !seenUrls.add(url)) return@mapNotNull null

            val author = card.selectFirst(".game_author a")?.text()?.trim().orEmpty()
            val shortText = card.selectFirst(".game_text")?.text()?.trim()
            val img = card.selectFirst(".game_thumb img")
            val coverUrl = img?.attr("data-lazy_src")?.takeIf { it.isNotBlank() }
                ?: img?.attr("src")?.takeIf { it.isNotBlank() }
            val priceText = card.selectFirst(".price_value")?.text()?.trim().orEmpty()
            val isFree = priceText.isBlank() || priceText.equals("Free", ignoreCase = true)
            val isOnSale = card.selectFirst(".sale_tag") != null
            val isAndroid = assumeAndroid || card.selectFirst(".icon-android, [title*=Android]") != null

            GameSummary(
                id = gameId,
                title = title,
                author = author,
                url = url,
                coverUrl = coverUrl,
                shortText = shortText,
                priceLabel = if (isFree) "Free" else priceText,
                isFree = isFree,
                isOnSale = isOnSale,
                isAndroid = isAndroid
            )
        }
    }
}

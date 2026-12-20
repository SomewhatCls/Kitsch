package de.nextinternet.kitsch.data.scraper

import de.nextinternet.kitsch.domain.model.BrowsePriceFilter
import de.nextinternet.kitsch.domain.model.BrowseSort
import de.nextinternet.kitsch.domain.model.GameSummary
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RssCatalogParser @Inject constructor() {

    fun buildFeedUrl(
        sort: BrowseSort,
        tagSlugs: List<String> = emptyList(),
        page: Int = 1,
        nsfwOnly: Boolean = false,
        priceFilter: BrowsePriceFilter = BrowsePriceFilter.ALL,
        noAiOnly: Boolean = false
    ): String {
        val rawCleanTags = tagSlugs
            .asSequence()
            .map { it.trim().lowercase().removePrefix("tag-") }
            .filter { it.isNotBlank() }
            .distinct()
            .toList()
        val wantsNsfw = nsfwOnly || rawCleanTags.any { it == "nsfw" }
        val cleanTags = rawCleanTags.filterNot { it == "nsfw" }
        val nsfwSegment = if (wantsNsfw) "/nsfw" else ""
        val priceSegment = priceFilter.pathSegment

        // Guardrail: Never combine /top-rated/ (or any sort segment) with arbitrary /tag-{slug}
        // itch.io returns HTTP 403 for /top-rated/ + /tag-{slug}.
        // Exception: /tag-no-ai is a first-class disclosure filter supported alongside all sorts.
        val path = if (cleanTags.isNotEmpty()) {
            val effectiveTags = if (noAiOnly && "no-ai" !in cleanTags) {
                listOf("no-ai") + cleanTags
            } else {
                cleanTags
            }
            val tagPath = effectiveTags.joinToString("/") { "tag-$it" }
            val pricePrefix = if (priceSegment != null) "$priceSegment/" else ""
            "https://itch.io/games/${pricePrefix}platform-android/$tagPath$nsfwSegment.xml"
        } else {
            val segments = buildList {
                val sortSegment = sort.pathSegment
                // itch.io returns 0 items when combining /on-sale/ with /free/ or /store/.
                // When an explicit price filter is active:
                // - override BrowseSort.FREE
                // - for BrowseSort.ON_SALE + FREE, use /free/ alone
                // - for BrowseSort.ON_SALE + PAID, use /on-sale/ alone (client-side filter excludes $0.00)
                if (sort == BrowseSort.ON_SALE && priceFilter == BrowsePriceFilter.PAID) {
                    add(sortSegment!!)
                } else {
                    if (sortSegment != null &&
                        !(priceSegment != null && (sort == BrowseSort.FREE || sort == BrowseSort.ON_SALE))
                    ) {
                        add(sortSegment)
                    }
                    if (priceSegment != null && priceSegment != sortSegment) {
                        add(priceSegment)
                    }
                }
            }
            val prefix = if (segments.isNotEmpty()) "${segments.joinToString("/")}/" else ""
            val noAiSegment = if (noAiOnly) "/tag-no-ai" else ""
            "https://itch.io/games/${prefix}platform-android$noAiSegment$nsfwSegment.xml"
        }
        return if (page > 1) "$path?page=$page" else path
    }

    fun buildFeedUrl(
        sort: BrowseSort,
        tagSlug: String?,
        page: Int = 1,
        nsfwOnly: Boolean = false,
        priceFilter: BrowsePriceFilter = BrowsePriceFilter.ALL,
        noAiOnly: Boolean = false
    ): String = buildFeedUrl(
        sort = sort,
        tagSlugs = listOfNotNull(tagSlug),
        page = page,
        nsfwOnly = nsfwOnly,
        priceFilter = priceFilter,
        noAiOnly = noAiOnly
    )

    fun parseFeed(xmlContent: String): List<GameSummary> {
        if (xmlContent.isBlank()) return emptyList()
        val document = Jsoup.parse(xmlContent, "", Parser.xmlParser())
        val items = document.select("item")
        return items.mapNotNull { item ->
            val link = item.selectFirst("link")?.text()?.trim().orEmpty()
            if (link.isBlank()) return@mapNotNull null

            val rawPlainTitle = item.selectFirst("plainTitle")?.text()
            val rawTitle = item.selectFirst("title")?.text().orEmpty()
            val cleanedTitle = sanitizeTitle(
                if (!rawPlainTitle.isNullOrBlank()) rawPlainTitle else stripTitleBrackets(rawTitle)
            )
            if (cleanedTitle.isBlank()) return@mapNotNull null

            val descriptionHtml = item.selectFirst("description")?.text().orEmpty()
            val descDoc = Jsoup.parseBodyFragment(descriptionHtml)
            val shortText = descDoc.text().trim().takeIf { it.isNotBlank() }

            val imageUrl = item.selectFirst("imageurl")?.text()?.trim()?.takeIf { it.isNotBlank() }
                ?: descDoc.selectFirst("img")?.attr("src")?.trim()?.takeIf { it.isNotBlank() }

            val author = item.selectFirst("author")?.text()?.trim()?.takeIf { it.isNotBlank() }
                ?: extractAuthorFromUrl(link)

            val priceElementText = item.selectFirst("price")?.text()?.trim()
                ?: extractPriceFromTitle(rawTitle)
            val isOnSale = rawTitle.contains("On sale", ignoreCase = true) ||
                rawTitle.contains("% off", ignoreCase = true) ||
                item.selectFirst("sale")?.text()?.isNotBlank() == true

            val normalizedPrice = normalizePriceLabel(priceElementText)
            val isFree = normalizedPrice.equals("Free", ignoreCase = true)

            val guidText = item.selectFirst("guid")?.text()?.trim().orEmpty()
            val gameId = extractNumericId(guidText) ?: 0L

            GameSummary(
                id = gameId,
                title = cleanedTitle,
                author = author,
                url = link,
                coverUrl = imageUrl,
                shortText = shortText,
                priceLabel = normalizedPrice,
                isFree = isFree,
                isOnSale = isOnSale,
                isAndroid = true
            )
        }
    }

    fun sanitizeTitle(raw: String): String {
        return raw
            .replace("\u200B", "")
            .replace("\uFEFF", "")
            .trim()
    }

    private fun stripTitleBrackets(rawTitle: String): String {
        // itch.io RSS titles look like: "\u200bMy Game [Free] [Android]" or "My Game [$4.99]"
        return rawTitle
            .replace(TITLE_BRACKETS_REGEX, " ")
            .trim()
    }

    private fun extractPriceFromTitle(rawTitle: String): String? {
        return BRACKET_TOKEN_REGEX.findAll(rawTitle)
            .map { it.groupValues[1].trim() }
            .firstOrNull { token ->
                token.equals("Free", ignoreCase = true) ||
                    token.startsWith("$") ||
                    token.startsWith("€") ||
                    token.startsWith("£") ||
                    token.contains("off", ignoreCase = true)
            }
    }

    private fun normalizePriceLabel(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isBlank() || trimmed == "0" || trimmed == "$0" || trimmed == "$0.00" ||
            trimmed.equals("free", ignoreCase = true)
        ) {
            return "Free"
        }
        return trimmed
    }

    private fun extractAuthorFromUrl(url: String): String {
        val host = HOST_REGEX.find(url)?.groupValues?.getOrNull(1) ?: return "itch.io"
        return if (host.endsWith(".itch.io")) {
            host.removeSuffix(".itch.io")
        } else {
            "itch.io"
        }
    }

    private fun extractNumericId(guid: String): Long? {
        return TRAILING_DIGITS_REGEX.find(guid)?.groupValues?.getOrNull(1)?.toLongOrNull()
    }

    companion object {
        private val TITLE_BRACKETS_REGEX = Regex("""\s*\[[^]]*]\s*""")
        private val BRACKET_TOKEN_REGEX = Regex("""\[([^]]+)]""")
        private val HOST_REGEX = Regex("""https?://([^/]+)""")
        private val TRAILING_DIGITS_REGEX = Regex("""(\d+)$""")
    }
}

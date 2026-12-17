package com.example.kitsch.data.scraper

import com.example.kitsch.domain.model.BrowseSort
import com.example.kitsch.domain.model.GameSummary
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
        excludeAi: Boolean = false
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

        // Guardrail: Never combine /top-rated/ (or any sort segment) with /tag-{slug}
        // itch.io returns HTTP 403 for /top-rated/ + /tag-{slug}.
        val path = if (cleanTags.isNotEmpty()) {
            val tagPath = cleanTags.joinToString("/") { "tag-$it" }
            "https://itch.io/games/platform-android/$tagPath$nsfwSegment.xml"
        } else {
            val sortSegment = sort.pathSegment
            if (sortSegment != null) {
                "https://itch.io/games/$sortSegment/platform-android$nsfwSegment.xml"
            } else {
                "https://itch.io/games/platform-android$nsfwSegment.xml"
            }
        }
        val queryParams = buildList {
            if (page > 1) add("page=$page")
            if (excludeAi) add("exclude=ai")
        }
        return if (queryParams.isNotEmpty()) {
            "$path?${queryParams.joinToString("&")}"
        } else {
            path
        }
    }

    fun buildFeedUrl(
        sort: BrowseSort,
        tagSlug: String?,
        page: Int = 1,
        nsfwOnly: Boolean = false,
        excludeAi: Boolean = false
    ): String = buildFeedUrl(
        sort = sort,
        tagSlugs = listOfNotNull(tagSlug),
        page = page,
        nsfwOnly = nsfwOnly,
        excludeAi = excludeAi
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

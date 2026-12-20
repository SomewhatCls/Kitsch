package de.nextinternet.kitsch.data.scraper

import de.nextinternet.kitsch.domain.model.DescriptionBlock
import de.nextinternet.kitsch.domain.model.GameDetail
import de.nextinternet.kitsch.domain.model.GamePageTheme
import de.nextinternet.kitsch.domain.model.TextRun
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import java.net.URI
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class GameDetailHtmlParser @Inject constructor(
    private val json: Json
) {
    fun parse(
        html: String,
        canonicalUrl: String,
        fallbackGameId: Long = 0L,
        fallbackTitle: String = "",
        fallbackCoverUrl: String? = null,
        nowMillis: Long = System.currentTimeMillis()
    ): GameDetail {
        val doc = Jsoup.parse(html, canonicalUrl)

        val productJson = findProductJsonLd(doc)

        val ldTitle = productJson?.get("name")?.jsonPrimitive?.contentOrNull?.trim()
        val domTitle = doc.selectFirst("h1.game_title, .game_title, meta[property=og:title]")?.let { el ->
            if (el.tagName() == "meta") el.attr("content") else el.text()
        }?.trim()
        val title = sanitizeText(ldTitle ?: domTitle ?: fallbackTitle).ifBlank { "Untitled Game" }

        val ldDescription = productJson?.get("description")?.jsonPrimitive?.contentOrNull?.trim()
        val descElement = doc.selectFirst(".formatted_description")
        val domDescription = descElement?.text()?.trim()
            ?: doc.selectFirst("meta[property=og:description], meta[name=description]")?.attr("content")?.trim()
        val description = when {
            !domDescription.isNullOrBlank() -> domDescription
            !ldDescription.isNullOrBlank() -> ldDescription
            else -> ""
        }

        val descriptionBlocks = if (descElement != null) {
            parseDescriptionBlocks(descElement)
        } else if (description.isNotBlank()) {
            listOf(DescriptionBlock.Paragraph(listOf(TextRun(description))))
        } else {
            emptyList()
        }

        val pageTheme = extractGamePageTheme(doc)

        val (priceAmount, priceCurrency, isFree) = extractPriceFromProduct(productJson)
        val (ratingValue, ratingCount) = extractRatingFromProduct(productJson)

        val infoMap = parseInfoPanel(doc)
        val author = infoMap.author
            ?: doc.selectFirst(".game_author a")?.text()?.trim()
            ?: extractSubdomainAuthor(canonicalUrl)
        val authorUrl = infoMap.authorUrl
            ?: doc.selectFirst(".game_author a")?.attr("abs:href")?.takeIf { it.isNotBlank() }

        val ldImage = productJson?.get("image")?.jsonPrimitive?.contentOrNull?.trim()
        val ogImage = doc.selectFirst("meta[property=og:image]")?.attr("content")?.trim()
        val coverUrl = ldImage?.takeIf { it.isNotBlank() }
            ?: ogImage?.takeIf { it.isNotBlank() }
            ?: fallbackCoverUrl

        val screenshots = extractScreenshots(doc, coverUrl)
        val gameId = extractGameId(doc) ?: fallbackGameId

        return GameDetail(
            gameId = gameId,
            url = canonicalUrl,
            title = title,
            author = author,
            authorUrl = authorUrl,
            description = description,
            descriptionBlocks = descriptionBlocks,
            pageTheme = pageTheme,
            coverUrl = coverUrl,
            screenshots = screenshots,
            priceAmount = priceAmount,
            priceCurrency = priceCurrency,
            isFree = isFree,
            ratingValue = ratingValue,
            ratingCount = ratingCount,
            genre = infoMap.genre,
            status = infoMap.status,
            tags = infoMap.tags,
            platforms = infoMap.platforms,
            fetchedAtMillis = nowMillis
        )
    }

    private fun parseDescriptionBlocks(root: Element): List<DescriptionBlock> {
        val blocks = mutableListOf<DescriptionBlock>()
        collectBlocks(root, blocks)
        return groupCompactImageRows(blocks)
    }

    private fun groupCompactImageRows(blocks: List<DescriptionBlock>): List<DescriptionBlock> {
        if (blocks.size < 2) return blocks
        val result = mutableListOf<DescriptionBlock>()
        val pendingRow = mutableListOf<DescriptionBlock.InlineImage>()

        fun flushPendingRow() {
            when (pendingRow.size) {
                0 -> Unit
                1 -> result.add(pendingRow[0])
                else -> result.add(
                    DescriptionBlock.ImageRow(
                        images = pendingRow.toList(),
                        centered = pendingRow.any { it.centered }
                    )
                )
            }
            pendingRow.clear()
        }

        for (block in blocks) {
            if (block is DescriptionBlock.InlineImage && isGroupableRowImage(block)) {
                pendingRow.add(block)
            } else {
                flushPendingRow()
                result.add(block)
            }
        }
        flushPendingRow()
        return result
    }

    private fun isGroupableRowImage(img: DescriptionBlock.InlineImage): Boolean =
        img.isCompactIcon || (img.widthPx != null && img.widthPx <= 180)

    private fun collectBlocks(container: Element, out: MutableList<DescriptionBlock>) {
        val pendingRuns = mutableListOf<TextRun>()

        fun flushPending(centered: Boolean = false) {
            val trimmed = trimRuns(pendingRuns)
            if (trimmed.isNotEmpty()) {
                out.add(DescriptionBlock.Paragraph(trimmed, centered = centered))
            }
            pendingRuns.clear()
        }

        val containerCentered = isCentered(container)

        for (child in container.childNodes()) {
            when (child) {
                is TextNode -> {
                    val text = normalizeInlineText(child.wholeText)
                    if (text.isNotEmpty()) {
                        pendingRuns.add(TextRun(text))
                    }
                }
                is Element -> {
                    when (val tag = child.tagName().lowercase()) {
                        "h1", "h2", "h3", "h4", "h5", "h6" -> {
                            flushPending(containerCentered)
                            val level = tag.removePrefix("h").toIntOrNull() ?: 2
                            val runs = trimRuns(collectInlineRuns(child))
                            if (runs.isNotEmpty()) {
                                out.add(DescriptionBlock.Heading(level = level, runs = runs))
                            }
                        }
                        "p" -> {
                            flushPending(containerCentered)
                            emitParagraphOrMixed(child, out)
                        }
                        "div", "section", "article", "center", "details" -> {
                            flushPending(containerCentered)
                            if (hasBlockChildren(child)) {
                                collectBlocks(child, out)
                            } else {
                                emitParagraphOrMixed(child, out)
                            }
                        }
                        "summary" -> {
                            flushPending(containerCentered)
                            val runs = trimRuns(collectInlineRuns(child))
                            if (runs.isNotEmpty()) {
                                out.add(DescriptionBlock.Heading(level = 3, runs = runs))
                            }
                        }
                        "ul", "ol" -> {
                            flushPending(containerCentered)
                            val items = child.select("> li").mapNotNull { li ->
                                val runs = trimRuns(collectInlineRuns(li))
                                runs.takeIf { it.isNotEmpty() }
                            }
                            if (items.isNotEmpty()) {
                                out.add(DescriptionBlock.BulletList(items))
                            }
                        }
                        "blockquote" -> {
                            flushPending(containerCentered)
                            val runs = trimRuns(collectInlineRuns(child))
                            if (runs.isNotEmpty()) {
                                out.add(DescriptionBlock.Quote(runs))
                            }
                        }
                        "img" -> {
                            flushPending(containerCentered)
                            extractImageBlock(child, containerCentered)?.let { out.add(it) }
                        }
                        "figure" -> {
                            flushPending(containerCentered)
                            val figureCentered = containerCentered || isCentered(child)
                            child.select("img").forEach { img ->
                                extractImageBlock(img, figureCentered)?.let { out.add(it) }
                            }
                            val caption = child.selectFirst("figcaption")?.let { trimRuns(collectInlineRuns(it)) }
                            if (!caption.isNullOrEmpty()) {
                                out.add(DescriptionBlock.Paragraph(caption, centered = true))
                            }
                        }
                        "hr" -> {
                            flushPending(containerCentered)
                            out.add(DescriptionBlock.Divider)
                        }
                        "br" -> {
                            pendingRuns.add(TextRun("\n"))
                        }
                        "script", "style", "iframe", "noscript" -> Unit
                        else -> {
                            // Inline formatting element (strong, em, a, span, etc.)
                            // Check if it wraps <img>(s) (common on itch.io: <a href=...><img .../></a>)
                            val nestedImgs = child.select("img")
                            if (nestedImgs.isNotEmpty() && child.text().isBlank()) {
                                flushPending(containerCentered)
                                val childCentered = containerCentered || isCentered(child)
                                nestedImgs.forEach { img ->
                                    extractImageBlock(img, childCentered)?.let { out.add(it) }
                                }
                            } else {
                                collectInlineRunsInto(
                                    node = child,
                                    out = pendingRuns,
                                    bold = false,
                                    italic = false,
                                    underline = false,
                                    strikethrough = false,
                                    linkUrl = null
                                )
                            }
                        }
                    }
                }
            }
        }
        flushPending(containerCentered)
    }

    private fun emitParagraphOrMixed(element: Element, out: MutableList<DescriptionBlock>) {
        val centered = isCentered(element)
        val currentRuns = mutableListOf<TextRun>()

        fun flush() {
            val trimmed = trimRuns(currentRuns)
            if (trimmed.isNotEmpty()) {
                out.add(DescriptionBlock.Paragraph(trimmed, centered = centered))
            }
            currentRuns.clear()
        }

        for (child in element.childNodes()) {
            if (child is Element && child.tagName().equals("img", ignoreCase = true)) {
                flush()
                extractImageBlock(child, centered)?.let { out.add(it) }
            } else if (child is Element && child.selectFirst("img") != null && child.text().isBlank()) {
                flush()
                val childCentered = centered || isCentered(child)
                child.select("img").forEach { img ->
                    extractImageBlock(img, childCentered)?.let { out.add(it) }
                }
            } else {
                collectInlineRunsInto(
                    node = child,
                    out = currentRuns,
                    bold = false,
                    italic = false,
                    underline = false,
                    strikethrough = false,
                    linkUrl = null
                )
            }
        }
        flush()
    }

    private fun collectInlineRuns(element: Element): List<TextRun> {
        val runs = mutableListOf<TextRun>()
        for (child in element.childNodes()) {
            collectInlineRunsInto(
                node = child,
                out = runs,
                bold = false,
                italic = false,
                underline = false,
                strikethrough = false,
                linkUrl = null
            )
        }
        return runs
    }

    private fun collectInlineRunsInto(
        node: Node,
        out: MutableList<TextRun>,
        bold: Boolean,
        italic: Boolean,
        underline: Boolean,
        strikethrough: Boolean,
        linkUrl: String?
    ) {
        when (node) {
            is TextNode -> {
                val text = normalizeInlineText(node.wholeText)
                if (text.isNotEmpty()) {
                    out.add(
                        TextRun(
                            text = text,
                            bold = bold,
                            italic = italic,
                            underline = underline,
                            strikethrough = strikethrough,
                            linkUrl = linkUrl
                        )
                    )
                }
            }
            is Element -> {
                val tag = node.tagName().lowercase()
                if (tag == "br") {
                    out.add(TextRun("\n"))
                    return
                }
                if (tag == "img" || tag == "script" || tag == "style") return
                val nextBold = bold || tag == "strong" || tag == "b"
                val nextItalic = italic || tag == "em" || tag == "i"
                val nextUnderline = underline || tag == "u"
                val nextStrike = strikethrough || tag == "s" || tag == "del" || tag == "strike"
                val nextLink = if (tag == "a") {
                    node.attr("abs:href").takeIf { it.startsWith("http") } ?: linkUrl
                } else {
                    linkUrl
                }
                for (child in node.childNodes()) {
                    collectInlineRunsInto(
                        node = child,
                        out = out,
                        bold = nextBold,
                        italic = nextItalic,
                        underline = nextUnderline,
                        strikethrough = nextStrike,
                        linkUrl = nextLink
                    )
                }
            }
        }
    }

    private fun extractImageBlock(img: Element, centered: Boolean = false): DescriptionBlock.InlineImage? {
        val src = img.attr("data-lazy_src").ifBlank { img.attr("abs:src").ifBlank { img.attr("src") } }.trim()
        if (!src.startsWith("http")) return null
        val alt = img.attr("alt").trim().takeIf { it.isNotBlank() }
        val widthPx = parseHtmlDimensionPx(img, "width")
        val heightPx = parseHtmlDimensionPx(img, "height")
        val linkUrl = img.closest("a")?.attr("abs:href")?.takeIf { it.startsWith("http") }
        val imgCentered = centered || isCentered(img) || img.parent()?.let { isCentered(it) } == true

        val isSocialLinkIcon = linkUrl != null && isSocialOrPlatformHost(linkUrl) && !isWideBanner(widthPx, heightPx)
        val isSmallSocialGraphic = isSmallSocialIconGraphic(src = src, alt = alt, widthPx = widthPx, heightPx = heightPx)
        val isCompactIcon = isSocialLinkIcon || isSmallSocialGraphic

        return DescriptionBlock.InlineImage(
            url = src,
            alt = alt,
            widthPx = widthPx,
            heightPx = heightPx,
            linkUrl = linkUrl,
            centered = imgCentered,
            isCompactIcon = isCompactIcon
        )
    }

    private fun parseHtmlDimensionPx(element: Element, attrName: String): Int? {
        val attrVal = element.attr(attrName).trim().lowercase()
        val fromAttr = if (attrVal.isNotEmpty() && !attrVal.endsWith("%")) {
            attrVal.removeSuffix("px").trim().toDoubleOrNull()?.toInt()?.takeIf { it > 0 }
        } else {
            null
        }

        val style = element.attr("style")
        val cssPattern = if (attrName == "width") CSS_WIDTH_PX_REGEX else CSS_HEIGHT_PX_REGEX
        val fromStyle = cssPattern.findAll(style)
            .mapNotNull { it.groupValues[1].toDoubleOrNull()?.toInt()?.takeIf { px -> px > 0 } }
            .minOrNull()

        return listOfNotNull(fromAttr, fromStyle).minOrNull()
    }

    private fun isWideBanner(widthPx: Int?, heightPx: Int?): Boolean {
        if (widthPx != null && widthPx > MAX_SOCIAL_ICON_WIDTH_PX) return true
        if (heightPx != null && heightPx > MAX_SOCIAL_ICON_HEIGHT_PX) return true
        if (widthPx != null && heightPx != null && widthPx >= heightPx * 2 && widthPx >= 120) return true
        return false
    }

    private fun isSmallSocialIconGraphic(
        src: String,
        alt: String?,
        widthPx: Int?,
        heightPx: Int?
    ): Boolean {
        val isSmallExplicit = (widthPx != null && widthPx <= 128) || (heightPx != null && heightPx <= 128)
        if (!isSmallExplicit) return false
        val altLower = alt?.lowercase().orEmpty()
        val fileName = src.substringAfterLast('/').substringBefore('?').lowercase()
        return SOCIAL_ICON_KEYWORDS.any { keyword ->
            SOCIAL_WORD_REGEX_CACHE.getOrPut(keyword) {
                Regex("(^|[^a-z0-9])${Regex.escape(keyword)}([^a-z0-9]|$)")
            }.containsMatchIn(altLower) || fileName.contains(keyword)
        }
    }

    private fun isSocialOrPlatformHost(url: String): Boolean {
        val host = runCatching { URI(url).host }.getOrNull()
            ?.lowercase()
            ?.removePrefix("www.")
            ?.removePrefix("m.")
            ?.removePrefix("mobile.")
            ?: return false
        if (host in PLATFORM_HOSTS) return true
        if (PLATFORM_HOSTS.any { host.endsWith(".$it") }) return true
        if (host.startsWith("mastodon.") || host.contains(".mastodon.")) return true
        return false
    }

    private fun hasBlockChildren(element: Element): Boolean {
        val blockTags = setOf(
            "p", "div", "h1", "h2", "h3", "h4", "h5", "h6",
            "ul", "ol", "blockquote", "figure", "hr", "details", "summary"
        )
        return element.children().any { it.tagName().lowercase() in blockTags }
    }

    private fun isCentered(element: Element): Boolean {
        if (element.tagName().equals("center", ignoreCase = true)) return true
        val style = element.attr("style").lowercase()
        val align = element.attr("align").lowercase()
        return align == "center" || style.contains("text-align:center") || style.contains("text-align: center") ||
            element.hasClass("text-center")
    }

    private fun normalizeInlineText(raw: String): String {
        val cleaned = raw.replace("\u200B", "").replace("\uFEFF", "").replace("\r", "")
        return cleaned.replace(Regex("[ \\t\\n]+"), " ")
    }

    private fun trimRuns(runs: List<TextRun>): List<TextRun> {
        if (runs.isEmpty()) return emptyList()
        val mutable = runs.toMutableList()
        while (mutable.isNotEmpty() && mutable.first().text.isBlank()) {
            mutable.removeAt(0)
        }
        while (mutable.isNotEmpty() && mutable.last().text.isBlank()) {
            mutable.removeAt(mutable.lastIndex)
        }
        if (mutable.isEmpty()) return emptyList()
        mutable[0] = mutable[0].copy(text = mutable[0].text.trimStart())
        val lastIdx = mutable.lastIndex
        mutable[lastIdx] = mutable[lastIdx].copy(text = mutable[lastIdx].text.trimEnd())
        return mutable.filter { it.text.isNotEmpty() }
    }

    /**
     * Extracts itch.io per-game CSS custom theme variables from `<style id="game_theme">`
     * (e.g. `--itchio_bg_color`, `--itchio_body_color`, `--itchio_text_color`, `--itchio_link_color`).
     */
    internal fun extractGamePageTheme(doc: Document): GamePageTheme? {
        val themeStyles = buildString {
            doc.selectFirst("style#game_theme")?.let { append(it.data()).append('\n') }
            doc.select("style").forEach { style ->
                val css = style.data()
                if (css.contains("--itchio_") || css.contains(".game_page")) {
                    append(css).append('\n')
                }
            }
        }
        if (themeStyles.isBlank()) return null

        val bg = extractCssVarColor(themeStyles, "--itchio_bg_color")
        val body = extractCssVarColor(themeStyles, "--itchio_body_color")
        val text = extractCssVarColor(themeStyles, "--itchio_text_color")
        val accent = extractCssVarColor(themeStyles, "--itchio_button_color")
            ?: extractCssVarColor(themeStyles, "--itchio_link_color")

        if (bg == null && body == null && text == null && accent == null) return null
        return GamePageTheme(
            backgroundColorHex = bg,
            surfaceColorHex = body,
            textColorHex = text,
            accentColorHex = accent
        )
    }

    private fun extractCssVarColor(css: String, varName: String): String? {
        val regex = Regex("""${Regex.escape(varName)}\s*:\s*([^;}\n]+)""", RegexOption.IGNORE_CASE)
        val rawValue = regex.find(css)?.groupValues?.getOrNull(1)?.trim() ?: return null
        return normalizeCssColorToHex(rawValue)
    }

    private fun normalizeCssColorToHex(raw: String): String? {
        val value = raw.trim().lowercase()
        val hexMatch = Regex("""#([0-9a-f]{3}|[0-9a-f]{6}|[0-9a-f]{8})\b""").find(value)
        if (hexMatch != null) {
            val digits = hexMatch.groupValues[1]
            return when (digits.length) {
                3 -> "#${digits[0]}${digits[0]}${digits[1]}${digits[1]}${digits[2]}${digits[2]}"
                6 -> "#$digits"
                8 -> "#${digits.substring(0, 6)}"
                else -> null
            }
        }
        val rgbMatch = Regex("""rgba?\(\s*(\d{1,3})\s*,\s*(\d{1,3})\s*,\s*(\d{1,3})""").find(value)
        if (rgbMatch != null) {
            val r = rgbMatch.groupValues[1].toIntOrNull()?.coerceIn(0, 255) ?: return null
            val g = rgbMatch.groupValues[2].toIntOrNull()?.coerceIn(0, 255) ?: return null
            val b = rgbMatch.groupValues[3].toIntOrNull()?.coerceIn(0, 255) ?: return null
            return "#%02x%02x%02x".format(r, g, b)
        }
        return null
    }

    private fun findProductJsonLd(doc: Document): JsonObject? {
        val scripts = doc.select("script[type=application/ld+json]")
        for (script in scripts) {
            val raw = script.data().trim().ifBlank { script.html().trim() }
            if (raw.isBlank()) continue
            val element = runCatching { json.parseToJsonElement(raw) }.getOrNull() ?: continue
            val product = findProductObject(element)
            if (product != null) return product
        }
        return null
    }

    private fun findProductObject(element: JsonElement): JsonObject? {
        return when (element) {
            is JsonObject -> {
                val type = element["@type"]?.jsonPrimitive?.contentOrNull
                if (type.equals("Product", ignoreCase = true) || type.equals("VideoGame", ignoreCase = true)) {
                    element
                } else {
                    val graph = element["@graph"]
                    if (graph != null) findProductObject(graph) else null
                }
            }
            is JsonArray -> element.firstNotNullOfOrNull { findProductObject(it) }
            else -> null
        }
    }

    private fun extractPriceFromProduct(product: JsonObject?): Triple<Double?, String?, Boolean> {
        val offersElement = product?.get("offers") ?: return Triple(null, null, true)
        val offerObj = when (offersElement) {
            is JsonObject -> offersElement
            is JsonArray -> offersElement.firstOrNull()?.let { it as? JsonObject }
            else -> null
        } ?: return Triple(null, null, true)

        val pricePrimitive = offerObj["price"]?.jsonPrimitive
        val priceDouble = pricePrimitive?.doubleOrNull
            ?: pricePrimitive?.contentOrNull?.toDoubleOrNull()
        val currency = offerObj["priceCurrency"]?.jsonPrimitive?.contentOrNull ?: "USD"
        val isFree = priceDouble == null || priceDouble <= 0.0
        return Triple(if (isFree) null else priceDouble, if (isFree) null else currency, isFree)
    }

    private fun extractRatingFromProduct(product: JsonObject?): Pair<Double?, Int?> {
        val agg = product?.get("aggregateRating") as? JsonObject ?: return null to null
        val value = agg["ratingValue"]?.jsonPrimitive?.doubleOrNull
            ?: agg["ratingValue"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
        val count = agg["ratingCount"]?.jsonPrimitive?.intOrNull
            ?: agg["ratingCount"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
        return value to count
    }

    private data class InfoPanelData(
        val status: String? = null,
        val genre: String? = null,
        val author: String? = null,
        val authorUrl: String? = null,
        val tags: List<String> = emptyList(),
        val platforms: List<String> = emptyList()
    )

    private fun parseInfoPanel(doc: Document): InfoPanelData {
        val panel = doc.selectFirst(".game_info_panel_widget") ?: return InfoPanelData()
        var status: String? = null
        var genre: String? = null
        var author: String? = null
        var authorUrl: String? = null
        val tags = mutableListOf<String>()
        val platforms = mutableListOf<String>()

        for (row in panel.select("tr")) {
            val cells = row.select("td")
            if (cells.size < 2) continue
            val label = cells[0].text().trim().lowercase()
            val valueCell = cells[1]

            when {
                label.contains("status") -> {
                    status = valueCell.text().trim().takeIf { it.isNotBlank() }
                }
                label.contains("genre") -> {
                    genre = valueCell.selectFirst("a")?.text()?.trim()
                        ?: valueCell.text().trim().takeIf { it.isNotBlank() }
                }
                label.contains("author") || label.contains("authors") -> {
                    val link = valueCell.selectFirst("a")
                    author = link?.text()?.trim() ?: valueCell.text().trim().takeIf { it.isNotBlank() }
                    authorUrl = link?.attr("abs:href")?.takeIf { it.isNotBlank() }
                }
                label.contains("tag") -> {
                    valueCell.select("a").forEach { a ->
                        val href = a.attr("href")
                        val slug = href.substringAfter("/tag-", "")
                            .substringBefore("/")
                            .substringBefore("?")
                            .ifBlank { a.text().trim().lowercase().replace(" ", "-") }
                        if (slug.isNotBlank()) tags.add(slug)
                    }
                }
                label.contains("platform") -> {
                    valueCell.select("a").forEach { a ->
                        val platform = a.text().trim()
                        if (platform.isNotBlank()) platforms.add(platform)
                    }
                    if (platforms.isEmpty()) {
                        valueCell.text()
                        .splitToSequence(",")
                        .map { it.trim() }
                        .filter { it.isNotBlank() }
                        .toList()
                            .forEach { platforms.add(it) }
                    }
                }
            }
        }
        return InfoPanelData(
            status = status,
            genre = genre,
            author = author,
            authorUrl = authorUrl,
            tags = tags.distinct(),
            platforms = platforms.distinct()
        )
    }

    private fun extractScreenshots(doc: Document, coverUrl: String?): List<String> {
        val urls = LinkedHashSet<String>()
        doc.select(".screenshot_list a[href]").forEach { anchor ->
            val href = anchor.attr("abs:href").trim()
            if (href.startsWith("http")) urls.add(href)
        }
        if (urls.isEmpty()) {
            doc.select(".screenshot_list img").forEach { img ->
                val src = img.attr("data-lazy_src").ifBlank { img.attr("src") }.trim()
                if (src.startsWith("http")) urls.add(src)
            }
        }
        if (urls.isEmpty() && !coverUrl.isNullOrBlank()) {
            urls.add(coverUrl)
        }
        return urls.toList()
    }

    private fun extractGameId(doc: Document): Long? {
        val itchPath = doc.selectFirst("meta[name=itch:path]")?.attr("content")?.trim()
        if (!itchPath.isNullOrBlank()) {
            val parsed = itchPath.substringAfter("games/", "").substringBefore("/").toLongOrNull()
            if (parsed != null) return parsed
        }
        val dataId = doc.selectFirst("[data-game_id]")?.attr("data-game_id")?.toLongOrNull()
        if (dataId != null) return dataId
        return null
    }

    private fun extractSubdomainAuthor(url: String): String {
        val host = url.substringAfter("://", "").substringBefore("/")
        return if (host.endsWith(".itch.io")) host.removeSuffix(".itch.io") else "itch.io"
    }

    private fun sanitizeText(raw: String): String =
        raw.replace("\u200B", "").replace("\uFEFF", "").trim()

    private companion object {
        const val MAX_SOCIAL_ICON_WIDTH_PX = 200
        const val MAX_SOCIAL_ICON_HEIGHT_PX = 140

        val CSS_WIDTH_PX_REGEX = Regex(
            "(?:^|;)\\s*(?:max-)?width\\s*:\\s*(\\d+(?:\\.\\d+)?)\\s*px",
            RegexOption.IGNORE_CASE
        )
        val CSS_HEIGHT_PX_REGEX = Regex(
            "(?:^|;)\\s*(?:max-)?height\\s*:\\s*(\\d+(?:\\.\\d+)?)\\s*px",
            RegexOption.IGNORE_CASE
        )

        val PLATFORM_HOSTS = setOf(
            "x.com",
            "twitter.com",
            "tiktok.com",
            "instagram.com",
            "facebook.com",
            "fb.com",
            "fb.me",
            "bsky.app",
            "threads.net",
            "discord.gg",
            "discord.com",
            "discordapp.com",
            "twitch.tv",
            "reddit.com",
            "tumblr.com",
            "t.me",
            "telegram.me",
            "telegram.org",
            "linkedin.com",
            "pinterest.com",
            "snapchat.com",
            "vk.com",
            "linktr.ee",
            "carrd.co",
            "mastodon.social",
            "mastodon.gamedev.place",
            "mastodon.online",
            "youtube.com",
            "youtu.be",
            "patreon.com",
            "ko-fi.com",
            "buymeacoffee.com",
            "subscribestar.com",
            "subscribestar.adult",
            "boosty.to",
            "fanbox.cc",
            "pixiv.net",
            "deviantart.com",
            "artstation.com",
            "soundcloud.com",
            "spotify.com",
            "bandcamp.com",
            "newgrounds.com",
            "gamejolt.com",
            "store.steampowered.com",
            "steamcommunity.com",
            "play.google.com",
            "apps.apple.com",
            "github.com"
        )

        val SOCIAL_ICON_KEYWORDS = listOf(
            "twitter",
            "tiktok",
            "instagram",
            "facebook",
            "discord",
            "bluesky",
            "bsky",
            "mastodon",
            "threads",
            "snapchat",
            "pinterest",
            "linkedin",
            "reddit",
            "twitch",
            "tumblr",
            "telegram",
            "youtube",
            "patreon",
            "ko-fi",
            "kofi",
            "linktree"
        )

        val SOCIAL_WORD_REGEX_CACHE = java.util.concurrent.ConcurrentHashMap<String, Regex>()
    }
}

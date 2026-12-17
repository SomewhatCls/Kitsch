package de.nextinternet.kitsch.data.scraper

import de.nextinternet.kitsch.domain.model.BrowsePriceFilter
import de.nextinternet.kitsch.domain.model.BrowseSort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RssCatalogParserTest {

    private val parser = RssCatalogParser()

    @Test
    fun `buildFeedUrl omits sort segment when tag filter is active to avoid 403`() {
        val url = parser.buildFeedUrl(sort = BrowseSort.TOP_RATED, tagSlug = "roguelike", page = 1)
        assertEquals("https://itch.io/games/platform-android/tag-roguelike.xml", url)
        assertFalse(url.contains("top-rated"))

        val pagedTagUrl = parser.buildFeedUrl(sort = BrowseSort.NEWEST, tagSlug = "pixel-art", page = 3)
        assertEquals("https://itch.io/games/platform-android/tag-pixel-art.xml?page=3", pagedTagUrl)

        val popularUrl = parser.buildFeedUrl(sort = BrowseSort.POPULAR, tagSlug = null, page = 2)
        assertEquals("https://itch.io/games/platform-android.xml?page=2", popularUrl)

        val freeUrl = parser.buildFeedUrl(sort = BrowseSort.FREE, tagSlug = null, page = 1)
        assertEquals("https://itch.io/games/free/platform-android.xml", freeUrl)

        val multiTagUrl = parser.buildFeedUrl(
            sort = BrowseSort.POPULAR,
            tagSlugs = listOf("horror", "visual-novel", "horror"),
            page = 2
        )
        assertEquals(
            "https://itch.io/games/platform-android/tag-horror/tag-visual-novel.xml?page=2",
            multiTagUrl
        )

        val nsfwPopularUrl = parser.buildFeedUrl(
            sort = BrowseSort.POPULAR,
            tagSlugs = emptyList(),
            page = 1,
            nsfwOnly = true
        )
        assertEquals("https://itch.io/games/platform-android/nsfw.xml", nsfwPopularUrl)

        val nsfwTagUrl = parser.buildFeedUrl(
            sort = BrowseSort.FREE,
            tagSlugs = listOf("visual-novel", "nsfw"),
            page = 1
        )
        assertEquals("https://itch.io/games/platform-android/tag-visual-novel/nsfw.xml", nsfwTagUrl)
    }

    @Test
    fun `buildFeedUrl includes price filter segment for free and paid`() {
        assertEquals(
            "https://itch.io/games/free/platform-android/tag-rpg.xml",
            parser.buildFeedUrl(
                sort = BrowseSort.POPULAR,
                tagSlugs = listOf("rpg"),
                priceFilter = BrowsePriceFilter.FREE
            )
        )
        assertEquals(
            "https://itch.io/games/store/platform-android/tag-rpg/nsfw.xml?page=2",
            parser.buildFeedUrl(
                sort = BrowseSort.POPULAR,
                tagSlugs = listOf("rpg"),
                page = 2,
                nsfwOnly = true,
                priceFilter = BrowsePriceFilter.PAID
            )
        )
        assertEquals(
            "https://itch.io/games/store/platform-android.xml",
            parser.buildFeedUrl(
                sort = BrowseSort.FREE,
                tagSlugs = emptyList(),
                priceFilter = BrowsePriceFilter.PAID
            )
        )
        assertEquals(
            "https://itch.io/games/newest/store/platform-android.xml",
            parser.buildFeedUrl(
                sort = BrowseSort.NEWEST,
                tagSlugs = emptyList(),
                priceFilter = BrowsePriceFilter.PAID
            )
        )
        assertEquals(
            "https://itch.io/games/free/platform-android.xml",
            parser.buildFeedUrl(
                sort = BrowseSort.ON_SALE,
                tagSlugs = emptyList(),
                priceFilter = BrowsePriceFilter.FREE
            )
        )
        assertEquals(
            "https://itch.io/games/on-sale/platform-android.xml",
            parser.buildFeedUrl(
                sort = BrowseSort.ON_SALE,
                tagSlugs = emptyList(),
                priceFilter = BrowsePriceFilter.PAID
            )
        )
    }

    @Test
    fun `buildFeedUrl appends tag-no-ai when noAiOnly is enabled`() {
        assertEquals(
            "https://itch.io/games/platform-android/tag-no-ai.xml",
            parser.buildFeedUrl(sort = BrowseSort.POPULAR, noAiOnly = true)
        )
        assertEquals(
            "https://itch.io/games/top-rated/platform-android/tag-no-ai/nsfw.xml?page=2",
            parser.buildFeedUrl(
                sort = BrowseSort.TOP_RATED,
                page = 2,
                nsfwOnly = true,
                noAiOnly = true
            )
        )
        assertEquals(
            "https://itch.io/games/free/platform-android/tag-no-ai/tag-horror.xml",
            parser.buildFeedUrl(
                sort = BrowseSort.POPULAR,
                tagSlugs = listOf("horror"),
                priceFilter = BrowsePriceFilter.FREE,
                noAiOnly = true
            )
        )
        assertEquals(
            "https://itch.io/games/platform-android/tag-no-ai/tag-rpg.xml",
            parser.buildFeedUrl(
                sort = BrowseSort.POPULAR,
                tagSlugs = listOf("no-ai", "rpg"),
                noAiOnly = true
            )
        )
    }

    @Test
    fun `parseFeed parses 36 items with sanitized titles, prices, and cover urls`() {
        val xml = buildSample36ItemFeed()
        val games = parser.parseFeed(xml)

        assertEquals(36, games.size)

        // Item 1: leading zero-width space in title, free game
        val first = games[0]
        assertEquals("Pixel Dungeon Zero", first.title)
        assertFalse(first.title.startsWith("\u200B"))
        assertEquals("Free", first.priceLabel)
        assertTrue(first.isFree)
        assertEquals("https://img.itch.zone/aW1nLzEwMDEucG5n/315x250%23c/cover1.png", first.coverUrl)
        assertEquals("dev1", first.author)

        // Item 2: paid game with price in brackets
        val second = games[1]
        assertEquals("Neon Drift", second.title)
        assertEquals("$4.99", second.priceLabel)
        assertFalse(second.isFree)

        // Item 3: on-sale game with fallback image inside description HTML
        val third = games[2]
        assertEquals("Starlight Tactics", third.title)
        assertTrue(third.isOnSale)
        assertEquals("https://img.itch.zone/fallback-3.png", third.coverUrl)
    }

    private fun buildSample36ItemFeed(): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8"?><rss version="2.0"><channel><title>Top Android games - itch.io</title>""")
        sb.append(
            """
            <item>
                <title>&#x200B;Pixel Dungeon Zero [Free] [Android]</title>
                <plainTitle>&#x200B;Pixel Dungeon Zero</plainTitle>
                <link>https://dev1.itch.io/pixel-dungeon-zero</link>
                <guid>https://itch.io/game/1001</guid>
                <imageurl>https://img.itch.zone/aW1nLzEwMDEucG5n/315x250%23c/cover1.png</imageurl>
                <description><![CDATA[A retro roguelike for Android.]]></description>
            </item>
            <item>
                <title>Neon Drift [$4.99] [Android]</title>
                <link>https://dev2.itch.io/neon-drift</link>
                <guid>https://itch.io/game/1002</guid>
                <imageurl>https://img.itch.zone/cover2.png</imageurl>
                <description><![CDATA[Arcade synthwave racer.]]></description>
            </item>
            <item>
                <title>Starlight Tactics [$2.99] [On sale!] [Android]</title>
                <plainTitle>Starlight Tactics</plainTitle>
                <link>https://dev3.itch.io/starlight-tactics</link>
                <guid>https://itch.io/game/1003</guid>
                <description><![CDATA[<img src="https://img.itch.zone/fallback-3.png"/>Turn-based space combat.]]></description>
            </item>
            """.trimIndent()
        )
        for (i in 4..36) {
            sb.append(
                """
                <item>
                    <title>&#x200B;Indie Android Game $i [Free]</title>
                    <link>https://creator$i.itch.io/indie-game-$i</link>
                    <guid>https://itch.io/game/${1000 + i}</guid>
                    <imageurl>https://img.itch.zone/cover$i.png</imageurl>
                    <description><![CDATA[Description for game $i]]></description>
                </item>
                """.trimIndent()
            )
        }
        sb.append("</channel></rss>")
        return sb.toString()
    }
}

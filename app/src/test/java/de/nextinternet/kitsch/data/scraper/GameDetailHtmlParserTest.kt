package de.nextinternet.kitsch.data.scraper

import de.nextinternet.kitsch.domain.model.DescriptionBlock
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GameDetailHtmlParserTest {

    private val parser = GameDetailHtmlParser(
        Json {
            ignoreUnknownKeys = true
            isLenient = true
        }
    )

    @Test
    fun `parses free game HTML fixture without offers in JSON-LD`() {
        val html = """
            <!DOCTYPE html>
            <html>
            <head>
                <meta name="itch:path" content="games/98765" />
                <meta property="og:image" content="https://img.itch.zone/free-cover.png" />
                <script type="application/ld+json">
                {
                  "@context": "https://schema.org",
                  "@type": "Product",
                  "name": "Shattered Pixel Dungeon",
                  "description": "An open-source roguelike RPG for Android.",
                  "image": "https://img.itch.zone/free-cover.png"
                }
                </script>
            </head>
            <body>
                <h1 class="game_title">Shattered Pixel Dungeon</h1>
                <div class="formatted_description">
                    <p>Explore procedural dungeons with four distinct hero classes.</p>
                </div>
                <div class="screenshot_list">
                    <a href="https://img.itch.zone/shot1.png"><img src="https://img.itch.zone/shot1-thumb.png"/></a>
                    <a href="https://img.itch.zone/shot2.png"><img src="https://img.itch.zone/shot2-thumb.png"/></a>
                </div>
                <div class="game_info_panel_widget">
                    <table>
                        <tr><td>Status</td><td><a href="/games/released">Released</a></td></tr>
                        <tr><td>Platforms</td><td><a href="/games/platform-android">Android</a>, <a href="/games/platform-linux">Linux</a></td></tr>
                        <tr><td>Author</td><td><a href="https://shatteredpixel.itch.io">00-Evan</a></td></tr>
                        <tr><td>Genre</td><td><a href="/games/genre-rpg">Role Playing</a></td></tr>
                        <tr><td>Tags</td><td>
                            <a href="https://itch.io/games/tag-roguelike">Roguelike</a>,
                            <a href="https://itch.io/games/tag-pixel-art">Pixel Art</a>,
                            <a href="https://itch.io/games/tag-open-source">Open Source</a>
                        </td></tr>
                    </table>
                </div>
            </body>
            </html>
        """.trimIndent()

        val detail = parser.parse(
            html = html,
            canonicalUrl = "https://shatteredpixel.itch.io/shattered-pixel-dungeon",
            nowMillis = 1000L
        )

        assertEquals(98765L, detail.gameId)
        assertEquals("Shattered Pixel Dungeon", detail.title)
        assertEquals("00-Evan", detail.author)
        assertTrue(detail.isFree)
        assertNull(detail.priceAmount)
        assertNull(detail.ratingValue)
        assertEquals("Released", detail.status)
        assertEquals("Role Playing", detail.genre)
        assertEquals(listOf("roguelike", "pixel-art", "open-source"), detail.tags)
        assertEquals(listOf("Android", "Linux"), detail.platforms)
        assertEquals(listOf("https://img.itch.zone/shot1.png", "https://img.itch.zone/shot2.png"), detail.screenshots)
    }

    @Test
    fun `parses paid game HTML fixture with offers and aggregateRating`() {
        val html = """
            <!DOCTYPE html>
            <html>
            <head>
                <meta name="itch:path" content="games/442211" />
                <script type="application/ld+json">
                {
                  "@context": "https://schema.org",
                  "@type": "Product",
                  "name": "Neon Circuit",
                  "description": "High-speed arcade action.",
                  "image": "https://img.itch.zone/neon-cover.png",
                  "offers": {
                    "@type": "Offer",
                    "price": "4.99",
                    "priceCurrency": "USD"
                  },
                  "aggregateRating": {
                    "@type": "AggregateRating",
                    "ratingValue": "4.8",
                    "ratingCount": "312"
                  }
                }
                </script>
            </head>
            <body>
                <div class="game_info_panel_widget">
                    <table>
                        <tr><td>Author</td><td><a href="https://synthdev.itch.io">SynthDev</a></td></tr>
                        <tr><td>Genre</td><td><a href="/games/genre-action">Action</a></td></tr>
                        <tr><td>Tags</td><td><a href="/games/tag-arcade">Arcade</a></td></tr>
                    </table>
                </div>
            </body>
            </html>
        """.trimIndent()

        val detail = parser.parse(
            html = html,
            canonicalUrl = "https://synthdev.itch.io/neon-circuit",
            nowMillis = 2000L
        )

        assertEquals(442211L, detail.gameId)
        assertEquals("Neon Circuit", detail.title)
        assertFalse(detail.isFree)
        assertEquals(4.99, detail.priceAmount!!, 0.001)
        assertEquals("USD", detail.priceCurrency)
        assertEquals(4.8, detail.ratingValue!!, 0.001)
        assertEquals(312, detail.ratingCount)
        assertEquals("Action", detail.genre)
        assertEquals(listOf("arcade"), detail.tags)
        assertEquals(listOf("https://img.itch.zone/neon-cover.png"), detail.screenshots)
    }

    @Test
    fun `parses heavily themed custom page without JSON-LD gracefully`() {
        val html = """
            <!DOCTYPE html>
            <html>
            <head>
                <meta property="og:title" content="&#x200B;Cryptic Void" />
                <meta property="og:description" content="A weird atmospheric indie experiment." />
                <meta property="og:image" content="https://img.itch.zone/void-og.png" />
                <script type="application/ld+json">{ invalid json here</script>
            </head>
            <body class="custom_theme_layout" data-game_id="777001">
                <div class="custom_wrapper">
                    <div class="screenshot_list">
                        <img data-lazy_src="https://img.itch.zone/void-1.png" />
                    </div>
                </div>
            </body>
            </html>
        """.trimIndent()

        val detail = parser.parse(
            html = html,
            canonicalUrl = "https://voidmaker.itch.io/cryptic-void",
            nowMillis = 3000L
        )

        assertEquals(777001L, detail.gameId)
        assertEquals("Cryptic Void", detail.title)
        assertEquals("voidmaker", detail.author)
        assertTrue(detail.isFree)
        assertEquals("A weird atmospheric indie experiment.", detail.description)
        assertEquals(listOf("https://img.itch.zone/void-1.png"), detail.screenshots)
        assertTrue(detail.tags.isEmpty())
    }

    @Test
    fun `parses formatted description blocks with inline images and itch custom theme colors`() {
        val html = """
            <!DOCTYPE html>
            <html>
            <head>
                <style id="game_theme" type="text/css">
                    :root {
                        --itchio_bg_color: #140c1c;
                        --itchio_body_color: rgb(32, 20, 42);
                        --itchio_text_color: #f4eef8;
                        --itchio_link_color: #ff5c8a;
                        --itchio_button_color: #e6396b;
                    }
                </style>
            </head>
            <body>
                <h1 class="game_title">Crimson Manor</h1>
                <div class="formatted_description">
                    <h2>Story</h2>
                    <p>Welcome to <strong>Crimson Manor</strong>, an <em>atmospheric</em> visual novel.</p>
                    <p><img src="https://img.itch.zone/inline-banner.png" alt="Banner" /></p>
                    <ul>
                        <li>Branching choices with <a href="https://example.com/guide">full guide</a></li>
                        <li>Original soundtrack</li>
                    </ul>
                    <blockquote>Enter if you dare.</blockquote>
                </div>
            </body>
            </html>
        """.trimIndent()

        val detail = parser.parse(
            html = html,
            canonicalUrl = "https://gothdev.itch.io/crimson-manor",
            nowMillis = 4000L
        )

        // Verify custom theme colors
        assertEquals("#140c1c", detail.pageTheme?.backgroundColorHex)
        assertEquals("#20142a", detail.pageTheme?.surfaceColorHex)
        assertEquals("#f4eef8", detail.pageTheme?.textColorHex)
        assertEquals("#e6396b", detail.pageTheme?.accentColorHex)

        // Verify structured description blocks in order
        assertEquals(5, detail.descriptionBlocks.size)
        assertTrue(detail.descriptionBlocks[0] is DescriptionBlock.Heading)
        val heading = detail.descriptionBlocks[0] as DescriptionBlock.Heading
        assertEquals(2, heading.level)
        assertEquals("Story", heading.runs.joinToString("") { it.text })

        val para = detail.descriptionBlocks[1] as DescriptionBlock.Paragraph
        assertTrue(para.runs.any { it.text == "Crimson Manor" && it.bold })
        assertTrue(para.runs.any { it.text == "atmospheric" && it.italic })

        val img = detail.descriptionBlocks[2] as DescriptionBlock.InlineImage
        assertEquals("https://img.itch.zone/inline-banner.png", img.url)
        assertEquals("Banner", img.alt)

        val bullets = detail.descriptionBlocks[3] as DescriptionBlock.BulletList
        assertEquals(2, bullets.items.size)
        assertTrue(bullets.items[0].any { it.linkUrl == "https://example.com/guide" })

        val quote = detail.descriptionBlocks[4] as DescriptionBlock.Quote
        assertEquals("Enter if you dare.", quote.runs.joinToString("") { it.text })
    }

    @Test
    fun `groups consecutive compact social icon images into ImageRow while preserving wide banners and links`() {
        val html = """
            <!DOCTYPE html>
            <html>
            <body>
                <h1 class="game_title">Social Test Game</h1>
                <div class="formatted_description">
                    <p>Check out the game!</p>
                    <p style="text-align: center;">
                        <a href="https://x.com/dev"><img src="https://img.itch.zone/x-icon.png" /></a>
                        <a href="https://www.tiktok.com/@dev"><img src="https://img.itch.zone/tt.png" width="48" height="48" /></a>
                        <a href="https://discord.gg/abc123"><img src="https://img.itch.zone/disc.png" style="width: 64px; height: 64px;" /></a>
                    </p>
                    <p><a href="https://bsky.app/profile/dev"><img src="https://img.itch.zone/bsky.png" /></a></p>
                    <p style="text-align: center;">
                        <a href="https://youtube.com/watch?v=123"><img src="https://img.itch.zone/trailer-banner.png" width="600" height="300" alt="Watch Trailer" /></a>
                    </p>
                    <p style="text-align: center;">
                        <a href="https://store.steampowered.com/app/12345"><img src="https://img.itch.zone/steam-badge.png" width="180" height="50" alt="Wishlist on Steam" /></a>
                    </p>
                    <p>More artwork:</p>
                    <p><img src="https://img.itch.zone/sprite.png" style="width: 96px; height: 96px;" alt="Hero Sprite" /></p>
                    <p><img src="https://img.itch.zone/full.png" width="100%" alt="Full Width Art" /></p>
                </div>
            </body>
            </html>
        """.trimIndent()

        val detail = parser.parse(
            html = html,
            canonicalUrl = "https://dev.itch.io/social-test-game",
            nowMillis = 5000L
        )

        // Consecutive social icon links (even across adjacent paragraphs) merge into one ImageRow
        val rows = detail.descriptionBlocks.filterIsInstance<DescriptionBlock.ImageRow>()
        assertEquals(1, rows.size)
        val row = rows.first()
        assertTrue(row.centered)
        assertEquals(4, row.images.size)
        assertTrue(row.images.all { it.isCompactIcon })
        assertEquals("https://x.com/dev", row.images[0].linkUrl)
        assertEquals("https://www.tiktok.com/@dev", row.images[1].linkUrl)
        assertEquals(48, row.images[1].widthPx)
        assertEquals("https://discord.gg/abc123", row.images[2].linkUrl)
        assertEquals(64, row.images[2].widthPx)
        assertEquals("https://bsky.app/profile/dev", row.images[3].linkUrl)

        val standaloneImages = detail.descriptionBlocks.filterIsInstance<DescriptionBlock.InlineImage>()
        assertEquals(4, standaloneImages.size)

        // Large trailer banner preserved as standalone image with link, dimensions, and centering
        val banner = standaloneImages[0]
        assertEquals("https://img.itch.zone/trailer-banner.png", banner.url)
        assertEquals(600, banner.widthPx)
        assertEquals(300, banner.heightPx)
        assertEquals("https://youtube.com/watch?v=123", banner.linkUrl)
        assertFalse(banner.isCompactIcon)
        assertTrue(banner.centered)

        // Wide Steam badge (>= 2:1 aspect ratio and >= 120px) preserved as creator image + link (not capped as compact icon)
        val steamBadge = standaloneImages[1]
        assertEquals("https://img.itch.zone/steam-badge.png", steamBadge.url)
        assertEquals(180, steamBadge.widthPx)
        assertEquals(50, steamBadge.heightPx)
        assertEquals("https://store.steampowered.com/app/12345", steamBadge.linkUrl)
        assertFalse(steamBadge.isCompactIcon)

        // Small non-social sprite preserved with CSS dimensions
        val sprite = standaloneImages[2]
        assertEquals("https://img.itch.zone/sprite.png", sprite.url)
        assertEquals(96, sprite.widthPx)
        assertEquals(96, sprite.heightPx)
        assertNull(sprite.linkUrl)

        // Percentage width ignored (remains null so UI uses intrinsic size)
        val full = standaloneImages[3]
        assertEquals("https://img.itch.zone/full.png", full.url)
        assertNull(full.widthPx)
    }
}

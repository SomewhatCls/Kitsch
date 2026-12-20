package de.nextinternet.kitsch.feature.detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ItchProjectLinkResolutionTest {

    @Test
    fun `matches standard itch project URLs and normalizes query, trailing slash, and scheme`() {
        assertEquals(
            "https://shatteredpixel.itch.io/shattered-pixel-dungeon",
            GameDetailViewModel.extractCanonicalItchProjectUrl(
                "https://shatteredpixel.itch.io/shattered-pixel-dungeon"
            )
        )
        assertEquals(
            "https://devname.itch.io/my-game",
            GameDetailViewModel.extractCanonicalItchProjectUrl(
                "http://DevName.itch.io/my-game/?ref=promo#download"
            )
        )
    }

    @Test
    fun `rejects non-project itch URLs and external sites`() {
        // Creator profile / homepage
        assertNull(GameDetailViewModel.extractCanonicalItchProjectUrl("https://devname.itch.io"))
        assertNull(GameDetailViewModel.extractCanonicalItchProjectUrl("https://devname.itch.io/"))

        // Sub-pages (devlogs, purchase, comments, download)
        assertNull(GameDetailViewModel.extractCanonicalItchProjectUrl("https://devname.itch.io/my-game/devlog/12345/v2"))
        assertNull(GameDetailViewModel.extractCanonicalItchProjectUrl("https://devname.itch.io/my-game/purchase"))
        assertNull(GameDetailViewModel.extractCanonicalItchProjectUrl("https://devname.itch.io/my-game/comments"))

        // Bare itch.io or reserved subdomains
        assertNull(GameDetailViewModel.extractCanonicalItchProjectUrl("https://itch.io/games/platform-android"))
        assertNull(GameDetailViewModel.extractCanonicalItchProjectUrl("https://www.itch.io/my-game"))
        assertNull(GameDetailViewModel.extractCanonicalItchProjectUrl("https://api.itch.io/games"))

        // RSS / JSON feeds
        assertNull(GameDetailViewModel.extractCanonicalItchProjectUrl("https://devname.itch.io/rss.xml"))

        // External links
        assertNull(GameDetailViewModel.extractCanonicalItchProjectUrl("https://store.steampowered.com/app/12345"))
        assertNull(GameDetailViewModel.extractCanonicalItchProjectUrl("https://x.com/dev"))
        assertNull(GameDetailViewModel.extractCanonicalItchProjectUrl("mailto:dev@example.com"))
    }
}

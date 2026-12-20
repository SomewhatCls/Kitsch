package de.nextinternet.kitsch.data.repository

import de.nextinternet.kitsch.domain.model.GameSummary
import org.junit.Assert.assertEquals
import org.junit.Test

class SearchRelevanceRankerTest {

    private fun game(id: Long, title: String, author: String = "dev") = GameSummary(
        id = id,
        title = title,
        author = author,
        url = "https://$author.itch.io/game-$id",
        coverUrl = null,
        shortText = null,
        priceLabel = "Free",
        isFree = true,
        isAndroid = true
    )

    @Test
    fun `exact match from NSFW pool outranks partial matches from SFW pool`() {
        val sfwPool = listOf(
            game(1, "Academy Romance 7"),
            game(2, "Academy Of Ponpon 2"),
            game(3, "Beaumont Academy")
        )
        val nsfwPool = listOf(
            game(4, "ACADEMY34"),
            game(5, "Academy: Live!")
        )

        val ranked = SearchRelevanceRanker.rank(
            query = "academy34",
            candidatePools = listOf(sfwPool, nsfwPool)
        )

        assertEquals("ACADEMY34", ranked.first().title)
        assertEquals(5, ranked.size)
    }

    @Test
    fun `popularity breaks ties among prefix matches`() {
        val pool = listOf(
            game(1, "Academy Romance 7"),
            game(2, "Academy Of Ponpon 2"),
            game(3, "Academy Legends"),
            game(4, "Academy Quest"),
            game(5, "Academy World"),
            game(6, "Academy Story"),
            game(7, "Academy Hero"),
            game(8, "Academy Days"),
            game(9, "Academy Nights"),
            game(10, "Academy Life")
        )

        val ranked = SearchRelevanceRanker.rank(
            query = "academy",
            candidatePools = listOf(pool)
        )

        assertEquals("Academy Romance 7", ranked.first().title)
    }

    @Test
    fun `accent folding and multi-word prefix matching work`() {
        val pool = listOf(
            game(1, "Unrelated Dungeon"),
            game(2, "Helping Your Boyfriend"),
            game(3, "Café of Roses")
        )

        val cafeRanked = SearchRelevanceRanker.rank("cafe", listOf(pool))
        assertEquals("Café of Roses", cafeRanked.first().title)

        val helpRanked = SearchRelevanceRanker.rank("help boy", listOf(pool))
        assertEquals("Helping Your Boyfriend", helpRanked.first().title)
    }

    @Test
    fun `deduplicates games across pools keeping best popularity rank`() {
        val shared = game(10, "CafeDrop - Full game")
        val pool1 = listOf(game(1, "Cafe World"), game(2, "Cafe Sim"), shared)
        val pool2 = listOf(shared, game(3, "Cafe Notes"))

        val ranked = SearchRelevanceRanker.rank("cafe", listOf(pool1, pool2))
        assertEquals(4, ranked.size)
        assertEquals(1, ranked.count { it.url == shared.url })
    }
}

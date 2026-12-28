package de.nextinternet.kitsch.data.repository

import de.nextinternet.kitsch.domain.model.GameSummary
import java.text.Normalizer

internal data class RankedSearchCandidate(
    val game: GameSummary,
    val sourceRank: Int
)

internal object SearchRelevanceRanker {

    private val diacriticsRegex = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val nonAlnumRegex = Regex("[^a-z0-9]+")

    fun rank(
        query: String,
        candidatePools: List<List<GameSummary>>
    ): List<GameSummary> {
        val bestByUrl = LinkedHashMap<String, RankedSearchCandidate>()
        for (pool in candidatePools) {
            pool.forEachIndexed { index, game ->
                val existing = bestByUrl[game.url]
                if (existing == null || index < existing.sourceRank) {
                    bestByUrl[game.url] = RankedSearchCandidate(
                        game = existing?.game ?: game,
                        sourceRank = index
                    )
                }
            }
        }
        if (bestByUrl.isEmpty()) return emptyList()

        val normQuery = normalize(query)
        val compactQuery = normQuery.replace(" ", "")
        val queryTokens = normQuery.split(" ").filter { it.isNotBlank() }

        return bestByUrl.values
            .map { candidate ->
                val score = scoreCandidate(
                    candidate = candidate,
                    normQuery = normQuery,
                    compactQuery = compactQuery,
                    queryTokens = queryTokens
                )
                candidate to score
            }
            .sortedWith(
                compareByDescending<Pair<RankedSearchCandidate, Double>> { it.second }
                    .thenBy { it.first.sourceRank }
            )
            .map { it.first.game }
    }

    internal fun scoreCandidate(
        candidate: RankedSearchCandidate,
        normQuery: String,
        compactQuery: String,
        queryTokens: List<String>
    ): Double {
        val game = candidate.game
        val normTitle = normalize(game.title)
        val compactTitle = normTitle.replace(" ", "")
        val titleTokens = normTitle.split(" ").filter { it.isNotBlank() }

        // Smooth popularity score derived from itch.io's native rank in its result pool.
        // Rank 0 -> 100.0, Rank 1 -> 89.3, Rank 5 -> 62.5, Rank 10 -> 45.5, Rank 30 -> 21.7.
        val popularityScore = 100.0 / (1.0 + 0.12 * candidate.sourceRank)

        if (normQuery.isBlank()) return popularityScore

        val lengthCloseness = if (compactTitle.isNotEmpty()) {
            (compactQuery.length.toDouble() / compactTitle.length.toDouble()).coerceIn(0.0, 1.0)
        } else {
            0.0
        }

        val nameScore = when {
            normTitle == normQuery || (compactQuery.isNotEmpty() && compactTitle == compactQuery) -> {
                500.0
            }
            normTitle.startsWith(normQuery) ||
                (compactQuery.length >= 2 && compactTitle.startsWith(compactQuery)) -> {
                320.0 + (40.0 * lengthCloseness)
            }
            normTitle.contains(normQuery) ||
                (compactQuery.length >= 3 && compactTitle.contains(compactQuery)) -> {
                val wordBoundaryBonus = if (hasWordBoundaryMatch(normTitle, normQuery)) 40.0 else 0.0
                220.0 + wordBoundaryBonus + (30.0 * lengthCloseness)
            }
            else -> {
                scoreTokenMatch(queryTokens, titleTokens)
            }
        }

        val secondaryScore = if (nameScore < 200.0) {
            val normAuthor = normalize(game.author)
            val normShort = normalize(game.shortText.orEmpty())
            var extra = 0.0
            if (normAuthor.isNotBlank() && (normAuthor.contains(normQuery) || normAuthor.replace(" ", "").contains(compactQuery))) {
                extra += 45.0
            }
            if (normShort.isNotBlank() && normShort.contains(normQuery)) {
                extra += 20.0
            }
            extra
        } else {
            0.0
        }

        return nameScore + secondaryScore + popularityScore
    }

    private fun scoreTokenMatch(queryTokens: List<String>, titleTokens: List<String>): Double {
        if (queryTokens.isEmpty() || titleTokens.isEmpty()) return 0.0
        var exactMatches = 0
        var prefixMatches = 0
        var lastMatchedIndex = -1
        var inOrder = true

        for (qToken in queryTokens) {
            val exactIdx = titleTokens.indexOfFirst { it == qToken }
            if (exactIdx >= 0) {
                exactMatches++
                if (exactIdx < lastMatchedIndex) inOrder = false
                lastMatchedIndex = exactIdx
                continue
            }
            val prefixIdx = titleTokens.indexOfFirst { it.startsWith(qToken) }
            if (prefixIdx >= 0) {
                prefixMatches++
                if (prefixIdx < lastMatchedIndex) inOrder = false
                lastMatchedIndex = prefixIdx
            }
        }

        val matchedCount = exactMatches + prefixMatches
        if (matchedCount == 0) return 0.0

        val coverage = matchedCount.toDouble() / queryTokens.size.toDouble()
        val exactBonus = (exactMatches.toDouble() / queryTokens.size.toDouble()) * 30.0
        val orderBonus = if (inOrder && matchedCount > 1) 15.0 else 0.0
        val allMatchedBonus = if (matchedCount == queryTokens.size) 50.0 else 0.0
        return (120.0 * coverage) + exactBonus + orderBonus + allMatchedBonus
    }

    private fun hasWordBoundaryMatch(text: String, needle: String): Boolean {
        val idx = text.indexOf(needle)
        if (idx < 0) return false
        return idx == 0 || text[idx - 1] == ' '
    }

    internal fun normalize(raw: String): String {
        val decomposed = Normalizer.normalize(raw.lowercase(), Normalizer.Form.NFD)
        val stripped = diacriticsRegex.replace(decomposed, "")
        return nonAlnumRegex.replace(stripped, " ").trim()
    }
}

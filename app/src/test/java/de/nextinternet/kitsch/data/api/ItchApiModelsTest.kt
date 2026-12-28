package de.nextinternet.kitsch.data.api

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ItchApiModelsTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    @Test
    fun `empty JSON objects deserialize as empty lists for itch io Lua backend responses`() {
        val emptyCollections = json.decodeFromString(
            CollectionsResponse.serializer(),
            """{"collections": {}}"""
        )
        assertTrue(emptyCollections.collections.isEmpty())

        val emptyOwned = json.decodeFromString(
            OwnedKeysResponse.serializer(),
            """{"owned_keys": {}}"""
        )
        assertTrue(emptyOwned.ownedKeys.isEmpty())

        val emptyCollectionGames = json.decodeFromString(
            CollectionGamesResponse.serializer(),
            """{"collection_games": {}}"""
        )
        assertTrue(emptyCollectionGames.collectionGames.isEmpty())

        val emptyUploads = json.decodeFromString(
            GameUploadsResponse.serializer(),
            """{"uploads": {}}"""
        )
        assertTrue(emptyUploads.uploads.isEmpty())
    }

    @Test
    fun `populated JSON arrays still deserialize normally`() {
        val collections = json.decodeFromString(
            CollectionsResponse.serializer(),
            """{"collections": [{"id": 7, "title": "Favorites", "games_count": 3}]}"""
        )
        assertEquals(1, collections.collections.size)
        assertEquals("Favorites", collections.collections[0].title)
    }

    @Test
    fun `create collection response deserializes collection and error payloads`() {
        val created = json.decodeFromString(
            CreateCollectionResponse.serializer(),
            """{"collection": {"id": 42, "title": "Cozy RPGs", "games_count": 1}}"""
        )
        assertEquals(42L, created.collection?.id)
        assertEquals("Cozy RPGs", created.collection?.title)
        assertEquals(1, created.collection?.gamesCount)

        val failed = json.decodeFromString(
            CreateCollectionResponse.serializer(),
            """{"errors": ["invalid title"]}"""
        )
        assertEquals(listOf("invalid title"), failed.errors)

        val deleted = json.decodeFromString(
            DeleteCollectionResponse.serializer(),
            """{"success": true}"""
        )
        assertTrue(deleted.success)
    }
}

package de.nextinternet.kitsch.data.api

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonTransformingSerializer

/**
 * itch.io's Lua/Lapis backend serializes empty tables as `{}` instead of `[]`.
 * This serializer transparently maps any JSON object (such as `{}`) to an empty JSON array.
 */
open class LenientListSerializer<T>(
    elementSerializer: KSerializer<T>
) : JsonTransformingSerializer<List<T>>(ListSerializer(elementSerializer)) {
    override fun transformDeserialize(element: JsonElement): JsonElement {
        return if (element is JsonObject) JsonArray(emptyList()) else element
    }
}

private object OwnedKeyListSerializer : LenientListSerializer<OwnedKeyDto>(OwnedKeyDto.serializer())
private object CollectionListSerializer : LenientListSerializer<ItchCollectionDto>(ItchCollectionDto.serializer())
private object CollectionGameListSerializer : LenientListSerializer<CollectionGameEntryDto>(CollectionGameEntryDto.serializer())
private object GameListSerializer : LenientListSerializer<ItchGameDto>(ItchGameDto.serializer())
private object UploadListSerializer : LenientListSerializer<ItchUploadDto>(ItchUploadDto.serializer())
private object StringListSerializer : LenientListSerializer<String>(String.serializer())

@Serializable
data class OAuthTokenResponse(
    @SerialName("access_token") val accessToken: String = "",
    @SerialName("refresh_token") val refreshToken: String? = null,
    @SerialName("token_type") val tokenType: String = "Bearer",
    @SerialName("scope") val scope: String = "",
    @SerialName("errors") val errors: List<String>? = null
)

@Serializable
data class ProfileResponse(
    @SerialName("user") val user: ItchUserDto? = null,
    @SerialName("errors") val errors: List<String>? = null
)

@Serializable
data class ItchUserDto(
    @SerialName("id") val id: Long = 0L,
    @SerialName("username") val username: String = "",
    @SerialName("display_name") val displayName: String? = null,
    @SerialName("cover_url") val coverUrl: String? = null,
    @SerialName("still_cover_url") val stillCoverUrl: String? = null,
    @SerialName("url") val url: String = "",
    @SerialName("gamer") val gamer: Boolean = false,
    @SerialName("developer") val developer: Boolean = false
) {
    val resolvedAvatarUrl: String?
        get() = coverUrl?.takeIf { it.isNotBlank() }
            ?: stillCoverUrl?.takeIf { it.isNotBlank() }
}

@Serializable
data class OwnedKeysResponse(
    @Serializable(with = OwnedKeyListSerializer::class)
    @SerialName("owned_keys") val ownedKeys: List<OwnedKeyDto> = emptyList(),
    @SerialName("page") val page: Int = 1,
    @SerialName("per_page") val perPage: Int = 50,
    @SerialName("errors") val errors: List<String>? = null
)

@Serializable
data class OwnedKeyDto(
    @SerialName("id") val id: Long = 0L,
    @SerialName("game_id") val gameId: Long = 0L,
    @SerialName("game") val game: ItchGameDto? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("downloads") val downloads: Int = 0
)

@Serializable
data class CollectionsResponse(
    @Serializable(with = CollectionListSerializer::class)
    @SerialName("collections") val collections: List<ItchCollectionDto> = emptyList(),
    @SerialName("errors") val errors: List<String>? = null
)

@Serializable
data class CreateCollectionResponse(
    @SerialName("collection") val collection: ItchCollectionDto? = null,
    @SerialName("errors") val errors: List<String>? = null
)

@Serializable
data class DeleteCollectionResponse(
    @SerialName("success") val success: Boolean = false,
    @SerialName("errors") val errors: List<String>? = null
)

@Serializable
data class ItchCollectionDto(
    @SerialName("id") val id: Long = 0L,
    @SerialName("title") val title: String = "",
    @SerialName("games_count") val gamesCount: Int = 0,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null
)

@Serializable
data class CollectionGamesResponse(
    @Serializable(with = CollectionGameListSerializer::class)
    @SerialName("collection_games") val collectionGames: List<CollectionGameEntryDto> = emptyList(),
    @SerialName("page") val page: Int = 1,
    @SerialName("per_page") val perPage: Int = 50,
    @SerialName("errors") val errors: List<String>? = null
)

@Serializable
data class CollectionGameEntryDto(
    @SerialName("game") val game: ItchGameDto? = null,
    @SerialName("position") val position: Int = 0
)

@Serializable
data class SearchGamesResponse(
    @Serializable(with = GameListSerializer::class)
    @SerialName("games") val games: List<ItchGameDto> = emptyList(),
    @SerialName("page") val page: Int = 1,
    @SerialName("per_page") val perPage: Int = 30,
    @SerialName("errors") val errors: List<String>? = null
)

@Serializable
data class ItchGameDto(
    @SerialName("id") val id: Long = 0L,
    @SerialName("title") val title: String = "",
    @SerialName("short_text") val shortText: String? = null,
    @SerialName("url") val url: String = "",
    @SerialName("cover_url") val coverUrl: String? = null,
    @SerialName("min_price") val minPrice: Int = 0,
    @SerialName("p_android") val pAndroid: Boolean = false,
    @SerialName("classification") val classification: String? = null,
    @SerialName("user") val user: ItchUserDto? = null
)

@Serializable
data class GameUploadsResponse(
    @Serializable(with = UploadListSerializer::class)
    @SerialName("uploads") val uploads: List<ItchUploadDto> = emptyList(),
    @SerialName("errors") val errors: List<String>? = null
)

@Serializable
data class ItchUploadDto(
    @SerialName("id") val id: Long = 0L,
    @SerialName("game_id") val gameId: Long = 0L,
    @SerialName("filename") val filename: String = "",
    @SerialName("display_name") val displayName: String? = null,
    @SerialName("size") val size: Long = 0L,
    @SerialName("p_android") val pAndroid: Boolean = false,
    @Serializable(with = StringListSerializer::class)
    @SerialName("traits") val traits: List<String> = emptyList(),
    @SerialName("storage") val storage: String? = null,
    @SerialName("demo") val demo: Boolean = false,
    @SerialName("channel_name") val channelName: String? = null,
    @SerialName("build_id") val buildId: Long? = null,
    @SerialName("build") val build: ItchBuildDto? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
    @SerialName("type") val type: String? = null
)

@Serializable
data class ItchBuildDto(
    @SerialName("id") val id: Long = 0L,
    @SerialName("version") val version: Long = 0L,
    @SerialName("user_version") val userVersion: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null
)

@Serializable
data class DownloadSessionResponse(
    @SerialName("uuid") val uuid: String = "",
    @SerialName("errors") val errors: List<String>? = null
)

@Serializable
data class DownloadUrlResponse(
    @SerialName("url") val url: String = "",
    @SerialName("errors") val errors: List<String>? = null
)

@Serializable
data class WharfLatestResponse(
    @SerialName("latest") val latest: String? = null,
    @SerialName("errors") val errors: List<String>? = null
)

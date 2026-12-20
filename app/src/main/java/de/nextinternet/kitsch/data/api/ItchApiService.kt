package de.nextinternet.kitsch.data.api

import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

interface ItchApiService {

    @FormUrlEncoded
    @POST("oauth/token")
    suspend fun exchangeOAuthToken(
        @Field("grant_type") grantType: String = "authorization_code",
        @Field("client_id") clientId: String,
        @Field("redirect_uri") redirectUri: String,
        @Field("code") code: String,
        @Field("code_verifier") codeVerifier: String
    ): OAuthTokenResponse

    @GET("profile")
    suspend fun getProfile(): ProfileResponse

    @GET("profile/owned-keys")
    suspend fun getOwnedKeys(
        @Query("page") page: Int = 1
    ): OwnedKeysResponse

    @GET("profile/collections")
    suspend fun getCollections(): CollectionsResponse

    @GET("collections/{collectionId}/collection-games")
    suspend fun getCollectionGames(
        @Path("collectionId") collectionId: Long,
        @Query("page") page: Int = 1
    ): CollectionGamesResponse

    @FormUrlEncoded
    @POST("collections")
    suspend fun createCollection(
        @Field("title") title: String,
        @Field("private") isPrivate: Boolean = false,
        @Field("game_id") gameId: Long? = null
    ): CreateCollectionResponse

    @FormUrlEncoded
    @POST("collections/{collectionId}/add-game")
    suspend fun addGameToCollection(
        @Path("collectionId") collectionId: Long,
        @Field("game_id") gameId: Long
    ): CollectionsResponse

    @POST("collections/{collectionId}/delete")
    suspend fun deleteCollection(
        @Path("collectionId") collectionId: Long
    ): DeleteCollectionResponse

    @GET("search/games")
    suspend fun searchGames(
        @Query("query") query: String,
        @Query("classification") classification: String = "game",
        @Query("page") page: Int = 1
    ): SearchGamesResponse

    @GET("games/{gameId}/uploads")
    suspend fun getGameUploads(
        @Path("gameId") gameId: Long,
        @Query("download_key_id") downloadKeyId: Long? = null
    ): GameUploadsResponse

    @POST("games/{gameId}/download-sessions")
    suspend fun createDownloadSession(
        @Path("gameId") gameId: Long
    ): DownloadSessionResponse

    @GET("wharf/latest")
    suspend fun getWharfLatest(
        @Query("target") target: String,
        @Query("channel_name") channelName: String
    ): WharfLatestResponse
}

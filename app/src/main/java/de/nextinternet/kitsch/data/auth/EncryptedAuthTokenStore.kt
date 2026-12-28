package de.nextinternet.kitsch.data.auth

import android.content.Context
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.dataStoreFile
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream
import java.security.GeneralSecurityException
import javax.inject.Inject
import javax.inject.Singleton

private const val AUTH_DATASTORE_FILE = "kitsch_auth_tokens.enc"
private const val TINK_KEYSET_NAME = "kitsch_oauth_keyset"
private const val TINK_PREF_FILE = "kitsch_oauth_keyset_prefs"
private const val MASTER_KEY_URI = "android-keystore://kitsch_oauth_master_key"

internal class EncryptedAuthTokensSerializer(
    private val aead: Aead,
    private val json: Json
) : Serializer<AuthTokens> {

    override val defaultValue: AuthTokens = AuthTokens()

    override suspend fun readFrom(input: InputStream): AuthTokens {
        val ciphertext = withContext(Dispatchers.IO) { input.readBytes() }
        if (ciphertext.isEmpty()) return defaultValue
        return try {
            val plaintext = aead.decrypt(ciphertext, ASSOCIATED_DATA)
            json.decodeFromString(AuthTokens.serializer(), plaintext.decodeToString())
        } catch (e: GeneralSecurityException) {
            throw CorruptionException("Unable to decrypt stored OAuth tokens", e)
        } catch (e: SerializationException) {
            throw CorruptionException("Unable to deserialize OAuth tokens", e)
        }
    }

    override suspend fun writeTo(t: AuthTokens, output: OutputStream) {
        val plaintext = json.encodeToString(AuthTokens.serializer(), t).encodeToByteArray()
        val ciphertext = aead.encrypt(plaintext, ASSOCIATED_DATA)
        withContext(Dispatchers.IO) { output.write(ciphertext) }
    }

    companion object {
        private val ASSOCIATED_DATA = "kitsch_auth_v1".encodeToByteArray()
    }
}

@Singleton
class EncryptedAuthTokenStore @Inject constructor(
    @ApplicationContext context: Context,
    json: Json
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val dataStore: DataStore<AuthTokens> = run {
        AeadConfig.register()
        val keysetHandle = AndroidKeysetManager.Builder()
            .withSharedPref(context, TINK_KEYSET_NAME, TINK_PREF_FILE)
            .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
            .withMasterKeyUri(MASTER_KEY_URI)
            .build()
            .keysetHandle
        val aead = keysetHandle.getPrimitive(RegistryConfiguration.get(), Aead::class.java)
        DataStoreFactory.create(
            serializer = EncryptedAuthTokensSerializer(aead, json),
            produceFile = { context.dataStoreFile(AUTH_DATASTORE_FILE) },
            scope = scope
        )
    }

    val tokensFlow: Flow<AuthTokens> = dataStore.data

    val currentTokens: StateFlow<AuthTokens> = dataStore.data.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = AuthTokens()
    )

    suspend fun getTokens(): AuthTokens = dataStore.data.first()

    suspend fun savePendingPkce(state: String, codeVerifier: String) {
        dataStore.updateData { current ->
            current.copy(
                pendingState = state,
                pendingCodeVerifier = codeVerifier
            )
        }
    }

    suspend fun saveTokens(
        accessToken: String,
        refreshToken: String? = null,
        tokenType: String = "Bearer",
        scope: String = ""
    ) {
        dataStore.updateData {
            AuthTokens(
                accessToken = accessToken,
                refreshToken = refreshToken,
                tokenType = tokenType,
                scope = scope,
                obtainedAtMillis = System.currentTimeMillis(),
                pendingState = null,
                pendingCodeVerifier = null
            )
        }
    }

    suspend fun clearPendingPkce() {
        dataStore.updateData { current ->
            current.copy(pendingState = null, pendingCodeVerifier = null)
        }
    }

    suspend fun clearAll() {
        dataStore.updateData { AuthTokens() }
    }
}

package com.example.kitsch.data.settings

import android.content.Context
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.dataStoreFile
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class UserPreferences(
    val enableGamePageRecoloring: Boolean = true
)

private class UserPreferencesSerializer(
    private val json: Json
) : Serializer<UserPreferences> {

    override val defaultValue: UserPreferences = UserPreferences()

    override suspend fun readFrom(input: InputStream): UserPreferences {
        val bytes = input.readBytes()
        if (bytes.isEmpty()) return defaultValue
        return try {
            json.decodeFromString(UserPreferences.serializer(), bytes.decodeToString())
        } catch (e: SerializationException) {
            throw CorruptionException("Cannot read user preferences", e)
        }
    }

    override suspend fun writeTo(t: UserPreferences, output: OutputStream) {
        output.write(json.encodeToString(UserPreferences.serializer(), t).encodeToByteArray())
    }
}

@Singleton
class UserPreferencesStore @Inject constructor(
    @ApplicationContext context: Context,
    json: Json
) {
    private val dataStore: DataStore<UserPreferences> = DataStoreFactory.create(
        serializer = UserPreferencesSerializer(json),
        produceFile = { context.dataStoreFile("kitsch_user_prefs.json") },
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    )

    val enableGamePageRecoloring: Flow<Boolean> = dataStore.data.map { it.enableGamePageRecoloring }

    suspend fun setGamePageRecoloring(enabled: Boolean) {
        dataStore.updateData { it.copy(enableGamePageRecoloring = enabled) }
    }
}

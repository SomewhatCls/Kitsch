package de.nextinternet.kitsch.data.settings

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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
enum class AppThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark")
}

@Serializable
data class UserPreferences(
    val enableGamePageRecoloring: Boolean = true,
    val enableLibraryCardRecoloring: Boolean = true,
    val compactLibraryView: Boolean = false,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val useDynamicColor: Boolean = true,
    val allowNsfwContent: Boolean = false,
    val noAiOnly: Boolean = false,
    val downloadOnWifiOnly: Boolean = false,
    val deleteApkAfterInstall: Boolean = true,
    val checkForAppUpdatesOnStartup: Boolean = true,
    val skippedAppUpdateVersion: String? = null,
    val hasCompletedOnboarding: Boolean = false,
    val completedPermissionsVersion: Int = 0,
    val librarySort: String = "RECENT",
    val librarySortAscending: Boolean = false,
    val hasSeenLibraryPullToRefreshHint: Boolean = false,
    val cachedProfileUsername: String? = null,
    val cachedProfileDisplayName: String? = null,
    val cachedProfileAvatarUrl: String? = null
) {
    companion object {
        /**
         * Bump this version whenever a future release introduces new permissions
         * that require re-running the permissions onboarding walkthrough.
         */
        const val CURRENT_PERMISSIONS_ONBOARDING_VERSION = 1
    }
}

private class UserPreferencesSerializer(
    private val json: Json
) : Serializer<UserPreferences> {

    override val defaultValue: UserPreferences = UserPreferences()

    override suspend fun readFrom(input: InputStream): UserPreferences {
        val bytes = withContext(Dispatchers.IO) { input.readBytes() }
        if (bytes.isEmpty()) return defaultValue
        return try {
            json.decodeFromString(UserPreferences.serializer(), bytes.decodeToString())
        } catch (e: SerializationException) {
            throw CorruptionException("Cannot read user preferences", e)
        }
    }

    override suspend fun writeTo(t: UserPreferences, output: OutputStream) {
        val encoded = json.encodeToString(UserPreferences.serializer(), t).encodeToByteArray()
        withContext(Dispatchers.IO) { output.write(encoded) }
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

    val preferences: Flow<UserPreferences> = dataStore.data

    val enableGamePageRecoloring: Flow<Boolean> = dataStore.data.map { it.enableGamePageRecoloring }

    val allowNsfwContent: Flow<Boolean> = dataStore.data.map { it.allowNsfwContent }

    val noAiOnly: Flow<Boolean> = dataStore.data.map { it.noAiOnly }

    suspend fun currentPreferences(): UserPreferences = dataStore.data.first()

    suspend fun setGamePageRecoloring(enabled: Boolean) {
        dataStore.updateData { it.copy(enableGamePageRecoloring = enabled) }
    }

    suspend fun setLibraryCardRecoloring(enabled: Boolean) {
        dataStore.updateData { it.copy(enableLibraryCardRecoloring = enabled) }
    }

    suspend fun setCompactLibraryView(enabled: Boolean) {
        dataStore.updateData { it.copy(compactLibraryView = enabled) }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        dataStore.updateData { it.copy(themeMode = mode) }
    }

    suspend fun setUseDynamicColor(enabled: Boolean) {
        dataStore.updateData { it.copy(useDynamicColor = enabled) }
    }

    suspend fun setAllowNsfwContent(enabled: Boolean) {
        dataStore.updateData { it.copy(allowNsfwContent = enabled) }
    }

    suspend fun setNoAiOnly(enabled: Boolean) {
        dataStore.updateData { it.copy(noAiOnly = enabled) }
    }

    suspend fun setDownloadOnWifiOnly(enabled: Boolean) {
        dataStore.updateData { it.copy(downloadOnWifiOnly = enabled) }
    }

    suspend fun setDeleteApkAfterInstall(enabled: Boolean) {
        dataStore.updateData { it.copy(deleteApkAfterInstall = enabled) }
    }

    suspend fun setCheckForAppUpdatesOnStartup(enabled: Boolean) {
        dataStore.updateData { it.copy(checkForAppUpdatesOnStartup = enabled) }
    }

    suspend fun setSkippedAppUpdateVersion(version: String?) {
        dataStore.updateData { it.copy(skippedAppUpdateVersion = version) }
    }

    suspend fun setHasCompletedOnboarding(
        completed: Boolean,
        permissionsVersion: Int = UserPreferences.CURRENT_PERMISSIONS_ONBOARDING_VERSION
    ) {
        dataStore.updateData {
            it.copy(
                hasCompletedOnboarding = completed,
                completedPermissionsVersion = if (completed) permissionsVersion else 0
            )
        }
    }

    suspend fun setLibrarySort(sort: String, ascending: Boolean) {
        dataStore.updateData {
            it.copy(
                librarySort = sort,
                librarySortAscending = ascending
            )
        }
    }

    suspend fun setHasSeenLibraryPullToRefreshHint(seen: Boolean) {
        dataStore.updateData {
            it.copy(hasSeenLibraryPullToRefreshHint = seen)
        }
    }

    suspend fun setCachedProfile(
        username: String?,
        displayName: String?,
        avatarUrl: String?
    ) {
        dataStore.updateData {
            it.copy(
                cachedProfileUsername = username?.takeIf { u -> u.isNotBlank() },
                cachedProfileDisplayName = displayName?.takeIf { d -> d.isNotBlank() },
                cachedProfileAvatarUrl = avatarUrl?.takeIf { a -> a.isNotBlank() }
            )
        }
    }

    suspend fun clearCachedProfile() {
        dataStore.updateData {
            it.copy(
                cachedProfileUsername = null,
                cachedProfileDisplayName = null,
                cachedProfileAvatarUrl = null
            )
        }
    }
}

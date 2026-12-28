package de.nextinternet.kitsch.data.repository

import de.nextinternet.kitsch.core.database.InstalledGameDao
import de.nextinternet.kitsch.core.database.InstalledGameEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryBackupManagerTest {

    private class FakeInstalledGameDao(initial: List<InstalledGameEntity> = emptyList()) : InstalledGameDao {
        private val items = LinkedHashMap<Long, InstalledGameEntity>().apply {
            initial.forEach { put(it.gameId, it) }
        }
        private val state = MutableStateFlow(items.values.toList())

        override fun observeAll(): Flow<List<InstalledGameEntity>> = state
        override suspend fun getAll(): List<InstalledGameEntity> = items.values.toList()
        override suspend fun getByGameId(gameId: Long): InstalledGameEntity? = items[gameId]
        override suspend fun getByGameUrl(gameUrl: String): InstalledGameEntity? =
            items.values.firstOrNull { it.gameUrl == gameUrl }
        override suspend fun getByPackageName(packageName: String): InstalledGameEntity? =
            items.values.firstOrNull { it.packageName == packageName }

        override suspend fun upsert(entity: InstalledGameEntity) {
            items[entity.gameId] = entity
            state.value = items.values.toList()
        }

        override suspend fun deleteByGameId(gameId: Long) {
            items.remove(gameId)
            state.value = items.values.toList()
        }

        override suspend fun updatePageTheme(gameId: Long, pageThemeJson: String?) {
            val current = items[gameId] ?: return
            items[gameId] = current.copy(pageThemeJson = pageThemeJson)
            state.value = items.values.toList()
        }

        override suspend fun updateInstalledVersion(gameId: Long, installedVersion: String?) {
            val current = items[gameId] ?: return
            items[gameId] = current.copy(installedVersion = installedVersion)
            state.value = items.values.toList()
        }

        override suspend fun getMissingThemes(): List<InstalledGameEntity> =
            items.values.filter { it.pageThemeJson == null }
    }

    @Test
    fun `exportToJson and importFromJson round-trip installed games`() = runBlocking {
        val sourceDao = FakeInstalledGameDao(
            listOf(
                InstalledGameEntity(
                    gameId = 42L,
                    gameUrl = "https://dev.itch.io/cool-game",
                    title = "Cool Game",
                    coverUrl = "https://img.itch.zone/cover.png",
                    packageName = "com.dev.coolgame",
                    uploadId = 1001L,
                    buildId = 2002L,
                    channelName = "android",
                    installedVersion = "1.2.0",
                    installedAtMillis = 1_700_000_000_000L,
                    pageThemeJson = """{"backgroundColorHex":"#1A1A2E","accentColorHex":"#E94560"}"""
                )
            )
        )
        val exporter = LibraryBackupManager(sourceDao)
        val (jsonText, exportedCount) = exporter.exportToJson()
        assertEquals(1, exportedCount)

        val targetDao = FakeInstalledGameDao()
        val importer = LibraryBackupManager(targetDao)
        val importedCount = importer.importFromJson(jsonText)

        assertEquals(1, importedCount)
        assertEquals(sourceDao.getAll(), targetDao.getAll())
    }

    @Test
    fun `importFromJson skips malformed entries with blank package or non-positive id`() = runBlocking {
        val raw = """
            {
              "version": 1,
              "games": [
                {
                  "gameId": 0,
                  "gameUrl": "https://dev.itch.io/bad",
                  "title": "Bad",
                  "packageName": "com.dev.bad"
                },
                {
                  "gameId": 99,
                  "gameUrl": "https://dev.itch.io/good",
                  "title": "Good",
                  "packageName": "com.dev.good"
                }
              ]
            }
        """.trimIndent()

        val targetDao = FakeInstalledGameDao()
        val importer = LibraryBackupManager(targetDao)
        val importedCount = importer.importFromJson(raw)

        assertEquals(1, importedCount)
        assertEquals("com.dev.good", targetDao.getByGameId(99L)?.packageName)
    }
}

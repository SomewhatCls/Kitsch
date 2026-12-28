package de.nextinternet.kitsch.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Database(
    entities = [
        GameDetailEntity::class,
        InstalledGameEntity::class,
        DownloadTaskEntity::class,
        CachedGameUpdateEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class KitschDatabase : RoomDatabase() {
    abstract fun gameDetailDao(): GameDetailDao
    abstract fun installedGameDao(): InstalledGameDao
    abstract fun downloadTaskDao(): DownloadTaskDao
    abstract fun cachedGameUpdateDao(): CachedGameUpdateDao

    companion object {
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE installed_games ADD COLUMN pageThemeJson TEXT")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS cached_game_updates (
                        gameId INTEGER NOT NULL PRIMARY KEY,
                        packageName TEXT NOT NULL,
                        uploadJson TEXT,
                        downloadKeyId INTEGER,
                        checkedAtMillis INTEGER NOT NULL,
                        installedVersionCodeAtCheck INTEGER NOT NULL,
                        installedLastUpdateTimeAtCheck INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }
    }
}

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): KitschDatabase =
        Room.databaseBuilder(
            context,
            KitschDatabase::class.java,
            "kitsch_database.db"
        ).addMigrations(KitschDatabase.MIGRATION_2_3, KitschDatabase.MIGRATION_3_4)
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()

    @Provides
    fun provideGameDetailDao(db: KitschDatabase): GameDetailDao = db.gameDetailDao()

    @Provides
    fun provideInstalledGameDao(db: KitschDatabase): InstalledGameDao = db.installedGameDao()

    @Provides
    fun provideDownloadTaskDao(db: KitschDatabase): DownloadTaskDao = db.downloadTaskDao()

    @Provides
    fun provideCachedGameUpdateDao(db: KitschDatabase): CachedGameUpdateDao = db.cachedGameUpdateDao()
}

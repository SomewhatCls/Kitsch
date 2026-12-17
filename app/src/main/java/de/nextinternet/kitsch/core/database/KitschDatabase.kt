package de.nextinternet.kitsch.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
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
        DownloadTaskEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class KitschDatabase : RoomDatabase() {
    abstract fun gameDetailDao(): GameDetailDao
    abstract fun installedGameDao(): InstalledGameDao
    abstract fun downloadTaskDao(): DownloadTaskDao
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
        ).fallbackToDestructiveMigration(dropAllTables = true)
            .build()

    @Provides
    fun provideGameDetailDao(db: KitschDatabase): GameDetailDao = db.gameDetailDao()

    @Provides
    fun provideInstalledGameDao(db: KitschDatabase): InstalledGameDao = db.installedGameDao()

    @Provides
    fun provideDownloadTaskDao(db: KitschDatabase): DownloadTaskDao = db.downloadTaskDao()
}

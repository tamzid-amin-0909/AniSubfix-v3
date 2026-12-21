package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        WatchlistEntity::class,
        WatchProgressEntity::class,
        DownloadEntity::class,
        SearchHistoryEntity::class,
        CachedAnimeDetailEntity::class,
        CachedHomeFeedEntity::class
    ],
    version = 5,
    exportSchema = false
)
abstract class AniLabDatabase : RoomDatabase() {
    abstract fun aniLabDao(): AniLabDao

    companion object {
        @Volatile
        private var INSTANCE: AniLabDatabase? = null

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE downloads ADD COLUMN preferredServerId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE downloads ADD COLUMN targetHeight INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE downloads ADD COLUMN streamUrl TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE downloads ADD COLUMN referer TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE downloads ADD COLUMN subtitleUrl TEXT")
                db.execSQL("ALTER TABLE downloads ADD COLUMN streamKind TEXT NOT NULL DEFAULT 'hls'")
                db.execSQL("ALTER TABLE downloads ADD COLUMN errorMessage TEXT")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS cached_anime_details (" +
                        "animeId TEXT NOT NULL PRIMARY KEY, " +
                        "malId INTEGER, " +
                        "jikanRating REAL NOT NULL DEFAULT 0.0, " +
                        "jikanAgeRating TEXT NOT NULL DEFAULT '', " +
                        "responseJson TEXT NOT NULL, " +
                        "updatedAtMillis INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS cached_home_feed (" +
                        "feedKey TEXT NOT NULL PRIMARY KEY, " +
                        "responseJson TEXT NOT NULL, " +
                        "updatedAtMillis INTEGER NOT NULL)"
                )
            }
        }

        fun getInstance(context: Context): AniLabDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AniLabDatabase::class.java,
                    "anilab_local.db"
                )
                    .addMigrations(MIGRATION_3_4, MIGRATION_4_5)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}

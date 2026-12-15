package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        PlaylistEntity::class,
        TrackEntity::class,
        PlaylistTrackCrossRef::class,
        LyricsCacheEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class QwstursDatabase : RoomDatabase() {
    abstract fun musicDao(): MusicDao

    companion object {
        @Volatile
        private var INSTANCE: QwstursDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE playlists ADD COLUMN customAccentHex INTEGER")
                db.execSQL("ALTER TABLE playlists ADD COLUMN customGradientHex INTEGER")
                db.execSQL("ALTER TABLE playlists ADD COLUMN customIconKey TEXT")
                db.execSQL("ALTER TABLE playlists ADD COLUMN sourceService TEXT NOT NULL DEFAULT 'LOCAL'")
            }
        }

        fun getInstance(context: Context): QwstursDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    QwstursDatabase::class.java,
                    "qwsturs_music.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}

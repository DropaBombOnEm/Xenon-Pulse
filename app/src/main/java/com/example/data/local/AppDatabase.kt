package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [ConsoleProfileEntity::class, GameMetadataEntity::class],
    version = 2,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
  abstract fun consoleProfileDao(): ConsoleProfileDao

  abstract fun gameCatalogDao(): GameCatalogDao

  companion object {
    @Volatile private var INSTANCE: AppDatabase? = null

    /** Adds the IGDB extras without touching the cached catalogue. */
    private val MIGRATION_1_2 =
        object : Migration(1, 2) {
          override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE games ADD COLUMN themes TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE games ADD COLUMN gameModes TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE games ADD COLUMN playerPerspectives TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE games ADD COLUMN platforms TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE games ADD COLUMN keywords TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE games ADD COLUMN alternateTitles TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE games ADD COLUMN storyline TEXT")
            db.execSQL("ALTER TABLE games ADD COLUMN igdbRating REAL")
          }
        }

    fun getInstance(context: Context): AppDatabase {
      return INSTANCE
          ?: synchronized(this) {
            INSTANCE
                ?: Room.databaseBuilder(
                        context.applicationContext,
                        AppDatabase::class.java,
                        "xenon_pulse_db",
                    )
                    .addMigrations(MIGRATION_1_2)
                    .fallbackToDestructiveMigration(dropAllTables = false)
                    .build()
                    .also { INSTANCE = it }
          }
    }
  }
}

package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [ConsoleProfileEntity::class, GameMetadataEntity::class],
    version = 8,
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

    private val MIGRATION_2_3 =
        object : Migration(2, 3) {
          override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE games ADD COLUMN igdbUrl TEXT")
          }
        }

    private val MIGRATION_3_4 =
        object : Migration(3, 4) {
          override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE games ADD COLUMN installedOnConsole INTEGER NOT NULL DEFAULT 0")
          }
        }

    private val MIGRATION_4_5 =
        object : Migration(4, 5) {
          override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE games ADD COLUMN alternateTitleIds TEXT NOT NULL DEFAULT ''")
          }
        }

    private val MIGRATION_5_6 =
        object : Migration(5, 6) {
          override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE console_profiles ADD COLUMN macAddresses TEXT NOT NULL DEFAULT ''")
          }
        }

    /** The catalogue screens filter and ORDER BY these columns constantly; index them. */
    private val MIGRATION_6_7 =
        object : Migration(6, 7) {
          override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE INDEX IF NOT EXISTS index_games_installedOnConsole ON games (installedOnConsole)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_games_platform ON games (platform)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_games_title ON games (title)")
          }
        }
    /** Console fingerprint used to follow a console across IP changes when MACs are unreadable. */
    val MIGRATION_7_8 =
        object : Migration(7, 8) {
          override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE console_profiles ADD COLUMN identityKey TEXT NOT NULL DEFAULT ''")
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
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8)
                    .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
                    .fallbackToDestructiveMigration(dropAllTables = false)
                    .build()
                    .also { INSTANCE = it }
          }
    }
  }
}

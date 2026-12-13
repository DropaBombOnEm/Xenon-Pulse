package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [ConsoleProfileEntity::class, GameMetadataEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
  abstract fun consoleProfileDao(): ConsoleProfileDao

  abstract fun gameCatalogDao(): GameCatalogDao

  companion object {
    @Volatile private var INSTANCE: AppDatabase? = null

    fun getInstance(context: Context): AppDatabase {
      return INSTANCE
          ?: synchronized(this) {
            INSTANCE
                ?: Room.databaseBuilder(
                        context.applicationContext,
                        AppDatabase::class.java,
                        "xenon_pulse_db",
                    )
                    .fallbackToDestructiveMigration(dropAllTables = false)
                    .build()
                    .also { INSTANCE = it }
          }
    }
  }
}

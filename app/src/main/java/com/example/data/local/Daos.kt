package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ConsoleProfileDao {
  @Query("SELECT * FROM console_profiles ORDER BY COALESCE(lastConnectedAtMs, 0) DESC, id ASC")
  fun observeAll(): Flow<List<ConsoleProfileEntity>>

  @Query("SELECT * FROM console_profiles WHERE id = :id LIMIT 1")
  suspend fun getById(id: Long): ConsoleProfileEntity?

  @Query("SELECT * FROM console_profiles ORDER BY id ASC LIMIT 1")
  suspend fun getFirst(): ConsoleProfileEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsert(profile: ConsoleProfileEntity): Long

  @Query("DELETE FROM console_profiles WHERE id = :id")
  suspend fun deleteById(id: Long)

  @Query("UPDATE console_profiles SET lastConnectedAtMs = :timestampMs WHERE id = :id")
  suspend fun updateLastConnected(id: Long, timestampMs: Long)
}

@Dao
interface GameCatalogDao {
  @Query("SELECT COUNT(*) FROM games")
  fun observeTotalCount(): Flow<Int>

  @Query("SELECT COUNT(*) FROM games WHERE platform = :platform")
  fun observeCountByPlatform(platform: String): Flow<Int>

  @Query(
      """
      SELECT * FROM games
      WHERE (:platform IS NULL OR platform = :platform)
        AND (:query = '' OR title LIKE '%' || :query || '%' OR titleId LIKE '%' || :query || '%' OR developer LIKE '%' || :query || '%')
      ORDER BY title ASC
      LIMIT 400
      """
  )
  fun observeFilteredGames(query: String, platform: String?): Flow<List<GameMetadataEntity>>

  @Query("SELECT * FROM games WHERE titleId = :titleId LIMIT 1")
  suspend fun findByTitleId(titleId: String): GameMetadataEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsert(game: GameMetadataEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertAll(games: List<GameMetadataEntity>)

  @Query("SELECT COUNT(*) FROM games")
  suspend fun count(): Int
}

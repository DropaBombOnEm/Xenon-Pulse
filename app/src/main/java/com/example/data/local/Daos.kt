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

  @Query("UPDATE console_profiles SET macAddresses = :macs WHERE id = :id")
  suspend fun updateMacAddresses(id: Long, macs: String)

  @Query("UPDATE console_profiles SET identityKey = :key WHERE id = :id")
  suspend fun updateIdentityKey(id: Long, key: String)

  @Query("UPDATE console_profiles SET ipAddress = :ip WHERE id = :id")
  suspend fun updateIpAddress(id: Long, ip: String)
}

@Dao
interface GameCatalogDao {
  @Query("SELECT COUNT(*) FROM games")
  fun observeTotalCount(): Flow<Int>

  @Query("SELECT COUNT(*) FROM games WHERE platform = :platform")
  fun observeCountByPlatform(platform: String): Flow<Int>

  /** Xbox 360 retail + Live Arcade + Indie together - the family a 360 install actually is. */
  @Query("SELECT COUNT(*) FROM games WHERE platform IN ('XBOX_360','XBLA','INDIE')")
  fun observeXbox360FamilyCount(): Flow<Int>

  @Query(
      """
      SELECT * FROM games
      WHERE (:platform IS NULL OR platform = :platform)
        AND (:query = '' OR title LIKE '%' || :query || '%' OR titleId LIKE '%' || :query || '%' OR developer LIKE '%' || :query || '%' OR alternateTitleIds LIKE '%' || :query || '%')
      ORDER BY title ASC
      LIMIT 400
      """
  )
  fun observeFilteredGames(query: String, platform: String?): Flow<List<GameMetadataEntity>>
  /** Library view: only titles found on a console (installedOnConsole = 1), searchable like the full catalogue. */
  @Query(
      """
      SELECT * FROM games
      WHERE installedOnConsole = 1
        AND (:platform IS NULL OR platform = :platform)
        AND (:query = '' OR title LIKE '%' || :query || '%' OR titleId LIKE '%' || :query || '%' OR developer LIKE '%' || :query || '%' OR alternateTitleIds LIKE '%' || :query || '%')
      ORDER BY title ASC
      LIMIT 400
      """
  )
  fun observeInstalledGames(query: String, platform: String?): Flow<List<GameMetadataEntity>>

  @Query("SELECT COUNT(*) FROM games WHERE installedOnConsole = 1")
  fun observeInstalledTotalCount(): Flow<Int>

  /** Also matches the deduped aliases stored on the canonical row, so every id resolves. */
  @Query(
      "SELECT * FROM games WHERE titleId = :titleId " +
          "OR (',' || COALESCE(alternateTitleIds, '') || ',') LIKE '%,' || :titleId || ',%' LIMIT 1"
  )
  suspend fun findByTitleId(titleId: String): GameMetadataEntity?

  /** Console-indexed titles that are IGDB-eligible but have not been matched to an IGDB page yet. */
  @Query(
      """
      SELECT * FROM games
      WHERE installedOnConsole = 1
        AND platform IN ('OG_XBOX', 'XBOX_360', 'XBLA')
        AND (igdbUrl IS NULL OR igdbUrl = '')
      ORDER BY title ASC
      """
  )
  suspend fun findConsoleForIgdbEnrich(): List<GameMetadataEntity>

  /** Drops "OG:<name>" fallback rows produced by an earlier indexer before title ids were resolved. */
  @Query("DELETE FROM games WHERE titleId LIKE 'OG:%'")
  suspend fun deleteSyntheticOgRows()

  @Query("DELETE FROM games WHERE titleId = :titleId AND sourceTag != 'SYSTEM'")
  suspend fun deleteNonSystemByTitleId(titleId: String)

  /** Drops cached XeFu host rows ("Xbox Back Compat") that older builds treated as games. */
  @Query("DELETE FROM games WHERE titleId IN ('FFFE07D1', 'FFFE07D2') AND sourceTag != 'SYSTEM'")
  suspend fun deleteHostTitleRows()

  /** Drops non-retail "00…" Content rows (DLC/system blobs) that were indexed as bogus "Title …" games. */
  @Query("DELETE FROM games WHERE titleId LIKE '00%' AND sourceTag != 'SYSTEM'")
  suspend fun deleteNonRetailTitleRows()

  /** Earlier builds stored the literal string "null" for missing fields, which rendered badly. */
  @Query(
      """
      UPDATE games SET
        boxartUrl = CASE WHEN boxartUrl = 'null' THEN NULL ELSE boxartUrl END,
        backgroundUrl = CASE WHEN backgroundUrl = 'null' THEN NULL ELSE backgroundUrl END,
        bannerUrl = CASE WHEN bannerUrl = 'null' THEN NULL ELSE bannerUrl END,
        developer = CASE WHEN developer = 'null' THEN NULL ELSE developer END,
        publisher = CASE WHEN publisher = 'null' THEN NULL ELSE publisher END,
        releaseDate = CASE WHEN releaseDate = 'null' THEN NULL ELSE releaseDate END,
        userRating = CASE WHEN userRating = 'null' THEN NULL ELSE userRating END
      """
  )
  suspend fun clearPlaceholderArtwork()

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsert(game: GameMetadataEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertAll(games: List<GameMetadataEntity>)

  @Query("SELECT COUNT(*) FROM games")
  suspend fun count(): Int

  @Query("SELECT * FROM games ORDER BY title ASC")
  suspend fun getAll(): List<GameMetadataEntity>

  /** Just the ids: cheap enough to run before seeding the bundled catalogue. */
  @Query("SELECT titleId FROM games")
  suspend fun getAllTitleIds(): List<String>

  /** Drops the previously seeded bundled rows so a newer asset can replace them wholesale. */
  @Query("DELETE FROM games WHERE sourceTag = 'BUNDLED'")
  suspend fun deleteBundledRows()

  /** Titles found on the console during "Index Console"; preserved across a bundled re-seed. */
  @Query("SELECT titleId FROM games WHERE installedOnConsole = 1")
  suspend fun getInstalledTitleIds(): List<String>
}

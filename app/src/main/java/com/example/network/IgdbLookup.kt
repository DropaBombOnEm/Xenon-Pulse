package com.example.network

import android.util.Log
import com.example.model.GamePlatform
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/** Developer/publisher/release/genre/synopsis for a title, as IGDB reports them. */
data class GameFacts(
    val name: String? = null,
    val developer: String? = null,
    val publisher: String? = null,
    val releaseDate: String? = null,
    val genres: String? = null,
    val synopsis: String? = null,
    val themes: String? = null,
    val gameModes: String? = null,
    val playerPerspectives: String? = null,
    val platforms: String? = null,
    val keywords: String? = null,
    val alternateTitles: String? = null,
    val storyline: String? = null,
    val rating: Double? = null,
    val coverUrl: String? = null,
    val igdbUrl: String? = null,
) {
  val isEmpty: Boolean
    get() =
        name == null &&
            developer == null &&
            publisher == null &&
            releaseDate == null &&
            genres == null &&
            synopsis == null &&
            themes == null &&
            gameModes == null &&
            playerPerspectives == null &&
            platforms == null &&
            keywords == null &&
            alternateTitles == null &&
            storyline == null &&
            rating == null &&
            coverUrl == null &&
            igdbUrl == null
}

/**
 * Fills in the "Game Information" fields that IGDB holds but XboxUnity does not.
 *
 * Twitch client credentials are read from `.env` at build time (BuildConfig), so no secret is
 * committed. Auth is the client-credentials grant and the token is cached until shortly before it
 * expires; an empty configuration simply disables the lookup.
 */

/** Fields requested for every games query; kept in one place so the pin + name-search stay in sync. */
private const val GAME_FIELDS =
    "fields slug,name,summary,storyline,rating,first_release_date,genres.name,themes.name," +
        "game_modes.name,player_perspectives.name,platforms.id,platforms.name,keywords.name," +
        "alternative_names.name,cover.image_id,involved_companies.developer," +
        "involved_companies.publisher,involved_companies.company.name;"

class IgdbLookup(
    private val httpClient: OkHttpClient =
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build(),
) {
  private var cachedToken: String? = null
  private var cachedTokenClientId: String? = null
  private var tokenExpiresAtMs = 0L

  suspend fun fetchFacts(
      title: String,
      clientId: String,
      clientSecret: String,
      platform: GamePlatform? = null,
  ): GameFacts? =
      withContext(Dispatchers.IO) {
        if (clientId.isBlank() || clientSecret.isBlank()) return@withContext null
        runCatching {
              val token = bearerToken(clientId, clientSecret) ?: return@runCatching null
              // XBE names are often run together ("Area51"), abbreviated or spelled with Arabic
              // numerals; each spelling is searched until a platform-matching hit appears.
              for (variant in searchTitleVariants(title)) {
                val hit = search(variant, title, clientId, token, platform)
                if (hit != null) {
                  if (variant != title) Log.d("Igdb", "'$title' matched via '$variant'")
                  return@runCatching hit
                }
              }
              null
            }
            .getOrNull()
      }

  /**
   * Resolves a curated pin: fetches the exact IGDB entry by id, skipping the name search *and* the
   * platform filter (a person already chose this entry), then folds in any platform labels the entry
   * is missing. Returns null on any failure so the caller can fall back or retry.
   */
  suspend fun fetchPinnedFacts(
      gameId: Long,
      extraPlatforms: List<String>,
      clientId: String,
      clientSecret: String,
  ): GameFacts? =
      withContext(Dispatchers.IO) {
        if (clientId.isBlank() || clientSecret.isBlank()) return@withContext null
        runCatching {
              val token = bearerToken(clientId, clientSecret) ?: return@runCatching null
              val body =
                  queryGames("$GAME_FIELDS where id = $gameId; limit 1;", clientId, token)
                      ?: return@runCatching null
              val facts = parseIgdbGames(JSONArray(body), "", null) ?: return@runCatching null
              if (extraPlatforms.isEmpty()) {
                facts
              } else {
                facts.copy(platforms = mergePlatforms(facts.platforms, extraPlatforms))
              }
            }
            .getOrNull()
      }

  private fun search(
      queryTitle: String,
      originalTitle: String,
      clientId: String,
      token: String,
      platform: GamePlatform?,
  ): GameFacts? {
    val query = "search \"${queryTitle.replace("\"", "")}\"; $GAME_FIELDS limit 10;"
    val body = queryGames(query, clientId, token) ?: return null
    return parseIgdbGames(JSONArray(body), originalTitle, platform)
  }

  /** Runs a raw IGDB games query and returns the response body, or null on any failure. */
  private fun queryGames(query: String, clientId: String, token: String): String? {
    val request =
        Request.Builder()
            .url("https://api.igdb.com/v4/games")
            .addHeader("Client-ID", clientId)
            .addHeader("Authorization", "Bearer $token")
            .post(query.toRequestBody("text/plain".toMediaType()))
            .build()
    return httpClient.newCall(request).execute().use { response ->
      if (!response.isSuccessful) {
        Log.w("Igdb", "games query failed: HTTP ${response.code}")
        return null
      }
      response.body?.string()
    }
  }

  private fun bearerToken(clientId: String, clientSecret: String): String? {
    val now = System.currentTimeMillis()
    cachedToken?.let { if (clientId == cachedTokenClientId && now < tokenExpiresAtMs) return it }
    val url =
        "https://id.twitch.tv/oauth2/token?client_id=$clientId" +
            "&client_secret=$clientSecret&grant_type=client_credentials"
    val request = Request.Builder().url(url).post(ByteArray(0).toRequestBody(null)).build()
    val body =
        httpClient.newCall(request).execute().use { response ->
          if (!response.isSuccessful) {
            Log.w("Igdb", "token request failed: HTTP ${response.code}")
            return@use null
          }
          response.body?.string()
        } ?: return null
    val json = JSONObject(body)
    val token = json.optString("access_token").takeIf { it.isNotBlank() } ?: return null
    val ttlSeconds = json.optLong("expires_in", 3_600L)
    cachedToken = token
    cachedTokenClientId = clientId
    tokenExpiresAtMs = now + (ttlSeconds - 120).coerceAtLeast(60L) * 1000L
    return token
  }
}

/**
 * Picks a hit for the right platform, then maps it onto the fields the game card shows.
 *
 * IGDB's search returns every generation of a title, so the platform filter is a hard requirement:
 * a 360 game must resolve to an entry that lists Xbox 360 (12), never the Definitive Edition on
 * Xbox One/Series. When no hit lists the expected platform the lookup returns null rather than
 * mixing another version's summary, date and cover into this one.
 */
internal fun parseIgdbGames(
    games: JSONArray,
    title: String,
    platform: GamePlatform? = null,
): GameFacts? {
  val expectedPlatform = expectedIgdbPlatform(platform)
  val candidates = (0 until games.length()).mapNotNull { games.optJSONObject(it) }
  val pool =
      if (expectedPlatform == null) candidates
      else candidates.filter { entry -> igdbPlatformIds(entry).contains(expectedPlatform) }
  if (pool.isEmpty()) return null
  val game = pool.maxByOrNull { igdbMatchScore(it.optString("name"), title) } ?: return null

  var developer: String? = null
  var publisher: String? = null
  val companies = game.optJSONArray("involved_companies")
  if (companies != null) {
    for (i in 0 until companies.length()) {
      val entry = companies.optJSONObject(i) ?: continue
      val name = entry.optJSONObject("company")?.optString("name").orEmpty().trim()
      if (name.isEmpty()) continue
      if (developer == null && entry.optBoolean("developer")) developer = name
      if (publisher == null && entry.optBoolean("publisher")) publisher = name
    }
  }

  val genres = nameLabels(game.optJSONArray("genres")).take(3)

  val facts =
      GameFacts(
          name = game.optString("name").takeIf { it.isNotBlank() },
          developer = developer,
          publisher = publisher,
          releaseDate = formatIgdbDate(game.optLong("first_release_date", 0L)),
          genres = genres.joinToString(", ").ifBlank { null },
          synopsis =
              game.optString("summary").takeIf { it.isNotBlank() }?.let { truncateAtSentence(it, 420) },
          themes = nameLabels(game.optJSONArray("themes")).joinToString(", ").ifBlank { null },
          gameModes = nameLabels(game.optJSONArray("game_modes")).joinToString(", ").ifBlank { null },
          playerPerspectives =
              nameLabels(game.optJSONArray("player_perspectives")).joinToString(", ").ifBlank { null },
          platforms = nameLabels(game.optJSONArray("platforms")).take(6).joinToString(", ").ifBlank { null },
          keywords = nameLabels(game.optJSONArray("keywords")).take(8).joinToString(", ").ifBlank { null },
          alternateTitles =
              nameLabels(game.optJSONArray("alternative_names")).take(3).joinToString(", ").ifBlank { null },
          storyline =
              game.optString("storyline").takeIf { it.isNotBlank() }?.let { truncateAtSentence(it, 600) },
          rating = game.optDouble("rating", Double.NaN).takeIf { !it.isNaN() },
          coverUrl = igdbCoverUrl(game.optJSONObject("cover")?.optString("image_id")),
          igdbUrl =
              game.optString("slug").takeIf { it.isNotBlank() }?.let { "https://www.igdb.com/games/$it" },
      )
  return facts.takeUnless { it.isEmpty }
}

/** IGDB expands these as `[{ "name": … }]` once the query asks for `.name`. */
private fun nameLabels(array: JSONArray?): List<String> {
  if (array == null) return emptyList()
  return (0 until array.length())
      .mapNotNull { array.optJSONObject(it)?.optString("name")?.takeIf { name -> name.isNotBlank() } }
      .distinct()
}

/**
 * Appends curated platform labels (e.g. "Xbox") to IGDB's comma-separated list, de-duplicated and
 * preserving IGDB's order first. Used by pinned entries whose IGDB row omits the console they shipped on.
 */
internal fun mergePlatforms(existing: String?, extra: List<String>): String? {
  val labels = LinkedHashSet<String>()
  existing.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { labels += it }
  extra.map { it.trim() }.filter { it.isNotEmpty() }.forEach { labels += it }
  return labels.joinToString(", ").ifBlank { null }
}

/**
 * Query spellings tried in order. XBE names often run words together ("Area51"), so the letter and
 * digit boundaries are split, and the artwork variant generator adds numeral/colon spellings.
 */
internal fun searchTitleVariants(title: String): List<String> {
  val base = title.trim()
  if (base.isEmpty()) return emptyList()
  val split =
      base.replace(Regex("([A-Za-z])(\\d)"), "$1 $2").replace(Regex("(\\d)([A-Za-z])"), "$1 $2")
  val variants = LinkedHashSet<String>()
  variants += base
  if (split != base) variants += split
  variants += com.example.data.ArtworkSources.titleVariants(base)
  variants += com.example.data.ArtworkSources.titleVariants(split)
  return variants
      .map { it.replace(Regex("\\s+"), " ").trim() }
      .filter { it.isNotBlank() }
      .distinct()
      .take(4)
}

/** Xbox (original) is 11, Xbox 360 is 12 — XBLA titles are Xbox 360 entries. */
internal fun expectedIgdbPlatform(platform: GamePlatform?): Int? =
    when (platform) {
      GamePlatform.OG_XBOX -> 11
      GamePlatform.XBOX_360, GamePlatform.XBLA -> 12
      else -> null
    }

private fun igdbPlatformIds(game: JSONObject): List<Int> {
  val platforms = game.optJSONArray("platforms") ?: return emptyList()
  return (0 until platforms.length()).mapNotNull { index ->
    when (val entry = platforms.opt(index)) {
      is Int -> entry.takeIf { it > 0 }
      is JSONObject -> entry.optInt("id", -1).takeIf { it > 0 }
      else -> null
    }
  }
}

/** IGDB serves covers from its image CDN; `t_cover_big_2x` is 528x748, sharp enough for a card. */
internal fun igdbCoverUrl(imageId: String?): String? =
    imageId
        ?.takeIf { it.isNotBlank() }
        ?.let { "https://images.igdb.com/igdb/image/upload/t_cover_big_2x/$it.jpg" }

/** 100 for an exact normalised name, 60 for a prefix, 30 for a containment, else 0. */
internal fun igdbMatchScore(candidate: String, wanted: String): Int {
  val a = normalizeGameTitle(candidate)
  val b = normalizeGameTitle(wanted)
  if (a.isEmpty() || b.isEmpty()) return 0
  return when {
    a == b -> 100
    a.startsWith(b) || b.startsWith(a) -> 60
    a.contains(b) || b.contains(a) -> 30
    else -> 0
  }
}

/** IGDB `first_release_date` is Unix seconds in UTC; the card shows `MMM dd, yyyy`. */
internal fun formatIgdbDate(epochSeconds: Long): String? {
  if (epochSeconds <= 0) return null
  val formatter = SimpleDateFormat("MMM dd, yyyy", Locale.US)
  formatter.timeZone = TimeZone.getTimeZone("UTC")
  return formatter.format(Date(epochSeconds * 1000L))
}

private fun normalizeGameTitle(value: String): String =
    value.lowercase(Locale.US).filter { it.isLetterOrDigit() }

private fun truncateAtSentence(text: String, limit: Int): String {
  val clean = text.replace(Regex("\\s+"), " ").trim()
  if (clean.length <= limit) return clean
  val cut = clean.lastIndexOf(". ", limit)
  return if (cut > 80) clean.substring(0, cut + 1) else clean.take(limit).trimEnd() + "…"
}


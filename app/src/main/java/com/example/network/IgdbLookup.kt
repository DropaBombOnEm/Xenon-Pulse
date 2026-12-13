package com.example.network

import android.util.Log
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
) {
  val isEmpty: Boolean
    get() =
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
            rating == null
}

/**
 * Fills in the "Game Information" fields that IGDB holds but XboxUnity does not.
 *
 * Twitch client credentials are read from `.env` at build time (BuildConfig), so no secret is
 * committed. Auth is the client-credentials grant and the token is cached until shortly before it
 * expires; an empty configuration simply disables the lookup.
 */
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

  suspend fun fetchFacts(title: String, clientId: String, clientSecret: String): GameFacts? =
      withContext(Dispatchers.IO) {
        if (clientId.isBlank() || clientSecret.isBlank()) return@withContext null
        runCatching {
              val token = bearerToken(clientId, clientSecret) ?: return@runCatching null
              val query =
                  "search \"$title\"; fields name,summary,storyline,rating,first_release_date," +
                      "genres.name,themes.name,game_modes.name,player_perspectives.name," +
                      "platforms.name,keywords.name,alternative_names.name," +
                      "involved_companies.developer,involved_companies.publisher," +
                      "involved_companies.company.name; limit 10;"
              val request =
                  Request.Builder()
                      .url("https://api.igdb.com/v4/games")
                      .addHeader("Client-ID", clientId)
                      .addHeader("Authorization", "Bearer $token")
                      .post(query.toRequestBody("text/plain".toMediaType()))
                      .build()
              val body =
                  httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                      Log.w("Igdb", "games query failed: HTTP ${response.code}")
                      return@use null
                    }
                    response.body?.string()
                  } ?: return@runCatching null
              parseIgdbGames(JSONArray(body), title)
            }
            .getOrNull()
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
 * Picks the closest name match, preferring entries that list an Xbox platform, then maps the result
 * onto the fields the game card shows.
 */
internal fun parseIgdbGames(games: JSONArray, title: String): GameFacts? {
  var best: JSONObject? = null
  var bestScore = Int.MIN_VALUE
  for (i in 0 until games.length()) {
    val game = games.optJSONObject(i) ?: continue
    val score =
        igdbMatchScore(game.optString("name"), title) + igdbPlatformBonus(game.optJSONArray("platforms"))
    if (score > bestScore) {
      bestScore = score
      best = game
    }
  }
  val game = best ?: return null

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

/** IGDB platform ids: 11 is Xbox (original), 12 is Xbox 360. */
private fun igdbPlatformBonus(platforms: JSONArray?): Int {
  if (platforms == null) return 0
  var bonus = 0
  for (i in 0 until platforms.length()) {
    when (platforms.optInt(i)) {
      11 -> bonus += 3
      12 -> bonus += 1
    }
  }
  return bonus
}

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


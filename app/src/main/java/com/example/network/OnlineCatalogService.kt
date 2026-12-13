package com.example.network

import com.example.data.local.GameMetadataEntity
import com.example.model.GamePlatform
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/**
 * org.json hands back the literal string "null" for JSON nulls, which used to be persisted as a
 * bogus boxart URL and then rendered as a blank cover. Normalise those placeholders to null.
 */
internal fun cleanOptionalString(raw: String?): String? {
  val value = raw?.trim() ?: return null
  return value.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
}

class OnlineCatalogService(
    private val httpClient: OkHttpClient =
        OkHttpClient.Builder()
            .connectTimeout(12_000, TimeUnit.MILLISECONDS)
            .readTimeout(25_000, TimeUnit.MILLISECONDS)
            .build(),
) {

  suspend fun fetchX360DbGamesIndex(): Result<List<GameMetadataEntity>> =
      withContext(Dispatchers.IO) {
        runCatching {
          val request =
              Request.Builder()
                  .url("https://raw.githubusercontent.com/xenia-manager/x360db/main/games.json")
                  .header("Accept", "application/json")
                  .get()
                  .build()

          httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
              throw IllegalStateException("x360db HTTP ${response.code}")
            }
            val body = response.body?.string().orEmpty()
            val array = JSONArray(body)
            val result = ArrayList<GameMetadataEntity>(array.length())
            for (i in 0 until array.length()) {
              val obj = array.optJSONObject(i) ?: continue
              val id = XbdmClient.normalizeTitleId(obj.optString("id")) ?: continue
              val title = obj.optString("title").trim()
              if (title.isEmpty()) continue

              val genresArr = obj.optJSONArray("genre")
              val genres =
                  buildList {
                        if (genresArr != null) {
                          for (g in 0 until genresArr.length()) {
                            val valStr = genresArr.optString(g).trim()
                            if (valStr.isNotEmpty()) add(valStr)
                          }
                        }
                      }
                      .joinToString(", ")

              val mediaArr = obj.optJSONArray("media_id")
              val mediaIds =
                  buildList {
                        if (mediaArr != null) {
                          for (m in 0 until mediaArr.length()) {
                            val mStr = mediaArr.optString(m).trim().uppercase()
                            if (mStr.isNotEmpty()) add(mStr)
                          }
                        }
                      }
                      .joinToString(",")

              val platform =
                  if (id.startsWith("5841")) GamePlatform.XBLA else GamePlatform.XBOX_360

              result +=
                  GameMetadataEntity(
                      titleId = id,
                      title = title,
                      platform = platform.name,
                      developer = cleanOptionalString(obj.optString("developer")),
                      publisher = cleanOptionalString(obj.optString("publisher")),
                      releaseDate = cleanOptionalString(obj.optString("release_date")),
                      genres = genres,
                      userRating = cleanOptionalString(obj.optString("user_rating")),
                      boxartUrl = cleanOptionalString(obj.optString("boxart")),
                      mediaIds = mediaIds,
                      isBackwardsCompatOg = false,
                      isDetailsCached = false,
                      sourceTag = "X360DB",
                  )
            }
            result
          }
        }
      }

  suspend fun fetchXboxUnityTitles(
      filter: Int,
      category: Int = 0,
      maxPages: Int = 4,
      pageSize: Int = 250,
  ): Result<List<GameMetadataEntity>> =
      withContext(Dispatchers.IO) {
        runCatching {
          val collected = mutableListOf<GameMetadataEntity>()
          var page = 0
          while (page < maxPages) {
            val url =
                "http://xboxunity.net/Resources/Lib/TitleList.php?page=$page&count=$pageSize&sort=1&direction=1&category=$category&filter=$filter"
            val req = Request.Builder().url(url).get().build()
            val shouldContinue =
                httpClient.newCall(req).execute().use { response ->
                  if (!response.isSuccessful) {
                    throw IllegalStateException("XboxUnity HTTP ${response.code}")
                  }
                  val body = response.body?.string().orEmpty()
                  val root = JSONObject(body)
                  val items = root.optJSONArray("Items") ?: JSONArray()
                  for (i in 0 until items.length()) {
                    val item = items.optJSONObject(i) ?: continue
                    val parsed = parseXboxUnityItem(item) ?: continue
                    collected += parsed
                  }
                  val totalPages = root.optInt("Pages", 1)
                  page + 1 < totalPages && items.length() > 0
                }
            if (!shouldContinue) break
            page++
          }
          collected
        }
      }

  suspend fun lookupSingleTitleOnline(titleId: String): GameMetadataEntity? =
      withContext(Dispatchers.IO) {
        val normalized = XbdmClient.normalizeTitleId(titleId) ?: return@withContext null

        // 1) Try x360db rich info.json first
        val x360Info = fetchX360DbDetail(normalized)

        // 2) Try XboxUnity search by TitleID for LiNK / TU / Original Xbox classification
        val unityMatch =
            runCatching {
                  val url =
                      "http://xboxunity.net/Resources/Lib/TitleList.php?page=0&count=5&search=$normalized&sort=1&direction=1&category=0&filter=0"
                  val req = Request.Builder().url(url).get().build()
                  httpClient.newCall(req).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    val root = JSONObject(response.body?.string().orEmpty())
                    val items = root.optJSONArray("Items") ?: return@use null
                    (0 until items.length())
                        .asSequence()
                        .mapNotNull { items.optJSONObject(it) }
                        .mapNotNull { parseXboxUnityItem(it) }
                        .firstOrNull { it.titleId.equals(normalized, ignoreCase = true) }
                  }
                }
                .getOrNull()

        when {
          x360Info != null && unityMatch != null ->
              x360Info.copy(
                  supportsSystemLink = unityMatch.supportsSystemLink,
                  titleUpdatesCount = maxOf(x360Info.titleUpdatesCount, unityMatch.titleUpdatesCount),
                  platform =
                      if (unityMatch.isBackwardsCompatOg) GamePlatform.OG_XBOX.name
                      else x360Info.platform,
                  isBackwardsCompatOg = unityMatch.isBackwardsCompatOg,
              )
          x360Info != null -> x360Info
          else -> unityMatch
        }
      }

  suspend fun fetchX360DbDetail(titleId: String): GameMetadataEntity? =
      withContext(Dispatchers.IO) {
        val normalized = XbdmClient.normalizeTitleId(titleId) ?: return@withContext null
        runCatching {
              val url =
                  "https://raw.githubusercontent.com/xenia-manager/x360db/main/titles/$normalized/info.json"
              val req = Request.Builder().url(url).get().build()
              httpClient.newCall(req).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val json = JSONObject(response.body?.string().orEmpty())
                val titleObj = json.optJSONObject("title")
                val fullTitle =
                    cleanOptionalString(titleObj?.optString("full"))
                        ?: cleanOptionalString(titleObj?.optString("reduced"))
                        ?: return@use null

                val descObj = json.optJSONObject("description")
                val shortDesc = cleanOptionalString(descObj?.optString("short"))
                val fullDesc = cleanOptionalString(descObj?.optString("full"))

                val genresArr = json.optJSONArray("genre")
                val genres =
                    buildList {
                          if (genresArr != null) {
                            for (i in 0 until genresArr.length()) {
                              val g = genresArr.optString(i).trim()
                              if (g.isNotEmpty()) add(g)
                            }
                          }
                        }
                        .joinToString(", ")

                val mediaArr = json.optJSONArray("media")
                val mediaIds =
                    buildList {
                          if (mediaArr != null) {
                            for (i in 0 until mediaArr.length()) {
                              val mObj = mediaArr.optJSONObject(i) ?: continue
                              val mId = mObj.optString("media_id").trim().uppercase()
                              if (mId.isNotEmpty()) add(mId)
                            }
                          }
                        }
                        .distinct()
                        .joinToString(",")

                val artObj = json.optJSONObject("artwork")
                val platform =
                    if (normalized.startsWith("5841")) GamePlatform.XBLA else GamePlatform.XBOX_360

                GameMetadataEntity(
                    titleId = normalized,
                    title = fullTitle,
                    platform = platform.name,
                    developer = cleanOptionalString(json.optString("developer")),
                    publisher = cleanOptionalString(json.optString("publisher")),
                    releaseDate = cleanOptionalString(json.optString("release_date")),
                    genres = genres,
                    shortDescription = shortDesc,
                    fullDescription = fullDesc ?: shortDesc,
                    userRating = cleanOptionalString(json.optString("user_rating")),
                    boxartUrl = cleanOptionalString(artObj?.optString("boxart")),
                    backgroundUrl = cleanOptionalString(artObj?.optString("background")),
                    bannerUrl = cleanOptionalString(artObj?.optString("banner")),
                    mediaIds = mediaIds,
                    isBackwardsCompatOg = false,
                    isDetailsCached = true,
                    sourceTag = "X360DB",
                )
              }
            }
            .getOrNull()
      }

  private fun parseXboxUnityItem(item: JSONObject): GameMetadataEntity? {
    val tid = XbdmClient.normalizeTitleId(item.optString("TitleID")) ?: return null
    val name = item.optString("Name").trim()
    if (name.isEmpty()) return null

    val typeRaw = item.optString("TitleType").trim().lowercase()
    val platform =
        when {
          typeRaw.contains("xbox1") || typeRaw == "og" -> GamePlatform.OG_XBOX
          typeRaw.contains("xbla") -> GamePlatform.XBLA
          typeRaw.contains("homebrew") -> GamePlatform.HOMEBREW
          else -> GamePlatform.XBOX_360
        }

    val isOg = platform == GamePlatform.OG_XBOX
    val linkEnabled = item.optString("LinkEnabled") == "1" || item.optInt("LinkEnabled", 0) == 1
    val updatesCount = item.optString("Updates").toIntOrNull() ?: item.optInt("Updates", 0)

    return GameMetadataEntity(
        titleId = tid,
        title = name,
        platform = platform.name,
        shortDescription =
            if (isOg) {
              "Original Xbox title playable on modded Xbox 360 via XeFu backwards compatibility."
            } else {
              null
            },
        supportsSystemLink = linkEnabled,
        titleUpdatesCount = updatesCount,
        isBackwardsCompatOg = isOg,
        isDetailsCached = false,
        sourceTag = "XBOXUNITY",
    )
  }
}

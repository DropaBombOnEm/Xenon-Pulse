package com.example.network

import com.example.model.ConsolePollResult
import com.example.model.ConsoleTelemetry
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

class AuroraNovaClient(
    private val httpClient: OkHttpClient =
        OkHttpClient.Builder()
            .connectTimeout(2500, TimeUnit.MILLISECONDS)
            .readTimeout(3000, TimeUnit.MILLISECONDS)
            .build(),
) {

  private val tokenCache = mutableMapOf<String, String>()

  suspend fun probePort(ip: String, port: Int, timeoutMs: Int = 500): Boolean =
      withContext(Dispatchers.IO) {
        try {
          val quickClient =
              httpClient
                  .newBuilder()
                  .connectTimeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
                  .readTimeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
                  .build()
          val req = Request.Builder().url("http://$ip:$port/title").get().build()
          quickClient.newCall(req).execute().use { response ->
            response.code in 200..499
          }
        } catch (_: Exception) {
          false
        }
      }

  suspend fun diagnose(
      ip: String,
      port: Int,
      username: String,
      password: String,
  ): Pair<Boolean, String> =
      withContext(Dispatchers.IO) {
        try {
          val token = authenticate(ip, port, username, password)
          val titleJson = getJson(ip, port, "/title", token)
          if (titleJson != null) {
            val tid = extractTitleId(titleJson) ?: "dashboard/idle"
            true to "Aurora Nova connected • Active Title ID: $tid"
          } else {
            false to "Aurora Nova responded on :$port, but /title endpoint denied or invalid"
          }
        } catch (e: Exception) {
          false to (e.message ?: "Unable to connect to Aurora Nova on HTTP port $port")
        }
      }

  suspend fun pollRunningGame(
      ip: String,
      port: Int = 9999,
      username: String = "xboxhttp",
      password: String = "xboxhttp",
  ): Result<ConsolePollResult> =
      withContext(Dispatchers.IO) {
        runCatching {
          val cacheKey = "$ip:$port:$username"
          var token = tokenCache[cacheKey]
          var titleJson = getJson(ip, port, "/title", token)

          if (titleJson == null) {
            token = authenticate(ip, port, username, password)
            if (token != null) {
              tokenCache[cacheKey] = token
            }
            titleJson =
                getJson(ip, port, "/title", token)
                    ?: throw IllegalStateException(
                        "Aurora Nova /title failed. Check Nova plugin and credentials."
                    )
          }

          val titleId = extractTitleId(titleJson) ?: "00000000"
          val mediaId =
              titleJson.optStringAny("mediaid", "media_id", "MediaId", "mediaID")?.takeIf {
                it.isNotBlank() && it != "00000000"
              }
          val tuVersion =
              titleJson.optStringAny("titleupdate", "title_update", "title_update_version", "tu")
                  ?.takeIf { it.isNotBlank() && it != "0" }
          val discInfo =
              titleJson.optStringAny("disc", "discs", "disc_number")?.takeIf { it.isNotBlank() }
          val exePath =
              titleJson.optStringAny("path", "executable", "xex", "fullpath")?.takeIf {
                it.isNotBlank()
              }
          val reportedName =
              titleJson.optStringAny("title", "name", "title_name", "game")?.takeIf {
                it.isNotBlank()
              }

          val tempJson =
              getJson(ip, port, "/system/temperature", token)
                  ?: getJson(ip, port, "/temperature", token)
          val memJson = getJson(ip, port, "/system/memory", token) ?: getJson(ip, port, "/memory", token)
          val sysJson = getJson(ip, port, "/system", token)
          val profileJson = getJson(ip, port, "/profile", token)

          val telemetry = parseTelemetry(tempJson, memJson, sysJson, profileJson)
          val isXeFu =
              exePath.orEmpty().lowercase().contains("xefu") ||
                  exePath.orEmpty().lowercase().endsWith(".xbe") ||
                  titleId == "FFFE07D1"

          ConsolePollResult(
              activeProtocolLabel = "Aurora HTTP :$port",
              titleId = titleId,
              mediaId = mediaId?.uppercase(),
              executablePath = exePath,
              titleUpdateVersion = tuVersion,
              discInfo = discInfo,
              isXeFuActive = isXeFu,
              auroraReportedName = reportedName,
              telemetry = telemetry,
          )
        }
      }

  private fun authenticate(ip: String, port: Int, username: String, password: String): String? {
    val payload =
        JSONObject()
            .put("username", username.ifBlank { "xboxhttp" })
            .put("password", password.ifBlank { "xboxhttp" })
            .toString()
            .toRequestBody("application/json; charset=utf-8".toMediaType())

    val request = Request.Builder().url("http://$ip:$port/authentication").post(payload).build()
    httpClient.newCall(request).execute().use { response ->
      if (!response.isSuccessful) return null
      val body = response.body?.string().orEmpty()
      if (body.isBlank()) return null
      return runCatching {
            val json = JSONObject(body)
            json.optStringAny("token", "jwt", "access_token", "Token")
          }
          .getOrNull()
    }
  }

  private fun getJson(ip: String, port: Int, path: String, token: String?): JSONObject? {
    val builder = Request.Builder().url("http://$ip:$port$path").get()
    if (!token.isNullOrBlank()) {
      builder.header("Authorization", "Bearer $token")
    }
    return runCatching {
          httpClient.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) return@use null
            val body = response.body?.string().orEmpty()
            if (body.isBlank() || !body.trimStart().startsWith("{")) return@use null
            JSONObject(body)
          }
        }
        .getOrNull()
  }

  internal fun parseAuroraTitleJson(json: JSONObject): String? = extractTitleId(json)

  private fun extractTitleId(json: JSONObject): String? {
    val raw = json.optStringAny("titleid", "title_id", "TitleId", "TitleID", "id")
    return XbdmClient.normalizeTitleId(raw)
  }

  private fun parseTelemetry(
      tempJson: JSONObject?,
      memJson: JSONObject?,
      sysJson: JSONObject?,
      profileJson: JSONObject?,
  ): ConsoleTelemetry? {
    if (tempJson == null && memJson == null && sysJson == null && profileJson == null) return null

    val cpu = tempJson?.optDoubleAny("cpu", "CPU", "cpu_temp")
    val gpu = tempJson?.optDoubleAny("gpu", "GPU", "gpu_temp")
    val caseTemp = tempJson?.optDoubleAny("case", "chassis", "mb", "case_temp")
    val memTemp = tempJson?.optDoubleAny("edram", "memory", "ram", "memory_temp")
    val ramFree = memJson?.optIntAny("free", "free_mb", "available")
    val ramTotal = memJson?.optIntAny("total", "total_mb")
    val gamertag = profileJson?.optStringAny("gamertag", "name", "Gamertag")
    val gamerscore = profileJson?.optIntAny("gamerscore", "score")
    val kernel = sysJson?.optStringAny("kernel", "kernel_version", "dash")
    val board = sysJson?.optStringAny("motherboard", "board", "console_type", "revision")

    return ConsoleTelemetry(
        cpuTempC = cpu,
        gpuTempC = gpu,
        caseTempC = caseTemp,
        memoryTempC = memTemp,
        ramFreeMb = ramFree,
        ramTotalMb = ramTotal,
        gamertag = gamertag?.takeIf { it.isNotBlank() },
        gamerscore = gamerscore,
        kernelVersion = kernel?.takeIf { it.isNotBlank() },
        motherboard = board?.takeIf { it.isNotBlank() },
    )
  }

  private fun JSONObject.optStringAny(vararg keys: String): String? {
    for (k in keys) {
      if (has(k) && !isNull(k)) {
        val value = optString(k, "").trim()
        if (value.isNotEmpty() && !value.equals("null", ignoreCase = true)) return value
      }
    }
    return null
  }

  private fun JSONObject.optDoubleAny(vararg keys: String): Double? {
    for (k in keys) {
      if (has(k) && !isNull(k)) {
        val value = optDouble(k, Double.NaN)
        if (!value.isNaN() && value > 0.0) return value
      }
    }
    return null
  }

  private fun JSONObject.optIntAny(vararg keys: String): Int? {
    for (k in keys) {
      if (has(k) && !isNull(k)) {
        val value = optInt(k, -1)
        if (value >= 0) return value
      }
    }
    return null
  }
}

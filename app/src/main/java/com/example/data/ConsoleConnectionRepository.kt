package com.example.data

import android.util.Log
import com.example.data.local.ConsoleProfileDao
import com.example.data.local.ConsoleProfileEntity
import com.example.data.local.SystemTitleRegistry
import com.example.data.isIdleTitleId
import com.example.model.ConsolePollResult
import com.example.model.DiagnosticResult
import com.example.model.ProtocolMode
import com.example.network.ArpResolver
import com.example.network.AuroraNovaClient
import com.example.network.LanScanner
import com.example.network.ScanProgress
import com.example.network.XbdmClient
import com.example.network.XefuDiscIdentity
import com.example.network.readXefuDiscIdentity
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

class ConsoleConnectionRepository(
    private val consoleDao: ConsoleProfileDao,
    private val xbdmClient: XbdmClient,
    private val auroraClient: AuroraNovaClient,
    private val lanScanner: LanScanner,
) {
  /** A BC disc is re-probed at most this often, so a new game or an exit is noticed within a minute. */
  private companion object {
    const val XEFU_PROBE_TTL_MS = 60_000L
  }

  val savedConsoles: Flow<List<ConsoleProfileEntity>> = consoleDao.observeAll()

  suspend fun getConsoleById(id: Long): ConsoleProfileEntity? = consoleDao.getById(id)

  suspend fun getFirstConsole(): ConsoleProfileEntity? = consoleDao.getFirst()

  suspend fun saveConsole(profile: ConsoleProfileEntity): Long = consoleDao.upsert(profile)

  suspend fun deleteConsole(id: Long) = consoleDao.deleteById(id)

  suspend fun markConnected(id: Long) =
      consoleDao.updateLastConnected(id, System.currentTimeMillis())


  /** Records a MAC this console was seen using; wired and Wi-Fi keep separate MACs. */
  suspend fun rememberMacAddress(id: Long, mac: String) {
    val current = consoleDao.getById(id)?.macAddresses ?: ""
    val merged = ArpResolver.merge(current, listOf(mac))
    if (merged != current) consoleDao.updateMacAddresses(id, merged)
  }

  fun scanLan(
      xbdmPort: Int = 730,
      auroraPort: Int = 9999,
      hintOctets: List<Int> = emptyList(),
      timeoutScale: Int = 1,
  ): Flow<ScanProgress> =
      lanScanner.scanSubnet(
          xbdmPort = xbdmPort,
          auroraPort = auroraPort,
          hintOctets = hintOctets,
          timeoutScale = timeoutScale,
      )

  /** Stores the console's debug name the first time it is readable; it is the IP-independent key. */
  suspend fun ensureIdentity(profile: ConsoleProfileEntity) {
    if (profile.identityKey.isNotBlank()) return
    val name = xbdmClient.readDebugName(profile.ipAddress, profile.xbdmPort) ?: return
    consoleDao.updateIdentityKey(profile.id, name)
  }

  /**
   * Hunts for [profile] on the LAN after it stopped answering. Neighbouring addresses are probed
   * first (a DHCP renewal usually lands close by), then the whole /24. Matches by MAC or console
   * name only, never by IP, and returns the console's new address (already saved) or null.
   */
  suspend fun relocate(profile: ConsoleProfileEntity): String? {
    val last = profile.ipAddress.substringAfterLast('.').toIntOrNull()
    val hints = if (last == null) emptyList() else (1..12).flatMap { listOf(last + it, last - it) }
    val others = consoleDao.observeAll().first().filter { it.id != profile.id }
    // Pass 1 is fast; pass 2 waits longer, because a console that is loading answers slowly.
    val found =
        listOf(1, 4).firstNotNullOfOrNull { scale ->
          val seen = scanLan(profile.xbdmPort, profile.auroraPort, hints, scale).first { it.isFinished }.discovered
          ConsoleMatcher.pickRelocated(profile, seen, others)
        } ?: return null
    if (found.ipAddress == profile.ipAddress) return null
    consoleDao.updateIpAddress(profile.id, found.ipAddress)
    found.macAddresses.forEach { rememberMacAddress(profile.id, it) }
    if (profile.identityKey.isBlank() && found.identityKey.isNotBlank()) {
      consoleDao.updateIdentityKey(profile.id, found.identityKey)
    }
    xefuProbe = null
    return found.ipAddress
  }

  suspend fun diagnose(
      ip: String,
      xbdmPort: Int,
      auroraPort: Int,
      username: String,
      password: String,
  ): DiagnosticResult = coroutineScope {
    val xbdmDeferred = async { xbdmClient.diagnose(ip, xbdmPort) }
    val auroraDeferred = async { auroraClient.diagnose(ip, auroraPort, username, password) }
    val (xOk, xDetail) = xbdmDeferred.await()
    val (aOk, aDetail) = auroraDeferred.await()
    DiagnosticResult(
        xbdmReachable = xOk,
        xbdmDetail = xDetail,
        auroraReachable = aOk,
        auroraDetail = aDetail,
    )
  }

  suspend fun pollConsole(profile: ConsoleProfileEntity): Result<ConsolePollResult> {
    return when (profile.resolvedProtocolMode()) {
      ProtocolMode.AURORA_HTTP ->
          auroraClient.pollRunningGame(
              ip = profile.ipAddress,
              port = profile.auroraPort,
              username = profile.auroraUsername,
              password = profile.auroraPassword,
          )
      ProtocolMode.XBDM_TCP ->
          xbdmClient.pollRunningGame(ip = profile.ipAddress, port = profile.xbdmPort)
      ProtocolMode.AUTO -> pollAuto(profile)
    }.map { it.withInferredTitleId() }.map { withXefuIdentity(it, profile.ipAddress) }
        .onSuccess {
          Log.d(
              "PollIdentity",
              "route=${it.identificationRoute ?: "none"} id=${it.titleId} " +
                  "proto=${it.activeProtocolLabel} path=${it.executablePath ?: "-"}",
          )
        }
  }

  /**
   * Dashboards (Aurora, FSD, XeXMenu, stock shell) report 00000000, so fall back to the executable
   * path to identify them. A real title ID from Nova always wins over the path hint.
   */
  private fun ConsolePollResult.withInferredTitleId(): ConsolePollResult {
    val normalized = XbdmClient.normalizeTitleId(titleId)
    // A real title ID from Nova always wins over the path hint.
    if (!normalized.isNullOrBlank() && !isIdleTitleId(normalized)) return this
    val inferred = SystemTitleRegistry.titleIdForExecutablePath(executablePath) ?: return this
    return copy(titleId = inferred)
  }

  private data class XefuProbe(val ip: String, val identity: XefuDiscIdentity, val atMs: Long)

  private var xefuProbe: XefuProbe? = null

  /**
   * XeFu sessions report the 360 compat host (FFFE07D2) instead of the OG title. The mounted disc
   * still holds the real XBE, so swap the host id for the OG title id read from `GAME:\default.xbe`.
   *
   * Idle polls are probed too: when the dash is opened over a running BC game, the console reports
   * 00000000 while the compat VM still has the disc mounted. A hit is cached for [XEFU_PROBE_TTL_MS]
   * so switching games is noticed without probing on every poll, and a miss clears the cache because
   * it means the disc is gone.
   */
  private suspend fun withXefuIdentity(result: ConsolePollResult, ip: String): ConsolePollResult {
    val normalized = XbdmClient.normalizeTitleId(result.titleId)
    val isHost = normalized != null && isHostTitleId(normalized)
    val isIdle = normalized == null || isIdleTitleId(normalized)
    if (!result.isXeFuActive && !isHost && !isIdle) {
      xefuProbe = null
      return result
    }

    val now = System.currentTimeMillis()
    val cached = xefuProbe?.takeIf { it.ip == ip && now - it.atMs < XEFU_PROBE_TTL_MS }
    val identity =
        cached?.identity
            ?: readXefuDiscIdentity(ip)?.also { xefuProbe = XefuProbe(ip, it, now) }
    if (identity == null) {
      xefuProbe = null
      return result
    }

    // A TitleMeta-only hit names the game but has no title id: keep whatever id we had.
    val ogTitleId = identity.titleId?.takeIf { it.isNotBlank() }
    return result.copy(
        titleId = ogTitleId ?: result.titleId,
        auroraReportedName = result.auroraReportedName ?: identity.title,
        identificationRoute =
            if (ogTitleId != null) "XeFu XBE certificate" else "XeFu TitleMeta (name only)",
        discRegion = result.discRegion ?: identity.region,
        discNumber = result.discNumber ?: identity.discNumber,
        isXeFuActive = true,
    )
  }

  private suspend fun pollAuto(profile: ConsoleProfileEntity): Result<ConsolePollResult> =
      coroutineScope {
        val auroraDeferred = async {
          auroraClient.pollRunningGame(
              ip = profile.ipAddress,
              port = profile.auroraPort,
              username = profile.auroraUsername,
              password = profile.auroraPassword,
          )
        }
        val xbdmDeferred = async {
          xbdmClient.pollRunningGame(ip = profile.ipAddress, port = profile.xbdmPort)
        }

        val auroraRes = auroraDeferred.await().getOrNull()
        val xbdmRes = xbdmDeferred.await().getOrNull()

        when {
          auroraRes != null && xbdmRes != null -> {
            val auroraHasTitle = auroraRes.titleId != "00000000"
            val combinedTitleId = if (auroraHasTitle) auroraRes.titleId else xbdmRes.titleId
            Result.success(
                auroraRes.copy(
                    activeProtocolLabel = "Dual (Aurora + XBDM)",
                    titleId = combinedTitleId,
                    executablePath = auroraRes.executablePath ?: xbdmRes.executablePath,
                    isXeFuActive = auroraRes.isXeFuActive || xbdmRes.isXeFuActive,
                    identificationRoute =
                        if (auroraHasTitle) auroraRes.identificationRoute
                        else xbdmRes.identificationRoute,
                )
            )
          }
          auroraRes != null -> Result.success(auroraRes)
          // Aurora unreachable: say so instead of silently looking like the user picked XBDM.
          xbdmRes != null ->
              Result.success(
                  xbdmRes.copy(
                      activeProtocolLabel = "XBDM :${profile.xbdmPort} (Aurora unavailable)"
                  )
              )
          else -> {
            val auroraErr = auroraDeferred.await().exceptionOrNull()?.message
            val xbdmErr = xbdmDeferred.await().exceptionOrNull()?.message
            Result.failure(
                IllegalStateException(
                    "Unable to reach ${profile.ipAddress}. Aurora:${profile.auroraPort} (${auroraErr ?: "timeout"}) • XBDM:${profile.xbdmPort} (${xbdmErr ?: "timeout"})"
                )
            )
          }
        }
      }
}

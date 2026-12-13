package com.example.data

import com.example.data.local.ConsoleProfileDao
import com.example.data.local.ConsoleProfileEntity
import com.example.model.ConsolePollResult
import com.example.model.DiagnosticResult
import com.example.model.ProtocolMode
import com.example.network.AuroraNovaClient
import com.example.network.LanScanner
import com.example.network.ScanProgress
import com.example.network.XbdmClient
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow

class ConsoleConnectionRepository(
    private val consoleDao: ConsoleProfileDao,
    private val xbdmClient: XbdmClient,
    private val auroraClient: AuroraNovaClient,
    private val lanScanner: LanScanner,
) {
  val savedConsoles: Flow<List<ConsoleProfileEntity>> = consoleDao.observeAll()

  suspend fun getConsoleById(id: Long): ConsoleProfileEntity? = consoleDao.getById(id)

  suspend fun getFirstConsole(): ConsoleProfileEntity? = consoleDao.getFirst()

  suspend fun saveConsole(profile: ConsoleProfileEntity): Long = consoleDao.upsert(profile)

  suspend fun deleteConsole(id: Long) = consoleDao.deleteById(id)

  suspend fun markConnected(id: Long) =
      consoleDao.updateLastConnected(id, System.currentTimeMillis())

  fun scanLan(xbdmPort: Int = 730, auroraPort: Int = 9999): Flow<ScanProgress> =
      lanScanner.scanSubnet(xbdmPort = xbdmPort, auroraPort = auroraPort)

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
    }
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
            val combinedTitleId =
                if (auroraRes.titleId != "00000000") auroraRes.titleId else xbdmRes.titleId
            Result.success(
                auroraRes.copy(
                    activeProtocolLabel = "Dual (Aurora + XBDM)",
                    titleId = combinedTitleId,
                    executablePath = auroraRes.executablePath ?: xbdmRes.executablePath,
                    isXeFuActive = auroraRes.isXeFuActive || xbdmRes.isXeFuActive,
                )
            )
          }
          auroraRes != null -> Result.success(auroraRes)
          xbdmRes != null -> Result.success(xbdmRes)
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

package com.example.network

import com.example.model.DiscoveredConsole
import java.net.Inet4Address
import java.net.NetworkInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

data class ScanProgress(
    val subnetPrefix: String?,
    val scannedHosts: Int,
    val totalHosts: Int,
    val discovered: List<DiscoveredConsole>,
    val isFinished: Boolean,
)

class LanScanner(
    private val xbdmClient: XbdmClient,
    private val auroraClient: AuroraNovaClient,
) {

  fun detectLocalSubnetPrefix(): String? {
    val interfaces = runCatching { NetworkInterface.getNetworkInterfaces()?.toList() }.getOrNull()
        ?: return null
    val candidates = mutableListOf<Pair<Int, String>>()

    for (iface in interfaces) {
      if (!iface.isUp || iface.isLoopback) continue
      val weight = if (iface.name.startsWith("wlan") || iface.name.startsWith("eth")) 0 else 1
      for (addr in iface.inetAddresses) {
        if (addr is Inet4Address && addr.isSiteLocalAddress && !addr.isLoopbackAddress) {
          val host = addr.hostAddress ?: continue
          val prefix = host.substringBeforeLast(".", "")
          if (prefix.isNotBlank()) {
            candidates += weight to prefix
          }
        }
      }
    }
    return candidates.minByOrNull { it.first }?.second
  }

  fun scanSubnet(xbdmPort: Int = 730, auroraPort: Int = 9999): Flow<ScanProgress> =
      flow {
        val prefix = detectLocalSubnetPrefix()
        if (prefix == null) {
          emit(
              ScanProgress(
                  subnetPrefix = null,
                  scannedHosts = 0,
                  totalHosts = 0,
                  discovered = emptyList(),
                  isFinished = true,
              )
          )
          return@flow
        }

        val total = 254
        val discovered = mutableListOf<DiscoveredConsole>()
        emit(ScanProgress(prefix, 0, total, emptyList(), isFinished = false))

        val semaphore = Semaphore(32)
        val batchSize = 32
        var completed = 0

        for (start in 1..254 step batchSize) {
          val end = minOf(start + batchSize - 1, 254)
          val batchResults = coroutineScope {
            (start..end).map { octet ->
              async {
                semaphore.withPermit {
                  val ip = "$prefix.$octet"
                  val hasXbdm = xbdmClient.probePort(ip, xbdmPort, timeoutMs = 320)
                  val hasAurora = auroraClient.probePort(ip, auroraPort, timeoutMs = 700)
                  if (hasXbdm || hasAurora) {
                    DiscoveredConsole(
                        ipAddress = ip,
                        hasXbdm = hasXbdm,
                        hasAuroraHttp = hasAurora,
                        xbdmPort = xbdmPort,
                        auroraPort = auroraPort,
                        macAddresses = listOfNotNull(ArpResolver.resolve(ip)),
                    )
                  } else {
                    null
                  }
                }
              }
            }.awaitAll()
          }

          discovered += batchResults.filterNotNull()
          completed += (end - start + 1)
          emit(
              ScanProgress(
                  subnetPrefix = prefix,
                  scannedHosts = completed,
                  totalHosts = total,
                  discovered = discovered.toList(),
                  isFinished = completed >= total,
              )
          )
        }
      }
          .flowOn(Dispatchers.IO)
}

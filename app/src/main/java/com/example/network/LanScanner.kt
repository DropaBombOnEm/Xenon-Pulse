package com.example.network

import com.example.model.DiscoveredConsole
import java.net.Inet4Address
import java.net.NetworkInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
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

  /**
   * Sweeps the local /24. Hosts are probed under one shared permit pool (no per-batch barrier, so a
   * slow host never stalls the others) and progress is emitted as hosts finish.
   * [hintOctets] are probed first so a console that only moved a few addresses is found fast.
   */
  fun scanSubnet(
      xbdmPort: Int = 730,
      auroraPort: Int = 9999,
      hintOctets: List<Int> = emptyList(),
      /** Multiplies the probe timeouts; a slow second pass catches a console that is busy loading. */
      timeoutScale: Int = 1,
  ): Flow<ScanProgress> =
      channelFlow {
            val prefix = detectLocalSubnetPrefix()
            if (prefix == null) {
              send(ScanProgress(null, 0, 0, emptyList(), isFinished = true))
              return@channelFlow
            }

            val order =
                (hintOctets.filter { it in 1..254 } + (1..254)).distinct()
            val total = order.size
            val discovered = mutableListOf<DiscoveredConsole>()
            val lock = Any()
            var completed = 0
            send(ScanProgress(prefix, 0, total, emptyList(), isFinished = false))

            val semaphore = Semaphore(48)
            coroutineScope {
              order.forEach { octet ->
                launch {
                  val found = semaphore.withPermit { probeHost("$prefix.$octet", xbdmPort, auroraPort, timeoutScale) }
                  val snapshot =
                      synchronized(lock) {
                        found?.let { discovered += it }
                        completed++
                        // Emit every 8 hosts to keep recompositions cheap.
                        if (found != null || completed % 8 == 0) {
                          ScanProgress(prefix, completed, total, discovered.toList(), isFinished = false)
                        } else {
                          null
                        }
                      }
                  if (snapshot != null) send(snapshot)
                }
              }
            }
            // Sent last, after every worker is done, so a late interim snapshot can never follow it.
            send(ScanProgress(prefix, total, total, synchronized(lock) { discovered.toList() }, true))
          }
          .flowOn(Dispatchers.IO)

  private suspend fun probeHost(ip: String, xbdmPort: Int, auroraPort: Int, scale: Int): DiscoveredConsole? =
      coroutineScope {
        val xbdm = async { xbdmClient.probePort(ip, xbdmPort, timeoutMs = 350 * scale) }
        val aurora = async { auroraClient.probePort(ip, auroraPort, timeoutMs = 600 * scale) }
        val hasXbdm = xbdm.await()
        val hasAurora = aurora.await()
        if (!hasXbdm && !hasAurora) return@coroutineScope null
        val identity = if (hasXbdm) xbdmClient.readDebugName(ip, xbdmPort).orEmpty() else ""
        DiscoveredConsole(
            ipAddress = ip,
            hasXbdm = hasXbdm,
            hasAuroraHttp = hasAurora,
            xbdmPort = xbdmPort,
            auroraPort = auroraPort,
            macAddresses = listOfNotNull(ArpResolver.resolve(ip)),
            identityKey = identity,
        )
      }
}

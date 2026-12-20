package com.example

import com.example.data.ConsoleMatcher
import com.example.data.MatchKind
import com.example.data.local.ConsoleProfileEntity
import com.example.model.DiscoveredConsole
import com.example.network.ArpResolver
import com.example.network.XbdmClient
import com.example.ui.components.normalizeMac
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConsoleMatcherTest {
  private fun profile(ip: String, macs: String = "", identity: String = "", id: Long = 1) =
      ConsoleProfileEntity(id = id, name = "c", ipAddress = ip, macAddresses = macs, identityKey = identity)

  private fun found(ip: String, macs: List<String> = emptyList(), identity: String = "") =
      DiscoveredConsole(ip, true, false, macAddresses = macs, identityKey = identity)

  @Test
  fun macMatchSurvivesIpChange() {
    val p = profile("192.168.1.10", macs = "AA:BB:CC:DD:EE:01,AA:BB:CC:DD:EE:02")
    assertEquals(MatchKind.MAC, ConsoleMatcher.kind(p, found("192.168.1.77", listOf("aa:bb:cc:dd:ee:02"))))
    assertTrue(ConsoleMatcher.isSameConsole(p, found("192.168.1.77", listOf("AA:BB:CC:DD:EE:01"))))
  }

  @Test
  fun identityMatchSurvivesIpChange() {
    val p = profile("192.168.1.10", identity = "LivingRoom360")
    assertEquals(MatchKind.IDENTITY, ConsoleMatcher.kind(p, found("192.168.1.90", identity = "livingroom360")))
  }

  @Test
  fun ipIsOnlyFallbackAndNeverCountsAsSameConsole() {
    val p = profile("192.168.1.10")
    val f = found("192.168.1.10")
    assertEquals(MatchKind.IP, ConsoleMatcher.kind(p, f))
    assertTrue(!ConsoleMatcher.isSameConsole(p, f))
  }

  @Test
  fun differentConsoleDoesNotMatch() {
    val p = profile("192.168.1.10", macs = "AA:BB:CC:DD:EE:01", identity = "A")
    assertNull(ConsoleMatcher.kind(p, found("192.168.1.11", listOf("11:22:33:44:55:66"), "B")))
  }

  @Test
  fun findPrefersMacOverIp() {
    val byIp = profile("192.168.1.20", id = 1)
    val byMac = profile("192.168.1.99", macs = "AA:BB:CC:DD:EE:01", id = 2)
    val hit = ConsoleMatcher.find(listOf(byIp, byMac), found("192.168.1.20", listOf("AA:BB:CC:DD:EE:01")))
    assertEquals(2L, hit?.id)
  }

  @Test
  fun macNormalizationAndMerge() {
    assertEquals("AA:BB:CC:DD:EE:FF", normalizeMac("aa-bb-cc-dd-ee-ff"))
    assertEquals("AA:BB:CC:DD:EE:FF", normalizeMac("AABBCCDDEEFF"))
    assertNull(normalizeMac("AA:BB:CC"))
    assertEquals("AA:BB:CC:DD:EE:FF,11:22:33:44:55:66",
        ArpResolver.merge("aa:bb:cc:dd:ee:ff", listOf("AA:BB:CC:DD:EE:FF", "11:22:33:44:55:66", "00:00:00:00:00:00")))
  }

  @Test
  fun debugNameParsing() {
    val c = XbdmClient()
    assertEquals("MyXbox", c.parseDebugName(listOf("200- MyXbox")))
    assertEquals("MyXbox", c.parseDebugName(listOf("200- name=\"MyXbox\"")))
    assertNull(c.parseDebugName(listOf("407- unknown command")))
  }

  @Test
  fun relocateFallsBackToTheOnlyUnclaimedHost() {
    val p = profile("10.0.0.10")
    val moved = found("10.0.0.50")
    assertEquals(moved, ConsoleMatcher.pickRelocated(p, listOf(moved), emptyList()))
  }

  @Test
  fun relocateRefusesAmbiguousOrClaimedHosts() {
    val p = profile("10.0.0.10")
    val other = profile("10.0.0.20", id = 2)
    // Two candidates: ambiguous.
    assertNull(ConsoleMatcher.pickRelocated(p, listOf(found("10.0.0.50"), found("10.0.0.51")), emptyList()))
    // The only host is another saved console.
    assertNull(ConsoleMatcher.pickRelocated(p, listOf(found("10.0.0.20")), listOf(other)))
    // The only host has a different console name.
    val named = profile("10.0.0.10", identity = "A")
    assertNull(ConsoleMatcher.pickRelocated(named, listOf(found("10.0.0.50", identity = "B")), emptyList()))
  }
}

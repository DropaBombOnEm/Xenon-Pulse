package com.example

import com.example.network.ArpResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArpResolverTest {
  private val header = "IP address       HW type     Flags       HW address            Mask     Device"

  @Test
  fun parsesMacForKnownHost() {
    val lines = listOf(header, "10.0.0.253      0x1         0x2         aa:bb:cc:dd:ee:ff     *        wlan0")
    assertEquals("AA:BB:CC:DD:EE:FF", ArpResolver.parse(lines, "10.0.0.253"))
    assertNull(ArpResolver.parse(lines, "10.0.0.9"))
  }

  @Test
  fun incompleteEntryIsIgnored() {
    val lines = listOf(header, "10.0.0.5  0x1  0x0  00:00:00:00:00:00  *  wlan0")
    assertNull(ArpResolver.parse(lines, "10.0.0.5"))
  }

  @Test
  fun unreadableOrHeaderOnlyTableMeansUnsupported() {
    assertFalse(ArpResolver.supportedBy(null))
    assertFalse(ArpResolver.supportedBy(listOf(header)))
    assertTrue(ArpResolver.supportedBy(listOf(header, "10.0.0.1 0x1 0x2 aa:bb:cc:dd:ee:ff * wlan0")))
  }
}

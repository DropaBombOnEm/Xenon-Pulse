package com.example

import com.example.model.GamePlatform
import com.example.network.titleFromExecutablePath
import com.example.network.titleIdFromExecutablePath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExecutablePathTitleTest {

  @Test
  fun `title id comes from an installed content path`() {
    assertEquals(
        "58410A25",
        titleIdFromExecutablePath(
            "\\Device\\Harddisk0\\Partition1\\Content\\0000000000000000\\58410a25\\000D0000\\58410A25"
        ),
    )
    // No id anywhere in these: a retail disc and the XeFu host, which is identified from the XBE.
    assertNull(titleIdFromExecutablePath("\\Device\\Cdrom0\\default.xex"))
    assertNull(
        titleIdFromExecutablePath("\\Device\\Harddisk0\\SystemPartition\\Compatibility\\xefu7.xex")
    )
    assertNull(titleIdFromExecutablePath(null))
  }

  @Test
  fun `folder names are only used when they are real names`() {
    assertEquals(
        "Halo 3",
        titleFromExecutablePath("\\Device\\Harddisk0\\Partition1\\Games\\Halo 3\\default.xex"),
    )
    // Content installs and system paths only carry numeric or structural folder names.
    assertNull(
        titleFromExecutablePath(
            "\\Device\\Harddisk0\\Partition1\\Content\\0000000000000000\\58410A25\\000D0000\\default.xex"
        )
    )
    assertNull(titleFromExecutablePath("\\Device\\Cdrom0\\default.xex"))
    assertNull(
        titleFromExecutablePath("\\Device\\Harddisk0\\SystemPartition\\Compatibility\\xefu7.xex")
    )
  }

  @Test
  fun `unknown titles are classified from the title id block`() {
    assertEquals(GamePlatform.XBLA, GamePlatform.fromTitleId("58410A25"))
    assertEquals(GamePlatform.XBLA, GamePlatform.fromTitleId("58410a25"))
    assertEquals(GamePlatform.XBOX_360, GamePlatform.fromTitleId("4D5307D5"))
    assertEquals(GamePlatform.XBOX_360, GamePlatform.fromTitleId(null))
  }
}

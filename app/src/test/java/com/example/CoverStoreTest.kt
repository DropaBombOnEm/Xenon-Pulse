package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.CoverStore
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CoverStoreTest {

  private val context: Context = ApplicationProvider.getApplicationContext()

  @Test
  fun `unknown or malformed ids have no bundled cover`() {
    assertNull(CoverStore.localCoverUri(context, "00000000"))
    assertNull(CoverStore.localCoverUri(context, "NOTHEX!!"))
    assertNull(CoverStore.localCoverUri(context, "abc"))
    assertNull(CoverStore.localCoverUri(context, null))
    assertNull(CoverStore.localCoverUri(context, "   "))
  }
}

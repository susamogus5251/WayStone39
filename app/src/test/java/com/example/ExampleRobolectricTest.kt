package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("WayStone39", appName)
  }

  @Test
  fun `login message matches exact required text`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val msg = context.getString(R.string.google_sign_in_message)
    assertEquals(
      "Il login è richiesto per utilizzare le funzioni AI ma puoi comunque tastare l'app senza effettuare alcun login",
      msg
    )
  }
}

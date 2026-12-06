package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @get:Rule
  val composeTestRule = createAndroidComposeRule<MainActivity>()

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("هم\u200Cرسان NFC", appName)
  }

  @Test
  fun `main activity launches and displays navigation tabs`() {
    composeTestRule.onNodeWithTag("nav_send_tab").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_receive_tab").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_history_tab").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_diagnostics_tab").assertIsDisplayed()
  }
}

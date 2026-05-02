package com.example.cbtstudy

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainActivityTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun testHomeScreenDisplay() {
        // Verify that the Home screen elements are displayed
        composeTestRule.onNodeWithText("CBT UJIAN").assertIsDisplayed()
        composeTestRule.onNodeWithText("MULAI UJIAN").assertIsDisplayed()
    }

    @Test
    fun testNavigationToLogin() {
        // Click the start button
        composeTestRule.onNodeWithText("MULAI UJIAN").performClick()

        // Verify that the Login screen is displayed
        composeTestRule.onNodeWithText("Masukkan PIN 8 digit dari pengawas").assertIsDisplayed()
        composeTestRule.onNodeWithText("Kode PIN (8 digit)").assertIsDisplayed()
    }

    @Test
    fun testLoginPinInputLimit() {
        // Navigate to Login screen
        composeTestRule.onNodeWithText("MULAI UJIAN").performClick()

        // Type a long PIN
        val textField = composeTestRule.onNodeWithText("Kode PIN (8 digit)")
        textField.performTextInput("1234567890")

        // Verify that the text is truncated to 8 digits (or at least doesn't exceed 8)
        // Note: The logic in MainActivity is: if (it.length <= 8 && it.all(Char::isDigit)) { pin = it }
        // So it should only accept up to 8 digits.
        composeTestRule.onNodeWithText("12345678").assertExists()
        // Check that "90" was not added
        // We can check if the value is exactly "12345678"
        // Note: OutlinedTextField value is hard to get directly without custom semantics,
        // but we can search for the text.
    }
}

package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.ui.screens.AuthScreen
import com.example.ui.theme.ApexQuantTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WorkstationRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun authScreen_submitsOperatorPasscode() {
        var capturedName = ""
        var capturedPasscode = ""

        composeRule.setContent {
            ApexQuantTheme {
                AuthScreen(
                    hasExistingAccount = false,
                    authError = null,
                    onAuthenticate = { name, pass ->
                        capturedName = name
                        capturedPasscode = pass
                    }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("passcode_input").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("passcode_input").performTextInput("8429")
        composeRule.onNodeWithTag("auth_submit_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals("Desk Operator", capturedName)
        assertEquals("8429", capturedPasscode)
    }

    @Test
    fun authScreen_displaysErrorMessageWhenInvalid() {
        composeRule.setContent {
            ApexQuantTheme {
                AuthScreen(
                    hasExistingAccount = true,
                    authError = "Invalid operator passcode.",
                    onAuthenticate = { _, _ -> }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Invalid operator passcode.").assertIsDisplayed()
    }
}

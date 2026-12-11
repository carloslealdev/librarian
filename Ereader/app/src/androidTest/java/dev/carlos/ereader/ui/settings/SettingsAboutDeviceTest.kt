package dev.carlos.ereader.ui.settings

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.carlos.ereader.MainActivity
import dev.carlos.ereader.R
import dev.carlos.ereader.resetAppTheme
import dev.carlos.ereader.resetLibraryState
import dev.carlos.ereader.testContext
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Settings → About (M6/T18 proving T17/S16): the Readium BSD-3 notice is reachable in the app and rendered.
 *
 * WHY this needs a device: the notice is *content in a Compose tree inside the real navigation graph*. The JVM
 * tests already pin the text itself (`ReadiumLicenseContractTest`: the copyright line, the three clauses, the
 * disclaimer) and pin that `SettingsScreen` references it. What they cannot pin is that the user can get
 * there — the library's gear opens the screen, the About section is composed under the scrolling column, and
 * the notice is actually drawn rather than merely referenced.
 *
 * The screen is reached the way the user reaches it: through `MainActivity` and the gear, not by calling the
 * composable directly. That also makes the test the tripwire for the ONE settings surface S19 decided on — if
 * the gear disappeared, this test could not find the notice at all.
 *
 * The licence line asserted below is taken FROM `READIUM_LICENSE_TEXT` itself (`lines()` of the value the
 * screen renders), never typed as a paraphrase: a copy in the test would drift from the notice silently, which
 * is the exact failure mode a legal notice cannot afford.
 */
@RunWith(AndroidJUnit4::class)
class SettingsAboutDeviceTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private val context get() = testContext()

    /**
     * Both screens read stored state, so the test starts from the app's defaults instead of whatever the
     * previous run left: the theme is the app-wide DataStore every screen (and the root) collects, and the
     * library rows are what the library screen draws behind the gear.
     */
    @Before
    fun startFromTheDefaults() {
        resetAppTheme()
        resetLibraryState()
    }

    @After
    fun leaveTheDefaults() {
        resetAppTheme()
        resetLibraryState()
    }

    /** Waits until the library bar's gear is on screen: the bar composes with the navigation graph. */
    private fun awaitGear() {
        val description = context.getString(R.string.library_settings)
        composeRule.waitUntil(timeoutMillis = 20_000) {
            composeRule.onAllNodesWithContentDescription(description).fetchSemanticsNodes().isNotEmpty()
        }
    }

    // Name without spaces on purpose: this file is DEXed into the test APK and DEX versions below 040 reject
    // method names containing spaces (`minSdk` is 26 here), unlike the JVM suites the project writes.
    @Test
    fun settingsScreenRendersReadiumAttributionAndLicenseBody() {
        // The library bar's gear is the one way in (S19); with no folder granted the bar is still there.
        awaitGear()
        composeRule.onNodeWithContentDescription(context.getString(R.string.library_settings)).performClick()

        // We are on the settings surface (waited for, not slept on: the navigation is a Compose transition).
        val settingsTitle = context.getString(R.string.settings_title)
        composeRule.waitUntil(timeoutMillis = 20_000) {
            composeRule.onAllNodesWithText(settingsTitle).fetchSemanticsNodes().isNotEmpty()
        }

        // The About section heading, reached by scrolling like a user would.
        composeRule.onNodeWithText(context.getString(R.string.settings_about_title))
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.settings_about_licenses_title)).assertExists()

        // The attribution names the library and the exact version this app pins (the fact S16's notice is for:
        // the BSD-3 terms are the 3.4.0 ones).
        composeRule.onNodeWithText("Readium Kotlin Toolkit 3.4.0", substring = true)
            .performScrollTo()
            .assertIsDisplayed()

        // A distinctive line of the notice itself — read off the constant the screen renders, so this cannot
        // pass against a paraphrase and cannot drift from the text.
        val noticeLine = READIUM_LICENSE_TEXT.lines().first { it.startsWith("Copyright (c)") }
        composeRule.onNodeWithText(noticeLine, substring = true).assertExists()

        // And the whole body is on the screen, not behind a link or an expander: the last paragraph's final
        // line has to be in the same rendered text node.
        val lastLine = READIUM_LICENSE_TEXT.lines().last { it.isNotBlank() }
        composeRule.onNodeWithText(lastLine, substring = true).assertExists()
        composeRule.onAllNodesWithText(noticeLine, substring = true).assertCountEquals(1)
    }
}

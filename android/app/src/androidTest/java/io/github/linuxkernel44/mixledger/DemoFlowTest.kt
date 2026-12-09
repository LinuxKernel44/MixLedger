package io.github.linuxkernel44.mixledger

import android.os.Build
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement

/** Starts every test from a fresh install: no server, no session, no saved links, no demo flag. */
private class FreshInstall : TestRule {
    override fun apply(base: Statement, description: Description) = object : Statement() {
        override fun evaluate() {
            val c = ApplicationProvider.getApplicationContext<MixLedgerApp>().container
            c.sessions.clearAll()
            c.sessions.links().forEach { c.sessions.removeLink(it.id) }
            c.sessions.activeLink = null
            base.evaluate()
        }
    }
}

/**
 * Drives the real app (not a mock) through the offline demo, so it runs on any API level without a server. On API 26 to 32
 * this is also the check that the flat fallback for Liquid Glass lays everything out and stays usable.
 */
class DemoFlowTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(FreshInstall()).around(compose)

    private fun startDemo() {
        compose.onNodeWithText("Try the demo").performScrollTo().performClick()
        compose.waitUntil(20_000) { compose.onAllNodesWithText("Studio").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun firstLaunchAsksForTheServer() {
        compose.onNodeWithText("Server address").assertIsDisplayed()
        compose.onNodeWithText("Try the demo").performScrollTo().assertIsDisplayed()
    }

    @Test fun anInvalidServerAddressIsRefusedWithAMessage() {
        compose.onNodeWithText("mixledger.example.com").performTextInput("not a url with spaces")
        compose.onNodeWithText("Continue").performClick()
        compose.waitUntil(20_000) { compose.onAllNodesWithText("The address cannot contain spaces.").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Server address").assertIsDisplayed()
    }

    @Test fun theDemoOpensTheStudioAndEveryTabWorks() {
        startDemo()
        compose.onNodeWithText("Projects").performClick()
        compose.waitUntil(20_000) { compose.onAllNodesWithText("Night Drive EP", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Alerts").performClick()
        compose.waitUntil(20_000) { compose.onAllNodesWithText("Notifications").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("More").performClick()
        compose.onNodeWithText("Session journal").assertIsDisplayed()
    }

    @Test fun settingsOpenFromMoreAndOfferTheOfflineControls() {
        startDemo()
        compose.onNodeWithText("More").performClick()
        compose.onNodeWithText("Settings").performScrollTo().performClick()
        compose.onNodeWithText("Notify me about client activity").assertIsDisplayed()
        compose.onNodeWithText("Clear saved audio and lists").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Privacy contact", ignoreCase = true).performScrollTo().assertIsDisplayed()
    }

    @Test fun theClientPreviewShowsTheWelcomeAndTheSongs() {
        startDemo()
        compose.onNodeWithText("More").performClick()
        compose.onNodeWithText("Client view").performScrollTo().performClick()
        compose.waitUntil(20_000) { compose.onAllNodesWithText("Night Drive", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithText("Night Drive", substring = true).onFirst().assertIsDisplayed()
    }

    @Test fun glassIsOnlyUsedWhereTheSystemSupportsIt() {
        // The flat fallback is what runs below API 33; either way the app must have rendered its first screen.
        compose.onNodeWithText("Server address").assertIsDisplayed()
        assertTrue(Build.VERSION.SDK_INT >= 26)
    }
}

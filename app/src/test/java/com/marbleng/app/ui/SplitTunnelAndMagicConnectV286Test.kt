package com.marbleng.app.ui

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * MARBLE_SPLIT_TUNNEL_V286 + MARBLE_MAGIC_CONNECT_V286 — the two *sites*, pinned at the source.
 *
 * Both of this release's user-visible promises are about wiring rather than arithmetic: the per-app
 * page must not keep a private Persian that the dictionary cannot see, and the magic-connect button
 * must exist on both pages, call one repository method, and never be offered while a measurement it
 * would race is running. Those are facts about the files, so they are read from the files — the same
 * way `DockStudioV256Test` pins the retirement of a caption policy.
 */
class SplitTunnelAndMagicConnectV286Test {

    private fun source(path: String) = File("src/main/java/com/marbleng/app/$path").readText()

    @Test
    fun theSplitTunnelDialogSpeaksThroughTheDictionary() {
        val routing = source("ui/SettingsRoutingPages.kt")
        // The review dialog's four strings are dictionary keys now, not a private Persian.
        listOf(
            "Review suggested apps",
            "Confirm bypass",
            "Review domestic apps",
            "Reading visible apps…",
            "Cancel"
        ).forEach { assertTrue("$it is no longer translated", "trx(\"$it\")" in routing) }
        // And the hardcoded Persian the dialog used to carry is gone.
        assertFalse("the private Persian came back", "بررسی برنامه‌های پیشنهادی" in routing)
        assertFalse("the private Persian came back", "تأیید خروج از VPN" in routing)
    }

    @Test
    fun theSplitTunnelPageStillUsesTheSharedScaffoldFourTimes() {
        // The Settings inner pages are one scaffold; this file owns four of them and the integrity
        // gate counts them. A rewrite that drops one is a page that no longer matches the shell.
        val routing = source("ui/SettingsRoutingPages.kt")
        val scaffolds = routing.split("MarbleExpressivePageScaffold(").size - 1
        assertTrue("expected four scaffolds, found $scaffolds", scaffolds >= 4)
    }

    @Test
    fun theHomeButtonCannotBeHiddenWithALayoutPreference() {
        // Quick Actions can be hidden from the layout sheet. A connect verb that disappears with a
        // preference is the hidden verb this release exists to remove, so the button lives in the
        // always-visible Connect section — after the hero and before the presets.
        val home = source("ui/HomeScreen.kt")
        // `substringAfter`/`substringBefore`, not `split(x, 1)`: the two-argument overload of
        // String.split takes `ignoreCase`, so `split(marker, 1)` is a Boolean, not a limit.
        val connectSection = home.substringAfter("HomeSection.CONNECT ->", "")
            .substringBefore("HomeSection.PRESETS ->")
        assertTrue("the Home button moved out of Connect", "MarbleMagicConnectButton(" in connectSection)
        // SHORTCUTS is the last section in the `when`, so the remainder of the file is its body.
        val shortcutsSection = home.substringAfter("HomeSection.SHORTCUTS ->", "")
        assertFalse("the Home button is in a hideable section", "MarbleMagicConnectButton(" in shortcutsSection)
    }

    @Test
    fun magicConnectIsDrawnOnHomeAndOnServers() {
        val home = source("ui/HomeScreen.kt")
        val servers = source("ui/ServersScreen.kt")
        assertTrue("Home lost the button", "MarbleMagicConnectButton(" in home)
        assertTrue("Servers lost the button", "MarbleMagicConnectButton(" in servers)
        // Both doors call the one method, so they cannot disagree about what "best" means.
        assertTrue("Home does not call the repository", "repo.magicConnect(onConnect)" in home)
        assertTrue("Servers does not call the repository", "repo.magicConnect(onConnect)" in servers)
        // The hold on Servers is the same flow, not a second ranking door. (The phrase survives in
        // one place: the repository's own KDoc, which describes the retired shape.)
        assertFalse("Servers kept a second ranking door", "repo.smart {" in servers)
    }

    @Test
    fun theButtonsBusyStateReadsTheRepositorysOwnFlag() {
        // A busy caption driven by anything but `magicConnectInFlight` would show "Finding the best
        // route" for an unrelated task, or stop showing it while this one is still running.
        listOf("ui/HomeScreen.kt", "ui/ServersScreen.kt").forEach { path ->
            val text = source(path)
            assertTrue("$path does not read magicConnectInFlight", "repo.magicConnectInFlight" in text)
            assertTrue("$path lost the button", "MarbleMagicConnectButton(" in text)
            val index = text.indexOf("MarbleMagicConnectButton(")
            val window = text.substring(index, (index + 700).coerceAtMost(text.length))
            assertTrue("$path binds busy elsewhere", "busy = repo.magicConnectInFlight" in window)
            assertTrue("$path lost its own test tag", "tag = \"" in window)
        }
    }
}

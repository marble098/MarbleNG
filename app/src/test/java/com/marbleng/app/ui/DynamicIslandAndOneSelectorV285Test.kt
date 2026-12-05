package com.marbleng.app.ui

import com.marbleng.app.core.JitterTruth
import com.marbleng.app.core.MarbleLiveUpdate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * MARBLE_DYNAMIC_ISLAND_V285 — the three reports, pinned where they can regress.
 *
 *  1. the native live status must reach Android's own surface (and must be *eligible* to);
 *  2. the Servers page may have one thing shaped like a subscription picker, not three;
 *  3. a server row may not draw two frames of two different radii;
 *  4. Home may print its latency once, and its jitter must be warm before it speaks.
 *
 * The source invariants are read from the same files the compiler reads, so a future pass cannot
 * reintroduce a duplicate control by adding a fourth one somewhere nobody looked. Everything here
 * runs on the host JVM: no device, no network.
 */
class DynamicIslandAndOneSelectorV285Test {

    private fun source(path: String): String {
        val candidates = listOf(
            File(path),
            File("app/$path"),
            File("../app/$path")
        )
        val file = candidates.firstOrNull { it.exists() }
            ?: error("could not find $path from ${File(".").absolutePath}")
        return file.readText()
    }

    // ── 1. the native live status ───────────────────────────────────────────────────────────────

    @Test
    fun theLiveUpdateIsTheOnlyStyleAndItCarriesNoCustomView() {
        val notifier = source("src/main/java/com/marbleng/app/core/SmartNotifier.kt")
        val live = notifier.substringAfter("private fun liveUpdateNotification(")
            .substringBefore("The legacy entry point")

        assertTrue("the promoted path asks for promotion", "setRequestPromotedOngoing(true)" in live)
        assertTrue("the chip is the status-bar half", "setShortCriticalText(" in live)
        assertTrue("Android needs a progress style", "NotificationCompat.ProgressStyle()" in live)
        assertTrue("the live card is a progress category", "CATEGORY_PROGRESS" in live)
        assertTrue(
            "a promoted notification may not carry RemoteViews — the exact reason V284's request was dropped",
            "setCustomContentView(" !in live && "DecoratedCustomViewStyle" !in live
        )
        assertTrue("the two paths are chosen by the platform", "MarbleLiveUpdate.isSupported(" in notifier)
        assertTrue("the chip text and the bar come from the model", "MarbleLiveUpdate.progress(" in live)
    }

    @Test
    fun theManifestDeclaresThePromotionPermission() {
        val manifest = source("src/main/AndroidManifest.xml")
        assertTrue(
            "Android 16.1 ignores a promotion request without POST_PROMOTED_NOTIFICATIONS",
            "android.permission.POST_PROMOTED_NOTIFICATIONS" in manifest
        )
        assertTrue(MarbleLiveUpdate.isSupported(36))
        assertFalse(MarbleLiveUpdate.isSupported(35))
    }

    // ── 2. one subscription picker, one door to its manager ─────────────────────────────────────

    @Test
    fun theServersPageHasExactlyOneSourceSelector() {
        val servers = source("src/main/java/com/marbleng/app/ui/ServersScreen.kt")
        val header = servers.substringAfter("item(key = \"servers-header\")")
            .substringBefore("// V244 — the live route is the first answer")

        assertTrue("the header keeps Add", "AddServerPill(onClick = onOpenAddSheet)" in header)
        assertFalse(
            "the header may not draw a second source control",
            "MarbleGlyph.LAYERS" in header
        )
        assertFalse("…not even an unbadged one", "\"Manage sources\"" in header)

        // The one selector owns the one door to the manager, side by side.
        val picker = servers.substringAfter("private fun ServersSourcePicker(")
            .substringBefore("private fun libraryCardSubtitle(")
        assertTrue("the picker offers the manager", "onManage: () -> Unit" in picker)
        assertTrue("in its own row", "testTag(\"servers-source-manage\")" in picker)
        assertTrue("and it stays the selection control", "onSelect(card.id)" in picker)

        // The manager's cards are display-only: the sheet cannot select a source a second time.
        assertTrue("selectable = false," in servers)
        val pickerItems = servers.split("item(key = \"servers-source-picker\")").size - 1
        assertEquals("the page draws one source row", 1, pickerItems)
    }

    // ── 3. one row, one corner ──────────────────────────────────────────────────────────────────

    @Test
    fun aServerRowDrawsOneFrameOfOneRadiusInEveryState() {
        val servers = source("src/main/java/com/marbleng/app/ui/ServersScreen.kt")
        val row = servers.substringAfter("private fun ServerRowItem(")
            .substringBefore("MARBLE_SERVERS_ATLAS_V244 — the row carries a place")

        assertTrue("the row's corner is one fixed rung", "val rowShape: Shape = RoundedCornerShape(MarbleRadius.CARD.dp)" in row)
        assertFalse(
            "a tap may not morph the row's geometry",
            "marbleSelectionMorphShape(" in row
        )
        assertTrue("the reveal is clipped to the same shape", ".clip(rowShape)" in row)
        assertFalse(
            "the swipe container may not clamp a second, different shape",
            "modifier = Modifier.clip(rowShape)" in row
        )
        // The content shares the one shape instead of computing its own.
        assertTrue(
            "the slab reads the shape it is handed",
            "val contentShape = rowShape ?: RoundedCornerShape(MarbleRadius.CARD.dp)" in servers
        )
    }

    // ── 4. one Home latency, and a jitter that waits for evidence ───────────────────────────────

    @Test
    fun homePrintsOneLatencyAndTheDockNamesThePhase() {
        val wings = source("src/main/java/com/marbleng/app/ui/MarbleDockWings.kt")
        val island = wings.substringAfter("internal fun MarbleConnectionIslandCapsule(")
            .substringBefore("MARBLE_STEADY_CONNECT_V264 — Style A's right wing")
        assertFalse("the island may not print a second latency", "state.latencyLabel" in island)
        assertTrue("it names the phase", "DockStudio.islandStateKey(state.phase)" in island)

        val homeModel = source("src/main/java/com/marbleng/app/model/HomeHero.kt")
        assertTrue(
            "the live floor and the estimator are one constant",
            "const val MIN_LIVE_JITTER_SAMPLES: Int = JitterTruth.LIVE_MIN_DELTAS" in homeModel
        )
        assertTrue(
            "the short-probe floor too",
            "const val MIN_BENCHMARK_JITTER_SAMPLES: Int = JitterTruth.BENCHMARK_MIN_DELTAS" in homeModel
        )
        assertTrue(JitterTruth.LIVE_MIN_DELTAS >= JitterTruth.BENCHMARK_MIN_DELTAS)
    }

    @Test
    fun everyProbePathUsesTheSharedJitterRule() {
        val probe = source("src/main/java/com/marbleng/app/core/RouteProbe.kt")
        assertTrue("the TCP/HTTP summary reads the model", "JitterTruth.estimate(considered)" in probe)
        assertTrue("so does ICMP", "JitterTruth.estimate(rttValues)" in probe)
        assertTrue("so does DNS", "JitterTruth.estimate(times)" in probe)
        assertFalse(
            "no probe may rebuild a mean from two samples",
            "zipWithNext { a, b -> abs(a - b) }.average()" in probe
        )

        val estimator = source("src/main/java/com/marbleng/app/core/LinkQualityEstimator.kt")
        assertTrue(
            "the live estimator publishes the same statistic",
            "JitterTruth.aggregate(" in estimator && "JitterTruth.LIVE_MIN_DELTAS" in estimator
        )
    }
}

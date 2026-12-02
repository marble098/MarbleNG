package com.marbleng.app.ui

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.marbleng.app.core.ServersDeck
import com.marbleng.app.core.ServersLibraryCard
import com.marbleng.app.model.Subscription
import com.marbleng.app.ui.theme.MarbleExpressiveTheme
import com.marbleng.app.ui.theme.marbleNumericFamily
import com.marbleng.app.ui.theme.marbleTabularSafe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * MARBLE_POLISH_V282 — four reported visual bugs, one page that answered its own question twice,
 * and the small lies a screenshot makes visible.
 *
 * Kept on the host JVM: no device, no network.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h740dp", application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PolishV282Test {

    @get:Rule
    val compose = createComposeRule()

    // ── 1. the tabular voice may not fall back inside a sentence ────────────────────────────────

    @Test
    fun onlyAsciiAndDigitsMayBeSetInTheMonospaceFace() {
        // What the product actually sets tabular: a rate, a ping, an uptime, a port.
        assertTrue(marbleTabularSafe("48 ms"))
        assertTrue(marbleTabularSafe("12.4 MB/s"))
        assertTrue(marbleTabularSafe("01:12:44"))
        assertTrue(marbleTabularSafe("127.0.0.1:1080"))
        // What it used to set tabular and should not: a Persian sentence, a Persian digit, and the
        // three accents the copy is built from (`·`, `–`, `—`). Each of these is a fallback.
        assertFalse("a Persian label has no glyphs in the monospace face", marbleTabularSafe("پینگ"))
        assertFalse("Persian digits are not ASCII digits", marbleTabularSafe("۴۸ ms"))
        // …while a middle dot does *not*: Android's monospace draws it, so the product's own
        // separator keeps a measured line in one family. CI proved this the hard way — the first
        // version of this test asserted the opposite and failed.
        assertTrue("a middle dot is drawn by the face", marbleTabularSafe("Full TUN · Xray"))
        assertFalse("an en dash falls back", marbleTabularSafe("12–14"))
        assertFalse("an em dash falls back", marbleTabularSafe("—"))
    }

    @Test
    fun theResolverKeepsTheNumberAndDropsTheFallback() {
        assertEquals("a tabular string keeps the face", FontFamily.Monospace, marbleNumericFamily("48 ms"))
        assertNotEquals("a Persian string must not", FontFamily.Monospace, marbleNumericFamily("۴۸"))
        assertNotEquals("an en dash must not", FontFamily.Monospace, marbleNumericFamily("12–14"))
        // The opt-out still answers the question it always answered.
        assertNotEquals(
            "disabled means the UI family",
            FontFamily.Monospace,
            marbleNumericFamily("48", enabled = false)
        )
    }

    // ── 2. the server row's ping capsule is one width in every state ────────────────────────────

    @Test
    fun thePingCapsuleIsOneFixedWidthAndEndsOnOneEdge() {
        compose.setContent {
            ProvideMarbleLanguage("en") {
                MarbleExpressiveTheme(themeId = "amoled", dynamicColor = false) {
                    Box(Modifier.width(360.dp)) {
                        Column {
                            ServerRowContent(
                                profile = com.marbleng.app.model.ProxyProfile(
                                    id = "measured",
                                    name = "Berlin 01",
                                    scheme = "vless",
                                    raw = "vless://example",
                                    configJson = "{}",
                                    host = "example.test",
                                    port = 443
                                ),
                                countryCode = "DE",
                                active = false,
                                selected = false,
                                result = com.marbleng.app.model.BenchmarkResult(
                                    profileId = "measured",
                                    name = "Berlin 01",
                                    success = 3,
                                    latencyMs = 48.0,
                                    bytesPerSecond = 0.0,
                                    score = 0.0
                                ),
                                probeState = com.marbleng.app.model.ProbeState.IDLE,
                                onClick = {},
                                onMore = {}
                            )
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        val capsule = compose.onNodeWithTag("server-row-ping-measured", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        // The reserved column, not the text: the number and its unit cannot move the cell.
        assertEquals(88.dp, capsule.right - capsule.left)
        assertTrue(
            "the reading never fills the whole reserved column",
            ServersDeck.PING_CAPSULE_WIDTH_DP < ServersDeck.PING_COLUMN_WIDTH_DP
        )
    }

    @Test
    fun theRowMeasuresItselfFromTheReadingItPrints() {
        var tapped = 0
        compose.setContent {
            ProvideMarbleLanguage("en") {
                MarbleExpressiveTheme(themeId = "light", dynamicColor = false) {
                    Box(Modifier.width(360.dp)) {
                        ServerRowContent(
                            profile = com.marbleng.app.model.ProxyProfile(
                                id = "one",
                                name = "Berlin 01",
                                scheme = "vless",
                                raw = "vless://example",
                                configJson = "{}",
                                host = "example.test",
                                port = 443
                            ),
                            countryCode = "DE",
                            active = false,
                            selected = false,
                            result = null,
                            probeState = com.marbleng.app.model.ProbeState.IDLE,
                            onClick = {},
                            onMore = {},
                            onPing = { tapped++ }
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        val cell = compose.onNodeWithTag("server-row-ping-one", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        // The reserved column is the press target, and it is a thumb, not a pixel.
        assertTrue("the ping target is under 48dp: $cell", (cell.bottom - cell.top) >= 48.dp)
        compose.onNodeWithTag("server-row-ping-one", useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertEquals("one tap on the reading measures the row", 1, tapped)
    }

    // ── 3. the actions a header and a card put beside their overflow ─────────────────────────────

    /**
     * The defect this pins: `MarbleActionColumn` was a `Box`, so the second verb V282 added to a
     * header ("measure this subscription") and to a source card ("test this source") was drawn
     * *underneath* the `⋯`. A tap aimed at the new verb hit the old one, and a test that only says
     * `performClick()` cannot see the difference, because it clicks a node instead of a finger.
     *
     * So this measures the two verbs against each other: they must be two places, both 48dp, in one
     * column whose edges do not move with the title beside it.
     */
    @Test
    fun aHeadersTestAndItsOverflowAreTwoPlacesNotOne() {
        val sub = Subscription(id = "sub-a", name = "Alpha", url = "https://example.test/s", updatedAt = 1L)
        val bucket = ServerGroupBucket(
            id = "sub-a",
            title = "یک اشتراک فارسی با نام بسیار طولانی",
            subscription = sub,
            profiles = listOf(
                com.marbleng.app.model.ProxyProfile(
                    id = "one",
                    name = "Berlin 01",
                    scheme = "vless",
                    raw = "vless://example",
                    configJson = "{}",
                    host = "example.test",
                    port = 443
                )
            )
        )
        compose.setContent {
            ProvideMarbleLanguage("fa") {
                MarbleExpressiveTheme(themeId = "light", dynamicColor = false) {
                    Box(Modifier.width(360.dp)) {
                        ServerGroupHeader(
                            bucket = bucket,
                            collapsed = false,
                            busy = false,
                            probeActive = false,
                            menuOpen = false,
                            onMenuOpenChange = {},
                            onToggleCollapse = {},
                            onRefresh = {},
                            onPing = {},
                            onEdit = {}
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        val test = compose.onNodeWithTag("server-group-test-sub-a", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val more = compose.onNodeWithTag("server-group-more-sub-a", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        assertTrue(
            "the header's test verb and its overflow overlap: test=$test more=$more",
            test.bottom <= more.top || more.bottom <= test.top ||
                test.right <= more.left || more.right <= test.left
        )
        assertTrue("the test verb is a 48dp target", (test.bottom - test.top) >= 48.dp)
        assertTrue("the overflow is still a 48dp target", (more.right - more.left) >= 48.dp)
        // …and both live in the one reserved column, so a two-line Persian title cannot move them.
        assertEquals("the column's start edge moves", test.left.value, more.left.value, 1f)
        val column = compose.onNodeWithTag("server-group-action-sub-a", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        assertEquals("48dp is the column's width", 48f, (column.right - column.left).value, 1f)
    }

    @Test
    fun aHeaderAndACardReserveRoomForEveryVerbTheyDraw() {
        // The arithmetic, in the model: one verb fits the designed height (A 48dp target), two need
        // 48 + 4 + 48 — and a card, designed at 76dp, needs the same answer.
        assertEquals("one verb still fits a header", 66, ServersDeck.groupHeaderHeightDp(1))
        assertEquals("two verbs need two targets and the gap", 100, ServersDeck.groupHeaderHeightDp(2))
        assertEquals("one verb still fits a card", 76, ServersDeck.libraryCardHeightDp(1))
        assertEquals("two verbs do not fit a 76dp card", 100, ServersDeck.libraryCardHeightDp(2))
        // A caller that forgets to say how many verbs it drew cannot shrink either box below its
        // designed minimum, and a silly count cannot make it negative.
        assertEquals(66, ServersDeck.groupHeaderHeightDp(0))
        assertEquals(66, ServersDeck.groupHeaderHeightDp(-3))
        assertEquals(76, ServersDeck.libraryCardHeightDp(0))
    }

    @Test
    fun theRoutesTestCapsuleKeepsItsFortyDpLookAndItsFortyEightDpThumb() {
        // The capsule is drawn at 40dp on purpose — it is a sub-line reading, not a bar — but it is a
        // button, and a button's *hit* area is the platform minimum. Both halves of that sentence are
        // pinned here so a later pass cannot quietly take the geometry away or give the thumb less.
        // Gradle runs this module's tests from `app/`, an IDE may run them from the repository
        // root; the source is read from whichever of the two resolves.
        val source = listOf(
            "src/main/java/com/marbleng/app/ui/HomeScreen.kt",
            "app/src/main/java/com/marbleng/app/ui/HomeScreen.kt"
        ).map { path -> java.io.File(path) }.firstOrNull { file -> file.exists() }
            ?: error("HomeScreen.kt was not found from either working directory")
        val text = source.readText()
        val capsule = text.indexOf(".minimumInteractiveComponentSize()")
        assertTrue("the route capsule lost its hit area", capsule >= 0)
        val drawn = text.indexOf(".heightIn(min = 40.dp)", capsule)
        assertTrue(
            "the capsule's own 40dp height must follow the hit area, not replace it",
            drawn > capsule
        )
        // …and the 40dp capsule exists only where the 48dp column beside it is also drawn.
        // The column is called with a trailing lambda and no parentheses here, so the pin is the
        // bare name; an earlier version of this line looked for `MarbleActionColumn(` and failed on
        // a file that plainly contains the column.
        assertTrue("the action column left the row", "MarbleActionColumn" in text)
    }

    // ── 4. the source selector: one card per source, one test per card, one manager ─────────────

    private fun card(id: String, title: String, sub: Subscription? = null) = ServersLibraryCard(
        id = id,
        title = title,
        count = 3,
        flags = listOf("DE", "NL"),
        subscription = sub
    )

    @Test
    fun theSelectorDrawsOneCardPerSourceAndNoSecondPicker() {
        val sub = Subscription(id = "sub-a", name = "Alpha", url = "https://example.test/s", updatedAt = 1L)
        val cards = listOf(card("all", "All sources"), card("sub-a", "Alpha", sub))
        compose.setContent {
            ProvideMarbleLanguage("en") {
                MarbleExpressiveTheme(themeId = "light", dynamicColor = false) {
                    Box(Modifier.width(360.dp)) {
                        ServersLibrarySheetContent(
                            cards = cards,
                            selectedId = "sub-a",
                            busy = false,
                            scanning = false,
                            located = 4,
                            total = 9,
                            onSelect = {},
                            onManageSubscription = {},
                            onRefreshAll = {},
                            onScanFlags = {},
                            onAdd = {},
                            onPingSource = {},
                            onAddServerToSource = {}
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        // One row per source — the product's own card, not a strip invented beside it.
        compose.onNodeWithTag("server-source-all").assertExists()
        compose.onNodeWithTag("server-source-sub-a").assertExists()
        // …and the pill rail the first draft drew is gone: no second picker can disagree with the first.
        compose.onNodeWithTag("servers-source-strip").assertDoesNotExist()
        // The chosen subscription's manager is one tap away, on the card itself.
        compose.onNodeWithTag("server-source-more-sub-a", useUnmergedTree = true).assertExists()
    }

    @Test
    fun oneTapOnACardsTestMeasuresThatSourceAndConnectsToNothing() {
        var pinged = ""
        var selected = ""
        val sub = Subscription(id = "sub-a", name = "Alpha", url = "https://example.test/s", updatedAt = 1L)
        compose.setContent {
            ProvideMarbleLanguage("en") {
                MarbleExpressiveTheme(themeId = "light", dynamicColor = false) {
                    Box(Modifier.width(360.dp)) {
                        ServersLibrarySheetContent(
                            cards = listOf(card("all", "All sources"), card("sub-a", "Alpha", sub)),
                            selectedId = "sub-a",
                            busy = false,
                            scanning = false,
                            located = 4,
                            total = 9,
                            onSelect = { selected = it },
                            onManageSubscription = {},
                            onRefreshAll = {},
                            onScanFlags = {},
                            onAdd = {},
                            onPingSource = { pinged = it },
                            sweepActive = false
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("server-source-test-sub-a", useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertEquals("the card measures exactly its own source", "sub-a", pinged)
        assertEquals("and a test is not a selection", "", selected)
    }

    /**
     * The card and the header share one rule for how much room a verb takes, so the column can never
     * overflow the box that hosts it: at 150 % text, two 48dp targets plus the 4dp between them fit
     * the height the model budgets, in both places, measured on the real layout.
     */
    @Test
    fun bothActionColumnsFitTheRoomTheirBoxReserves() {
        val sub = Subscription(id = "sub-a", name = "Alpha", url = "https://example.test/s", updatedAt = 1L)
        val bucket = ServerGroupBucket(
            id = "sub-a",
            title = "Alpha",
            subscription = sub,
            profiles = listOf(
                com.marbleng.app.model.ProxyProfile(
                    id = "one",
                    name = "Berlin 01",
                    scheme = "vless",
                    raw = "vless://example",
                    configJson = "{}",
                    host = "example.test",
                    port = 443
                )
            )
        )
        compose.setContent {
            ProvideMarbleLanguage("en") {
                ProvideMarbleTextScale(150) {
                    MarbleExpressiveTheme(themeId = "light", dynamicColor = false) {
                        Box(Modifier.width(360.dp)) {
                            Column {
                                ServerGroupHeader(
                                    bucket = bucket,
                                    collapsed = false,
                                    busy = false,
                                    probeActive = false,
                                    menuOpen = false,
                                    onMenuOpenChange = {},
                                    onToggleCollapse = {},
                                    onRefresh = {},
                                    onPing = {},
                                    onEdit = {}
                                )
                                SourceLibraryCard(
                                    card = ServersLibraryCard(
                                        id = "sub-a",
                                        title = "Alpha",
                                        count = 3,
                                        flags = listOf("DE"),
                                        subscription = sub
                                    ),
                                    selected = false,
                                    onSelect = {},
                                    onManage = {},
                                    onTest = {}
                                )
                            }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()

        val header = compose.onNodeWithTag("server-group-action-sub-a", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val test = compose.onNodeWithTag("server-group-test-sub-a", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val more = compose.onNodeWithTag("server-group-more-sub-a", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        // The column is as tall as the model says a two-verb box must be…
        assertEquals(100f, (header.bottom - header.top).value, 1f)
        // …and neither verb is clipped by it.
        assertTrue("the test verb leaves its column", test.top >= header.top && test.bottom <= header.bottom)
        assertTrue("the overflow leaves its column", more.top >= header.top && more.bottom <= header.bottom)

        val cardColumn = compose.onNodeWithTag("server-source-action-sub-a", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        assertEquals(100f, (cardColumn.bottom - cardColumn.top).value, 1f)
    }

    @Test
    fun everyCardKeepsItsActionColumnWhateverItHolds() {
        val sub = Subscription(id = "sub-a", name = "Alpha", url = "https://example.test/s", updatedAt = 1L)
        compose.setContent {
            ProvideMarbleLanguage("fa") {
                MarbleExpressiveTheme(themeId = "light", dynamicColor = false) {
                    Box(Modifier.width(360.dp)) {
                        Column {
                            ServersLibrarySheetContent(
                                cards = listOf(
                                    card("all", "همهٔ منابع"),
                                    card("sub-a", "یک اشتراک فارسی با نام بسیار طولانی", sub)
                                ),
                                selectedId = "all",
                                busy = false,
                                scanning = false,
                                located = 4,
                                total = 9,
                                onSelect = {},
                                onManageSubscription = {},
                                onRefreshAll = {},
                                onScanFlags = {},
                                onAdd = {},
                                onPingSource = {}
                            )
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        val all = compose.onNodeWithTag("server-source-action-all", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val subA = compose.onNodeWithTag("server-source-action-sub-a", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        assertEquals("the column's start edge may not move", all.left.value, subA.left.value, 1f)
        assertEquals("the column's end edge may not move", all.right.value, subA.right.value, 1f)
        assertTrue("the column is a 48dp target", (all.right - all.left).value >= 48f)

        // …and the two verbs in it must be two places, not one place drawn twice. The column used
        // to be a `Box`, so "test this source" landed exactly on top of `⋯`: the tap targets were
        // stacked in z, the newest verb was unreachable by thumb, and a semantics-driven
        // `performClick` (which does not hit-test) could not tell the difference.
        val test = compose.onNodeWithTag("server-source-test-sub-a", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val more = compose.onNodeWithTag("server-source-more-sub-a", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val disjoint = test.bottom <= more.top || more.bottom <= test.top ||
            test.right <= more.left || more.right <= test.left
        assertTrue("the two actions of one card overlap: test=$test more=$more", disjoint)
        assertTrue("the test verb is a 48dp target", (test.right - test.left).value >= 48f)
        assertTrue("the test verb is a 48dp target", (test.bottom - test.top).value >= 48f)
    }

    // ── 5. the labelled sweep, and the hold that kept Auto-Select ────────────────────────────────

    @Test
    fun theSweepIsALabelledTargetThatCountsAndStops() {
        var taps = 0
        var autos = 0
        compose.setContent {
            ProvideMarbleLanguage("en") {
                MarbleExpressiveTheme(themeId = "light", dynamicColor = false) {
                    ServersTestPill(
                        probing = false,
                        done = 0,
                        total = 0,
                        enabled = true,
                        onClick = { taps++ },
                        onAutoSelect = { autos++ }
                    )
                }
            }
        }
        compose.waitForIdle()
        val pill = compose.onNodeWithTag("servers-test-all", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        assertTrue("a sweep target must be a 48dp hit box: $pill", (pill.bottom - pill.top) >= 48.dp)
        compose.onNodeWithText("Test all").assertExists()
        compose.onNodeWithTag("servers-test-all", useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertEquals(1, taps)
        assertEquals("a tap never connects", 0, autos)
    }

    @Test
    fun whileASweepRunsThePillBecomesItsOwnStopAndPrintsItsProgress() {
        var taps = 0
        compose.setContent {
            ProvideMarbleLanguage("en") {
                MarbleExpressiveTheme(themeId = "light", dynamicColor = false) {
                    ServersTestPill(
                        probing = true,
                        done = 12,
                        total = 79,
                        enabled = true,
                        onClick = { taps++ },
                        onAutoSelect = {}
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("12/79").assertExists()
        compose.onNodeWithTag("servers-test-all", useUnmergedTree = true)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Stop measuring")))
        compose.onNodeWithTag("servers-test-all", useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertEquals("the same target stops the sweep", 1, taps)
    }

    // ── 6. the theme still hands every role one colour ──────────────────────────────────────────

    @Test
    fun theQuietButtonIsTonalSoTheProductHasNoOutlineLeft() {
        compose.setContent {
            MarbleExpressiveTheme(themeId = "amoled", dynamicColor = false) {
                val colors = MaterialTheme.colorScheme
                // The secondary style's ground is a surface tone and its ink is the foreground: if a
                // later pass puts the outline back, the two answers stop differing by tone.
                assertNotEquals(colors.surfaceContainerHighest, colors.outline)
                assertNotEquals(colors.onSurface, colors.onSurfaceVariant)
            }
        }
        compose.waitForIdle()
    }
}

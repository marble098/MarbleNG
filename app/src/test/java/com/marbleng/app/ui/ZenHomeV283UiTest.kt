package com.marbleng.app.ui

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.marbleng.app.model.ConnectPhase
import com.marbleng.app.model.HeroMetricKind
import com.marbleng.app.model.HomeHeroSnapshot
import com.marbleng.app.model.HomeHeroStudio
import com.marbleng.app.ui.theme.MarbleExpressiveTheme
import com.marbleng.app.ui.theme.ProvideMarbleMotion
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * MARBLE_ZEN_HOME_V283 — the Zen surfaces, inflated on Robolectric.
 *
 * The model test proves the arithmetic; this one proves the three things a number cannot: that
 * the four stats are one card with four targets, that the Hero-card style can move that card
 * below its pill without losing it, and that the Zen graph drops the lens/peak/legends the
 * default sparkline still draws.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h740dp", application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ZenHomeV283UiTest {

    @get:Rule
    val compose = createComposeRule()

    private fun snapshot(): HomeHeroSnapshot = HomeHeroSnapshot(
        stateLabel = "Protected",
        overline = "Connection",
        routeName = "Berlin 01",
        routeDetail = "VLESS · Main",
        countryCode = "DE",
        metrics = HomeHeroStudio.metrics(
            connected = true,
            working = false,
            pingMs = 48,
            jitterMs = 7,
            uptimeLabel = "00:10:01",
            exitAddress = "203.0.113.9",
            hasRoute = true
        ),
        working = false
    )

    @Test
    fun theStatsAreOneCardWithFourTargets() {
        var clicked: HeroMetricKind? = null
        compose.setContent {
            ProvideMarbleLanguage("en") {
                MarbleExpressiveTheme(dynamicColor = false) {
                    ProvideMarbleMotion(calmMotion = false, systemReducedMotion = false) {
                        Box(Modifier.width(360.dp)) {
                            HeroMetricGrid(
                                metrics = snapshot().metrics,
                                onStage = Color.Black,
                                onMetricClick = { clicked = it }
                            )
                        }
                    }
                }
            }
        }

        compose.onNodeWithTag("home-hero-metrics").assertExists()
        compose.onNodeWithTag("home-hero-metric-ping").assertExists()
        compose.onNodeWithTag("home-hero-metric-jitter").assertExists()
        compose.onNodeWithTag("home-hero-metric-uptime").assertExists()
        compose.onNodeWithTag("home-hero-metric-exit").assertExists()
        compose.onNodeWithText("48", substring = true).assertExists()
        compose.onNodeWithText("00:10:01").assertExists()
        compose.onNodeWithText("203.0.113.9").assertExists()

        compose.onNodeWithTag("home-hero-metric-ping").performClick()
        assertEquals(HeroMetricKind.PING, clicked)
        compose.onNodeWithTag("home-hero-metric-exit").performClick()
        assertEquals(HeroMetricKind.EXIT, clicked)
    }

    @Test
    fun thePanelCanMoveItsCardBelowThePillWithoutLosingIt() {
        compose.setContent {
            ProvideMarbleLanguage("en") {
                MarbleExpressiveTheme(dynamicColor = false) {
                    ProvideMarbleMotion(calmMotion = false, systemReducedMotion = false) {
                        Box(Modifier.width(360.dp)) {
                            MarbleHeroPanel(
                                snapshot = snapshot(),
                                motif = MarbleExpressiveMotif.CLOVER,
                                phase = ConnectPhase.CONNECTED,
                                modeLabel = "Full TUN",
                                engineLabel = "Xray",
                                onMetricClick = {},
                                onOpenLogs = {},
                                onOpenRoute = {},
                                showMetrics = false
                            )
                        }
                    }
                }
            }
        }

        // The panel still says what it is and where it goes — only the card moved.
        compose.onNodeWithTag("home-hero-panel").assertExists()
        compose.onNodeWithText("Berlin 01").assertExists()
        compose.onNodeWithTag("home-hero-metrics").assertDoesNotExist()
        compose.onNodeWithTag("home-hero-metric-ping").assertDoesNotExist()
    }

    @Test
    fun thePanelKeepsItsCardByDefaultForTheDockStyles() {
        compose.setContent {
            ProvideMarbleLanguage("en") {
                MarbleExpressiveTheme(dynamicColor = false) {
                    ProvideMarbleMotion(calmMotion = false, systemReducedMotion = false) {
                        Box(Modifier.width(360.dp)) {
                            MarbleHeroPanel(
                                snapshot = snapshot(),
                                motif = MarbleExpressiveMotif.CLOVER,
                                phase = ConnectPhase.CONNECTED,
                                modeLabel = "Full TUN",
                                engineLabel = "Xray",
                                onMetricClick = {},
                                onOpenLogs = {},
                                onOpenRoute = {}
                            )
                        }
                    }
                }
            }
        }

        compose.onNodeWithTag("home-hero-metrics").assertExists()
        compose.onNodeWithTag("home-hero-metric-ping").assertExists()
        compose.onNodeWithTag("home-hero-metric-exit").assertExists()
    }

    @Test
    fun theZenGraphDropsTheLensPeakAndLegends() {
        compose.setContent {
            ProvideMarbleLanguage("en") {
                MarbleExpressiveTheme(dynamicColor = false) {
                    ProvideMarbleMotion(calmMotion = false, systemReducedMotion = false) {
                        Box(Modifier.width(360.dp)) {
                            MarbleTrafficSparkline(
                                downBps = 512_000L,
                                upBps = 128_000L,
                                active = false,
                                height = 56.dp,
                                zen = true
                            )
                        }
                    }
                }
            }
        }

        // The Zen pulse is only the pulse: no series lens, no peak, no legends.
        compose.onNodeWithText("Down + up").assertDoesNotExist()
        compose.onNodeWithText("Connect to see live traffic").assertExists()
    }

    @Test
    fun theDefaultGraphStillDrawsItsLens() {
        compose.setContent {
            ProvideMarbleLanguage("en") {
                MarbleExpressiveTheme(dynamicColor = false) {
                    ProvideMarbleMotion(calmMotion = false, systemReducedMotion = false) {
                        Box(Modifier.width(360.dp)) {
                            MarbleTrafficSparkline(
                                downBps = 512_000L,
                                upBps = 128_000L,
                                active = false
                            )
                        }
                    }
                }
            }
        }

        compose.onNodeWithText("Down + up").assertExists()
    }
}

@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.marbleng.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.marbleng.app.AppRepository
import com.marbleng.app.core.CoreEngine
import com.marbleng.app.core.coreEngine
import com.marbleng.app.model.ConnectAction
import com.marbleng.app.model.ConnectControl
import com.marbleng.app.model.ConnectModeChip
import com.marbleng.app.model.ConnectPhase
import com.marbleng.app.model.ConnectionMode
import com.marbleng.app.model.ConnectionPingState
import com.marbleng.app.model.HeroMetricKind
import com.marbleng.app.model.HomeHeroSnapshot
import com.marbleng.app.model.HomeHeroStudio
import com.marbleng.app.model.HomePingAction
import com.marbleng.app.model.HomeSection
import com.marbleng.app.model.HomeStudio
import com.marbleng.app.model.ProxyProfile
import com.marbleng.app.model.ZenHome
import com.marbleng.app.model.ZenUsageKind
import com.marbleng.app.model.applyTo
import com.marbleng.app.model.connectModeChipOf
import com.marbleng.app.model.parseHomePingAction
import com.marbleng.app.ui.theme.MARBLE_CHROME_FLIGHT_MS
import com.marbleng.app.ui.theme.MarbleRadius
import com.marbleng.app.ui.theme.MarbleSelectionRung
import com.marbleng.app.ui.theme.MarbleSpace
import com.marbleng.app.ui.theme.MarbleSpec
import com.marbleng.app.ui.theme.MarbleTheme
import com.marbleng.app.ui.theme.MarbleVeil
import com.marbleng.app.ui.theme.MarbleWash
import com.marbleng.app.ui.theme.marbleMotion
import com.marbleng.app.ui.theme.marbleNumericFamily
import com.marbleng.app.ui.theme.onToneContainer
import com.marbleng.app.ui.theme.panSpec
import com.marbleng.app.ui.theme.settleSpec
import com.marbleng.app.ui.theme.success
import com.marbleng.app.ui.theme.warning

/**
 * MARBLE_EXPRESSIVE_SHELL_V241 + MARBLE_WEIGHT_LADDER_V235 + MARBLE_EXPRESSIVE_STUDIO_V252:
 *
 * The Material 3 Expressive Home screen. Non-Expressive borders, plain circles, spreadsheet grid
 * lines, and four-row vertical lists are replaced with official `MaterialShapes` polygons,
 * spring-driven `Morph` transitions, asymmetric tonal Bento cards, and Google's Expressive
 * `LoadingIndicator` for live probes.
 */
@Composable
fun HomeScreen(
    repo: AppRepository,
    onConnect: (ProxyProfile) -> Unit,
    onOpenServers: () -> Unit,
    onOpenServerDetail: (ProxyProfile) -> Unit,
    onOpenQrImport: () -> Unit,
    onOpenAddSheet: () -> Unit,
    onOpenIpPage: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenSettingsPage: (SettingsDestination) -> Unit,
    onContentScrollChanged: (Boolean) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val tones = marbleExpressiveTones()
    val strings = Tr.now
    val settings = repo.settings
    val clipboard = LocalClipboardManager.current
    val listState = rememberLazyListState()

    LaunchedEffect(listState.isScrollInProgress) {
        onContentScrollChanged(listState.isScrollInProgress)
    }

    val state = repo.state
    // MARBLE_STEADY_CONNECT_V264 — one phase, including BLOCKED, for the pill and its toggle.
    val phase = ConnectControl.phaseOf(state)
    val connected = phase == ConnectPhase.CONNECTED
    val connecting = phase == ConnectPhase.CONNECTING
    val disconnecting = phase == ConnectPhase.DISCONNECTING
    val blocked = phase == ConnectPhase.BLOCKED
    val activeRoute = repo.homeRoute()
    val uptime = rememberUptimeLabel(repo.connectedSinceMs)

    val modeLabel = if (settings.connectionMode == ConnectionMode.FULL_TUN) {
        trx("Full TUN")
    } else {
        "${trx("Local Proxy")} :${settings.localProxyPort}"
    }
    val coreLabel = if (settings.coreEngine() == CoreEngine.SINGBOX) "sing-box" else "Xray"
    val headerSubtitle = "$modeLabel · $coreLabel"

    // The verb is read at press time from the same table the two dock buttons use; a closing
    // tunnel has no verb, and a kill switch is a reset rather than a second "connect".
    val toggleConnection: () -> Unit = {
        when (ConnectControl.actionOf(ConnectControl.phaseOf(repo.state))) {
            ConnectAction.CONNECT -> repo.reconnectLastOrAuto(onConnect)
            ConnectAction.CANCEL,
            ConnectAction.DISCONNECT,
            ConnectAction.RESET -> repo.stopVpn()
            ConnectAction.NONE -> Unit
        }
    }

    var chosenChipId by rememberSaveable { mutableStateOf("") }
    val modeChip = if (chosenChipId.isBlank()) {
        connectModeChipOf(settings.connectionMode)
    } else {
        ConnectModeChip.fromId(chosenChipId)
    }
    val selectModeChip: (ConnectModeChip) -> Unit = { chip ->
        chosenChipId = chip.id
        if (chip != ConnectModeChip.SMART) {
            repo.setConnectionMode(chip.applyTo(settings).connectionMode)
        } else {
            repo.setRuntimeMessage(
                "Smart mode • the ranker picks the best measured route"
            )
        }
    }
    var showQuickLogs by rememberSaveable { mutableStateOf(false) }

    val triggerHomePing: () -> Unit = {
        if (repo.probeActive || repo.probeCancelling) {
            repo.cancelProbes()
        } else {
            when (parseHomePingAction(settings.homePingGaugeAction)) {
                HomePingAction.ROUTE -> repo.measureHomePing()
                HomePingAction.GROUP -> repo.pingHomeGroup()
                HomePingAction.LIBRARY -> repo.testAll()
                HomePingAction.TESTS -> onOpenSettingsPage(SettingsDestination.PING_TESTING)
            }
        }
    }

    val pasteFromClipboard: () -> Unit = {
        val raw = clipboard.getText()?.text?.trim().orEmpty()
        if (raw.isBlank()) {
            repo.setRuntimeMessage(strings.clipboardNothingFound)
        } else {
            repo.importClipboard(raw, repo.intakeTargetOrManual(repo.librarySourceFilter))
        }
    }

    val addDesc = trx("Add Server")
    val diagDesc = trx("Fix & diagnose")

    // ── MARBLE_HOME_HERO_V261 ─────────────────────────────────────────────────────────────────
    //
    // The hero is a *value* before it is a layout: one snapshot built here, from the repository and
    // the two formatters the page already owns, and handed to a composable that only paints it.
    // That is what keeps the four facts consistent — every one of them goes through the same
    // "measured / measuring / nothing to measure" decision in `HomeHeroStudio`, so the panel can
    // never print `0 ms` where it means "no probe has run".
    val heroRouteName = activeRoute?.let { cleanServerName(it.name).ifBlank { it.host } }
        ?: strings.chooseRoute
    val heroRouteDetail = if (activeRoute != null) {
        listOf(protocolShortLabel(activeRoute), activeRoute.subscriptionName)
            .filter { it.isNotBlank() }
            .joinToString(" \u00b7 ")
    } else {
        trx("Tap to pick a server")
    }
    // MARBLE_LIVE_TICKER_V249 — the clock stays a rolling reading, never a re-laid-out string: the
    // same `faDigits(uptime)` value the ticker has always been handed, now carried by the hero's
    // snapshot instead of only by the connect pill's `ticker` parameter.
    val ticker = if (connected) faDigits(uptime) else ""
    val heroUptime = ticker
    val heroExit = repo.ipStackReport?.exit?.address?.takeIf { it.isNotBlank() }
        ?: repo.serverIntel?.ip?.takeIf { it.isNotBlank() }
        ?: ""
    // The jitter of a route nobody has dialled lives in the last benchmark of that route, if one
    // was ever run. Reading it here keeps the model free of the repository.
    val heroBenchmarkedJitter = activeRoute?.let { profile ->
        repo.benchmarks.lastOrNull { it.profileId == profile.id }?.jitterMs
    }
    val heroPingMs = HomeHeroStudio.ping(
        connected = connected,
        livePingMs = repo.livePingMs,
        selectedPingMs = repo.selectedPingMs
    )
    // The jitter *is* measurable before a connection exists — `measureHomePing` stores it on the
    // benchmark — so the tile shows a dash while that probe runs rather than a confident dash
    // afterwards. The ping cell owns the "measuring" animation; jitter waits its turn in the same
    // probe, and saying so is what keeps the panel honest.
    val heroPingRunning = repo.probeActive ||
        (if (connected) repo.connectionPingState else repo.selectedPingState) ==
        ConnectionPingState.MEASURING
    val heroJitterMs = HomeHeroStudio.jitter(
        connected = connected,
        liveJitterMs = repo.liveJitterMs,
        benchmarkedJitterMs = heroBenchmarkedJitter
    )
    val heroWorking = heroPingRunning
    val heroSnapshot = HomeHeroSnapshot(
        stateLabel = headlineFor(connected, connecting, disconnecting, blocked),
        overline = trx("Connection"),
        routeName = heroRouteName,
        routeDetail = heroRouteDetail,
        countryCode = activeRoute?.let { repo.serverLocation(it).code },
        metrics = HomeHeroStudio.metrics(
            connected = connected,
            working = heroWorking,
            pingMs = heroPingMs,
            jitterMs = heroJitterMs,
            uptimeLabel = heroUptime,
            exitAddress = heroExit,
            hasRoute = activeRoute != null
        ),
        working = heroWorking
    )

    val homeSections = HomeStudio.visible(
        orderRaw = settings.homeLayout.sectionOrder,
        hiddenRaw = settings.homeLayout.hiddenSections,
        legacyStatsVisible = settings.modularShowStats,
        legacyShortcutsVisible = settings.modularShowShortcuts
    )

    // MARBLE_HOME_DECLUTTER_V260 — the warm-up is the page's only "what am I drawing" answer.
    //
    // V259 also drew a *quiet card* here: a 3/6 counter, a line about only what you need, and a pair
    // of buttons that expanded the page or opened the section switches. It was reported and it was
    // right — the page that is supposed to be the calm one ended with a card explaining its own
    // modesty, and a counter is the last thing a reader needs on a screen with three objects on it.
    // The way back is the Settings page that already owns the switches, so the card, its copy and
    // its two verbs are gone, and Home no longer imports the layout model at all.
    val showWarmup = homeShowsWarmup(repo.profiles.size)

    // MARBLE_HOME_WIDGETS_V256 — Home Settings. `HomeStudio` owns *which sections exist*; these four
    // switches own *what is inside the ones that stay*, and both are honoured in the same place so
    // the page cannot end up half-built.
    val widgets = settings.homeLayout
    val widgetStyle = widgets.widgetStyle
    val motion = marbleMotion()
    val appear = fadeIn(motion.settleSpec(MARBLE_CHROME_FLIGHT_MS)) +
        expandVertically(animationSpec = motion.panSpec(MARBLE_CHROME_FLIGHT_MS))
    val vanish = fadeOut(motion.settleSpec(MARBLE_CHROME_FLIGHT_MS)) +
        shrinkVertically(animationSpec = motion.panSpec(MARBLE_CHROME_FLIGHT_MS))

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(
            start = MarbleSpec.SCREEN_HORIZONTAL_PADDING_DP.dp,
            end = MarbleSpec.SCREEN_HORIZONTAL_PADDING_DP.dp,
            top = MarbleSpace.SM.dp,
            bottom = MarbleTheme.bottomClearance
        ),
        verticalArrangement = Arrangement.spacedBy(MarbleSpec.SECTION_SPACING_DP.dp)
    ) {
        homeSections.forEach { section ->
            when (section) {
                HomeSection.HEADER -> item(key = "home-header") {
                    MarbleLargeHeader(
                        title = "MarbleNG",
                        subtitle = headerSubtitle,
                        collapseFraction = collapseFractionOf(
                            firstVisibleItemIndex = listState.firstVisibleItemIndex,
                            firstVisibleItemScrollOffset = listState.firstVisibleItemScrollOffset
                        )
                    ) {
                        MarbleIconButton(
                            glyph = MarbleGlyph.SHIELD,
                            motif = MarbleExpressiveMotif.ARCH,
                            containerColor = tones.plum.container,
                            tint = if (connected) colors.success else colors.onSurfaceVariant,
                            contentDescription = diagDesc,
                            onClick = onOpenDiagnostics
                        )
                        MarbleIconButton(
                            glyph = MarbleGlyph.PLUS,
                            motif = MarbleExpressiveMotif.CLOVER,
                            containerColor = colors.primary,
                            tint = colors.onPrimary,
                            prominent = true,
                            contentDescription = addDesc,
                            onClick = onOpenAddSheet
                        )
                    }

                }

                HomeSection.CONNECT -> item(key = "home-hero") {
                    // MARBLE_HOME_QUIET_V259 — while the library is empty, the page's first job is
                    // "get one server in here", not "read a dashboard". Two tonal keys, directly
                    // under the heading and above the stage, for as long as the library is empty.
                    if (showWarmup) {
                        Column(
                            modifier = Modifier.padding(bottom = MarbleSpace.TILE.dp),
                            verticalArrangement = Arrangement.spacedBy(MarbleSpace.SM.dp)
                        ) {
                            // MARBLE_HOME_DECLUTTER_V260 — three tonal keys, and two of them were
                            // the header's own + button and the Add sheet's own first row. The
                            // warm-up now offers exactly what the page does *not* already offer
                            // for free: the clipboard it already holds, and the code it can read.
                            MarbleWarmupRow(
                                onPaste = pasteFromClipboard,
                                onScan = onOpenQrImport
                            )
                        }
                    }

                    // MARBLE_HOME_HERO_V261 — one hero for every connection style.
                    //
                    // V259/V260 drew two: `HomeHero` for Style C and `HomeDockedStage` for the two
                    // styles that keep the connect control in the dock. They differed in *where a
                    // button was*, and the brief's own reading of the page ("better, more flexible,
                    // and carrying the essentials") is not a request for a third layout — it is a
                    // request for one surface that says the same four things either way, and puts
                    // the connect control inside itself only when the dock does not have it.
                    // MARBLE_STEADY_CONNECT_V264 — the pill prints the verb the tap will actually
                    // perform: "Connect" at rest, "Cancel connect" while dialling, "Disconnect"
                    // while protected, the closing word while the tunnel closes, and "Reset" after
                    // a kill switch. Six builds of Home used to print "Connect" for four states.
                    val connectTitle = when (phase) {
                        ConnectPhase.CONNECTED -> strings.disconnect
                        ConnectPhase.CONNECTING -> trx("Cancel connect")
                        ConnectPhase.DISCONNECTING -> strings.disconnecting
                        ConnectPhase.BLOCKED -> trx("Reset")
                        ConnectPhase.IDLE -> strings.connect
                    }
                    HomeHeroStage(
                        snapshot = heroSnapshot,
                        phase = phase,
                        modeLabel = modeLabel,
                        engineLabel = coreLabel,
                        modeChip = modeChip,
                        onSelectMode = selectModeChip,
                        connectInPanel = widgetStyle.showsHomeHero,
                        connected = connected,
                        connecting = connecting,
                        disconnecting = disconnecting,
                        blocked = blocked,
                        connectTitle = connectTitle,
                        pingWorking = heroPingRunning,
                        pingMs = heroPingMs,
                        ticker = ticker,
                        routeLabel = heroRouteName,
                        onToggle = toggleConnection,
                        onPingProbe = triggerHomePing,
                        onMetricClick = { kind ->
                            when (kind) {
                                HeroMetricKind.PING -> triggerHomePing()
                                HeroMetricKind.JITTER -> triggerHomePing()
                                HeroMetricKind.UPTIME -> showQuickLogs = true
                                HeroMetricKind.EXIT -> onOpenIpPage()
                            }
                        },
                        onOpenLogs = { showQuickLogs = true },
                        onOpenRoute = onOpenServers
                    )
                }

                HomeSection.PRESETS -> item(key = "home-presets") {
                    AnimatedVisibility(
                        visible = widgets.showPresets,
                        enter = appear,
                        exit = vanish
                    ) {
                        SmartPresetStrip(
                            repo = repo,
                            onOpenAll = { onOpenSettingsPage(SettingsDestination.SMART_PRESETS) }
                        )
                    }
                }

                HomeSection.ROUTE -> item(key = "home-route-section") {
                    // MARBLE_POLISH_V282 — the section is the *route*, and only the route.
                    //
                    // V260/V261 shrank this block once and left the pair of tiles under it: a "Ping"
                    // tile and an "Exit IP" tile, side by side, on a page whose hero panel already
                    // prints Ping, Jitter, Uptime and Exit IP two hundred pixels above. The same
                    // four facts appeared twice on one screen — and the IP tile was the *second*
                    // address the page had drawn, which is why a reader asked whether Home had
                    // stopped measuring. It reads as a duplicate because it is one.
                    //
                    // The identity half belongs to the IP tab — one tap away, and the dock's own
                    // destination. The route half stays here, because "connected to what?" is a
                    // question about this page's subject.
                    AnimatedVisibility(
                        visible = widgets.showRouteCard,
                        enter = appear,
                        exit = vanish
                    ) {
                        HomeRouteAndIdentityCard(
                            repo = repo,
                            activeRoute = activeRoute,
                            connected = connected,
                            showRoute = true,
                            onOpenServers = onOpenServers,
                            onOpenServerDetail = onOpenServerDetail,
                            onTriggerPing = triggerHomePing
                        )
                    }
                }

                HomeSection.STATS -> item(key = "home-telemetry-section") {
                    AnimatedVisibility(
                        visible = widgets.showSpeedGraph,
                        enter = appear,
                        exit = vanish
                    ) {
                        HomeTelemetryCard(
                            downBps = repo.liveDownBps,
                            upBps = repo.liveUpBps,
                            live = connected,
                            sessionBytes = repo.sessionBytes,
                            totalBytes = repo.totalUsageBytes,
                            showSocks = settings.connectionMode == ConnectionMode.LOCAL_PROXY || settings.modularShowSocks,
                            socksPort = settings.localProxyPort,
                            onCopySocks = {
                                clipboard.setText(AnnotatedString("127.0.0.1:${settings.localProxyPort}"))
                                repo.setRuntimeMessage(strings.socksCopied)
                            }
                        )
                    }
                }

                HomeSection.SHORTCUTS -> item(key = "home-shortcuts-section") {
                    // MARBLE_HOME_DECLUTTER_V260 — the row shrank from four tiles to the two that
                    // have nowhere else to live.
                    //
                    // "Paste a link" was the four-tile row's first key and the warm-up's first key,
                    // drawn in the same place on the same page; it survives in the warm-up, which
                    // only exists while the library is empty — the moment it is the *only* way in.
                    // "Scan QR" is the header's own + sheet and the camera; the warm-up keeps it too.
                    // What is left is the two verbs that are this page's own: rank the library, and
                    // run the network lab. They are the two things a reader on Home wants to *do*
                    // about the connection they are looking at.
                    Column(verticalArrangement = Arrangement.spacedBy(MarbleSpace.SM.dp)) {
                        MarbleSectionHeader(title = trx("Quick Actions"))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(MarbleSpace.INNER.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min)
                        ) {
                            HomeQuickTile(
                                title = trx("Smart Rank"),
                                subtitle = trx("Find the fastest route"),
                                glyph = MarbleGlyph.SPARK,
                                motif = MarbleExpressiveMotif.SUNNY,
                                tint = colors.warning,
                                enabled = !repo.busy && !repo.probeActive,
                                onClick = { repo.smartRank() },
                                modifier = Modifier.weight(1f)
                            )
                            HomeQuickTile(
                                title = trx("Censorship Lab"),
                                subtitle = trx("Test the network"),
                                glyph = MarbleGlyph.SHIELD,
                                motif = MarbleExpressiveMotif.ARCH,
                                tint = colors.success,
                                onClick = { onOpenSettingsPage(SettingsDestination.CENSORSHIP_LAB) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }

    }

    if (showQuickLogs) {
        QuickLogsSheet(
            repo = repo,
            onDismiss = { showQuickLogs = false }
        )
    }
}

/**
 * MARBLE_HOME_HERO_V261 — the one hero, for every connection style.
 *
 * V259 and V260 drew two of these. `HomeDockedStage` printed one big number and put the mode chip and
 * a logs capsule underneath it; `HomeHero` printed the clock and put the connect pill inside itself.
 * They were the *same panel* differing in one boolean — is the connect control here or in the dock? —
 * and the brief's request ("better, more flexible, more Material, carrying ping, jitter, uptime,
 * server and IP") is answered by making the panel carry all five *always* and letting the connect
 * control be the one thing that moves.
 *
 * So this composable takes a [HomeHeroSnapshot] and adds exactly one decision:
 *
 *  - [connectInPanel] true (the reader chose Style C): the stage's primary action is the connect pill,
 *    and the mode chip plus the route pill sit under the panel, because two rows of controls inside
 *    one surface is the crowding the redesign removed.
 *  - [connectInPanel] false (styles A and B): the connect control *is* the dock, so the panel draws
 *    the mode chip and its logs capsule in that row instead, and never a second button for an action
 *    the reader can already reach with their thumb.
 *
 * The metric cells are the panel's own four answers, and each one is its own target: ping and jitter
 * re-run the probe, the uptime clock opens the logs, and the exit address opens the IP page. The route
 * strip under them opens the server list, because "connected to what?" and "where does it exit?" are
 * two questions.
 */
@Composable
private fun HomeHeroStage(
    snapshot: HomeHeroSnapshot,
    phase: ConnectPhase,
    modeLabel: String,
    engineLabel: String,
    modeChip: ConnectModeChip,
    onSelectMode: (ConnectModeChip) -> Unit,
    connectInPanel: Boolean,
    connected: Boolean,
    connecting: Boolean,
    disconnecting: Boolean,
    blocked: Boolean,
    connectTitle: String,
    pingWorking: Boolean,
    pingMs: Int,
    ticker: String,
    routeLabel: String,
    onToggle: () -> Unit,
    onPingProbe: () -> Unit,
    onMetricClick: (HeroMetricKind) -> Unit,
    onOpenLogs: () -> Unit,
    onOpenRoute: () -> Unit
) {
    // MARBLE_ZEN_HOME_V283 — one reading stack for all three connect styles. The Hero-card
    // style draws its connect pill on Home, so the stats card sits *below* that pill (the
    // brief's order) instead of inside the panel above it. The two dock styles keep the card
    // inside the panel, where the dock — not Home — owns the connect control. Either way the
    // four facts are the same single card; only its address changes.
    MarbleHeroPanel(
        snapshot = snapshot,
        motif = MarbleExpressiveMotif.CLOVER,
        onMetricClick = onMetricClick,
        phase = phase,
        modeLabel = modeLabel,
        engineLabel = engineLabel,
        onOpenLogs = onOpenLogs,
        onOpenRoute = onOpenRoute,
        tag = if (connectInPanel) "home-hero-stage" else "home-calm-stage",
        showMetrics = !connectInPanel,
        primaryAction = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MarbleSpace.SM.dp)
            ) {
                MarbleModeMenuChip(
                    selected = modeChip,
                    onSelect = onSelectMode,
                    enabled = !disconnecting
                )
                HomeProbeCapsule(
                    connected = connected,
                    pingWorking = pingWorking,
                    pingMs = pingMs,
                    onClick = onPingProbe,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    )

    if (connectInPanel) {
        // Style C: the mode and quick-probe controls sit cleanly inside the hero panel's footer,
        // freeing the full width underneath for the Expressive connect pill.
        MarbleConnectPill(
            connected = connected,
            connecting = connecting,
            disconnecting = disconnecting,
            blocked = blocked,
            title = connectTitle,
            subtitle = routeLabel,
            onToggle = onToggle,
            ticker = ticker,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = MarbleSpace.MD.dp)
        )
        // MARBLE_ZEN_HOME_V283 — the stats card, directly below the connect button. Same card
        // the dock styles draw inside the panel, same ink (the panel's stage ink for this
        // phase), same four targets — only the address is below the pill here.
        val zenOnStage = MaterialTheme.colorScheme.onToneContainer(connectPhaseTone(phase))
        HeroMetricGrid(
            metrics = snapshot.metrics,
            onStage = zenOnStage,
            onMetricClick = onMetricClick,
            modifier = Modifier.padding(top = MarbleSpace.MD.dp)
        )
    }
}

/** Expressive route-probe capsule in the hero footer: triggers latency probe or cancels an active one. */
@Composable
private fun HomeProbeCapsule(
    connected: Boolean,
    pingWorking: Boolean,
    pingMs: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val caption = when {
        pingWorking -> trx("Testing")
        pingMs > 0 -> "${faDigits("$pingMs")} ms"
        else -> trx("Test route")
    }
    val shape = marbleSelectionMorphShape(
        selected = connected || pingWorking,
        rung = MarbleSelectionRung.CONTROL
    )
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(colors.surfaceContainerHigh)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = caption }
            .padding(horizontal = MarbleSpace.MD.dp, vertical = MarbleSpace.SM.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MarbleSpace.SM.dp)
    ) {
        if (pingWorking) {
            MarbleWaveRing(size = 16.dp, color = colors.primary)
        } else {
            MarbleGlyphIcon(
                glyph = MarbleGlyph.GAUGE,
                color = if (connected && pingMs > 0) {
                    colors.success
                } else {
                    colors.primary
                },
                modifier = Modifier.size(16.dp),
                weight = 1.15f
            )
        }
        Text(
            text = caption,
            color = colors.onSurface,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * MARBLE_HOME_QUIET_V259 — the stage's one headline, reflecting all 5 connection phases.
 */
internal fun headlineFor(
    connected: Boolean,
    connecting: Boolean,
    disconnecting: Boolean,
    blocked: Boolean = false
): String =
    when {
        blocked -> "Blocked"
        connected -> "Protected"
        connecting -> "Securing the route"
        disconnecting -> "Closing the route"
        else -> "Ready when you are"
    }

@Composable
private fun HomeQuickTile(
    title: String,
    glyph: MarbleGlyph,
    tint: Color,
    modifier: Modifier = Modifier,
    motif: MarbleExpressiveMotif = MarbleExpressiveMotif.forGlyph(glyph),
    subtitle: String = "",
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    MarbleExpressiveTile(
        title = title,
        subtitle = subtitle,
        glyph = glyph,
        motif = motif,
        tint = tint,
        enabled = enabled,
        onClick = onClick,
        modifier = modifier,
        tag = "home-quick-$title"
    )
}

/**
 * MARBLE_POLISH_V282 — the route, as one line under the hero.
 *
 * V252 built this as a *card*: an active-server header over a two-cell Bento pair (Ping, Exit IP).
 * The pair went in V260, the tile framing it now, and what was left was a card whose only job is
 * "which server is the tunnel on?" — a question one strip answers better than a card. So this is the
 * server, its flag, its protocol and subscription, the one measurement that re-runs the hero's own
 * probe, and the way into its details or the whole library.
 *
 * `showRoute` is the section's gate. Two parameters are *gone* rather than unused: the exit-IP
 * switch and the open-the-IP-page callback existed to draw a second address and open that tab from
 * it, and the tile that did both was the duplicate this pass deleted — a parameter kept "for the
 * record" would be a switch nothing reads, which is exactly the kind of ghost V258 was written to
 * stop. The stored setting itself survives in `HomeLayout`, so an old backup still loads. The name
 * stays because
 * `docs/EXPRESSIVE_HOME_AND_SETTINGS_V252.md` records this composable, and a rename would make that
 * chapter describe a function that never existed.
 */
@Composable
private fun HomeRouteAndIdentityCard(
    repo: AppRepository,
    activeRoute: ProxyProfile?,
    connected: Boolean,
    showRoute: Boolean = true,
    onOpenServers: () -> Unit,
    onOpenServerDetail: (ProxyProfile) -> Unit,
    onTriggerPing: () -> Unit
) {
    val tones = marbleExpressiveTones()
    val motion = marbleMotion()
    val strings = Tr.now
    val countryCode = activeRoute?.let { repo.serverLocation(it).code }
    val inspectDesc = trx("Inspect Server Configuration")
    // One quiet measurement under the route's name: the ping capsule is the only place this section
    // prints a number, so it carries the tap that refreshes it. The reading is the *connected*
    // measurement while a tunnel is up and the *selected* route's measurement otherwise — the same
    // pairing the hero's PING cell makes.
    val pingState = if (connected) repo.connectionPingState else repo.selectedPingState
    val pingMs = if (connected) repo.connectionPingMs else repo.selectedPingMs
    val measuring = pingState == ConnectionPingState.MEASURING
    val pingLabel = when {
        measuring -> strings.measuring
        pingMs > 0 -> faDigits("$pingMs ms")
        activeRoute == null -> trx("No route yet")
        else -> trx("Test route")
    }

    AnimatedVisibility(
        visible = showRoute,
        enter = fadeIn(motion.settleSpec(MARBLE_CHROME_FLIGHT_MS)) +
            expandVertically(animationSpec = motion.panSpec(MARBLE_CHROME_FLIGHT_MS)),
        exit = fadeOut(motion.settleSpec(MARBLE_CHROME_FLIGHT_MS)) +
            shrinkVertically(animationSpec = motion.panSpec(MARBLE_CHROME_FLIGHT_MS))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(marbleAsymmetricShape(prominent = false))
                .background(tones.sky.container)
                .clickable(role = Role.Button, onClick = onOpenServers)
                .padding(
                    start = MarbleSpace.LG.dp,
                    end = MarbleSpace.MD.dp,
                    top = MarbleSpace.MD.dp,
                    bottom = MarbleSpace.MD.dp
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MarbleSpace.MD.dp)
        ) {
            MarbleServerAvatar(
                profile = activeRoute,
                countryCode = countryCode,
                size = 40.dp
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(MarbleSpace.XS.dp)
            ) {
                Text(
                    text = activeRoute?.let { cleanServerName(it.name) } ?: strings.chooseRoute,
                    color = tones.sky.content,
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (activeRoute != null) {
                        listOf(protocolShortLabel(activeRoute), activeRoute.subscriptionName)
                            .filter { it.isNotBlank() }
                            .joinToString(" \u00b7 ")
                    } else {
                        trx("Select or import a server from the Servers tab")
                    },
                    color = tones.sky.content.copy(alpha = MarbleVeil.NEAR),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            // The route's own measurement, as a tap target: it re-runs the probe the hero's ping
            // cell runs, so the two can never print two different numbers for one route.
            //
            // MARBLE_POLISH_V282 — this capsule is 40dp tall *by design* (it is a sub-line reading,
            // not a bar), and it is the one new target in this pass that did not get a 48dp box. The
            // capsule keeps its geometry; the touch area is the platform's minimum, so the hit region
            // and the reserved action column beside it stay the same height instead of one being
            // two millimetres shorter than the other on the same row.
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .background(tones.sky.content.copy(alpha = MarbleWash.SOFT))
                    .clickable(role = Role.Button, onClick = onTriggerPing)
                    .semantics { contentDescription = pingLabel }
                    .minimumInteractiveComponentSize()
                    .heightIn(min = 40.dp)
                    .padding(horizontal = MarbleSpace.MD.dp, vertical = MarbleSpace.SM.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MarbleSpace.ROW_GAP.dp)
            ) {
                if (measuring) {
                    MarbleWaveRing(size = 16.dp, color = tones.sky.content)
                } else {
                    MarbleGlyphIcon(
                        glyph = MarbleGlyph.GAUGE,
                        color = tones.sky.content,
                        modifier = Modifier.size(16.dp),
                        weight = 1.15f
                    )
                }
                Text(
                    text = pingLabel,
                    color = tones.sky.content,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum"
                    ),
                    maxLines = 1
                )
            }
            if (activeRoute != null) {
                MarbleActionColumn {
                    MarbleIconButton(
                        glyph = MarbleGlyph.TUNERS,
                        motif = MarbleExpressiveMotif.FLOWER,
                        containerColor = tones.sky.content.copy(alpha = MarbleWash.SOFT),
                        tint = tones.sky.content,
                        contentDescription = inspectDesc,
                        onClick = { onOpenServerDetail(activeRoute) }
                    )
                }
            } else {
                MarbleChevron(size = 18.dp, tint = tones.sky.content)
            }
        }
    }
}

/**
 * MARBLE_HOME_DECLUTTER_V260 + MARBLE_ZEN_HOME_V283 — the traffic block, as one compact graph
 * and one line of readings.
 *
 * The previous card said the same four numbers twice. The sparkline carried a download figure and an
 * upload figure in its legend *and* drew them; under it, two 96dp tiles repeated those two figures in
 * display type, and under *those*, two more tiles printed the session and the lifetime totals. On a
 * phone that is three answers to "how fast" stacked in one card, which is why the page felt long
 * without feeling full.
 *
 * The graph keeps the shape of the traffic — the only thing a graph can say that a number cannot —
 * and every number it used to shout is now one row of readings underneath it: down, up, this session,
 * all time. Nothing was deleted from the page except the repetition; the SOCKS address stays, because
 * it is the one thing in this card a reader *acts* on.
 *
 * V283 makes the row what the brief asks for: one highly organized single row at the bottom, with
 * hairline dividers instead of four separately-backgrounded tiles, under a 56dp Zen pulse
 * ([ZenHome.GRAPH_HEIGHT_DP], `zen = true`) instead of the 104dp sparkline with its lens, peak
 * and legends. The order comes from [ZenHome.usageOrder], so the row cannot drift from the model.
 */
@Composable
private fun HomeTelemetryCard(
    downBps: Long,
    upBps: Long,
    live: Boolean,
    sessionBytes: Long,
    totalBytes: Long,
    showSocks: Boolean,
    socksPort: Int,
    onCopySocks: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val strings = Tr.now

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(marbleAsymmetricShape(prominent = true))
            .background(colors.surfaceContainerLow)
            .padding(MarbleSpace.LG.dp),
        verticalArrangement = Arrangement.spacedBy(MarbleSpace.MD.dp)
    ) {
        MarbleTrafficSparkline(
            downBps = downBps,
            upBps = upBps,
            active = live,
            height = ZenHome.GRAPH_HEIGHT_DP.dp,
            zen = true
        )

        // One row, four readings, equal weight, hairlines between them: the graph above says
        // *when*, this says *how much*. The order and the labels come from ZenHome, so the row
        // is the model's order, not a second list typed here.
        val usageValues = mapOf(
            ZenUsageKind.DOWN to faDigits(formatRate(downBps)),
            ZenUsageKind.UP to faDigits(formatRate(upBps)),
            ZenUsageKind.SESSION to faDigits(formatBytes(sessionBytes)),
            ZenUsageKind.TOTAL to faDigits(formatBytes(totalBytes))
        )
        val usageLabels = mapOf(
            ZenUsageKind.DOWN to strings.download,
            ZenUsageKind.UP to strings.upload,
            ZenUsageKind.SESSION to trx(ZenHome.usageLabelKey(ZenUsageKind.SESSION)),
            ZenUsageKind.TOTAL to trx(ZenHome.usageLabelKey(ZenUsageKind.TOTAL))
        )
        val usageDividers = ZenHome.dividerCount(ZenHome.usageOrder().size)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ZenHome.usageOrder().forEachIndexed { index, kind ->
                if (index > 0 && index <= usageDividers) {
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(32.dp)
                            .background(colors.outlineVariant.copy(alpha = MarbleWash.FAINT))
                    )
                }
                HomeReading(
                    value = usageValues[kind].orEmpty(),
                    label = usageLabels[kind].orEmpty(),
                    modifier = Modifier
                        .weight(1f)
                        .height(IntrinsicSize.Min)
                )
            }
        }

        if (showSocks) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(colors.outlineVariant.copy(alpha = MarbleWash.FAINT))
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    // MARBLE_ONE_LANGUAGE_V281 — a control takes the control corner, and its air
                    // comes from the scale, so this row matches every other tappable strip.
                    .clip(RoundedCornerShape(MarbleRadius.CONTROL.dp))
                    .background(colors.surfaceContainer)
                    .clickable(role = Role.Button, onClick = onCopySocks)
                    .padding(
                        horizontal = MarbleSpace.TILE.dp,
                        vertical = MarbleSpace.INNER.dp
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MarbleSpace.INNER.dp)
            ) {
                MarbleRowIcon(
                    glyph = MarbleGlyph.LINK,
                    tint = colors.secondary,
                    size = 32.dp,
                    glyphSize = 18.dp
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${strings.socksProxyLabel} · 127.0.0.1:$socksPort",
                        color = colors.onSurface,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = trx("Tap to copy local SOCKS5 address"),
                        color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = strings.copyAction,
                    color = colors.primary,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.SemiBold
                    )
                )
            }
        }
    }
}

/**
 * One reading in the traffic card's single row: the number, the word. Nothing else.
 *
 * Deliberately *not* a tile, and (V283) no longer a wash either. Four bordered tiles read as
 * four destinations; four washed tiles read as four destinations with tint. Four readings
 * separated by hairlines read as one sentence — and this card is a reading, so nothing in it
 * competes with the connect control for attention. The glyph is gone for the same reason the
 * wash is: the label already says which reading it is, and a second mark beside it is the
 * redundant element the Zen brief removes.
 */
@Composable
private fun HomeReading(
    value: String,
    label: String,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .padding(horizontal = MarbleSpace.SM.dp, vertical = MarbleSpace.XS.dp),
        verticalArrangement = Arrangement.spacedBy(MarbleSpace.XS.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // MARBLE_POLISH_V282 — a rate is `faDigits("12.4 MB/s")` on a Persian page: Arabic-script
        // digits, an accented unit and a slash. The monospace face draws none of the first two, so
        // the number and its unit were assembled from two fonts. The resolver decides, per string.
        Text(
            text = value,
            color = colors.onSurface,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = FontWeight.Bold,
                fontFamily = marbleNumericFamily(value)
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        Text(
            text = label,
            color = colors.onSurfaceVariant,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}


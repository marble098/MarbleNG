package com.marbleng.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Badge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.marbleng.app.AppRepository
import com.marbleng.app.core.NotificationRoute
import com.marbleng.app.model.ConnectAction
import com.marbleng.app.model.ConnectControl
import com.marbleng.app.model.ConnectPhase
import com.marbleng.app.model.DockSlotKind
import com.marbleng.app.model.LiquidDockNotices
import com.marbleng.app.model.MapMotion
import com.marbleng.app.model.ProxyProfile
import com.marbleng.app.model.dockSlotDefaultCaption
import com.marbleng.app.model.dockSlotIndex
import com.marbleng.app.model.dockSlots
import com.marbleng.app.model.parseDockSize
import com.marbleng.app.model.parseDockSlotAccent
import com.marbleng.app.ui.theme.LocalBottomClearance
import com.marbleng.app.ui.theme.MARBLE_CHROME_FLIGHT_MS
import com.marbleng.app.ui.theme.MarbleElevation
import com.marbleng.app.ui.theme.MarbleExpressiveTheme
import com.marbleng.app.ui.theme.MarbleRadius
import com.marbleng.app.ui.theme.MarbleSpace
import com.marbleng.app.ui.theme.MarbleWash
import com.marbleng.app.ui.theme.MarbleSpec
import com.marbleng.app.ui.theme.ProvideMarbleMotion
import com.marbleng.app.ui.theme.isTrueBlack
import com.marbleng.app.ui.theme.marbleMotion
import com.marbleng.app.ui.theme.panSpec
import com.marbleng.app.ui.theme.rememberReducedMotion
import com.marbleng.app.ui.theme.settleSpec
import com.marbleng.app.ui.theme.toneColor
import kotlinx.coroutines.delay
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.roundToInt

/**
 * MARBLE_IP_IDENTITY_V251 — `CUSTOM_SLOT` is `IP`. The fourth tab is no longer a shortcut the user
 * configures; it is the page that draws every address this phone holds, in every connection state.
 * The enum constant was renamed with it so no screen can keep reading a name the product no longer
 * has.
 */
enum class MarbleRootTab {
    HOME,
    SERVERS,
    IP,
    SETTINGS
}

@Composable
fun MarbleApp(
    repo: AppRepository,
    onConnect: (ProxyProfile) -> Unit,
    onImportFile: () -> Unit,
    onContentScrollChanged: (Boolean) -> Unit = {}
) {
    ProvideMarbleLanguage(repo.settings.appLanguage) {
        ProvideMarbleTextScale(repo.settings.textScalePercent) {
            MarbleExpressiveTheme(
                themeId = repo.settings.theme,
                accentId = repo.settings.accentTheme,
                fontId = repo.settings.fontFamily,
                flatSurfaces = repo.settings.flatInterface,
                dynamicColor = repo.settings.dynamicColor,
                // MARBLE_PALETTE_STUDIO_V258 — one whole-scheme colour theme above every screen,
                // so a palette reaches the dock, the cards, the IP hero and the About page at once.
                paletteId = repo.settings.themePalette
            ) {
                // MARBLE_MAP_MOTION_V249 — one motion style, ambient, under the theme that owns the
                // colour. It sits here rather than being threaded as a parameter because every
                // surface reads it and none of them owns it: the shell pans between tabs, the pill's
                // clock rolls one digit, the dock flies out of the way, and all three have to agree
                // about how long a movement takes or the app reads as several apps.
                ProvideMarbleMotion(
                    calmMotion = repo.settings.appCalmMotion,
                    systemReducedMotion = rememberReducedMotion()
                ) {
                    MarbleRootShell(
                        repo = repo,
                        onConnect = onConnect,
                        onImportFile = onImportFile,
                        onContentScrollChanged = onContentScrollChanged
                    )
                }
            }
        }
    }
}

@Composable
private fun MarbleRootShell(
    repo: AppRepository,
    onConnect: (ProxyProfile) -> Unit,
    onImportFile: () -> Unit,
    onContentScrollChanged: (Boolean) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val settings = repo.settings

    var rememberedTab by rememberSaveable { mutableStateOf(MarbleRootTab.HOME) }
    var activeSettingsPage by rememberSaveable { mutableStateOf<SettingsDestination?>(null) }
    // MARBLE_SETTINGS_POSITION_V253 — the Settings hub's section, search and scroll live here, so
    // a title opened from the hub (or a detour to another tab) returns the reader to the exact
    // place they left, never to the top of "All".
    val settingsHubState = rememberSettingsHubState()
    var inspectingProfileId by rememberSaveable { mutableStateOf("") }
    var inspectingProfileSource by rememberSaveable { mutableStateOf("") }
    var showAddSheet by remember { mutableStateOf(false) }
    var showQrSheet by remember { mutableStateOf(false) }
    // MARBLE_EXPRESSIVE_SHELL_V241 — the bottom bar now hides while a page is scrolling, so
    // reading a long server list never happens through a strip of chrome. The pages already
    // report their scroll state; this shell is the one place that acts on it.
    var contentScrolling by remember { mutableStateOf(false) }
    // MARBLE_ABOUT_PAGE_V258 — About is its own page now, not a Settings sub-topic: it is opened
    // from the hub's top-right corner and it draws full-screen, above the tab it was opened from.
    var showAbout by rememberSaveable { mutableStateOf(false) }

    val visibleTabs = dockSlots(
        all = MarbleRootTab.entries,
        optional = MarbleRootTab.IP,
        showOptional = settings.dockSlotEnabled
    )
    val activeTab = visibleTabs[dockSlotIndex(visibleTabs, rememberedTab)]

    val detailProfile = if (inspectingProfileId.isNotBlank()) {
        repo.profile(inspectingProfileId, inspectingProfileSource)
            ?: repo.profile(inspectingProfileId)
    } else {
        null
    }

    // MARBLE_MAP_MOTION_V249 — the last page the zoom was showing. Closing the detail clears
    // `inspectingProfileId` immediately, and the zoom-out then has to draw the page it is leaving
    // for another 380 ms; without this it would draw nothing at all.
    val lastDetailProfile = remember { mutableStateOf<ProxyProfile?>(null) }
    if (detailProfile != null) {
        lastDetailProfile.value = detailProfile
    }

    // The pan's direction is read once per composition and captured, because `transitionSpec` is not
    // a composable scope and may not reach for either of these.
    val motion = marbleMotion()
    val readingRightToLeft = LocalLayoutDirection.current == LayoutDirection.Rtl

    val canNavigateBack = showAbout ||
        detailProfile != null ||
        (activeTab == MarbleRootTab.SETTINGS && activeSettingsPage != null) ||
        activeTab != MarbleRootTab.HOME

    BackHandler(enabled = canNavigateBack) {
        when {
            showAbout -> showAbout = false
            detailProfile != null -> {
                inspectingProfileId = ""
                inspectingProfileSource = ""
            }
            activeTab == MarbleRootTab.SETTINGS && activeSettingsPage != null -> {
                activeSettingsPage = null
            }
            else -> {
                rememberedTab = MarbleRootTab.HOME
            }
        }
    }

    LaunchedEffect(repo.message) {
        if (repo.message.isNotBlank()) {
            val currentMsg = repo.message
            delay(3_600L)
            if (repo.message == currentMsg) {
                repo.clearMessage()
            }
        }
    }

    // MARBLE_NOTIFICATION_COUNCIL_V231 — a tap on a notification names the page it belongs to; the
    // activity records it and this shell performs the navigation exactly once.
    LaunchedEffect(repo.pendingNotificationPage) {
        val routeId = repo.pendingNotificationPage
        if (routeId.isBlank()) return@LaunchedEffect
        repo.consumeNotificationPage()
        val route = NotificationRoute.fromId(routeId)
        inspectingProfileId = ""
        inspectingProfileSource = ""
        val destination = when (route) {
            NotificationRoute.DASHBOARD -> null
            NotificationRoute.SERVERS -> null
            NotificationRoute.NOTIFICATIONS -> SettingsDestination.NOTIFICATIONS_BG
            NotificationRoute.DIAGNOSTICS -> SettingsDestination.DIAGNOSTICS
            NotificationRoute.SUBSCRIPTIONS -> SettingsDestination.SUBSCRIPTIONS_DATA
        }
        rememberedTab = when {
            route == NotificationRoute.SERVERS -> MarbleRootTab.SERVERS
            destination == null -> MarbleRootTab.HOME
            else -> MarbleRootTab.SETTINGS
        }
        activeSettingsPage = destination
    }

    val dockBackdrop = rememberMarbleDockBackdrop()

    val reportScroll: (Boolean) -> Unit = { scrolling ->
        contentScrolling = scrolling
        onContentScrollChanged(scrolling)
    }

    val openDetail: (ProxyProfile) -> Unit = { profile ->
        inspectingProfileId = profile.id
        inspectingProfileSource = profile.subscriptionId
    }

    val openSettingsDest: (SettingsDestination) -> Unit = { dest ->
        inspectingProfileId = ""
        inspectingProfileSource = ""
        if (dest == SettingsDestination.ABOUT) {
            // The independent About page: same destination id, its own full-screen route.
            showAbout = true
        } else {
            activeSettingsPage = dest
            rememberedTab = MarbleRootTab.SETTINGS
        }
    }

    val selectTab: (MarbleRootTab) -> Unit = { chosen ->
        inspectingProfileId = ""
        inspectingProfileSource = ""
        showAbout = false
        if (chosen == MarbleRootTab.SETTINGS && activeTab == MarbleRootTab.SETTINGS) {
            activeSettingsPage = null
        }
        rememberedTab = chosen
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.surface)
    ) {
        // MARBLE_EXPRESSIVE_PAGES_V251 — one ambient light under all four tabs, drawn once here
        // rather than four times inside the screens, so the wash cannot jump when a tab changes.
        MarbleAmbientBackdrop(trueBlack = isTrueBlack(settings.theme))
        // Tablets, open foldables and wide windows get a navigation rail beside a
        // capped reading column; phones keep the overlay dock. The clearance the
        // screens and the Servers FAB float above follows the chrome.
        val wide = maxWidth >= MarbleSpec.WIDE_RAIL_MIN_WIDTH_DP.dp
        LaunchedEffect(wide, contentScrolling) {
            dockBackdrop.enabled = !wide && !contentScrolling && MarbleDockBackdrop.supported
        }
        // MARBLE_FLOATING_DOCK_V258 — the clearance the pages reserve is derived from the dock the
        // user actually configured: the rung's own height plus the gap they chose under it, with
        // `MarbleSpec.BOTTOM_BAR_CLEARANCE_DP` as the floor. Raising "distance from the bottom" can
        // therefore never push the last row of a list under the capsule.
        // MARBLE_CENTER_MORPH_STUDIO_V259 — the centre style draws a capsule that is taller than
        // the rung, so the clearance is asked of the style-aware function. Same arithmetic, one
        // taller operand: switching to the centre trigger can never bury a list's last row.
        val dockRung = com.marbleng.app.model.parseDockSize(settings.dockSize)
        val dockClearance = if (settings.homeLayout.widgetStyle.showsCenterTrigger) {
            com.marbleng.app.model.DockStudio.centerClearanceDp(
                size = dockRung,
                gapDp = settings.dockBottomGapDp
            )
        } else {
            com.marbleng.app.model.DockStudio.clearanceDp(
                size = dockRung,
                gapDp = settings.dockBottomGapDp
            )
        }
        CompositionLocalProvider(
            LocalBottomClearance provides
                (if (wide) MarbleSpec.RAIL_CLEARANCE_DP else dockClearance).dp
        ) {
            Row(modifier = Modifier.fillMaxSize()) {
                if (wide) {
                    MarbleNavigationRail(
                        repo = repo,
                        tabs = visibleTabs,
                        selected = activeTab,
                        onSelect = selectTab
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    // MARBLE_CRYSTAL_LENS_V248 — V245's recorded page layer and blurred backdrop
                    // are retired. The capsule is frosted white by its own material, not by a
                    // rasterised copy of the page: sampling and blurring the row underneath was
                    // the source of both the milky glass and the soft typography this pass fixes.
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 840.dp)
                            .then(dockBackdrop.capture())
                    ) {
                        // MARBLE_MAP_MOTION_V249 — the four tabs are places on one map, and the
                        // detail page is a zoom into one of them.
                        //
                        // Two nested `AnimatedContent`s, one per kind of travel, because they are not
                        // the same movement. A tab change *pans*: the page you leave departs in the
                        // direction you are going and the page you arrive on comes from there, both
                        // drifting part of the width and both scaling a little, so for the length of
                        // the flight the two are on screen together and the direction of travel is
                        // legible — which is what «مثل یک نقشه» asks for. Opening a server *zooms*:
                        // the detail arrives from slightly small while the map recedes behind it, so
                        // "into" is drawn instead of described.
                        //
                        // The detail target is a Boolean and the profile it draws is remembered,
                        // because during the zoom-out `detailProfile` is already null: an exit
                        // animation with nothing to draw is a blank frame where a page used to be.
                        AnimatedContent(
                            targetState = detailProfile != null,
                            transitionSpec = {
                                val duration = MapMotion.durationMs(1)
                                val arriveScale = if (targetState) {
                                    MapMotion.DETAIL_ENTER_SCALE
                                } else {
                                    MapMotion.DETAIL_EXIT_SCALE
                                }
                                val leaveScale = if (targetState) {
                                    MapMotion.DETAIL_EXIT_SCALE
                                } else {
                                    MapMotion.DETAIL_ENTER_SCALE
                                }
                                (
                                    fadeIn(motion.settleSpec(duration)) + scaleIn(
                                        animationSpec = motion.panSpec(duration),
                                        initialScale = arriveScale
                                    )
                                    ) togetherWith (
                                    fadeOut(motion.settleSpec(duration)) + scaleOut(
                                        animationSpec = motion.panSpec(duration),
                                        targetScale = leaveScale
                                    )
                                    )
                            },
                            label = "marbleDetailZoom"
                        ) { showingDetail ->
                            val detail = detailProfile ?: lastDetailProfile.value
                            if (showingDetail && detail != null) {
                                ServerDetailPage(
                                    repo = repo,
                                    profile = detail,
                                    onBack = {
                                        inspectingProfileId = ""
                                        inspectingProfileSource = ""
                                    },
                                    onConnect = onConnect
                                )
                            } else {
                                AnimatedContent(
                                    targetState = activeTab,
                                    transitionSpec = {
                                        // The direction comes from where the two tabs *are*, never
                                        // from which tabs they are, so reordering the dock cannot
                                        // reverse the motion. It is mirrored in a right-to-left
                                        // interface: in Persian the fourth tab is on the left, and a
                                        // pan that ignores the layout direction reads as travelling
                                        // backwards.
                                        val from = visibleTabs.indexOf(initialState)
                                        val to = visibleTabs.indexOf(targetState)
                                        val direction = MapMotion.mirrored(
                                            MapMotion.direction(from, to),
                                            rightToLeft = readingRightToLeft
                                        )
                                        val duration = MapMotion.durationMs(
                                            MapMotion.distance(from, to)
                                        )
                                        if (!MapMotion.travels(direction)) {
                                            // The same tab tapped again: nothing moved, so nothing
                                            // animates. A redundant tap must not play a motion that
                                            // says "something changed".
                                            fadeIn(motion.settleSpec(duration)) togetherWith
                                                fadeOut(motion.settleSpec(duration))
                                        } else {
                                            (
                                                slideInHorizontally(
                                                    motion.panSpec(duration)
                                                ) { width ->
                                                    (width * MapMotion.arrivingOffsetFraction(direction)).roundToInt()
                                                } + fadeIn(motion.settleSpec(duration)) + scaleIn(
                                                    animationSpec = motion.panSpec(duration),
                                                    initialScale = MapMotion.ARRIVING_SCALE
                                                )
                                                ) togetherWith (
                                                slideOutHorizontally(
                                                    motion.panSpec(duration)
                                                ) { width ->
                                                    (width * MapMotion.departingOffsetFraction(direction)).roundToInt()
                                                } + fadeOut(motion.settleSpec(duration)) + scaleOut(
                                                    animationSpec = motion.panSpec(duration),
                                                    targetScale = MapMotion.DEPARTING_SCALE
                                                )
                                                )
                                        }
                                    },
                                    label = "marbleTabMap"
                                ) { tab ->
                                    when (tab) {
                                        MarbleRootTab.HOME -> HomeScreen(
                                            repo = repo,
                                            onConnect = onConnect,
                                            onOpenServers = { rememberedTab = MarbleRootTab.SERVERS },
                                            onOpenServerDetail = openDetail,
                                            onOpenQrImport = { showQrSheet = true },
                                            onOpenAddSheet = { showAddSheet = true },
                                            // MARBLE_IP_IDENTITY_V251 — the Home row used to open a
                                            // bottom sheet with the same three facts the fourth tab
                                            // now draws as a whole page. One answer, one destination.
                                            onOpenIpPage = { rememberedTab = MarbleRootTab.IP },
                                            onOpenDiagnostics = { openSettingsDest(SettingsDestination.DIAGNOSTICS) },
                                            onOpenSettingsPage = openSettingsDest,
                                            onContentScrollChanged = reportScroll
                                        )

                                        MarbleRootTab.SERVERS -> ServersScreen(
                                            repo = repo,
                                            onConnect = onConnect,
                                            onOpenDetail = openDetail,
                                            onOpenAddSheet = { showAddSheet = true },
                                            onOpenQrImport = { showQrSheet = true },
                                            onContentScrollChanged = reportScroll
                                        )

                                        MarbleRootTab.IP -> IpIdentityScreen(
                                            repo = repo,
                                            onOpenDiagnostics = { openSettingsDest(SettingsDestination.DIAGNOSTICS) },
                                            onOpenSettingsPage = openSettingsDest,
                                            onContentScrollChanged = reportScroll
                                        )

                                        MarbleRootTab.SETTINGS -> SettingsScreen(
                                            repo = repo,
                                            activeDestination = activeSettingsPage,
                                            hubState = settingsHubState,
                                            onOpenDestination = { activeSettingsPage = it },
                                            onCloseDestination = { activeSettingsPage = null },
                                            onContentScrollChanged = reportScroll
                                        )
                                    }
                                }
                            }
                        }
                    }

        // MARBLE_ABOUT_PAGE_V258 — the independent About page, mounted above the whole tab map so
        // it belongs to no tab: it arrives from the Settings hub's top-right corner, covers the
        // content area, and leaves on back or on any tab press.
        androidx.compose.animation.AnimatedVisibility(
            visible = showAbout,
            enter = fadeIn(motion.settleSpec(MARBLE_CHROME_FLIGHT_MS)) + slideInVertically(
                animationSpec = motion.panSpec(MARBLE_CHROME_FLIGHT_MS)
            ) { height -> height / 6 },
            exit = fadeOut(motion.settleSpec(MARBLE_CHROME_FLIGHT_MS)) + slideOutVertically(
                animationSpec = motion.panSpec(MARBLE_CHROME_FLIGHT_MS)
            ) { height -> height / 3 },
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize().background(colors.surface)) {
                AboutScreen(
                    repo = repo,
                    onBack = { showAbout = false }
                )
            }
        }

        // Fully qualified: inside the rail Row the RowScope overload would win resolution.
        // MARBLE_LUMEN_DOCK_V256 — a running batch is not an announcement. The island's own counter
        // (`12/79 pinging…`) is the report, so the wide banner stays out of the way while
        // `inlineProgressActive` is true instead of covering the top of the page to say the same
        // number twice.
        androidx.compose.animation.AnimatedVisibility(
            visible = repo.message.isNotBlank() && !repo.inlineProgressActive,
            enter = fadeIn(motion.settleSpec(MARBLE_CHROME_FLIGHT_MS)),
            exit = fadeOut(motion.settleSpec(MARBLE_CHROME_FLIGHT_MS)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = MarbleSpace.XL.dp, vertical = MarbleSpace.SM.dp)
        ) {
            // MARBLE_EXPRESSIVE_SHELL_V241 — the transient message is a floating tonal pill
            // with one soft shadow; it used to carry the same hairline the rest of the app has
            // now lost.
            Box(
                modifier = Modifier
                    .shadow(MarbleElevation.FLOAT_DP.dp, RoundedCornerShape(MarbleRadius.TILE.dp))
                    .clip(RoundedCornerShape(MarbleRadius.TILE.dp))
                    .background(colors.surfaceContainerHigh)
                    .clickable { repo.clearMessage() }
                    .padding(horizontal = MarbleSpace.LG.dp, vertical = MarbleSpace.INNER.dp)
            ) {
                Text(
                    text = trx(repo.message),
                    color = colors.onSurface,
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (!wide) {
            // Fully qualified: inside the rail Row the RowScope overload would win resolution.
            androidx.compose.animation.AnimatedVisibility(
                visible = !contentScrolling,
                // MARBLE_MAP_MOTION_V249 — the dock flies on the app's own curve and tempo instead
                // of the framework default, so it leaves at the same speed the pages travel. The
                // argument order is deliberate: `targetOffsetY` stays first.
                enter = slideInVertically(
                    initialOffsetY = { height -> height },
                    animationSpec = motion.panSpec(MARBLE_CHROME_FLIGHT_MS)
                ) + fadeIn(motion.settleSpec(MARBLE_CHROME_FLIGHT_MS)),
                exit = slideOutVertically(targetOffsetY = { height -> height }, animationSpec = motion.panSpec(MARBLE_CHROME_FLIGHT_MS)) +
                    fadeOut(motion.settleSpec(MARBLE_CHROME_FLIGHT_MS)),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                MarbleBottomTabBar(
                    repo = repo,
                    tabs = visibleTabs,
                    selected = activeTab,
                    onSelect = selectTab,
                    onConnect = onConnect,
                    backdropSource = dockBackdrop
                )
            }
        }
                }
            }
        }
    }

    if (showAddSheet) {
        ServerAddSheet(
            repo = repo,
            onImportFile = onImportFile,
            onOpenQrImport = { showQrSheet = true },
            onDismiss = { showAddSheet = false }
        )
    }

    QrImportSourceDialogController(
        open = showQrSheet,
        repo = repo,
        onDismiss = { showQrSheet = false }
    )

    repo.availableUpdate?.let { update ->
        AppUpdateAvailableDialog(
            update = update,
            onDismiss = { repo.dismissAppUpdate() }
        )
    }
}

/**
 * The one identity both chrome bars share: which accent each destination carries, what the IP tab
 * is called and drawn as, and whether the connection state lights a dot on it.
 *
 * MARBLE_ONE_LANGUAGE_V281 — the wide rail and the bottom dock are the same navigation in two
 * shapes, and they had each grown a private copy of the same four tables: the per-tab accent, the
 * slot colour resolution, the IP tab's caption and glyph, and the state word → status dot colour.
 * Two copies of a rule is how a product ends up with a rail that says one thing and a dock that
 * says another; there is now one object, built once per composition by
 * [rememberMarbleChromeIdentity], and both bars read it.
 */
@Immutable
private class MarbleChromeIdentity(
    val ipLabel: String,
    val ipGlyph: MarbleGlyph,
    private val home: Color,
    private val servers: Color,
    private val ip: Color,
    private val settings: Color,
    val statusDot: Color?
) {
    /**
     * Each destination gets a distinct live palette role: the lens is colourful and the routes are
     * easier to scan than four identical blue marks. The same answer in both bars is the point.
     */
    fun accentFor(tab: MarbleRootTab): Color = when (tab) {
        MarbleRootTab.HOME -> home
        MarbleRootTab.SERVERS -> servers
        MarbleRootTab.IP -> ip
        MarbleRootTab.SETTINGS -> settings
    }
}

@Composable
private fun rememberMarbleChromeIdentity(repo: AppRepository): MarbleChromeIdentity {
    val colors = MaterialTheme.colorScheme
    val s = repo.settings
    val slotColor = com.marbleng.app.ui.theme.marbleDockAccent(
        palette = com.marbleng.app.model.parseMarblePalette(s.themePalette),
        primary = colors.primary,
        custom = dockSlotColor(parseDockSlotAccent(s.dockSlotAccent))
    )
    return MarbleChromeIdentity(
        // MARBLE_IP_IDENTITY_V251 — the fourth tab has a fixed name and glyph: it is the IP page,
        // not a shortcut whose identity the user picks. The slot's own colour still applies,
        // because that is appearance, not meaning.
        ipLabel = trx(dockSlotDefaultCaption(DockSlotKind.IP, "")),
        ipGlyph = MarbleGlyph.GLOBE,
        home = colors.primary,
        servers = colors.tertiary,
        ip = slotColor,
        settings = colors.secondary,
        // MARBLE_STEADY_CONNECT_V264 — a kill switch is a state the tab light must show too, and
        // MARBLE_ONE_LANGUAGE_V281 — the dot no longer keeps its own copy of the state word table:
        // ConnectControl resolves the phase and the shared verdict resolves the colour.
        statusDot = if (!s.dockSlotShowStatusBadge) {
            null
        } else {
            ConnectControl.phaseOf(repo.state)
                .takeIf { it != ConnectPhase.IDLE }
                ?.let { colors.toneColor(connectPhaseTone(it)) }
        }
    )
}

/**
 * Wide-screen chrome: a Material 3 navigation rail carrying the same tabs, slot icon /
 * accent and status badge as the dock. Labels follow the tab-labels setting; the rail
 * always shows icons.
 */
@Composable
private fun MarbleNavigationRail(
    repo: AppRepository,
    tabs: List<MarbleRootTab>,
    selected: MarbleRootTab,
    onSelect: (MarbleRootTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val strings = Tr.now
    val haptics = LocalHapticFeedback.current
    val s = repo.settings
    // MARBLE_FLOATING_DOCK_V258 — the rail is a labelled list on a wide screen whatever the dock
    // rung is: it is not a capsule, and its rows have room for a word at every size.
    val showLabels = true
    // MARBLE_IP_IDENTITY_V251 — the fourth tab has a fixed name and glyph now: it is the IP page,
    // not a shortcut whose identity the user picks. The slot's own colour still applies, because
    // that is appearance, not meaning.
    val chrome = rememberMarbleChromeIdentity(repo)
    val ipLabel = chrome.ipLabel
    val ipGlyph = chrome.ipGlyph

    NavigationRail(
        modifier = modifier,
        containerColor = colors.surfaceContainer
    ) {
        tabs.forEach { tab ->
            val isSelected = tab == selected
            val accent = chrome.accentFor(tab)
            val glyph = when (tab) {
                MarbleRootTab.HOME -> MarbleGlyph.HOME
                MarbleRootTab.SERVERS -> MarbleGlyph.SERVER
                MarbleRootTab.IP -> ipGlyph
                MarbleRootTab.SETTINGS -> MarbleGlyph.TUNERS
            }
            val label = when (tab) {
                MarbleRootTab.HOME -> strings.tabHome
                MarbleRootTab.SERVERS -> strings.tabLibrary
                MarbleRootTab.IP -> ipLabel
                MarbleRootTab.SETTINGS -> strings.tabSettings
            }
            NavigationRailItem(
                selected = isSelected,
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    onSelect(tab)
                },
                icon = {
                    BadgedBox(
                        badge = {
                            if (tab == MarbleRootTab.IP && chrome.statusDot != null) {
                                Badge(containerColor = chrome.statusDot)
                            }
                        }
                    ) {
                        MarbleGlyphIcon(
                            glyph = glyph,
                            color = if (isSelected) accent else colors.onSurfaceVariant,
                            modifier = Modifier.size(24.dp),
                            weight = if (isSelected) 1.18f else 1f,
                            fill = if (isSelected) 1f else 0f
                        )
                    }
                },
                label = if (showLabels) {
                    { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                } else {
                    null
                },
                alwaysShowLabel = true,
                colors = NavigationRailItemDefaults.colors(
                    selectedIconColor = accent,
                    selectedTextColor = accent,
                    // MARBLE_POLISH_V282 — the wide rail's selected pill was the raw
                    // `secondaryContainer` while the narrow dock has painted its selection with the
                    // tab's own `accent` for two passes. Two navigations of one product were therefore
                    // drawing the same state in two colours, and on True-black the rail's was a pale
                    // slab. It is the accent washed, exactly as the dock's own indicator is.
                    indicatorColor = accent.copy(alpha = MarbleWash.TINT)
                )
            )
        }
    }
}

/**
 * MARBLE_LUMEN_DOCK_V256 — the bottom chrome is [MarbleLumenDock]: a floating capsule with real
 * window insets and a three-rung height ladder. MARBLE_QUIET_TABS_V263 retired the expanded
 * caption; the bar is icon-only at every rung and each tab's name is its `contentDescription`.
 *
 * This function is the *adapter*, and it is deliberately thin. Everything the settings already
 * promise still holds — dock size, the floating gap, the fourth tab's own glyph and accent, the
 * connection light, the red counter — and it is translated into one [MarbleDockTab] per visible tab.
 *
 * What is new is the second half of V256: the connect control. [com.marbleng.app.model
 * .ConnectionWidgetStyle] decides which wing exists —
 *
 *  - `DOCK_ISLAND`: the status capsule on the left and the power button on the right;
 *  - `CENTER_MORPH`: the spring trigger, between the leading and trailing pairs of tabs;
 *  - `HERO_CARD`: neither, because Home still draws the large card.
 *
 * The dock owns the *place*, the wings own the *state*, and the state is resolved once here — by
 * [ConnectControl] since MARBLE_STEADY_CONNECT_V264 — so all of them agree about what "connected"
 * means, what a tap does, and which phases are pressable at all.
 */
@Composable
private fun MarbleBottomTabBar(
    repo: AppRepository,
    tabs: List<MarbleRootTab>,
    selected: MarbleRootTab,
    onSelect: (MarbleRootTab) -> Unit,
    onConnect: (ProxyProfile) -> Unit,
    modifier: Modifier = Modifier,
    backdropSource: MarbleDockBackdrop? = null
) {
    val colors = MaterialTheme.colorScheme
    val strings = Tr.now
    val s = repo.settings
    val size = parseDockSize(s.dockSize)
    // MARBLE_QUIET_TABS_V263 — the attached presentation, the icon/caption switches and the
    // caption itself are all retired. The dock draws one glyph per tab, always; the label below is
    // the tab's accessible name, not a word that opens beside the icon on a tap.
    // MARBLE_ONE_LANGUAGE_V281 — the dock and the rail now read one identity object instead of
    // each keeping its own copy of the accent table, the slot colour and the status dot.
    val chrome = rememberMarbleChromeIdentity(repo)
    val ipLabel = chrome.ipLabel
    val ipGlyph = chrome.ipGlyph

    // The red counter is a notification, so it is fed by notifications: a published update nobody
    // has dismissed, plus the findings of the last scan that are still waiting to be applied.
    val notices = LiquidDockNotices.count(
        updateAvailable = repo.availableUpdate != null,
        unappliedFindings = repo.councilReport
            ?.takeIf { !it.applied }
            ?.findings
            ?.size
            ?: 0
    )

    val dockTabs = tabs.map { tab ->
        MarbleDockTab(
            key = tab.name,
            label = when (tab) {
                MarbleRootTab.HOME -> strings.tabHome
                MarbleRootTab.SERVERS -> strings.tabLibrary
                MarbleRootTab.IP -> ipLabel
                MarbleRootTab.SETTINGS -> strings.tabSettings
            },
            glyph = when (tab) {
                MarbleRootTab.HOME -> MarbleGlyph.HOME
                MarbleRootTab.SERVERS -> MarbleGlyph.SERVER
                MarbleRootTab.IP -> ipGlyph
                MarbleRootTab.SETTINGS -> MarbleGlyph.TUNERS
            },
            accent = chrome.accentFor(tab),
            badgeCount = if (tab == MarbleRootTab.SETTINGS) notices else 0,
            statusDot = if (tab == MarbleRootTab.IP) chrome.statusDot else null
        )
    }

    val style = s.homeLayout.widgetStyle
    // MARBLE_STEADY_CONNECT_V264 — one phase for all three controls, including the kill-switch
    // state the old adapter had no word for. Nothing here decides a verb on its own.
    val phase = ConnectControl.phaseOf(repo.state)
    val connected = phase == ConnectPhase.CONNECTED
    val connection = DockConnectionState(
        connected = connected,
        connecting = phase == ConnectPhase.CONNECTING,
        disconnecting = phase == ConnectPhase.DISCONNECTING,
        blocked = phase == ConnectPhase.BLOCKED,
        // While the tunnel is up the live RTT is the honest number; before that it is the last
        // measurement of the route the pill would connect to.
        latencyMs = if (connected) repo.livePingMs else repo.selectedPingMs,
        pingState = if (connected) repo.connectionPingState else repo.selectedPingState,
        probing = repo.probeActive,
        probeDone = repo.probeDone,
        probeTotal = repo.probeTotal
    )

    // The verb is read from the repository *at press time*, so a fast state change cannot leave a
    // stale "connect" lambda in a button that is already dialling. This is the same table the three
    // controls use for their tone, glyph, label and enabled state.
    val toggle: () -> Unit = {
        when (ConnectControl.actionOf(ConnectControl.phaseOf(repo.state))) {
            ConnectAction.CONNECT -> repo.reconnectLastOrAuto(onConnect)
            ConnectAction.CANCEL,
            ConnectAction.DISCONNECT,
            ConnectAction.RESET -> repo.stopVpn()
            ConnectAction.NONE -> Unit
        }
    }
    // One tap on the island is one measurement of the route that is or would be carrying traffic;
    // while a batch is already running the same tap means "stop counting".
    val ping: () -> Unit = {
        if (repo.probeActive || repo.probeCancelling) repo.cancelProbes() else repo.measureHomePing()
    }

    val island: (@Composable RowScope.() -> Unit)? = if (style.showsDockPower) {
        {
            MarbleConnectionIslandCapsule(
                state = connection,
                size = size,
                onClick = ping,
                modifier = Modifier.padding(end = MarbleSpace.XS.dp)
            )
        }
    } else {
        null
    }
    val power: (@Composable RowScope.() -> Unit)? = if (style.showsDockPower) {
        {
            MarbleDockPowerButton(
                state = connection,
                size = size,
                onToggle = toggle,
                modifier = Modifier.padding(start = MarbleSpace.XS.dp)
            )
        }
    } else {
        null
    }
    val trigger: (@Composable () -> Unit)? = if (style.showsCenterTrigger) {
        {
            MarbleCenterSpringTrigger(
                state = connection,
                size = size,
                onToggle = toggle,
                onPing = ping
            )
        }
    } else {
        null
    }

    MarbleLumenDock(
        tabs = dockTabs,
        selectedIndex = tabs.indexOf(selected).coerceAtLeast(0),
        onSelect = { index -> tabs.getOrNull(index)?.let(onSelect) },
        modifier = modifier,
        size = size,
        bottomGap = com.marbleng.app.model.DockStudio.bottomGapDp(s.dockBottomGapDp).dp,
        // MARBLE_CENTER_MORPH_STUDIO_V259 — the centre style's capsule is the taller one; the other
        // two keep the rung they have always drawn.
        centerProud = style.showsCenterTrigger,
        leading = island,
        center = trigger,
        trailing = power,
        backdropSource = backdropSource
    )
}

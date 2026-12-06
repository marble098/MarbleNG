@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.marbleng.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.dp
import com.marbleng.app.AppRepository
import com.marbleng.app.core.PendingServerRemoval
import com.marbleng.app.core.PingReadout
import com.marbleng.app.core.QrCode
import com.marbleng.app.core.ServersAtlas
import com.marbleng.app.core.ServersDeck
import com.marbleng.app.core.ServersFilter
import com.marbleng.app.core.ServersFilterChip
import com.marbleng.app.core.ServersLibraryCard
import com.marbleng.app.core.ServersQuery
import com.marbleng.app.core.ServersRowSurface
import com.marbleng.app.core.ServersSelection
import com.marbleng.app.core.ServersUndo
import com.marbleng.app.core.activeFilterChips
import com.marbleng.app.core.libraryCards
import com.marbleng.app.core.pingBars
import com.marbleng.app.core.pingReadout
import com.marbleng.app.core.protocolChip
import com.marbleng.app.model.BenchmarkResult
import com.marbleng.app.model.HomeHeroStudio
import com.marbleng.app.model.NodeSortMode
import com.marbleng.app.model.PlanStatus
import com.marbleng.app.model.ProbeState
import com.marbleng.app.model.ProxyProfile
import com.marbleng.app.model.ServerHealth
import com.marbleng.app.model.ServerMenuAction
import com.marbleng.app.model.Subscription
import com.marbleng.app.model.serverHealthOf
import com.marbleng.app.ui.theme.MarbleElevation
import com.marbleng.app.ui.theme.MarbleMeasure
import com.marbleng.app.ui.theme.MarbleRadius
import com.marbleng.app.ui.theme.MarbleSelectionRung
import com.marbleng.app.ui.theme.MarbleSpace
import com.marbleng.app.ui.theme.MarbleSpec
import com.marbleng.app.ui.theme.MarbleTheme
import com.marbleng.app.ui.theme.MarbleVeil
import com.marbleng.app.ui.theme.MarbleWash
import com.marbleng.app.ui.theme.onSuccessContainer
import com.marbleng.app.ui.theme.success
import com.marbleng.app.ui.theme.successContainer
import com.marbleng.app.ui.theme.toneColor
import com.marbleng.app.ui.theme.warning
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.selected
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

internal data class ServerGroupBucket(
    val id: String,
    val title: String,
    val subscription: Subscription?,
    val profiles: List<ProxyProfile>,
    val countryCode: String = ""
)

/**
 * MARBLE_SERVERS_ATLAS_V244 — the Servers page is an atlas: libraries, places, and one live route.
 *
 * V243 emptied the page until it was a list of servers. The twelve-seat design council that
 * reviewed it found the list honest and anonymous: twelve identical rows, a country the app had
 * already measured living in a settings page, a subscription you could only change through a
 * filter sheet, two "add" affordances, and a live-tunnel card louder than the servers the page
 * exists to choose between. V244 draws the library and the map:
 *
 * 1. one header line: the title, the measured library line ("32 servers · 12 located"), one
 *    test action and one **Add** pill — the floating add button is gone;
 * 2. the live route as a single strip (flag, name, live ping, one stop target) while a tunnel is
 *    up or connecting — never a full-width Disconnect competing with Home;
 * 3. one search line, with a sort menu and the filter sheet one tap apart;
 * 4. the **sources rail**: every subscription as a card with its plan, its node count and its
 *    measured flag cluster, one tap to switch, one sheet to manage;
 * 5. quiet section labels (flag, name, count, one overflow) only when the page really has more
 *    than one section, and only when a section is not folded;
 * 6. compact rows that wear their **measured flag** (or the protocol monogram before the sweep
 *    answers), the country and transport line, a reserved ping column and one 48dp overflow.
 *
 * The row arithmetic, the flag cluster, the plan bar, the sources model and the row's own
 * subtitle are pure functions in [ServersAtlas]; the ping levels, the transport line, the
 * selection roster and the undo window stay in [ServersDeck]. This file only draws their answers.
 */
@Composable
fun ServersScreen(
    repo: AppRepository,
    onConnect: (ProxyProfile) -> Unit,
    onOpenDetail: (ProxyProfile) -> Unit,
    onOpenAddSheet: () -> Unit,
    onOpenQrImport: () -> Unit,
    onContentScrollChanged: (Boolean) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val strings = Tr.now
    val settings = repo.settings
    val clipboard = LocalClipboardManager.current
    val listState = rememberLazyListState()
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(listState.isScrollInProgress) {
        onContentScrollChanged(listState.isScrollInProgress)
    }

    var searchQuery by rememberSaveable { mutableStateOf("") }
    var filterSheetOpen by remember { mutableStateOf(false) }
    // MARBLE_SERVER_BUBBLE_V256 — which row's bubble is open, by id. A sheet needed the profile
    // itself; a bubble anchored in the row needs only to know which row asked.
    var actionMenuId by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<ProxyProfile?>(null) }
    var renameDraft by remember { mutableStateOf("") }
    var moveTarget by remember { mutableStateOf<ProxyProfile?>(null) }
    var qrShareTarget by remember { mutableStateOf<ProxyProfile?>(null) }
    var deleteTarget by remember { mutableStateOf<ProxyProfile?>(null) }
    var batchDeleteTargets by remember { mutableStateOf<List<ProxyProfile>>(emptyList()) }
    var editSubscription by remember { mutableStateOf<Subscription?>(null) }
    var editSubName by remember { mutableStateOf("") }
    var editSubUrl by remember { mutableStateOf("") }
    var deleteSubscription by remember { mutableStateOf<Subscription?>(null) }
    var collapsedGroups by rememberSaveable { mutableStateOf(emptySet<String>()) }
    var openGroupMenu by remember { mutableStateOf("") }
    var selection by remember { mutableStateOf(emptySet<String>()) }
    var pendingRemoval by remember { mutableStateOf<PendingServerRemoval?>(null) }
    var librarySheetOpen by remember { mutableStateOf(false) }

    BackHandler(enabled = selection.isNotEmpty()) { selection = emptySet() }
    // V244 — the flags are the page's identity, so the sweep starts when the page opens instead
    // of waiting for a connect, a refresh or a trip to Settings. It is the same idempotent
    // repository sweep the rest of the app triggers; only the queue is empty is a no-op.
    LaunchedEffect(repo) { repo.ensureServerLocations() }

    val pasteFromClipboard: () -> Unit = {
        val raw = clipboard.getText()?.text?.trim().orEmpty()
        if (raw.isBlank()) {
            repo.setRuntimeMessage(strings.clipboardNothingFound)
        } else {
            repo.importClipboard(raw, repo.intakeTargetOrManual(repo.librarySourceFilter))
        }
    }

    val benchmarks = repo.benchmarks.associateBy { it.profileId }
    // One clock for every plan line on this page so a subscription's quota and its remaining
    // days are read against the same instant.
    val nowMs = remember { System.currentTimeMillis() }
    val filter = ServersFilter(
        query = searchQuery,
        protocol = settings.serversProtocolFilter,
        sourceId = repo.librarySourceFilter,
        onlyReachable = settings.serversOnlyReachable,
        maxPingMs = settings.serversMaxPingMs,
        groupByCountry = settings.serversGroupByCountry
    )
    val allProfiles = repo.libraryProfiles
    val hiddenIds = ServersUndo.hiddenIds(pendingRemoval)
    val visibleProfiles = ServersQuery.sort(
        profiles = ServersQuery.visible(allProfiles, filter, benchmarks)
            .filterNot { it.id in hiddenIds },
        mode = settings.nodeSortMode,
        reverse = settings.nodeSortReverse,
        benchmarks = benchmarks
    )
    val protocolTallies = ServersQuery.protocolTallies(
        allProfiles.filter { filter.sourceId == "all" || it.subscriptionId == filter.sourceId }
    )
    val sourceName = repo.subscriptions.firstOrNull { it.id == repo.librarySourceFilter }?.name
        ?: if (repo.librarySourceFilter == "manual") strings.homeManualGroup else null
    val filterChips: List<ServersFilterChip> = activeFilterChips(
        filter = filter,
        sourceName = sourceName,
        reversed = settings.nodeSortReverse
    )

    val groups: List<ServerGroupBucket> = if (settings.serversGroupByCountry) {
        ServersQuery.groupByCountry(visibleProfiles).map { bucket ->
            ServerGroupBucket(
                id = "country:${bucket.country.code.ifBlank { "other" }}",
                title = bucket.country.name,
                subscription = null,
                profiles = bucket.profiles,
                countryCode = bucket.country.code
            )
        }
    } else {
        buildList {
            repo.subscriptions.forEach { sub ->
                val nodes = visibleProfiles.filter { it.subscriptionId == sub.id }
                if (nodes.isNotEmpty()) {
                    add(ServerGroupBucket(id = sub.id, title = sub.name, subscription = sub, profiles = nodes))
                }
            }
            val manualNodes = visibleProfiles.filter { it.subscriptionId == "manual" }
            if (manualNodes.isNotEmpty()) {
                add(
                    ServerGroupBucket(
                        id = "manual",
                        title = strings.homeManualGroup,
                        subscription = null,
                        profiles = manualNodes
                    )
                )
            }
        }
    }
    val showGroupHeaders = ServersDeck.showsGroupHeaders(groups.size)
    // V244 — one rail model, consumed by the rail and by the sources sheet, so the two can never
    // disagree about what a library is called or how many servers it holds.
    val sourceCards = libraryCards(
        subscriptions = repo.subscriptions,
        profiles = allProfiles,
        countryCodeOf = { profile -> repo.serverLocation(profile).code },
        allTitle = trx("All sources"),
        manualTitle = strings.homeManualGroup
    )
    val activeRoute = repo.profile(repo.activeProfileId)
    val routeLive = repo.state == "CONNECTED" || repo.state == "CONNECTING" || repo.state == "DISCONNECTING"

    // Resolved in the composition: the connect lambda is not a composable context.
    val pingBusyLabel = trx("Wait until ping finishes before changing server")

    val selectOrConnect: (ProxyProfile) -> Unit = { profile ->
        if (repo.probeActive || repo.probeCancelling) {
            repo.setRuntimeMessage(pingBusyLabel)
        } else if (repo.state == "CONNECTED" || repo.state == "CONNECTING") {
            onConnect(profile)
        } else {
            repo.selectProfile(profile)
        }
    }

    // MARBLE_SERVER_BUBBLE_V256 — the six verbs, in one place. Every branch closes the bubble
    // first, because a menu that is still open behind the dialog it just asked for is a menu the
    // reader has to dismiss twice.
    val copiedConfigNotice = trx("Config copied")
    fun runServerMenu(profile: ProxyProfile, action: ServerMenuAction) {
        actionMenuId = ""
        when (action) {
            ServerMenuAction.EDIT -> {
                renameDraft = cleanServerName(profile.name)
                renameTarget = profile
            }
            ServerMenuAction.PING -> repo.pingProfiles(
                profiles = listOf(profile),
                scopeLabel = cleanServerName(profile.name),
                scopeId = profile.subscriptionId
            )
            ServerMenuAction.COPY_LINK -> {
                val payload = profile.raw.ifBlank { profile.configJson }
                clipboard.setText(AnnotatedString(payload))
                repo.setRuntimeMessage(copiedConfigNotice)
            }
            ServerMenuAction.EXPORT_QR -> qrShareTarget = profile
            ServerMenuAction.MOVE_TO_GROUP -> moveTarget = profile
            ServerMenuAction.DELETE -> deleteTarget = profile
        }
    }

    // Copy resolved once, in the composition, so the coroutine below never needs a composable
    // call from a non-composable context.
    val undoLabel = trx("Undo")
    val removedLabel = trx("removed")
    val selectionScopeLabel = trx("Selected servers")

    /**
     * MARBLE_SERVERS_DECK_V243 — a swipe delete is a promise, not a fact. The row leaves the page
     * at once, the snackbar holds the truth for [ServersDeck.UNDO_WINDOW_MS], and only the end of
     * that window calls the repository. Undo simply drops the pending removal.
     */
    fun settlePendingRemoval(commit: Boolean) {
        val entry = pendingRemoval ?: return
        pendingRemoval = null
        if (commit) repo.removeProfile(entry.profileId, entry.subscriptionId)
    }

    fun scheduleRemoval(profile: ProxyProfile) {
        settlePendingRemoval(commit = true)
        val entry = ServersUndo.schedule(profile, System.currentTimeMillis())
        pendingRemoval = entry
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        scope.launch {
            val result = snackbarHostState.showSnackbar(
                message = "${cleanServerName(profile.name)} · $removedLabel",
                actionLabel = undoLabel,
                withDismissAction = true,
                duration = SnackbarDuration.Short
            )
            val current = pendingRemoval
            if (current != null && current.profileId == entry.profileId) {
                pendingRemoval = null
                if (result != SnackbarResult.ActionPerformed) {
                    repo.removeProfile(current.profileId, current.subscriptionId)
                }
            }
        }
    }

    val visibleIds = visibleProfiles.map { it.id }
    val selectedProfiles = visibleProfiles.filter { it.id in selection }

    Box(modifier = Modifier.fillMaxSize()) {
        PullToRefreshBox(
            isRefreshing = repo.busy,
            onRefresh = {
                if (!repo.busy) {
                    if (repo.subscriptions.isNotEmpty()) {
                        repo.refreshAll()
                    } else {
                        // MARBLE_SERVERS_ATLAS_V253 — a manual-only library has nothing to
                        // refetch; the one honest thing a refresh can do is measure the flags
                        // again, so the gesture always answers.
                        repo.ensureServerLocations(force = true)
                    }
                }
            },
            modifier = Modifier
                .fillMaxSize()
                // MARBLE_EXPRESSIVE_PAGES_V251 — the shell's ambient light is this page's ground.
                .statusBarsPadding()
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = MarbleSpec.SCREEN_HORIZONTAL_PADDING_DP.dp,
                    end = MarbleSpec.SCREEN_HORIZONTAL_PADDING_DP.dp,
                    top = MarbleSpace.XS.dp,
                    // V244 — the extended "Add" FAB is gone: adding is the header's pill and the
                    // empty state's primary action. The list no longer pays the whole
                    // ServersDeck.FAB_CLEARANCE_DP for a button that was never over it.
                    bottom = MarbleTheme.bottomClearance + 12.dp
                ),
                // One 8dp rhythm for the page: enough separation to distinguish tonal surfaces,
                // still compact enough that the server list remains the page's main content.
                verticalArrangement = Arrangement.spacedBy(MarbleSpace.SM.dp)
            ) {

                item(key = "servers-header") {
                    val located = repo.serverLocationSummary()
                    val locatedCount = located.first
                    val libraryCount = allProfiles.size
                    val headerSubtitle = when {
                        repo.serverLocationScanning ->
                            "${trx("Scanning flags")} · ${faDigits("$locatedCount/$libraryCount")}"

                        ServersAtlas.showsLocationNotice(locatedCount) ->
                            "${faDigits("$libraryCount")} ${strings.serversUnit} · " +
                                "${faDigits("$locatedCount")} ${trx("located")}"

                        else -> "${faDigits("$libraryCount")} ${strings.serversUnit}"
                    }
                    MarbleLargeHeader(
                        title = strings.serversTitle,
                        subtitle = headerSubtitle,
                        collapseFraction = collapseFractionOf(
                            firstVisibleItemIndex = listState.firstVisibleItemIndex,
                            firstVisibleItemScrollOffset = listState.firstVisibleItemScrollOffset
                        )
                    ) {
                        // MARBLE_ONE_SELECTOR_V285 — the header carries *one* control now: Add.
                        //
                        // It used to carry the sources-sheet button as well, badged when a source was
                        // chosen. That badge was the third place on this page shaped like "pick a
                        // subscription": the reader counted the header button, the source row under
                        // the search field, and the manager sheet's cards, and reported three
                        // selectors. Selection is now one control (the source row, which owns the
                        // manager too); the header keeps the verb that has no other home.
                        AddServerPill(onClick = onOpenAddSheet)
                    }
                }

                // V244 — the live route is the first answer on the page, not a card the reader
                // has to scroll past a filter rail to find.
                if (routeLive && activeRoute != null) {
                    item(key = "servers-active-route") {
                        ActiveServerCard(
                            repo = repo,
                            profile = activeRoute,
                            state = repo.state,
                            onInspect = { onOpenDetail(activeRoute) },
                            onDisconnect = { repo.stopVpn() }
                        )
                    }
                }

                // MARBLE_SERVERS_SELECTOR_V282 — one search line and one filter target, and each of
                // them is now exactly one thing: the field takes the rest of the width, and the
                // filter is badged only when something is actually narrowing the list.
                item(key = "servers-toolbar") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = MarbleSpace.HAIR.dp, bottom = MarbleSpace.XS.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(MarbleSpace.SM.dp)
                    ) {
                        MarbleSearchField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = strings.searchServersHint,
                            modifier = Modifier.weight(1f)
                        )
                        // MARBLE_SERVERS_SELECTOR_V282 — the toolbar is search plus *one* verb.
                        //
                        // V244/V256 put search, a mystery polygon (Auto-Select) and a filter icon on
                        // this line and nothing else, so the only way to measure a library without
                        // connecting was two taps inside Sort & Filter. V282's first draft fixed it
                        // by adding a third control and squeezing the search field to 96dp on a
                        // 360dp phone — replacing one cramped row with another. The sweep is a
                        // *labelled* pill now, and it lives where the list starts speaking in
                        // measurements instead of in the header: see `servers-test-strip` below.
                        val filtersActive = filterChips.isNotEmpty()
                        MarbleIconButton(
                            glyph = MarbleGlyph.FILTER,
                            motif = if (filtersActive) {
                                MarbleExpressiveMotif.SUNNY
                            } else {
                                MarbleExpressiveMotif.PENTAGON
                            },
                            containerColor = if (filtersActive) {
                                colors.tertiaryContainer
                            } else {
                                colors.surfaceContainerHigh
                            },
                            tint = if (filtersActive) {
                                colors.onTertiaryContainer
                            } else {
                                colors.onSurfaceVariant
                            },
                            contentDescription = trx("Sort & Filter"),
                            onClick = { filterSheetOpen = true }
                        )
                    }
                }

                // One always-visible source control. The Sources sheet is now management-only.
                if (sourceCards.size > 1) {
                    item(key = "servers-source-picker") {
                        ServersSourcePicker(
                            cards = sourceCards,
                            selectedSourceId = repo.librarySourceFilter,
                            mode = settings.serversSourcePickerMode,
                            nowMs = nowMs,
                            onSelect = repo::selectLibrarySource,
                            onManage = { librarySheetOpen = true }
                        )
                    }
                }

                // The page's own verb, on its own line, in the width it needs: a 48dp pill that says
                // **Test all**, counts `12/79` while it runs, and turns into **Stop** under the thumb.
                // Its hold is Auto-Select. Nothing else on the page measures without connecting.
                item(key = "servers-test-strip") {
                    ServersTestPill(
                        probing = repo.probeActive || repo.probeCancelling,
                        done = repo.probeDone,
                        total = repo.probeTotal,
                        enabled = allProfiles.isNotEmpty(),
                        onClick = {
                            if (repo.probeActive || repo.probeCancelling) {
                                repo.cancelProbes()
                            } else {
                                repo.testSource(repo.librarySourceFilter)
                            }
                        },
                        onAutoSelect = {
                            if (repo.probeActive || repo.probeCancelling) {
                                repo.cancelProbes()
                            } else {
                                // MARBLE_MAGIC_CONNECT_V286 — the hold is the same flow as the
                                // button below, not a second implementation of it.
                                repo.magicConnect(onConnect)
                            }
                        }
                    )
                }

                // MARBLE_MAGIC_CONNECT_V286 — the reader's own ask, on its own line: rank the whole
                // library and connect to the winner in one tap. It sits directly under "Test all"
                // because the two verbs are the page's pair — measure everything, or measure and
                // connect — and it names its job while it runs instead of leaving the reader to
                // guess whether the tap did anything.
                item(key = "servers-magic-connect") {
                    MarbleMagicConnectButton(
                        onClick = { repo.magicConnect(onConnect) },
                        busy = repo.magicConnectInFlight,
                        connecting = repo.state == "CONNECTING",
                        enabled = allProfiles.isNotEmpty() &&
                            !repo.probeActive && !repo.probeCancelling,
                        modifier = Modifier.fillMaxWidth(),
                        // Its own tag: two doors to one flow still need two handles, or a UI test
                        // that finds "magic-connect" cannot say *which* page it found.
                        tag = "servers-magic-connect"
                    )
                }

                if (ServersDeck.showsFilterStrip(filterChips.size)) {
                    item(key = "servers-active-filters") {
                        MarbleChipStrip {
                            filterChips.forEach { chip ->
                                MarblePillChip(
                                    label = trx(chip.label),
                                    selected = true,
                                    accent = colors.warning,
                                    onClick = { clearFilterChip(repo, settings, chip) }
                                )
                            }
                            MarblePillChip(
                                label = trx("Reset Filters"),
                                selected = false,
                                onClick = {
                                    resetServersFilters(repo, settings) { searchQuery = "" }
                                }
                            )
                        }
                    }
                }

                // MARBLE_SERVERS_DECLUTTER_V256 — the horizontal Sources rail is retired.
                //
                // It was four "cards" (All sources, Manual, and one per subscription) drawn above
                // the list, roughly a third of a phone's viewport deep, and it answered a question
                // the list already answers: every server row carries its group header, and the
                // header's first action opens the *sheet* of libraries when the reader really wants
                // to switch. What replaced it is one circular target in the search row — measure
                // the whole library and connect to the winner — which is the only thing the rail
                // was ever in front of.
                //
                // MARBLE_LUMEN_DOCK_V256 — with a connection widget in the dock, a running batch is
                // reported there (`12/79 pinging…` on the island, or in the centre trigger's
                // tooltip). This card is the fallback for readers who kept Home's hero card, where
                // nothing else is counting.
                val showsDockProgress = settings.homeLayout.widgetStyle.showsDockPower ||
                    settings.homeLayout.widgetStyle.showsCenterTrigger
                if ((repo.probeActive || repo.probeCancelling) && !showsDockProgress) {
                    item(key = "servers-probe-progress") {
                        val total = repo.probeTotal.coerceAtLeast(1)
                        val done = repo.probeDone.coerceIn(0, total)
                        MarbleCard(contentPadding = PaddingValues(MarbleSpace.LG.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(MarbleSpace.MD.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    MarbleRowIcon(glyph = MarbleGlyph.GAUGE, tint = colors.success)
                                    Column {
                                        Text(
                                            text = "${trx("Testing servers")} (${faDigits("$done / $total")})",
                                            color = colors.onSurface,
                                            style = MaterialTheme.typography.titleMedium
                                        )
                                        Text(
                                            text = repo.probeCurrentName.ifBlank { strings.measuring },
                                            color = colors.onSurfaceVariant,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                MarbleButton(
                                    label = strings.cancel,
                                    onClick = { repo.cancelProbes() },
                                    style = MarbleButtonStyle.DESTRUCTIVE,
                                    compact = true
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            Box(
                                modifier = Modifier.fillMaxWidth(),
                                contentAlignment = Alignment.Center
                            ) {
                                // MARBLE_EXPRESSIVE_WAVE_V272 — one wave, exactly this frame:
                                // not less than it, not more than it.
                                MarbleWaveProgressIndicator(
                                    progress = { done.toFloat() / total.toFloat() },
                                    color = colors.success,
                                    trackColor = colors.surfaceContainer
                                )
                            }
                        }
                    }
                }

                if (allProfiles.isEmpty()) {
                    item(key = "servers-empty") {
                        MarbleEmptyState(
                            title = strings.noServersTitle,
                            body = strings.noServersBody,
                            glyph = MarbleGlyph.SERVER,
                            tint = colors.primary,
                            action = {
                                MarbleButton(
                                    label = trx("Add Server or Subscription"),
                                    glyph = MarbleGlyph.PLUS,
                                    onClick = onOpenAddSheet,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(MarbleSpace.INNER.dp)
                                ) {
                                    MarbleButton(
                                        label = strings.pasteShortcut,
                                        glyph = MarbleGlyph.COPY,
                                        style = MarbleButtonStyle.TINTED,
                                        onClick = pasteFromClipboard,
                                        modifier = Modifier.weight(1f)
                                    )
                                    MarbleButton(
                                        label = strings.qrShortcut,
                                        glyph = MarbleGlyph.QR,
                                        style = MarbleButtonStyle.TINTED,
                                        onClick = onOpenQrImport,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        )
                    }
                } else if (visibleProfiles.isEmpty()) {
                    item(key = "servers-filtered-empty") {
                        MarbleEmptyState(
                            title = trx("No matching servers"),
                            body = trx("Clear your search or filters to view all saved servers."),
                            glyph = MarbleGlyph.SEARCH,
                            tint = colors.secondary,
                            action = {
                                MarbleButton(
                                    label = trx("Reset Filters"),
                                    style = MarbleButtonStyle.TINTED,
                                    onClick = {
                                        resetServersFilters(repo, settings) { searchQuery = "" }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        )
                    }
                } else {
                    val pendingDeleteId = deleteTarget?.id ?: pendingRemoval?.profileId.orEmpty()
                    groups.forEach { bucket ->
                        val isCollapsed = bucket.id in collapsedGroups
                        if (showGroupHeaders) {
                            item(key = "group-header-${bucket.id}") {
                                ServerGroupHeader(
                                    bucket = bucket,
                                    collapsed = isCollapsed,
                                    busy = repo.busy,
                                    probeActive = repo.probeActive,
                                    // The header's test target may only show progress while this
                                    // group is the one being measured, so it is told *which* name
                                    // the sweep is on. A name is unique inside the library, and it
                                    // is the only per-row identity the probe publishes.
                                    sweeping = repo.probeActive && bucket.profiles.any { profile ->
                                        profile.name.equals(repo.probeCurrentName, ignoreCase = true)
                                    },
                                    menuOpen = openGroupMenu == bucket.id,
                                    onMenuOpenChange = { open ->
                                        openGroupMenu = if (open) bucket.id else ""
                                    },
                                    onToggleCollapse = {
                                        collapsedGroups = if (isCollapsed) {
                                            collapsedGroups - bucket.id
                                        } else {
                                            collapsedGroups + bucket.id
                                        }
                                    },
                                    onRefresh = { repo.refresh(bucket.id) },
                                    onPing = { repo.testSource(bucket.id) },
                                    onEdit = bucket.subscription?.let { sub ->
                                        val openGroupEditor: () -> Unit = {
                                            openGroupMenu = ""
                                            editSubscription = sub
                                            editSubName = sub.name
                                            editSubUrl = sub.url
                                        }
                                        openGroupEditor
                                    },
                                    nowMs = nowMs
                                )
                            }
                        }
                        if (!isCollapsed || !showGroupHeaders) {
                            items(
                                items = bucket.profiles,
                                key = { profile -> profile.id }
                            ) { profile ->
                                val country = repo.serverLocation(profile)
                                ServerRowItem(
                                    profile = profile,
                                    countryCode = country.code.takeIf { country.isKnown },
                                    countryName = country.name.takeIf { country.isKnown }.orEmpty(),
                                    active = repo.isActiveProfile(profile),
                                    selected = repo.isSelectedProfile(profile),
                                    result = benchmarks[profile.id],
                                    probeState = repo.probeStateOf(profile.id),
                                    swipeEnabled = !repo.probeActive &&
                                        !repo.probeCancelling &&
                                        selection.isEmpty(),
                                    pendingDelete = pendingDeleteId == profile.id,
                                    selectionMode = selection.isNotEmpty(),
                                    checked = profile.id in selection,
                                    onClick = { selectOrConnect(profile) },
                                    onMore = { actionMenuId = profile.id },
                                    menuExpanded = actionMenuId == profile.id,
                                    onMenuExpandedChange = { open ->
                                        if (!open) actionMenuId = ""
                                    },
                                    onMenuAction = { action -> runServerMenu(profile, action) },
                                    onPing = {
                                        runServerMenu(profile, ServerMenuAction.PING)
                                    },
                                    onLongPress = {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        selection = ServersSelection.toggle(selection, profile.id)
                                    },
                                    onSwipeDelete = { scheduleRemoval(profile) }
                                )
                            }
                        }
                    }
                }
            }
        }

        // V244 — the multi-select roster floats at the BOTTOM now. At the top it sat on the
        // search line (the one control a long-press never needs), and the thumb that started a
        // selection is already at the bottom of the screen.
        AnimatedVisibility(
            visible = selection.isNotEmpty(),
            enter = fadeIn() + slideInVertically(initialOffsetY = { it }),
            exit = fadeOut() + slideOutVertically(targetOffsetY = { it }),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(
                    start = MarbleSpace.LG.dp,
                    end = MarbleSpace.LG.dp,
                    bottom = MarbleTheme.bottomClearance + 8.dp
                )
        ) {
            SelectionBar(
                count = selection.size,
                allSelected = ServersSelection.allSelected(selection, visibleIds),
                onToggleAll = { selection = ServersSelection.toggleAll(selection, visibleIds) },
                onPing = {
                    if (selectedProfiles.isNotEmpty()) {
                        repo.pingProfiles(
                            profiles = selectedProfiles,
                            scopeLabel = selectionScopeLabel,
                            scopeId = "selection"
                        )
                    }
                    selection = emptySet()
                },
                onDelete = { batchDeleteTargets = selectedProfiles },
                onClose = { selection = emptySet() }
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(
                    start = MarbleSpace.LG.dp,
                    end = MarbleSpace.LG.dp,
                    bottom = MarbleTheme.bottomClearance + 76.dp
                )
        )
    }

    if (filterSheetOpen) {
        ServersFilterSheet(
            repo = repo,
            protocolTallies = protocolTallies,
            onClearSearch = { searchQuery = "" },
            onDismiss = { filterSheetOpen = false }
        )
    }

    // V244 — the sources sheet: one place to see every library as a library (name, node count,
    // plan usage, measured flags) instead of a row of chips inside the filter sheet.
    if (librarySheetOpen) {
        ServersLibrarySheet(
            cards = sourceCards,
            selectedId = repo.librarySourceFilter,
            busy = repo.busy,
            refreshingSources = repo.refreshingSources,
            scanning = repo.serverLocationScanning,
            located = repo.serverLocationSummary().first,
            total = allProfiles.size,
            onManageSubscription = { sub ->
                librarySheetOpen = false
                editSubscription = sub
                editSubName = sub.name
                editSubUrl = sub.url
            },
            onRefreshSource = { subId -> repo.refresh(subId) },
            onRefreshAll = { if (!repo.busy) repo.refreshAll() },
            onScanFlags = { repo.ensureServerLocations(force = true) },
            onAddSubscription = { name, url -> repo.addSubscription(name, url) },
            onAdd = {
                librarySheetOpen = false
                onOpenAddSheet()
            },
            // MARBLE_SERVERS_SELECTOR_V282 — the sheet's own verbs: measure the chosen source
            // without connecting (the sheet stays open, so the reader watches the pings land) and
            // add one server *into* the chosen source instead of into the manual bucket.
            onPingSource = { sourceId -> repo.testSource(sourceId) },
            sweepActive = repo.probeActive || repo.probeCancelling,
            onAddServerToSource = { sourceId ->
                // The intake sheet adds into whichever library is current, so the sheet hands the
                // choice over before it closes and the new node lands in the source that was picked
                // instead of in the manual bucket.
                repo.selectLibrarySource(sourceId)
                librarySheetOpen = false
                onOpenAddSheet()
            },
            onDismiss = { librarySheetOpen = false }
        )
    }

    renameTarget?.let { profile ->
        MarbleAlertDialog(
            title = trx("Rename Server"),
            onDismiss = { renameTarget = null },
            confirmLabel = trx("Save"),
            confirmEnabled = renameDraft.trim().isNotBlank(),
            onConfirm = {
                repo.renameProfile(profile.id, renameDraft.trim(), profile.subscriptionId)
                renameTarget = null
            }
        ) {
            MarbleTextField(
                label = trx("Display Name"),
                value = renameDraft,
                onValueChange = { renameDraft = it }
            )
        }
    }

    moveTarget?.let { profile ->
        val destinations = buildList {
            add("manual" to strings.homeManualGroup)
            repo.subscriptions.forEach { add(it.id to it.name) }
        }.filterNot { it.first == profile.subscriptionId }

        MarbleBottomSheet(
            title = trx("Move Server"),
            subtitle = cleanServerName(profile.name),
            onDismiss = { moveTarget = null }
        ) {
            if (destinations.isEmpty()) {
                Text(
                    text = trx("Add another subscription group first to move this server."),
                    color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium
                )
            } else {
                MarbleCard {
                    destinations.forEachIndexed { index, (destId, destName) ->
                        if (index > 0) MarbleDivider()
                        MarbleListItem(
                            title = destName,
                            subtitle = trx("Move into this group"),
                            glyph = MarbleGlyph.FOLDER,
                            iconTint = colors.primary,
                            onClick = {
                                repo.moveProfile(profile.id, profile.subscriptionId, destId)
                                moveTarget = null
                            }
                        )
                    }
                }
            }
        }
    }

    qrShareTarget?.let { profile ->
        ServerQrShareSheet(
            profile = profile,
            onCopy = { link ->
                clipboard.setText(AnnotatedString(link))
                repo.setRuntimeMessage("Config link copied")
            },
            onDismiss = { qrShareTarget = null }
        )
    }

    deleteTarget?.let { profile ->
        MarbleAlertDialog(
            title = trx("Delete Server?"),
            onDismiss = { deleteTarget = null },
            confirmLabel = trx("Delete"),
            destructive = true,
            onConfirm = {
                repo.removeProfile(profile.id, profile.subscriptionId)
                deleteTarget = null
            }
        ) {
            Text(
                text = "${cleanServerName(profile.name)} (${profile.subscriptionName})",
                color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }

    if (batchDeleteTargets.isNotEmpty()) {
        MarbleAlertDialog(
            title = trx("Delete selected servers?"),
            onDismiss = { batchDeleteTargets = emptyList() },
            confirmLabel = trx("Delete"),
            destructive = true,
            onConfirm = {
                batchDeleteTargets.forEach { repo.removeProfile(it.id, it.subscriptionId) }
                batchDeleteTargets = emptyList()
                selection = emptySet()
            }
        ) {
            Text(
                text = "${faDigits("${batchDeleteTargets.size}")} ${strings.serversUnit}",
                color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }

    editSubscription?.let { sub ->
        SubscriptionManageSheet(
            repo = repo,
            subscription = sub,
            nameDraft = editSubName,
            urlDraft = editSubUrl,
            onNameChange = { editSubName = it },
            onUrlChange = { editSubUrl = it },
            onSave = {
                if (repo.updateSubscription(sub.id, editSubName, editSubUrl)) {
                    editSubscription = null
                }
            },
            onRequestDelete = {
                editSubscription = null
                deleteSubscription = sub
            },
            onDismiss = { editSubscription = null },
            onViewNodes = {
                repo.selectLibrarySource(sub.id)
                editSubscription = null
            }
        )
    }

    deleteSubscription?.let { sub ->
        MarbleAlertDialog(
            title = trx("Delete Subscription?"),
            onDismiss = { deleteSubscription = null },
            confirmLabel = trx("Delete"),
            destructive = true,
            onConfirm = {
                repo.removeSubscription(sub.id)
                deleteSubscription = null
            }
        ) {
            Text(
                text = "${sub.name} — ${trx("All servers managed by this subscription will be removed.")}",
                color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

/**
 * MARBLE_ONE_RESET_V261 — one "Reset Filters", one scope.
 *
 * The page used to spell the reset three times: the chip strip cleared five settings *and* the
 * source, the filtered-empty state cleared the same five, and the sheet cleared three of them and
 * left the sort direction and the source alone. The label was the same in all three places, so a
 * reader who learned it once was misled twice.
 *
 * The split is the model's ([ServersQuery.clearedFilters]): a *filter* hides a server, a *sort*
 * reorders the list. This function adds the two pieces the model cannot reach — the page's search
 * text and the repository's source selection — and nothing else. Every caller that shows a "Reset
 * Filters" verb calls this, so the verb means exactly one thing everywhere.
 */
private fun resetServersFilters(
    repo: AppRepository,
    settings: com.marbleng.app.model.AppSettings,
    clearSearch: () -> Unit
) {
    clearSearch()
    repo.selectLibrarySource("all")
    repo.updateSettings(ServersQuery.clearedFilters(settings))
}

/** One chip removed from the sticky strip, with everything else left alone. */
private fun clearFilterChip(
    repo: AppRepository,
    settings: com.marbleng.app.model.AppSettings,
    chip: ServersFilterChip
) {
    when (chip.key) {
        "protocol" -> repo.updateSettings(settings.copy(serversProtocolFilter = ""))
        "source" -> repo.selectLibrarySource("all")
        "reachable" -> repo.updateSettings(settings.copy(serversOnlyReachable = false))
        "maxPing" -> repo.updateSettings(settings.copy(serversMaxPingMs = 0))
        "reverse" -> repo.updateSettings(settings.copy(nodeSortReverse = false))
    }
}

/**
 * MARBLE_SERVERS_ATLAS_V244 — the live route is a strip, not a card with a button.
 *
 * V243 drew the active tunnel as a card carrying five facts and a full-width Disconnect: the
 * loudest object on a page whose job is choosing the *next* server, and a second stop control
 * competing with the Home pill. This strip keeps route identity and state plus one 48dp stop
 * target. Live tunnel ping has one numeric home on Home; per-server test results stay in the list.
 */
@Composable
private fun ActiveServerCard(
    repo: AppRepository,
    profile: ProxyProfile,
    state: String,
    onInspect: () -> Unit,
    onDisconnect: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val strings = Tr.now
    val connected = state == "CONNECTED"
    val country = repo.serverLocation(profile)
    val stage = if (connected) colors.successContainer else colors.tertiaryContainer
    val onStage = if (connected) colors.onSuccessContainer else colors.onTertiaryContainer
    val tone = if (connected) colors.success else colors.warning
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(marbleAsymmetricShape(prominent = true))
            .background(stage)
            .clickable(role = Role.Button, onClick = onInspect)
    ) {
        MarblePetalMark(
            color = onStage.copy(alpha = MarbleWash.SOFT),
            size = 96.dp,
            motif = MarbleExpressiveMotif.FLOWER,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .graphicsLayer {
                    translationX = 18.dp.toPx()
                }
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = MarbleSpace.TILE.dp, end = MarbleSpace.SM.dp, top = MarbleSpace.MD.dp, bottom = MarbleSpace.MD.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MarbleSpace.INNER.dp)
        ) {
            ServerFlagTile(
                code = country.code.takeIf { country.isKnown },
                profile = profile,
                width = 38.dp,
                height = 28.dp
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(MarbleSpace.HAIR.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MarbleSpace.ROW_GAP.dp)
                ) {
                    MarblePulseDot(color = tone, modifier = Modifier.size(7.dp))
                    Text(
                        text = if (connected) trx("Active route") else trx("Connecting"),
                        color = tone,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1
                    )
                    Text(
                        text = ServersAtlas.rowSubtitle(
                            profile = profile,
                            countryName = country.name.takeIf { country.isKnown }.orEmpty()
                        ),
                        color = onStage.copy(alpha = MarbleVeil.QUIET),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = cleanServerName(profile.name).ifBlank { strings.node },
                    color = onStage,
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            MarbleIconButton(
                glyph = MarbleGlyph.STOP,
                tint = colors.error,
                contentDescription = strings.disconnect,
                onClick = onDisconnect
            )
        }
    }
}

/** The multi-select roster, as a floating tonal bar with three decisions. */
@Composable
private fun SelectionBar(
    count: Int,
    allSelected: Boolean,
    onToggleAll: () -> Unit,
    onPing: () -> Unit,
    onDelete: () -> Unit,
    onClose: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(MarbleElevation.FLOAT_DP.dp, RoundedCornerShape(MarbleRadius.TILE.dp))
            .clip(RoundedCornerShape(MarbleRadius.TILE.dp))
            .background(colors.surfaceContainerHigh)
            .padding(horizontal = MarbleSpace.MD.dp, vertical = MarbleSpace.SM.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MarbleSpace.ROW_GAP.dp)
    ) {
        Text(
            text = faDigits("$count") + " " + trx("selected"),
            color = colors.onSurface,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
            maxLines = 1
        )
        Spacer(Modifier.weight(1f))
        MarbleIconButton(
            glyph = MarbleGlyph.CHECK,
            tint = if (allSelected) colors.success else colors.onSurfaceVariant,
            contentDescription = trx("Select all"),
            onClick = onToggleAll
        )
        MarbleIconButton(
            glyph = MarbleGlyph.GAUGE,
            tint = colors.success,
            contentDescription = trx("Ping selected"),
            onClick = onPing
        )
        MarbleIconButton(
            glyph = MarbleGlyph.TRASH,
            tint = colors.error,
            contentDescription = trx("Delete"),
            onClick = onDelete
        )
        MarbleIconButton(
            glyph = MarbleGlyph.CLOSE,
            tint = colors.onSurfaceVariant,
            contentDescription = trx("Cancel"),
            onClick = onClose
        )
    }
}

/**
 * MARBLE_SERVERS_ATLAS_V244 — a section label, not a card header.
 *
 * V243's header was a 40dp line of labelSmall text with a 14dp chevron: it read as a divider,
 * not as the thing that owns the eighteen rows beneath it. V244 gives it the measured flag when
 * the section is a country, the name at title size, the count as a badge, freshness as a quiet
 * tail, and one 44dp overflow — inside a 48dp touch target, so folding a section is no longer a
 * precision gesture.
 *
 * MARBLE_SERVER_PLAN_CARDS_V260 — it is also the only place on this page where a subscription's own
 * plan is read: the quota bar and the day the plan stops sit beside the node count, so a reader does
 * not have to open the sources sheet to learn either.
 *
 * MARBLE_SERVERS_SELECTOR_V282 — and it is now the page's own test target: "measure this
 * subscription" is a 48dp button in the reserved action column, not the second item of a menu, and
 * the menu that remains keeps the verbs that are not measurement.
 */
@Composable
internal fun ServerGroupHeader(
    bucket: ServerGroupBucket,
    collapsed: Boolean,
    busy: Boolean,
    probeActive: Boolean,
    menuOpen: Boolean,
    onMenuOpenChange: (Boolean) -> Unit,
    onToggleCollapse: () -> Unit,
    onRefresh: () -> Unit,
    onPing: () -> Unit,
    onEdit: (() -> Unit)?,
    /** The instant the plan plate measures its expiry against. */
    nowMs: Long = System.currentTimeMillis(),
    /**
     * MARBLE_SERVERS_SELECTOR_V282 — true while *this* group is the one being measured.
     *
     * Defaulted so the layout tests can keep drawing the header they already draw; the page always
     * passes it from `repo.probeCurrentName`, because a pulse that is not honest is decoration.
     */
    sweeping: Boolean = false
) {
    val colors = MaterialTheme.colorScheme
    val sub = bucket.subscription
    val freshness = sub?.updatedAt?.takeIf { it > 0L }?.let { trx(relativeTimeLabel(it)) }
    val stateLabel = if (collapsed) trx("Collapsed") else trx("Expanded")
    val headerGround = if (sub != null) {
        lerp(colors.surfaceContainerLow, sourceStripeColor(stripeTone(bucket.id)), 0.055f)
    } else {
        colors.surfaceContainerLow
    }

    // MARBLE_EXPRESSIVE_BENTO_V250 — the overflow lives in a reserved trailing column.
    // Title, count and freshness share one flexible leading block, so a long subscription
    // name or a fresh timestamp can never push the three dots out of line with the rows.
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("server-group-header-${bucket.id}")
            // MARBLE_SERVERS_SELECTOR_V282 — the header holds its actions in a real column now, so
            // the height is the model's answer for how many verbs are in it: one on a plain group,
            // two on a subscription that can be measured. `heightIn` may only grow past it.
            .heightIn(min = ServersDeck.groupHeaderHeightDp(if (sub != null) 2 else 1).dp)
            .clip(RoundedCornerShape(MarbleRadius.CARD.dp))
            .background(headerGround)
            .clickable(role = Role.Button, onClick = onToggleCollapse)
            .semantics { this.stateDescription = stateLabel }
            .padding(start = MarbleSpace.MD.dp, end = MarbleSpace.XS.dp, top = MarbleSpace.INNER.dp, bottom = MarbleSpace.INNER.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MarbleSpace.SM.dp)
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MarbleSpace.INNER.dp)
        ) {
            if (sub != null) {
                MarbleSourceStripe(id = bucket.id, selected = false, height = 38.dp)
            } else if (bucket.countryCode.isNotBlank()) {
                CountryFlagCircle(
                    code = bucket.countryCode,
                    size = ServersAtlas.SECTION_FLAG_SIZE_DP.dp
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(marbleExpressiveShape(MarbleExpressiveMotif.ARCH))
                        .background(colors.tertiary.copy(alpha = MarbleWash.TINT)),
                    contentAlignment = Alignment.Center
                ) {
                    MarbleGlyphIcon(
                        glyph = MarbleGlyph.FOLDER,
                        color = colors.tertiary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(MarbleSpace.XS.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MarbleSpace.ROW_GAP.dp)
                ) {
                    MarbleGlyphIcon(
                        glyph = if (collapsed) MarbleGlyph.CHEVRON else MarbleGlyph.CHEVRON_DOWN,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = bucket.title,
                        color = colors.onSurface,
                        style = MaterialTheme.typography.titleSmallEmphasized,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    MarbleBadge(
                        text = faDigits("${bucket.profiles.size}"),
                        color = if (sub != null) colors.secondary else colors.tertiary
                    )
                }
                if (freshness != null) {
                    Text(
                        text = freshness,
                        color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // MARBLE_SERVER_PLAN_V273 — the plan belongs to the title block, not beside it.
                if (sub != null) {
                    ServerPlanStrip(
                        summary = PlanStatus.summarize(
                            subscription = sub,
                            nowMs = nowMs,
                            persian = Tr.now.language == MarbleLanguage.FA
                        ),
                        modifier = Modifier.padding(top = MarbleSpace.XS.dp)
                    )
                }
            }
        }
        MarbleActionColumn(tag = "server-group-action-${bucket.id}") {
            // MARBLE_SERVERS_SELECTOR_V282 — "test this subscription" is one tap on the header, not
            // two through an overflow menu. The reported cost of the page was exactly this: the only
            // way to measure a whole subscription sat behind a ⋯ the reader had to find, open, and
            // read a menu in. The overflow keeps the destructive and the editorial verbs; the verb
            // the page exists for is on the surface, in the column that is already reserved for it
            // (so a long subscription name still cannot move it), and it turns into a wave ring —
            // not a spinner, not a counter — while that source is being measured.
            if (sweeping) {
                Box(
                    modifier = Modifier
                        .size(MarbleSpec.HEADER_ACTION_SIZE_DP.dp)
                        .testTag("server-group-testing-${bucket.id}"),
                    contentAlignment = Alignment.Center
                ) {
                    MarbleWaveRing(size = 18.dp, color = colors.success)
                }
            } else {
                MarbleIconButton(
                    glyph = MarbleGlyph.GAUGE,
                    containerColor = colors.successContainer,
                    tint = colors.onSuccessContainer,
                    enabled = !probeActive && bucket.profiles.isNotEmpty(),
                    contentDescription = "${trx("Ping")}: ${bucket.title}",
                    onClick = onPing,
                    modifier = Modifier.testTag("server-group-test-${bucket.id}")
                )
            }
            Box {
                MarbleIconButton(
                    glyph = MarbleGlyph.MORE,
                    tint = colors.onSurfaceVariant,
                    contentDescription = "${trx("Group actions")}: ${bucket.title}",
                    onClick = { onMenuOpenChange(true) },
                    modifier = Modifier.testTag("server-group-more-${bucket.id}")
                )
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { onMenuOpenChange(false) },
                    containerColor = colors.surfaceContainerHigh
                ) {
                    if (sub != null && sub.url.isNotBlank()) {
                        DropdownMenuItem(
                            text = { Text(trx("Refresh"), style = MaterialTheme.typography.bodyMedium) },
                            enabled = !busy,
                            leadingIcon = {
                                MarbleGlyphIcon(
                                    glyph = MarbleGlyph.REFRESH,
                                    color = colors.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                onMenuOpenChange(false)
                                onRefresh()
                            }
                        )
                    }
                    // MARBLE_SERVERS_SELECTOR_V282 — the menu used to carry the measurement too,
                    // which is how the page ended up with one verb in two places (one of them
                    // hidden). The visible target in the action column is the measurement; the menu
                    // keeps the editorial and destructive verbs it is the only home for.
                    if (onEdit != null) {
                        DropdownMenuItem(
                            text = { Text(trx("Edit"), style = MaterialTheme.typography.bodyMedium) },
                            leadingIcon = {
                                MarbleGlyphIcon(
                                    glyph = MarbleGlyph.PENCIL,
                                    color = colors.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                onMenuOpenChange(false)
                                onEdit()
                            }
                        )
                    }
                }
            }
        }
    }
}

/**
 * MARBLE_SERVERS_ATLAS_V244 — one "add" affordance, in the header, with its verb on it.
 *
 * V243 shipped two of them: a `+` icon beside the title and an extended FAB over the last row,
 * plus a third button in the empty state. The pill is the only add on a populated page, and the
 * empty state keeps a full-width one because that page has nothing else to tap.
 */
@Composable
private fun AddServerPill(onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    Row(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .background(colors.primary)
            .clickable(role = Role.Button) {
                haptics.performHapticFeedback(HapticFeedbackType.VirtualKey)
                onClick()
            }
            .padding(horizontal = MarbleSpace.LG.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MarbleSpace.ROW_GAP.dp)
    ) {
        MarbleGlyphIcon(
            glyph = MarbleGlyph.PLUS,
            color = colors.onPrimary,
            modifier = Modifier.size(18.dp),
            weight = 1.25f
        )
        Text(
            text = trx("Add"),
            color = colors.onPrimary,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
            maxLines = 1
        )
    }
}

/**
 * MARBLE_SERVERS_SELECTOR_V282 — one labelled measurement control, with the second verb on a hold.
 *
 * The reported friction was not the *speed* of a sweep, it was that nothing on the page said "test
 * these". A lone `Sunny` polygon beside a search field is a puzzle; a pill that reads **Test all**
 * and counts `12/79` while it runs is an instruction. Long-press is Auto-Select — measure, then
 * connect to the winner — which is the one behaviour the old circle had and the pill must keep, so
 * the shape, the accent and the haptic are the Expressive ones and only the *word* is new.
 *
 * MARBLE_MAGIC_CONNECT_V286 — the hold is a *shortcut* now, not the only way in.
 *
 * The reader asked for a button that connects to the best server, and the honest answer was "press
 * and hold this one for a second". A hidden verb is not a feature: the page draws
 * [MarbleMagicConnectButton] on its own line, and the hold still opens the same flow so nobody who
 * learned it loses it. Both doors call one lambda, so they cannot disagree about what "best" means.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ServersTestPill(
    probing: Boolean,
    done: Int,
    total: Int,
    enabled: Boolean,
    onClick: () -> Unit,
    onAutoSelect: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val container = when {
        !enabled -> colors.surfaceContainerHighest
        probing -> colors.tertiaryContainer
        else -> colors.primaryContainer
    }
    val ink = when {
        !enabled -> colors.outline
        probing -> colors.onTertiaryContainer
        else -> colors.onPrimaryContainer
    }
    val label = when {
        probing -> faDigits("$done/$total")
        else -> trx("Test all")
    }
    // MARBLE_ONE_LANGUAGE_V281 — the product has *one* name for the sweep, and the filter sheet
    // already owns it. The pill therefore speaks its own visible word instead of coining a second
    // phrase for the same action: a screen reader hears "Test all", exactly what the eye reads.
    val spoken = if (probing) trx("Stop measuring") else label
    // The hold's own promise, resolved in the composition: the menu item is a text lambda.
    val autoSelectLabel = trx("Measure and connect to the fastest")
    var menuOpen by remember { mutableStateOf(false) }
    val shape = marbleSelectionMorphShape(
        selected = probing,
        rung = MarbleSelectionRung.CONTROL
    )
    Box {
        Row(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .clip(shape)
                .background(container)
                .combinedClickable(
                    enabled = enabled,
                    role = Role.Button,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.VirtualKey)
                        onClick()
                    },
                    onLongClick = {
                        if (!probing && enabled) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            menuOpen = true
                        }
                    }
                )
                .semantics { contentDescription = spoken }
                .testTag("servers-test-all")
                .padding(horizontal = MarbleSpace.MD.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MarbleSpace.ROW_GAP.dp)
        ) {
            if (probing) {
                MarbleWaveRing(size = 18.dp, color = ink)
            } else {
                MarbleGlyphIcon(
                    glyph = MarbleGlyph.GAUGE,
                    color = ink,
                    weight = 1.2f,
                    modifier = Modifier.size(18.dp)
                )
            }
            Text(
                text = label,
                color = ink,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum"
                ),
                maxLines = 1
            )
        }
        DropdownMenu(
            expanded = menuOpen,
            onDismissRequest = { menuOpen = false },
            containerColor = colors.surfaceContainerHigh
        ) {
            DropdownMenuItem(
                text = {
                    Text(autoSelectLabel, style = MaterialTheme.typography.bodyMedium)
                },
                leadingIcon = {
                    MarbleGlyphIcon(
                        glyph = MarbleGlyph.SPARK,
                        color = colors.primary,
                        modifier = Modifier.size(18.dp)
                    )
                },
                onClick = {
                    menuOpen = false
                    onAutoSelect()
                }
            )
        }
    }
}

/** The six orderings of the page, named once so the menu and the sheet cannot drift apart. */
@Composable
private fun serverSortChoices(): List<Pair<NodeSortMode, String>> = listOf(
    NodeSortMode.DEFAULT to trx("Subscription order"),
    NodeSortMode.PING to trx("Lowest ping"),
    NodeSortMode.SCORE to trx("Best score"),
    NodeSortMode.NAME to trx("Name (A–Z)"),
    NodeSortMode.COUNTRY to trx("Country"),
    NodeSortMode.PROTOCOL to trx("Protocol")
)

/**
 * The measured flags of a library, stacked like a signature. An unknown country is not drawn:
 * the cluster shows only what the sweep actually answered, and a globe stands in when it
 * answered nothing.
 */
@Composable
private fun FlagCluster(
    codes: List<String>,
    size: Dp = ServersAtlas.LIBRARY_FLAG_SIZE_DP.dp,
    overlap: Dp = ServersAtlas.LIBRARY_FLAG_OVERLAP_DP.dp,
    ring: Color? = null
) {
    val colors = MaterialTheme.colorScheme
    if (codes.isEmpty()) {
        Box(
            modifier = Modifier
                .height(size)
                .width(size),
            contentAlignment = Alignment.Center
        ) {
            MarbleGlyphIcon(
                glyph = MarbleGlyph.GLOBE,
                color = colors.onSurfaceVariant.copy(alpha = MarbleVeil.QUIET),
                modifier = Modifier.size(size * 0.72f)
            )
        }
        return
    }
    Box(
        modifier = Modifier
            .height(size)
            .width(size + overlap * (codes.size - 1).toFloat())
    ) {
        // MARBLE_SERVERS_ATLAS_V253 — the cluster fans out from the reading edge: in RTL the
        // flags used to stack left-to-right and spill past their own card.
        //
        // MARBLE_POLISH_V282 — V253 fixed the *direction* of the fan and then multiplied it by −1 in
        // RTL, which is the same bug in the other direction: `Modifier.offset` measures x toward the
        // *end*, so a negative x in a right-to-left layout walks each flag back *past* the start
        // edge of its own cluster — over the name, off the card. The fan is now direction-free:
        // positive offset, and the layout direction does the mirroring once.
        codes.forEachIndexed { index, code ->
            CountryFlagCircle(
                code = code,
                size = size,
                ring = ring,
                modifier = Modifier
                    .zIndex((codes.size - index).toFloat())
                    .offset(x = overlap * index.toFloat())
            )
        }
    }
}

/**
 * MARBLE_SERVERS_ATLAS_V244 — the leading identity of a row.
 *
 * A measured country is a real flag, drawn by the app's own vector art. A server whose location
 * is still unknown is not a grey circle: the tile shows the protocol monogram in the protocol's
 * tone, so the leading column always says something true. This is also why the row no longer
 * spends 38dp on a second protocol chip — the tile is the identity, and the subtitle explains it.
 */
@Composable
private fun ServerFlagTile(
    code: String?,
    profile: ProxyProfile,
    modifier: Modifier = Modifier,
    width: Dp = ServersAtlas.ROW_FLAG_WIDTH_DP.dp,
    height: Dp = ServersAtlas.ROW_FLAG_HEIGHT_DP.dp
) {
    val colors = MaterialTheme.colorScheme
    val tone = protocolRowColor(profile.scheme)
    val supported = CountryFlagSupported(code)
    Box(
        modifier = modifier
            .size(width, height)
            .clip(RoundedCornerShape(ServersAtlas.ROW_FLAG_CORNER_DP.dp))
            .background(
                if (supported) colors.surfaceContainerHighest else tone.copy(alpha = MarbleWash.TINT)
            ),
        contentAlignment = Alignment.Center
    ) {
        if (supported) {
            Canvas(Modifier.matchParentSize()) {
                drawCountryFlag(code!!)
            }
        } else {
            Text(
                text = protocolChip(profile),
                color = tone,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.ExtraBold),
                maxLines = 1
            )
        }
    }
}

/**
 * MARBLE_ONE_SELECTOR_V285 — the Servers page's **only** source control, and the only door to the
 * Sources manager.
 *
 * The page used to answer "which subscription am I looking at?" three times: a badged button in the
 * header that opened the manager, this row, and the manager's own radio cards. A reader counted
 * three selectors and was right to. Now:
 *
 *  - this row is the selection control (a rail or a dropdown, the reader's choice);
 *  - the one target beside it opens the manager — a *management* destination, not a second choice;
 *  - the manager's cards are display-only (`selectable = false`) and the header carries no source
 *    control at all.
 *
 * The manager lives beside the selector rather than in the header so that both the choice and its
 * housekeeping sit on one line, and the page has exactly one thing shaped like a picker.
 */
@Composable
private fun ServersSourcePicker(
    cards: List<ServersLibraryCard>,
    selectedSourceId: String,
    mode: String,
    nowMs: Long,
    onSelect: (String) -> Unit,
    onManage: () -> Unit = {}
) {
    val colors = MaterialTheme.colorScheme
    val selected = cards.firstOrNull { it.id == selectedSourceId } ?: cards.first()
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MarbleSpace.SM.dp)
    ) {
        Box(modifier = Modifier.weight(1f)) {
            if (mode.equals("rail", ignoreCase = true)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .testTag("servers-source-rail"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MarbleSpace.SM.dp)
                ) {
                    cards.forEach { card ->
                        val active = card.id == selected.id
                        Column(
                            modifier = Modifier
                                .clip(RoundedCornerShape(MarbleRadius.CARD.dp))
                                .background(if (active) colors.primaryContainer else colors.surfaceContainerHigh)
                                .clickable(role = Role.Button) { onSelect(card.id) }
                                .padding(horizontal = MarbleSpace.MD.dp, vertical = MarbleSpace.SM.dp)
                                .testTag("servers-source-option-${card.id}"),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = card.title,
                                color = if (active) colors.onPrimaryContainer else colors.onSurface,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${faDigits("${card.count}")} ${Tr.now.serversUnit}",
                                color = if (active) colors.onPrimaryContainer.copy(alpha = MarbleVeil.QUIET) else colors.onSurfaceVariant,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1
                            )
                        }
                    }
                }
            } else {
                var expanded by remember { mutableStateOf(false) }
                Box {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(MarbleRadius.CARD.dp))
                            .background(colors.surfaceContainerHigh)
                            .clickable(role = Role.Button) { expanded = true }
                            .testTag("servers-source-dropdown")
                            .padding(horizontal = MarbleSpace.MD.dp, vertical = MarbleSpace.SM.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(MarbleSpace.SM.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = selected.title,
                                color = colors.onSurface,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = libraryCardSubtitle(selected, nowMs),
                                color = colors.onSurfaceVariant,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        MarbleGlyphIcon(glyph = MarbleGlyph.CHEVRON_DOWN, color = colors.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    }
                    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        cards.forEach { card ->
                            DropdownMenuItem(
                                text = {
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(card.title, style = MaterialTheme.typography.labelLarge)
                                        Text(
                                            libraryCardSubtitle(card, nowMs),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                },
                                onClick = {
                                    expanded = false
                                    onSelect(card.id)
                                },
                                modifier = Modifier.testTag("servers-source-menu-${card.id}")
                            )
                        }
                    }
                }
            }
        }
        // The manager's one door. It opens management, it never picks a source.
        MarbleIconButton(
            glyph = MarbleGlyph.LAYERS,
            motif = MarbleExpressiveMotif.DIAMOND,
            containerColor = colors.surfaceContainerHigh,
            tint = colors.onSurfaceVariant,
            contentDescription = trx("Manage sources"),
            onClick = onManage,
            modifier = Modifier.testTag("servers-source-manage")
        )
    }
}

/** One library's quiet second line: how many servers, what the plan spent, and when it stops. */
@Composable
private fun libraryCardSubtitle(card: ServersLibraryCard, nowMs: Long): String {
    val strings = Tr.now
    val parts = mutableListOf("${faDigits("${card.count}")} ${strings.serversUnit}")
    card.subscription?.let { sub ->
        val plan = planOf(sub, nowMs)
        if (plan.hasQuota) {
            parts += "${formatBytes(sub.uploadBytes + sub.downloadBytes)} / ${formatBytes(sub.totalBytes)}"
        }
        if (plan.hasExpiry) {
            parts += "${trx(if (plan.expired) "Expired" else "Expires")} · ${faDigits(PlanStatus.expiryLabel(plan.remainingDays))}"
        } else if (sub.updatedAt > 0L) {
            parts += trx(relativeTimeLabel(sub.updatedAt))
        }
    }
    return parts.joinToString(" · ")
}

/**
 * The Sources manager: plan, health and source-specific actions, without a second selector.
 *
 * The page's compact dropdown is the only source-selection control. This sheet keeps the useful
 * source cards, quota/expiry details, refresh and ping actions, subscription management, and add
 * actions, but the cards themselves are informational/management surfaces rather than radio rows.
 */
@Composable
internal fun ServersLibrarySheet(
    cards: List<ServersLibraryCard>,
    selectedId: String,
    busy: Boolean,
    scanning: Boolean,
    located: Int,
    total: Int,
    onManageSubscription: (Subscription) -> Unit,
    onRefreshAll: () -> Unit,
    onScanFlags: () -> Unit,
    onAdd: () -> Unit,
    onDismiss: () -> Unit,
    refreshingSources: Set<String> = emptySet(),
    onRefreshSource: ((String) -> Unit)? = null,
    onAddSubscription: ((String, String) -> Unit)? = null,
    /** Measure one source without connecting to it. */
    onPingSource: ((String) -> Unit)? = null,
    onAddServerToSource: ((String) -> Unit)? = null,
    /** True while *a* sweep is in flight anywhere; the sheet pairs it with what it started itself. */
    sweepActive: Boolean = false
) {
    MarbleBottomSheet(
        title = trx("Sources"),
        subtitle = trx("Manage sources, refresh them, or scan their flags"),
        onDismiss = onDismiss,
        scrollable = true
    ) {
        ServersLibrarySheetContent(
            cards = cards,
            selectedId = selectedId,
            busy = busy,
            scanning = scanning,
            located = located,
            total = total,
            onManageSubscription = onManageSubscription,
            onRefreshAll = onRefreshAll,
            onScanFlags = onScanFlags,
            onAdd = onAdd,
            refreshingSources = refreshingSources,
            onRefreshSource = onRefreshSource,
            onAddSubscription = onAddSubscription,
            onPingSource = onPingSource,
            onAddServerToSource = onAddServerToSource,
            sweepActive = sweepActive
        )
    }
}

/**
 * Sources manager body, without the sheet.
 *
 * Hoisted out of [ServersLibrarySheet] for the same reason the old one was: the layout tests draw the
 * body inside a fixed-width column, where a modal would cover the thing being measured.
 */
@Composable
internal fun ServersLibrarySheetContent(
    cards: List<ServersLibraryCard>,
    selectedId: String,
    busy: Boolean,
    scanning: Boolean,
    located: Int,
    total: Int,
    onManageSubscription: (Subscription) -> Unit,
    onRefreshAll: () -> Unit,
    onScanFlags: () -> Unit,
    onAdd: () -> Unit,
    refreshingSources: Set<String> = emptySet(),
    onRefreshSource: ((String) -> Unit)? = null,
    onAddSubscription: ((String, String) -> Unit)? = null,
    onPingSource: ((String) -> Unit)? = null,
    onAddServerToSource: ((String) -> Unit)? = null,
    /**
     * MARBLE_SERVERS_SELECTOR_V282 — true while the repository is measuring anything at all.
     *
     * The cards' test verbs are the sheet's headline action, so they may not be the only controls in
     * the product that look idle while a sweep runs. A sweep can belong to another source, so the
     * sheet pairs this flag with the source *it* started: only that pair says "measuring".
     */
    sweepActive: Boolean = false
) {
    val colors = MaterialTheme.colorScheme
    val nowMs = remember { System.currentTimeMillis() }
    var showAddForm by rememberSaveable { mutableStateOf(false) }
    var newName by rememberSaveable { mutableStateOf("") }
    var newUrl by rememberSaveable { mutableStateOf("") }
    // Which source this sheet asked the repository to measure. Cleared as soon as no sweep is in
    // flight, so a sweep the page started elsewhere can never make a card lie.
    var measuringId by remember { mutableStateOf("") }
    LaunchedEffect(sweepActive) {
        if (!sweepActive) measuringId = ""
    }

    val locatedLabel = "${faDigits("$located")} / ${faDigits("$total")} ${trx("located")}"

    Column(verticalArrangement = Arrangement.spacedBy(MarbleSpace.MD.dp)) {
        // ── 1. One header line: scan progress and the two library-wide actions ─────────────────
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MarbleSpace.SM.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(MarbleSpace.HAIR.dp)
            ) {
                Text(
                    text = if (scanning) trx("Scanning flags") else locatedLabel,
                    color = if (scanning) colors.tertiary else colors.onSurface,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = trx("Measured by the flag sweep"),
                    color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            MarbleIconButton(
                glyph = MarbleGlyph.RADAR,
                containerColor = if (scanning) colors.tertiaryContainer else colors.surfaceContainerHigh,
                tint = if (scanning) colors.onTertiaryContainer else colors.onSurfaceVariant,
                enabled = !scanning,
                contentDescription = trx("Scan flags"),
                onClick = onScanFlags
            )
            MarbleIconButton(
                glyph = MarbleGlyph.REFRESH,
                containerColor = colors.surfaceContainerHigh,
                tint = colors.onSurfaceVariant,
                enabled = !busy,
                contentDescription = trx("Refresh all"),
                onClick = onRefreshAll
            )
        }

        // ── 2. The libraries, as management cards (the page picker owns source selection) ────
        //
        // This is where V282's first draft went wrong twice, and both corrections are worth naming:
        //
        //  - the *strip* it invented was a second component for the same row the product already
        //    draws (`SourceLibraryCard`), so the sheet had two pickers that could drift apart;
        //  - the strip had no card to hang the plan on, so the quota and the expiry day vanished from
        //    the sheet while the design's own tests still expected them.
        //
        // One card per source, carrying its test action beside the manager overflow. The source
        // picker lives on the page; these cards expose details and actions, not another selection.
        MarbleSectionHeader(title = trx("Your libraries"))
        // The verbs are resolved into typed locals before the card sees them: a nested `?.let` that
        // returns a lambda is exactly the place where a nullable callable gets invoked by accident.
        val refreshVerb: ((String) -> Unit)? = onRefreshSource
        val testVerb: ((String) -> Unit)? = onPingSource
        cards.forEachIndexed { index, card ->
            val cardRefresh: (() -> Unit)? = card.subscription?.let { sub ->
                refreshVerb?.let { refresh -> { refresh.invoke(sub.id) } }
            }
            val cardTest: (() -> Unit)? = if (testVerb != null && card.count > 0) {
                {
                    measuringId = card.id
                    testVerb.invoke(card.id)
                }
            } else {
                null
            }
            SourceLibraryCard(
                card = card,
                selected = card.id == selectedId,
                onSelect = {},
                selectable = false,
                onManage = onManageSubscription,
                alternate = index % 2 == 1,
                nowMs = nowMs,
                refreshing = card.id in refreshingSources,
                onRefresh = cardRefresh,
                onTest = cardTest,
                testing = sweepActive && measuringId == card.id
            )
        }

        // ── 3. Add into the source currently selected on the page ─────────────────────────────
        val chosen = cards.firstOrNull { it.id == selectedId } ?: cards.firstOrNull()
        if (chosen != null && onAddServerToSource != null) {
            MarbleButton(
                label = trx("Add server"),
                glyph = MarbleGlyph.PLUS,
                style = MarbleButtonStyle.TINTED,
                compact = true,
                onClick = { onAddServerToSource(chosen.id) },
                modifier = Modifier.fillMaxWidth()
            )
        }

        // ── 4. Two ways to grow the library, in one row, without a form on the page ────────────
        if (onAddSubscription != null) {
            AnimatedVisibility(visible = showAddForm) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(MarbleRadius.TILE.dp))
                        .background(colors.surfaceContainerHigh)
                        .padding(MarbleSpace.TILE.dp),
                    verticalArrangement = Arrangement.spacedBy(MarbleSpace.INNER.dp)
                ) {
                    Text(
                        text = trx("New Subscription"),
                        color = colors.onSurface,
                        style = MaterialTheme.typography.titleSmallEmphasized
                    )
                    MarbleTextField(
                        label = trx("Subscription Name"),
                        value = newName,
                        onValueChange = { newName = it },
                        placeholder = trx("My provider")
                    )
                    MarbleTextField(
                        label = trx("HTTPS Subscription URL"),
                        value = newUrl,
                        onValueChange = { newUrl = it },
                        placeholder = "https://..."
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(MarbleSpace.SM.dp)
                    ) {
                        MarbleButton(
                            label = trx("Cancel"),
                            style = MarbleButtonStyle.SECONDARY,
                            compact = true,
                            onClick = { showAddForm = false },
                            modifier = Modifier.weight(1f)
                        )
                        MarbleButton(
                            label = trx("Add"),
                            glyph = MarbleGlyph.PLUS,
                            compact = true,
                            enabled = newName.trim().isNotBlank() || newUrl.trim().isNotBlank(),
                            onClick = {
                                onAddSubscription(newName, newUrl)
                                newName = ""
                                newUrl = ""
                                showAddForm = false
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(MarbleSpace.SM.dp)
        ) {
            if (onAddSubscription != null && !showAddForm) {
                MarbleButton(
                    label = trx("New Subscription"),
                    glyph = MarbleGlyph.LINK,
                    style = MarbleButtonStyle.TINTED,
                    onClick = { showAddForm = true },
                    modifier = Modifier.weight(1f)
                )
            }
            MarbleButton(
                label = trx("Add Server or Subscription"),
                glyph = MarbleGlyph.PLUS,
                style = MarbleButtonStyle.SECONDARY,
                onClick = onAdd,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

/**
 * MARBLE_EXPRESSIVE_BENTO_V250 — one subscription card in the sources sheet.
 *
 * The selected check is a badge on the leading flag cluster, and the trailing action column
 * is reserved even for "All sources" and the manual bucket. Long names, quota text and the
 * selected state therefore cannot shift the three-dot menu from one card to the next.
 */
@Composable
internal fun SourceLibraryCard(
    card: ServersLibraryCard,
    selected: Boolean,
    onSelect: () -> Unit,
    selectable: Boolean = true,
    onManage: (Subscription) -> Unit,
    /**
     * MARBLE_SERVER_PLAN_CARDS_V260 — the card's place in the sheet, which decides the *tone step*
     * it sits on. Two neighbours are always one elevation apart, which is the "slightly different"
     * the report asked for without turning a picker into a palette test.
     */
    alternate: Boolean = false,
    /**
     * The clock the plan plate measures its expiry against. Passed in rather than read here, so the
     * whole sheet redraws against one instant and a test can hand it a fixed one.
     */
    nowMs: Long = System.currentTimeMillis(),
    refreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
    /**
     * MARBLE_POLISH_V282 — measure this library, and whether *this* card's sweep is the one running.
     *
     * Defaulted so the layout tests keep drawing the card they already draw; the sheet always passes
     * both, because a card that cannot be measured is a card the reader has to leave the sheet to
     * act on.
     */
    onTest: (() -> Unit)? = null,
    testing: Boolean = false
) {
    val colors = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    var menuOpen by remember { mutableStateOf(false) }
    val stripe = stripeTone(card.id)
    val container = sourceCardGround(
        stripeIndex = stripe,
        alternate = alternate,
        selected = selected
    )
    val titleColor = if (selected) colors.onPrimaryContainer else colors.onSurface
    val metaColor = if (selected) colors.onPrimaryContainer.copy(alpha = MarbleVeil.QUIET) else colors.onSurfaceVariant
    val subtitle = libraryCardSubtitle(card, nowMs)
    val plan = planOf(card.subscription, nowMs)
    // MARBLE_ONE_SURFACE_V285 — a manager card is display-only, so it never morphs like a picker:
    // the check badge says "this is the source you are viewing", the corner stays one fixed rung.
    val cardShape: Shape = RoundedCornerShape(MarbleRadius.CARD.dp)

    // One sentence for the screen reader, so the plate is not four unlabelled numbers. Read here, in
    // the composition: a semantics lambda is not a composable context.
    val planDescription = buildString {
        if (plan.hasQuota) {
            append(trx("Quota"))
            append(" ")
            append(PlanStatus.usagePercentLabel(plan.usageFraction, plan.usedBytes))
            append(" ")
            append(PlanStatus.quotaPairLabel(plan.usedBytes, plan.totalBytes))
        }
        if (plan.hasExpiry) {
            if (isNotEmpty()) append(" · ")
            append(trx(if (plan.expired) "Expired" else "Expires"))
            append(" ")
            append(PlanStatus.expiryLabel(plan.remainingDays))
        }
    }
    val cardDescription = if (planDescription.isBlank()) card.title else card.title + " · " + planDescription

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("server-source-" + card.id)
            // MARBLE_SERVERS_SELECTOR_V282 — a card's own verbs live in a real column now, and a card
            // for a subscription carries two of them. The height is the model's answer for that
            // count (76dp for one verb, 48 + 4 + 48 for two), not a literal that happened to fit the
            // single target the card used to have.
            .heightIn(
                min = ServersDeck.libraryCardHeightDp(if (card.subscription != null) 2 else 1).dp
            )
            .clip(cardShape)
            .background(container)
            .then(if (selectable) Modifier.clickable(role = Role.RadioButton) {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                onSelect()
            } else Modifier)
            .semantics {
                if (selectable) this.selected = selected
                contentDescription = cardDescription
            }
            .padding(start = MarbleSpace.INNER.dp, end = MarbleSpace.XS.dp, top = MarbleSpace.MD.dp, bottom = MarbleSpace.MD.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MarbleSpace.INNER.dp)
    ) {
        // MARBLE_SERVER_PLAN_CARDS_V260 — the identity stripe: a 4dp tone on the reading edge,
        // derived from the subscription's own id, so four libraries are told apart by a colour that
        // never moves under the reader. A selected card drops the stripe, because the fill is
        // already saying the louder thing.
        MarbleSourceStripe(id = card.id, selected = selected)

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(MarbleSpace.SM.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MarbleSpace.MD.dp)
            ) {
                // MARBLE_POLISH_V282 — a fan of flags measures `size + overlap * (n - 1)`; the box
                // was a fixed 56dp, so a source with four countries drew outside its own card edge.
                val flagFan = ServersAtlas.LIBRARY_FLAG_SIZE_DP +
                    ServersAtlas.LIBRARY_FLAG_OVERLAP_DP *
                    (minOf(card.flags.size, ServersAtlas.CLUSTER_LIMIT) - 1).coerceAtLeast(0)
                Box(
                    modifier = Modifier
                        .width(flagFan.dp)
                        .height(ServersAtlas.LIBRARY_FLAG_SIZE_DP.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    FlagCluster(
                        codes = card.flags.take(ServersAtlas.CLUSTER_LIMIT),
                        size = ServersAtlas.LIBRARY_FLAG_SIZE_DP.dp,
                        overlap = ServersAtlas.LIBRARY_FLAG_OVERLAP_DP.dp,
                        ring = container
                    )
                    if (selected) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(colors.primary),
                            contentAlignment = Alignment.Center
                        ) {
                            MarbleGlyphIcon(
                                glyph = MarbleGlyph.CHECK,
                                color = colors.onPrimary,
                                modifier = Modifier.size(12.dp),
                                weight = 1.25f
                            )
                        }
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(MarbleSpace.XS.dp)
                ) {
                    Text(
                        text = card.title,
                        color = titleColor,
                        style = MaterialTheme.typography.titleSmallEmphasized,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitle,
                        color = metaColor,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                // A 48dp target beside a plate that can be three lines tall: without the top
                // alignment the ⋯ floats in the middle of the card and loses its row.
                MarbleActionColumn(
                    tag = "server-source-action-" + card.id,
                    modifier = Modifier.align(Alignment.Top)
                ) {
                    val sub = card.subscription
                    // MARBLE_POLISH_V282 — one tap measures *this* library and connects to nothing.
                    // It sits in the column that was already reserved for the card's actions, so a
                    // long Persian subscription name still cannot move it, and it wears the same
                    // success tone as the group header's target: one verb, one colour, two places
                    // the reader may be looking.
                    if (onTest != null && card.count > 0) {
                        if (testing) {
                            Box(
                                modifier = Modifier
                                    .size(MarbleSpec.HEADER_ACTION_SIZE_DP.dp)
                                    .testTag("server-source-testing-" + card.id),
                                contentAlignment = Alignment.Center
                            ) {
                                MarbleWaveRing(size = 18.dp, color = colors.success)
                            }
                        } else {
                            MarbleIconButton(
                                glyph = MarbleGlyph.GAUGE,
                                containerColor = colors.successContainer,
                                tint = colors.onSuccessContainer,
                                enabled = !refreshing,
                                contentDescription = "${trx("Test source")}: ${card.title}",
                                onClick = onTest,
                                modifier = Modifier.testTag("server-source-test-" + card.id)
                            )
                        }
                    }
                    if (sub != null) {
                        Box {
                            if (refreshing) {
                                Box(
                                    modifier = Modifier.size(48.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    MarbleWaveRing(size = 20.dp, color = colors.primary)
                                }
                            } else {
                                MarbleIconButton(
                                    glyph = MarbleGlyph.MORE,
                                    tint = colors.onSurfaceVariant,
                                    contentDescription = "${trx("Manage subscription")}: ${card.title}",
                                    onClick = { menuOpen = true },
                                    modifier = Modifier.testTag("server-source-more-" + card.id)
                                )
                            }
                            DropdownMenu(
                                expanded = menuOpen,
                                onDismissRequest = { menuOpen = false },
                                containerColor = colors.surfaceContainerHigh
                            ) {
                                if (onRefresh != null) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                trx("Refresh"),
                                                style = MaterialTheme.typography.bodyMedium
                                            )
                                        },
                                        leadingIcon = {
                                            MarbleGlyphIcon(
                                                glyph = MarbleGlyph.REFRESH,
                                                color = colors.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        },
                                        onClick = {
                                            menuOpen = false
                                            onRefresh()
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            trx("Edit subscription"),
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                    },
                                    leadingIcon = {
                                        MarbleGlyphIcon(
                                            glyph = MarbleGlyph.PENCIL,
                                            color = colors.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    },
                                    onClick = {
                                        menuOpen = false
                                        onManage(sub)
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // The plan plate: the bar, the pair it is drawn from, and the day the plan stops — the
            // three facts the old one-line subtitle could not hold. A card with no subscription
            // ("All sources", the manual bucket) draws no plate at all.
            MarblePlanPlate(status = plan, persian = Tr.now.language == MarbleLanguage.FA)
        }
    }
}

private fun BenchmarkResult?.hasReliableJitter(): Boolean {
    if (this == null || !jitterMs.isFinite() || jitterMs < 0.0) return false
    // MARBLE_JITTER_WINDOW_V286 — this was the second copy of the tile's arithmetic, and the copy
    // is how "one measurement, two verdicts" survived V285: this row counted successful *samples*
    // against a *delta* floor, so a benchmark Home printed as a number could still print a dash
    // here (and vice versa on a rounding edge). Both surfaces ask [HomeHeroStudio] now; the
    // fallback inside it reconstructs the count only for rows written before the field existed.
    return HomeHeroStudio.benchmarkKeyCount(
        sampleCount = sampleCount,
        successPercent = success,
        deltas = jitterDeltas
    ) >= HomeHeroStudio.MIN_BENCHMARK_JITTER_SAMPLES
}

@Composable
private fun ServerRowItem(
    profile: ProxyProfile,
    countryCode: String?,
    countryName: String = "",
    active: Boolean,
    selected: Boolean,
    result: BenchmarkResult?,
    probeState: ProbeState,
    swipeEnabled: Boolean,
    pendingDelete: Boolean,
    selectionMode: Boolean,
    checked: Boolean,
    onClick: () -> Unit,
    onMore: () -> Unit,
    onLongPress: () -> Unit,
    onSwipeDelete: () -> Unit,
    menuExpanded: Boolean = false,
    onMenuExpandedChange: (Boolean) -> Unit = {},
    onMenuAction: (ServerMenuAction) -> Unit = {},
    /** MARBLE_POLISH_V282 — the ping capsule is the row's own measurement target. */
    onPing: (() -> Unit)? = null
) {
    val colors = MaterialTheme.colorScheme
    val dismissState = rememberSwipeToDismissBoxState()
    // MARBLE_ONE_SURFACE_V285 — one row, one corner, in every state.
    //
    // The row used to morph its corner when it became the chosen/active node (16dp at rest, 32dp
    // selected). A tap therefore grew a *second*, rounder frame around a row whose own slab was
    // still flat, and the reveal behind it kept yet another radius: the reported "each server has
    // two boxes, and the one that appears on tap is more curved". Selection is already said twice
    // on the row — the tonal fill and the accent stripe — so the geometry is now a single fixed
    // rung of [MarbleRadius], shared by the swipe container and the slab it holds. Nothing about a
    // tap, a long-press or a swipe can change it.
    val rowShape: Shape = RoundedCornerShape(MarbleRadius.CARD.dp)

    // MARBLE_PLAIN_VOICE_V246 — the "Delete" reveal lives *behind* the row, and the report saw it
    // through a selected row's translucent fill, right behind the ping column and the ⋯. It is now
    // drawn only while the row is actually being swiped. Read in the draw phase, so a drag never
    // recomposes the row.
    val revealAlpha = remember(dismissState) {
        derivedStateOf { ServersRowSurface.revealAlpha(dismissState.progress) }
    }

    // MARBLE_CLEAN_ROW_V249 — and it is not merely invisible at rest, it is *absent*. A selected
    // row is translucent, which makes it a window onto whatever is behind it, and a layer at alpha
    // zero is still a layer. This boolean flips twice per drag (going in, coming back), which is
    // the whole recomposition budget the gate costs.
    val revealComposed = remember(dismissState) {
        derivedStateOf { ServersRowSurface.revealComposed(dismissState.progress) }
    }

    // Read in the composition: a semantics lambda is not a composable context.
    val revealDescription = trx("Delete")

    // The swipe only OPENS the delete: the row slides back if the user changes their mind, and
    // the row leaves with its own profile when the undo window starts.
    LaunchedEffect(pendingDelete, profile.id) {
        if (!pendingDelete && dismissState.currentValue != SwipeToDismissBoxValue.Settled) {
            dismissState.reset()
        }
    }

    SwipeToDismissBox(
        state = dismissState,
        // V244 — the row is its own rounded slab now, so the destructive reveal is clipped to
        // the same radius instead of showing square corners through it.
        //
        // MARBLE_ONE_SURFACE_V285 — the clip lives on the reveal *and* on the slab, never on the
        // container as well: a container clip plus a content clip of two different shapes is the
        // other half of the double frame, even when both are correct on their own.
        modifier = Modifier.fillMaxWidth(),
        backgroundContent = {
            // V241/V243: the destructive reveal is a neutral tonal step with error ink.
            // MARBLE_CLEAN_ROW_V249: it is a glyph, not a sentence. The word that used to sit here
            // was the thing the report kept seeing through a selected row, and a trash can on a
            // destructive wash never needed a caption. Its name is still spoken, by semantics.
            if (revealComposed.value) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(rowShape)
                        .background(colors.surfaceContainerHighest)
                        .graphicsLayer { alpha = revealAlpha.value }
                        .semantics { contentDescription = revealDescription }
                        .padding(horizontal = MarbleSpace.XL.dp),
                    contentAlignment = Alignment.CenterEnd
                ) {
                    MarbleGlyphIcon(
                        glyph = MarbleGlyph.TRASH,
                        color = colors.error,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        },
        enableDismissFromStartToEnd = false,
        gesturesEnabled = swipeEnabled,
        onDismiss = {
            // HapticFeedbackType.LongPress is the "this removed something" pulse, not a tap.
            onSwipeDelete()
        }
    ) {
        key(profile.id) {
            ServerRowContent(
                profile = profile,
                countryCode = countryCode,
                countryName = countryName,
                active = active,
                selected = selected,
                result = result,
                probeState = probeState,
                onClick = onClick,
                onMore = onMore,
                selectionMode = selectionMode,
                checked = checked,
                onLongPress = onLongPress,
                menuExpanded = menuExpanded,
                onMenuExpandedChange = onMenuExpandedChange,
                onMenuAction = onMenuAction,
                onPing = onPing,
                rowShape = rowShape
            )
        }
    }
}

/**
 * MARBLE_SERVERS_ATLAS_V244 — the row carries a place, not a protocol badge.
 *
 * | zone | content |
 * |---|---|
 * | start | the measured flag (or the protocol monogram when the location sweep has not answered), or the selection check |
 * | middle | name (bold) + "Germany · TLS · XHTTP" — the country, then how it carries traffic; never the address |
 * | ping | reserved 88dp: four semantic bars + the number, or a skeleton while measuring |
 * | end | one 48dp overflow target |
 *
 * The 38dp protocol chip is gone: a row can afford one leading identity, and "which country is
 * this?" is the question a server list is asked far more often than "which wire scheme?" — the
 * protocol is answered by the tile on a server with no measured location, and it still has its
 * own filter in the filter sheet. There is no Delete control here by design: the row is a
 * server, and the delete lives behind the swipe (with an undo) or the overflow sheet.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ServerRowContent(
    profile: ProxyProfile,
    countryCode: String?,
    countryName: String = "",
    active: Boolean,
    selected: Boolean,
    result: BenchmarkResult?,
    probeState: ProbeState,
    onClick: () -> Unit,
    onMore: () -> Unit,
    selectionMode: Boolean = false,
    checked: Boolean = false,
    onLongPress: (() -> Unit)? = null,
    // MARBLE_SERVER_BUBBLE_V256 — the row's own bubble. Hoisted, because the page has to be able
    // to close it when the row scrolls away or the selection changes; defaulted, because the row is
    // also drawn on its own by the layout tests, where a bubble would be a second thing on screen.
    menuExpanded: Boolean = false,
    onMenuExpandedChange: (Boolean) -> Unit = {},
    onMenuAction: (ServerMenuAction) -> Unit = {},
    /**
     * MARBLE_POLISH_V282 — measure *this* row, in the place the reading already lives.
     *
     * The page's verb was "test everything" or "test one subscription", and a single node could only
     * be measured from the overflow menu — two taps and a read, to ask one server how far away it is.
     * The capsule that carries the number is now the target that produces it: one tap anywhere on the
     * reading. Defaulted, because the layout tests draw the row without a page behind it.
     */
    onPing: (() -> Unit)? = null,
    rowShape: Shape? = null
) {
    val colors = MaterialTheme.colorScheme
    val strings = Tr.now
    val health = when {
        probeState == ProbeState.TESTING || probeState == ProbeState.QUEUED -> ServerHealth.UNTESTED
        result != null && (result.success <= 0 || result.latencyMs <= 0.0) -> ServerHealth.DEAD
        result == null -> ServerHealth.UNTESTED
        else -> serverHealthOf(result.latencyMs, result.success > 0)
    }
    val title = cleanServerName(profile.name).ifBlank { strings.node }
    // The country is measured once by the repository sweep and named here; the transport line
    // follows it. A server with no answer yet leads with its protocol instead of lying.
    val subtitle = ServersAtlas.rowSubtitle(profile = profile, countryName = countryName)
    val stateLabel = when {
        active -> trx("Active")
        selected -> trx("Selected")
        checked -> trx("Checked")
        else -> ""
    }
    // One tonal slab per row: quiet at rest, the success container when the tunnel is on it, and a
    // wash of the brand tone when this row is the route the Home pill will use or the row the reader
    // checked. Three states, one ladder (see `MarbleWash`), and no raw semantic container anywhere —
    // the second was the light-theme value the dark themes never repainted.
    val container = when {
        // The tunnel's own row keeps the status container at full strength: unlike the raw
        // `secondaryContainer` this ladder used to mix in, `successContainer` is defined for both
        // schemes, and here the colour is a *verdict* (the tunnel is on this node), not a selection.
        active -> colors.successContainer
        // MARBLE_POLISH_V282 — the selected row's slab was the *raw* light semantic container at
        // 38 % alpha, which on a dark or Amoled theme is a pale lavender wash behind dark text: a
        // selected row looked disabled rather than chosen. It is the primary tone washed instead,
        // which is the same "this one is picked" language the cards use.
        selected || checked -> lerp(colors.surfaceContainerLow, colors.primary, MarbleWash.SOFT)
        else -> colors.surfaceContainerLow
    }
    val accent = when {
        active -> colors.onSuccessContainer
        selected || checked -> colors.primary
        else -> colors.onSurface
    }
    // Read in the composition: a semantics lambda is not a composable context.
    val spokenPing = buildString {
        append(pingBadgeText(result, probeState))
        result?.takeIf { it.hasReliableJitter() }?.let { measured ->
            append(" · ${trx("Jitter")} ${faDigits(measured.jitterMs.roundToInt().toString())} ${trx("ms")}")
        }
    }
    val spokenAddress = "\u2068${profile.host}\u2069".takeIf { profile.host.isNotBlank() }
    val spokenActions = trx("Server actions")
    // MARBLE_ONE_SURFACE_V285 — the same fixed corner the page hands down; a row drawn on its own
    // (a layout test, a preview) gets the same rung rather than a private morph.
    val contentShape = rowShape ?: RoundedCornerShape(MarbleRadius.CARD.dp)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("server-row-${profile.id}")
            .heightIn(min = ServersDeck.ROW_MIN_HEIGHT_DP.dp)
            .clip(contentShape)
            // One opaque tonal surface per server row; layering a base plus a translucent wash
            // created the unwanted double-frame appearance on selected rows.
            .background(container)
            .combinedClickable(
                role = Role.Button,
                onClick = onClick,
                onLongClick = { onLongPress?.invoke() }
            )
            .semantics {
                this.selected = if (selectionMode) checked else selected
                stateDescription = stateLabel
                contentDescription = listOfNotNull(
                    title,
                    protocolShortLabel(profile),
                    spokenAddress,
                    stateLabel.takeIf { it.isNotBlank() },
                    spokenPing
                ).joinToString(" · ")
            }
            .padding(start = MarbleSpace.INNER.dp, end = MarbleSpace.XS.dp, top = MarbleSpace.SM.dp, bottom = MarbleSpace.SM.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MarbleSpace.SM.dp)
    ) {
        if (!selectionMode && (active || selected)) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(28.dp)
                    .clip(CircleShape)
                    .background(if (active) colors.success else colors.primary)
            )
        }
        if (selectionMode) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(if (checked) colors.primary else colors.surfaceContainerHighest),
                contentAlignment = Alignment.Center
            ) {
                if (checked) {
                    MarbleGlyphIcon(
                        glyph = MarbleGlyph.CHECK,
                        color = colors.onPrimary,
                        modifier = Modifier.size(13.dp),
                        weight = 1.25f
                    )
                }
            }
        } else {
            Box(contentAlignment = Alignment.Center) {
                ServerFlagTile(code = countryCode, profile = profile)
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(MarbleSpace.HAIR.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MarbleSpace.ROW_GAP.dp)
            ) {
                Text(
                    text = title,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("server-row-title-${profile.id}"),
                    color = accent,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            // MARBLE_SERVERS_SELECTOR_V282 — the transport line may wrap to two lines instead of
            // slicing a Persian country name mid-word (`آلما…`), and it steps up one veil rung so a
            // 12sp label on a tonal slab is no longer the lightest thing on the row. The row's own
            // height cap still holds: two lines plus the title is exactly ROW_MAX_HEIGHT_DP.
            Text(
                text = if (active) "${trx("Active")} · $subtitle" else subtitle,
                modifier = Modifier.testTag("server-row-transport-${profile.id}"),
                color = colors.onSurfaceVariant.copy(alpha = MarbleVeil.NEAR),
                style = MaterialTheme.typography.labelSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        ServerPingCell(
            result = result,
            probeState = probeState,
            health = health,
            // The column is reserved before the first measurement, so a result never shifts the
            // row — and MARBLE_POLISH_V282 made it a press target, so the reservation is read from
            // the deck rather than typed here a second time: one number, three readers (row, test,
            // the atlas width budget).
            modifier = Modifier
                .width(ServersDeck.PING_COLUMN_WIDTH_DP.dp)
                .testTag("server-row-ping-${profile.id}"),
            onTap = onPing
        )

        // MARBLE_SERVER_BUBBLE_V256 — the overflow is the bubble's anchor, not a sheet's trigger.
        Box {
            MarbleIconButton(
                glyph = MarbleGlyph.MORE,
                onClick = onMore,
                tint = colors.onSurfaceVariant,
                contentDescription = "$spokenActions: $title",
                modifier = Modifier
                    .size(48.dp)
                    .testTag("server-row-more-${profile.id}")
            )
            ServerActionBubble(
                expanded = menuExpanded,
                onDismiss = { onMenuExpandedChange(false) },
                onAction = onMenuAction
            )
        }
    }
}

/**
 * The ping, promoted to the most important number on the row: a four-level bar for the glance,
 * the number for the fact, in one tonal capsule inside the reserved 88dp column.
 */
@Composable
private fun ServerPingCell(
    result: BenchmarkResult?,
    probeState: ProbeState,
    health: ServerHealth,
    modifier: Modifier = Modifier,
    /** MARBLE_POLISH_V282 — the reading *is* the measurement: tapping it re-runs it. */
    onTap: (() -> Unit)? = null
) {
    val colors = MaterialTheme.colorScheme
    val strings = Tr.now
    val measuring = probeState == ProbeState.TESTING || probeState == ProbeState.QUEUED
    val readout = when {
        measuring -> PingReadout.UNKNOWN
        result == null -> PingReadout.UNKNOWN
        else -> pingReadout(result.latencyMs, result.success > 0)
    }
    // MARBLE_ONE_LANGUAGE_V281 — the reading names a tone; the token file colours it. A timeout is
    // the calm "lost" tone every other gauge uses, not a fourth private grey.
    val tone = colors.toneColor(pingTone(readout, health))
    val text = when {
        measuring -> ""
        result == null -> strings.pingIdleValue
        readout == PingReadout.TIMEOUT -> strings.pingFailedShort
        readout == PingReadout.UNKNOWN -> strings.pingIdleValue
        else -> faDigits(result.latencyMs.roundToInt().toString())
    }
    val reported = readout == PingReadout.FAST ||
        readout == PingReadout.OK ||
        readout == PingReadout.SLOW
    val unit = if (text.isNotEmpty() && reported) " ms" else ""

    // MARBLE_SERVERS_SELECTOR_V282 — the capsule is one fixed width for *every* state, and the
    // waiting state lives inside it. It used to be two different widths: a measured row drew a
    // 76dp pill and a row being probed drew a wave ring plus a skeleton, so the column visibly
    // twitched as a sweep walked down the list. Same box, same end edge, in all three states.
    // The *column* is the target, not the 76dp capsule inside it: a reading is a 32dp object, and a
    // 32dp target is the bug this pass exists to fix. The reserved 88dp box is at least 48dp tall on
    // every row, so that is where the tap lives.
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .then(
                if (onTap != null && !measuring) {
                    Modifier
                        .clip(RoundedCornerShape(MarbleRadius.ROW_ICON.dp))
                        .clickable(role = Role.Button, onClick = onTap)
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.CenterEnd
    ) {
        Column(
            modifier = Modifier
                .width(ServersDeck.PING_CAPSULE_WIDTH_DP.dp)
                .heightIn(min = if ((result?.sampleCount ?: 0) >= 2) 46.dp else 32.dp)
                .clip(RoundedCornerShape(MarbleRadius.ROW_ICON.dp))
                .background(tone.copy(alpha = MarbleWash.SOFT))
                .padding(horizontal = MarbleSpace.ROW_GAP.dp, vertical = MarbleSpace.XS.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.End
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MarbleSpace.XS.dp)
            ) {
                if (measuring) {
                    MarbleWaveRing(size = MarbleMeasure.GLYPH_SM_DP.dp, color = tone)
                    MarbleSkeleton(
                        modifier = Modifier.weight(1f),
                        height = MarbleSpace.SM.dp,
                        shape = CircleShape
                    )
                } else {
                    PingBars(readout = readout, tone = tone)
                    Text(
                        text = text + unit,
                        modifier = Modifier.weight(1f),
                        color = tone,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum"
                        ),
                        textAlign = TextAlign.End,
                        maxLines = 1
                    )
                }
            }
            val jitterAvailable = result.hasReliableJitter()
            if (jitterAvailable) {
                Text(
                    text = "J ${faDigits(result!!.jitterMs.roundToInt().toString())} ${trx("ms")}",
                    modifier = Modifier.testTag("server-row-jitter-${result.profileId}"),
                    color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1
                )
            }
        }
    }
}

/** Four bars, lit from the bottom. A timeout lights none: no reply is not a weak reply. */
@Composable
private fun PingBars(readout: PingReadout, tone: Color) {
    // MARBLE_ONE_LANGUAGE_V281 — the heights were four literals typed here and the idle bars were a
    // second private grey; both belong to the shared meter now.
    MarbleLevelBars(level = pingBars(readout), tone = tone)
}

/**
 * MARBLE_SERVERS_ATLAS_V244 — the sheet answers only what the page cannot show.
 *
 * The group chip strip moved to the sources rail and the "This group" action list moved to the
 * sources sheet, so this sheet has one job again: order, narrow and regroup. It also exposes the
 * latency ceiling the filter model always supported but the page never offered, and one row to
 * re-run the flag sweep.
 */
@Composable
private fun ServersFilterSheet(
    repo: AppRepository,
    protocolTallies: List<com.marbleng.app.core.ProtocolTally>,
    onClearSearch: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val settings = repo.settings
    // MARBLE_ONE_RESET_V261 — the same predicate the model uses, plus the source the repository
    // owns, so the sheet offers its reset in exactly the states the page would.
    val narrowing = ServersQuery.narrows(
        settings = settings,
        sourcesNarrow = repo.librarySourceFilter != "all"
    )

    MarbleBottomSheet(
        title = trx("Sort & Filter"),
        subtitle = trx("Order the list, narrow it, or regroup it by country"),
        onDismiss = onDismiss,
        scrollable = true
    ) {
        if (narrowing) {
            MarbleButton(
                label = trx("Reset Filters"),
                glyph = MarbleGlyph.CLOSE,
                style = MarbleButtonStyle.TINTED,
                compact = true,
                onClick = { resetServersFilters(repo, settings) { onClearSearch() } },
                modifier = Modifier.fillMaxWidth()
            )
        }

        MarbleSectionHeader(title = trx("Sort Order"))
        MarbleCard {
            serverSortChoices().forEachIndexed { idx, (mode, label) ->
                if (idx > 0) MarbleDivider()
                MarbleChoiceRow(
                    title = label,
                    selected = settings.nodeSortMode == mode,
                    glyph = MarbleGlyph.TUNERS,
                    iconTint = colors.primary,
                    onClick = { repo.updateSettings(settings.copy(nodeSortMode = mode)) }
                )
            }
        }

        if (protocolTallies.size > 1) {
            MarbleSectionHeader(title = trx("Protocol"))
            MarbleChipStrip {
                MarblePillChip(
                    label = trx("All protocols"),
                    selected = settings.serversProtocolFilter.isBlank(),
                    accent = colors.secondary,
                    onClick = { repo.updateSettings(settings.copy(serversProtocolFilter = "")) }
                )
                protocolTallies.forEach { tally ->
                    MarblePillChip(
                        label = "${tally.scheme} (${tally.count})",
                        selected = settings.serversProtocolFilter.equals(tally.scheme, ignoreCase = true),
                        accent = colors.secondary,
                        onClick = {
                            val next = if (
                                settings.serversProtocolFilter.equals(tally.scheme, ignoreCase = true)
                            ) {
                                ""
                            } else {
                                tally.scheme
                            }
                            repo.updateSettings(settings.copy(serversProtocolFilter = next))
                        }
                    )
                }
            }
        }

        // V244 — the filter model always had a latency ceiling; the page never showed it.
        MarbleSectionHeader(title = trx("Latency ceiling"))
        MarbleChipStrip {
            ServersQuery.MAX_PING_CHOICES.forEach { choice ->
                MarblePillChip(
                    label = if (choice == ServersQuery.MAX_PING_OFF) {
                        trx("Off")
                    } else {
                        "${faDigits("$choice")} ms"
                    },
                    selected = settings.serversMaxPingMs == choice,
                    accent = colors.warning,
                    onClick = { repo.updateSettings(settings.copy(serversMaxPingMs = choice)) }
                )
            }
        }

        MarbleSectionHeader(title = trx("Display Options"))
        MarbleCard {
            MarbleSwitchRow(
                title = trx("Reverse sort direction"),
                checked = settings.nodeSortReverse,
                glyph = MarbleGlyph.TUNERS,
                iconTint = colors.secondary,
                onCheckedChange = { repo.updateSettings(settings.copy(nodeSortReverse = it)) }
            )
            MarbleDivider()
            MarbleSwitchRow(
                title = trx("Group by country"),
                subtitle = trx("Organize servers by exit country instead of subscription"),
                checked = settings.serversGroupByCountry,
                glyph = MarbleGlyph.GLOBE,
                iconTint = colors.tertiary,
                onCheckedChange = { repo.updateSettings(settings.copy(serversGroupByCountry = it)) }
            )
            MarbleDivider()
            MarbleSwitchRow(
                title = trx("Only reachable servers"),
                subtitle = trx("Hide servers whose last test failed"),
                checked = settings.serversOnlyReachable,
                glyph = MarbleGlyph.CHECK,
                iconTint = colors.success,
                onCheckedChange = { repo.updateSettings(settings.copy(serversOnlyReachable = it)) }
            )
        }

        // Measurement belongs to the page's Test all action and the per-source cards in Sources.
        // Flag scans live in Sources as well; repeating either verb here made the filter sheet a
        // second, hidden action panel rather than a place to sort and narrow the list.

    }
}

@Composable
internal fun SubscriptionManageSheet(
    repo: AppRepository,
    subscription: Subscription,
    nameDraft: String,
    urlDraft: String,
    onNameChange: (String) -> Unit,
    onUrlChange: (String) -> Unit,
    onSave: () -> Unit,
    onRequestDelete: () -> Unit,
    onDismiss: () -> Unit,
    onViewNodes: (() -> Unit)? = null
) {
    val colors = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    val failedCount = repo.failedSubscriptionNodeCount(subscription.id, "TUNNEL")
    val subProfiles = repo.libraryProfiles.filter { it.subscriptionId == subscription.id }
    val benchmarks = repo.benchmarks.associateBy { it.profileId }
    val reachableCount = subProfiles.count { profile ->
        val res = benchmarks[profile.id]
        res != null && res.success > 0 && res.latencyMs > 0.0
    }
    val refreshing = subscription.id in repo.refreshingSources
    val nowMs = remember { System.currentTimeMillis() }
    val plan = PlanStatus.of(subscription, nowMs)
    val persian = Tr.now.language == MarbleLanguage.FA
    val stripeColor = sourceStripeColor(stripeTone(subscription.id))
    val isRemote = subscription.url.isNotBlank()
    val updatedLabel = if (subscription.updatedAt > 0L) {
        trx(relativeTimeLabel(subscription.updatedAt))
    } else {
        trx("Never synced")
    }

    // Resolved in the composition: onClick is not a composable scope.
    val copySubscriptionUrlLabel = trx("Copy subscription URL")
    val subscriptionUrlCopiedNotice = trx("Subscription URL copied")
    val linksCopiedNotice = trx("Subscription links copied")

    MarbleBottomSheet(
        title = subscription.name,
        subtitle = trx("Manage subscription URL, links and failed nodes"),
        onDismiss = onDismiss,
        scrollable = true
    ) {
        // ── Expressive Header Overview Card ──────────────────────────────────────────────────
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(MarbleRadius.CARD.dp))
                .background(lerp(colors.surfaceContainerLow, stripeColor, 0.08f))
                .padding(MarbleSpace.TILE.dp),
            verticalArrangement = Arrangement.spacedBy(MarbleSpace.INNER.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MarbleSpace.MD.dp)
            ) {
                MarbleSourceStripe(id = subscription.id, selected = false, height = 46.dp)
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(
                            marbleExpressiveShape(
                                if (isRemote) {
                                    MarbleExpressiveMotif.DIAMOND
                                } else {
                                    MarbleExpressiveMotif.ARCH
                                }
                            )
                        )
                        .background(stripeColor.copy(alpha = MarbleWash.TINT)),
                    contentAlignment = Alignment.Center
                ) {
                    if (refreshing) {
                        MarbleWaveRing(size = 20.dp, color = stripeColor)
                    } else {
                        MarbleGlyphIcon(
                            glyph = if (isRemote) MarbleGlyph.LINK else MarbleGlyph.FOLDER,
                            color = stripeColor,
                            modifier = Modifier.size(20.dp),
                            weight = 1.15f
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(MarbleSpace.XS.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(MarbleSpace.ROW_GAP.dp)
                    ) {
                        PlanChip(
                            label = trx(if (isRemote) "Remote" else "Local"),
                            tint = stripeColor
                        )
                        Text(
                            text = "${faDigits("${subProfiles.size}")} ${Tr.now.serversUnit}",
                            color = colors.onSurface,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                        )
                    }
                    Text(
                        text = if (reachableCount > 0) {
                            "$updatedLabel · ${faDigits("$reachableCount")} ${trx("reachable")}"
                        } else {
                            updatedLabel
                        },
                        color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (!plan.isEmpty) {
                MarblePlanPlate(status = plan, persian = persian)
            }

            if (plan.hasQuota) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(MarbleSpace.SM.dp)
                ) {
                    SubscriptionStatCell(
                        label = trx("Upload"),
                        value = faDigits(formatBytes(subscription.uploadBytes)),
                        tint = colors.secondary,
                        modifier = Modifier.weight(1f)
                    )
                    SubscriptionStatCell(
                        label = trx("Download"),
                        value = faDigits(formatBytes(subscription.downloadBytes)),
                        tint = colors.primary,
                        modifier = Modifier.weight(1f)
                    )
                    SubscriptionStatCell(
                        label = trx("Remaining"),
                        value = faDigits(PlanStatus.formatBytes(plan.remainingBytes)),
                        tint = planToneColor(plan.tone),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // ── Quick Actions ────────────────────────────────────────────────────────────────────
        Column(verticalArrangement = Arrangement.spacedBy(MarbleSpace.SM.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(MarbleSpace.SM.dp)
            ) {
                if (isRemote) {
                    MarbleButton(
                        label = trx(if (refreshing) "Refreshing..." else "Refresh"),
                        glyph = MarbleGlyph.REFRESH,
                        style = MarbleButtonStyle.TINTED,
                        compact = true,
                        enabled = !repo.busy && !refreshing,
                        onClick = { repo.refresh(subscription.id) },
                        modifier = Modifier.weight(1f)
                    )
                }
                MarbleButton(
                    label = trx("Test nodes"),
                    glyph = MarbleGlyph.GAUGE,
                    style = MarbleButtonStyle.TINTED,
                    compact = true,
                    enabled = subProfiles.isNotEmpty() && !repo.probeActive,
                    onClick = {
                        repo.pingProfiles(
                            profiles = subProfiles,
                            scopeLabel = subscription.name,
                            scopeId = subscription.id
                        )
                    },
                    modifier = Modifier.weight(1f)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(MarbleSpace.SM.dp)
            ) {
                if (isRemote) {
                    MarbleButton(
                        label = copySubscriptionUrlLabel,
                        glyph = MarbleGlyph.LINK,
                        style = MarbleButtonStyle.SECONDARY,
                        compact = true,
                        onClick = {
                            val link = urlDraft.trim().takeIf { it.isNotBlank() } ?: subscription.url
                            if (link.isNotBlank()) {
                                clipboard.setText(AnnotatedString(link))
                                repo.setRuntimeMessage(subscriptionUrlCopiedNotice)
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
                MarbleButton(
                    label = trx("Copy links"),
                    glyph = MarbleGlyph.COPY,
                    style = MarbleButtonStyle.SECONDARY,
                    compact = true,
                    enabled = subProfiles.isNotEmpty(),
                    onClick = {
                        val text = repo.subscriptionRawText(subscription.id)
                        if (text.isNotBlank()) {
                            clipboard.setText(AnnotatedString(text))
                            repo.setRuntimeMessage(linksCopiedNotice)
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            }
            if (onViewNodes != null) {
                MarbleButton(
                    label = trx("View servers"),
                    glyph = MarbleGlyph.LAYERS,
                    style = MarbleButtonStyle.TINTED,
                    compact = true,
                    onClick = onViewNodes,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        if (failedCount > 0) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(MarbleRadius.CARD.dp))
                    .background(colors.warning.copy(alpha = MarbleWash.TINT))
            ) {
                MarbleListItem(
                    title = "${trx("Remove Failed Servers")} (${faDigits("$failedCount")})",
                    subtitle = trx("Prune unreachable nodes from this subscription"),
                    glyph = MarbleGlyph.TRASH,
                    iconTint = colors.warning,
                    onClick = {
                        repo.removeFailedSubscriptionNodes(subscription.id, "TUNNEL")
                        onDismiss()
                    }
                )
            }
        }

        // ── Edit Source Details ──────────────────────────────────────────────────────────────
        MarbleCard(contentPadding = PaddingValues(MarbleSpace.TILE.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(MarbleSpace.INNER.dp)) {
                Text(
                    text = trx("Edit subscription"),
                    color = colors.onSurface,
                    style = MaterialTheme.typography.titleSmallEmphasized
                )
                MarbleTextField(
                    label = trx("Subscription Name"),
                    value = nameDraft,
                    onValueChange = onNameChange
                )
                MarbleTextField(
                    label = trx("HTTPS Subscription URL"),
                    value = urlDraft,
                    onValueChange = onUrlChange,
                    placeholder = "https://..."
                )
                MarbleButton(
                    label = trx("Save Changes"),
                    onClick = onSave,
                    enabled = nameDraft.trim().isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(MarbleRadius.CARD.dp))
                .background(colors.error.copy(alpha = MarbleWash.FAINT))
        ) {
            MarbleListItem(
                title = trx("Delete Subscription"),
                titleColor = colors.error,
                glyph = MarbleGlyph.TRASH,
                iconTint = colors.error,
                onClick = onRequestDelete
            )
        }
    }
}

@Composable
private fun SubscriptionStatCell(
    label: String,
    value: String,
    tint: Color,
    modifier: Modifier = Modifier
) {
    // MARBLE_ONE_LANGUAGE_V281 — one of five private drawings of "a label and a value in a tonal
    // box". The shared tile owns the corner, the wash, the air and the tabular value; this page
    // keeps the compact density because three of them share a row inside a subscription card.
    MarbleStatTile(
        label = label,
        value = value,
        tint = tint,
        compact = true,
        modifier = modifier
    )
}

@Composable
internal fun ServerQrShareSheet(
    profile: ProxyProfile,
    onCopy: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val payload = profile.raw.ifBlank { profile.configJson }
    val qr = remember(payload) { runCatching { QrCode.encode(payload) }.getOrNull() }

    MarbleBottomSheet(
        title = cleanServerName(profile.name),
        subtitle = protocolShortLabel(profile),
        onDismiss = onDismiss
    ) {
        MarbleCard(contentPadding = PaddingValues(MarbleSpace.XXL.dp)) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(MarbleSpace.LG.dp)
            ) {
                if (qr != null) {
                    // MARBLE_POLISH_V282 — the only two literal colours left in `ui/` outside the
                    // flag art, and they are literal *on purpose*: a QR is read by a camera, so its
                    // light and dark must be an absolute contrast (near-black modules on white),
                    // never the theme's surface pair — a "themed" QR is a QR that fails to scan on a
                    // dark phone. What was missing is this sentence, and the box's own quiet border,
                    // so the white square no longer reads as a floating artifact of the sheet.
                    Box(
                        modifier = Modifier
                            .size(220.dp)
                            .clip(RoundedCornerShape(MarbleRadius.CONTROL.dp))
                            .background(Color.White)
                            .border(
                                width = 1.dp,
                                color = colors.onSurface.copy(alpha = MarbleWash.FAINT),
                                shape = RoundedCornerShape(MarbleRadius.CONTROL.dp)
                            )
                            .padding(MarbleSpace.TILE.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val edge = qr.size.coerceAtLeast(1)
                            val cell = size.minDimension / edge
                            for (r in 0 until edge) {
                                for (c in 0 until edge) {
                                    if (qr.isDark(r, c)) {
                                        drawRect(
                                            color = Color(0xFF1C1C1E),
                                            topLeft = Offset(c * cell, r * cell),
                                            size = Size(cell + 0.5f, cell + 0.5f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Text(
                        text = trx("Config is too large for a single QR code — copy the text link below."),
                        color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }

                MarbleButton(
                    label = trx("Copy Share Link"),
                    glyph = MarbleGlyph.COPY,
                    onClick = { onCopy(payload) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

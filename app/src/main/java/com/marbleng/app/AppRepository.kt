package com.marbleng.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.compose.runtime.*
import com.marbleng.app.core.*
import com.marbleng.app.data.AppStore
import com.marbleng.app.jitter.JitterMode
import com.marbleng.app.jitter.ScoreEngine
import com.marbleng.app.jitter.SmartJitterController
import com.marbleng.app.model.*
import com.marbleng.app.quicktile.MarbleQuickTileService
import com.marbleng.app.net.*
import com.marbleng.app.vpn.MarbleVpnService
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.exp
import kotlin.math.roundToInt

data class AppUpdateInfo(
    val version: String,
    val tag: String,
    val title: String,
    val notes: String,
    val url: String,
    // MARBLE_LATEST_VERSION_RULE_V235 — the label and the moment of the winning release,
    // carried so the dialog can say *what kind* of newest build this is. Under the one
    // rule a pre-release can be the newest published version; hiding that would be the
    // app keeping a second, silent rule.
    val prerelease: Boolean = false,
    val publishedAt: String = ""
)

data class ServerIntelInfo(
    val endpoint: String,
    val ip: String,
    val ipType: String = "",
    val city: String = "",
    val region: String = "",
    val country: String = "",
    val countryCode: String = "",
    val flag: String = "",
    val asn: String = "",
    val organization: String = "",
    val isp: String = "",
    val domain: String = "",
    val hosting: Boolean = false,
    val proxy: Boolean = false,
    val vpn: Boolean = false,
    val tor: Boolean = false,
    val fetchedAt: Long = System.currentTimeMillis()
) {
    val datacenterLabel: String
        get() = organization.ifBlank { isp.ifBlank { "Unknown network" } }

    val locationLabel: String
        get() = listOf(city, region, country).filter(String::isNotBlank).distinct().joinToString(", ")
}

internal const val PROVISIONAL_PING_FLOOR_MS = 1

class AppRepository(private val context: Context, val xray: XrayManager) {
    // MARBLE_SINGBOX_GEO_ROUTING_V222 — the sing-box manager materialises geo rule sets from the
    // same .dat snapshot the Xray engine indexes, so both engines route the same tags.
    val singBox: SingBoxManager = SingBoxManager(context) {
        xray.refreshGeoAssetIndex(settings)
    }.also { xray.singBox = it }

    val activeCoreEngine: CoreEngine get() = parseCoreEngine(settings.coreEngineId)

    val deviceCores: Int = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)

    val deviceMemoryMb: Long = runCatching {
        val manager = context.getSystemService(android.app.ActivityManager::class.java)
        val info = android.app.ActivityManager.MemoryInfo()
        manager?.getMemoryInfo(info)
        val bytes = info?.totalMem ?: 0L
        (bytes / (1024L * 1024L)).coerceAtLeast(0L)
    }.getOrDefault(0L)

    fun recommendedPingParallelism(method: ProbeMethod = settings.probeMethod): Int =
        PingParallel.recommend(deviceCores, deviceMemoryMb, method)

    fun effectivePingParallelism(method: ProbeMethod = settings.probeMethod): Int =
        PingParallel.resolve(settings, deviceCores, deviceMemoryMb, method)

    fun pingParallelismSummary(method: ProbeMethod = settings.probeMethod): String =
        PingParallel.describe(deviceCores, deviceMemoryMb, method)

    private val CANARY_NODES = 3

    val coreStartPhase: String
        get() = if (activeCoreEngine == CoreEngine.SINGBOX) singBox.lastStartPhase else xray.lastStartPhase

    val coreStartError: String
        get() = if (activeCoreEngine == CoreEngine.SINGBOX) singBox.lastStartError else xray.lastStartError

    private val store = AppStore(context)
    private val io = Executors.newFixedThreadPool(3, NamedThreads.factory("marble-repo-io"))

    private val statusWorker = Executors.newSingleThreadExecutor(NamedThreads.factory("marble-status"))

    private val startupGate = RecentKeyGate()

    private val warmupWorker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "marble-connect-warmup").apply { isDaemon = true }
    }
    private val statusRefreshInFlight = AtomicBoolean(false)

    private val taskInFlight = AtomicBoolean(false)

    private val activeTask = AtomicReference<Future<*>?>(null)

    private val rankGate = SmartRankGate()

    /**
     * MARBLE_MAGIC_CONNECT_V286 — the one-tap connect's own gate.
     *
     * One instance, one flow: the Home button and the Servers button are two doors into the same
     * run, so a tap on one while the other is measuring answers BUSY instead of starting a second
     * ranking. It is separate from [rankGate] on purpose — Smart Rank is a measurement the reader
     * watches, magic connect is a connect they asked for, and a shared one-second cooldown would
     * make either refuse the other's second tap.
     */
    private val magicGate = SmartRankGate()

    /** True while a magic-connect ranking run is in flight; both buttons read it for their label. */
    var magicConnectInFlight by mutableStateOf(false)
        private set

    private val SETTINGS_WRITE_DEBOUNCE_MS = 400L

    private val settingsWriter = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "marble-settings-writer").apply { isDaemon = true }
    }
    private val settingsWriteLock = Any()
    private var settingsWritePending: AppSettings? = null
    private var settingsWriteFuture: ScheduledFuture<*>? = null

    private val iranScanner = Executors.newSingleThreadExecutor(NamedThreads.factory("marble-iran"))
    private val iranScanInFlight = java.util.concurrent.atomic.AtomicBoolean(false)
    private val iranPolicyGeneration = java.util.concurrent.atomic.AtomicLong(0L)

    val intelligence = MarbleIntelligence(context).also {
        singBox.intelligence = it
        xray.intelligence = it
    }
    private val iranDetector = IranModeDetector(context, intelligence)
    private val bugFinder = BugFinder(context, xray, singBox)
    private val diagnostics = RuntimeDiagnostics(context)

    val profiles = mutableStateListOf<ProxyProfile>().apply { addAll(store.loadProfiles()) }
    val subscriptions = mutableStateListOf<Subscription>().apply { addAll(store.loadSubscriptions()) }
    val history = mutableStateListOf<ConnectionRecord>().apply { addAll(store.loadHistory()) }

    var settings by mutableStateOf(store.settings()); private set

    // MARBLE_NOTIFICATION_COUNCIL_V231 — the notifier speaks the language the app speaks, resolved
    // lazily so a language change in Settings reaches the next notification, not the next launch.
    // MARBLE_NOTIFICATION_THEME_V276 — the shade's accent follows the same setting the Notifications
    // page writes, resolved lazily so a theme change reaches the next repost, not the next launch.
    private val notifier = SmartNotifier(
        context = context,
        languageSource = { settings.appLanguage },
        themeSource = { NotificationTheme.fromId(settings.notificationTheme) }
    )

    private fun normalizeLibrarySourceFilter(id: String): String = when {
        id == "all" -> "all"
        id == "manual" -> "manual"
        subscriptions.any { it.id == id } -> id
        else -> "all"
    }

    var librarySourceFilter by mutableStateOf(
        normalizeLibrarySourceFilter(store.librarySourceFilter())
    )
        private set

    var lastAppTab by mutableStateOf(store.lastAppTab())
        private set

    var lastSettingsTab by mutableStateOf(store.lastSettingsTab())
        private set

    fun rememberAppTab(name: String) {
        val normalized = name.trim().ifBlank { "DECK" }
        if (lastAppTab == normalized) return
        lastAppTab = normalized
        store.setLastAppTab(normalized)
    }

    fun rememberSettingsTab(name: String) {
        val normalized = name.trim().ifBlank { "GENERAL" }
        if (lastSettingsTab == normalized) return
        lastSettingsTab = normalized
        store.setLastSettingsTab(normalized)
    }

    var lastSettingsPage by mutableStateOf(store.lastSettingsPage())
        private set

    fun rememberSettingsPage(name: String) {
        val normalized = name.trim().ifBlank { "hub" }
        if (lastSettingsPage == normalized) return
        lastSettingsPage = normalized
        store.setLastSettingsPage(normalized)
    }

    fun diagnosticsEvent(component: String, event: String, vararg fields: Pair<String, Any?>) {
        diagnostics.event(component, event, *fields)
    }

    fun selectLibrarySource(id: String) {
        val normalized = normalizeLibrarySourceFilter(id)
        if (librarySourceFilter == normalized) return
        librarySourceFilter = normalized
        store.setLibrarySourceFilter(normalized)
        diagnostics.event(
            "LIBRARY",
            "source-selected",
            "source" to normalized.take(24),
            "name" to libraryScopeLabel(normalized)
        )
    }

    var libraryCollapsedSources by mutableStateOf(store.libraryCollapsedSources())
        private set

    fun setLibrarySourceCollapsed(sourceId: String, collapsed: Boolean) {
        val next = libraryCollapsedSources.toMutableSet().apply {
            if (collapsed) add(sourceId) else remove(sourceId)
        }
        if (next == libraryCollapsedSources) return
        libraryCollapsedSources = next
        store.setLibraryCollapsedSources(next)
    }

    // MARBLE_SETTINGS_COLLAPSE_MEMORY_V220 — the Settings hub remembers which groups are closed,
    // per group key, across restarts. Same shape as the library's collapsed sources.
    var settingsCollapsedGroups by mutableStateOf(store.settingsCollapsedGroups())
        private set

    fun setSettingsGroupCollapsed(groupKey: String, collapsed: Boolean) {
        val next = settingsCollapsedGroups.toMutableSet().apply {
            if (collapsed) add(groupKey) else remove(groupKey)
        }
        if (next == settingsCollapsedGroups) return
        settingsCollapsedGroups = next
        store.setSettingsCollapsedGroups(next)
    }

    fun setSettingsGroupsCollapsed(collapsed: Set<String>) {
        if (collapsed == settingsCollapsedGroups) return
        settingsCollapsedGroups = collapsed.toSet()
        store.setSettingsCollapsedGroups(settingsCollapsedGroups)
    }

    fun ensureLibrarySourceSelectionValid() {
        val normalized = normalizeLibrarySourceFilter(librarySourceFilter)
        if (normalized != librarySourceFilter) {
            librarySourceFilter = normalized
            store.setLibrarySourceFilter(normalized)
            diagnostics.event("LIBRARY", "source-selection-repaired", "source" to normalized)
        }
    }

    private data class LibraryTarget(val id: String, val name: String)

    private fun resolveLibraryTarget(id: String): LibraryTarget? = when {
        id == "manual" -> LibraryTarget("manual", "Manual")
        id == "all" || id.isBlank() -> null
        else -> subscriptions.firstOrNull { it.id == id }?.let { LibraryTarget(it.id, it.name) }
    }

    fun intakeTargetOrManual(id: String): String = resolveLibraryTarget(id)?.id ?: "manual"

    val libraryProfiles: List<ProxyProfile>
        get() = profiles.toList().distinctBy { it.id }

    private fun enabledProfilesSnapshot(): List<ProxyProfile> =
        profiles.toList().distinctBy { it.id }

    private fun libraryScopeSnapshot(sourceId: String): List<ProxyProfile> {
        val available = enabledProfilesSnapshot()
        return when (sourceId) {
            "all" -> available
            "manual" -> available.filter { it.subscriptionId == "manual" }
            else -> {
                if (subscriptions.none { it.id == sourceId }) emptyList()
                else available.filter { it.subscriptionId == sourceId }
            }
        }
    }

    fun libraryScopeLabel(sourceId: String): String = when (sourceId) {
        "all" -> "All sources"
        "manual" -> "Manual"
        else -> subscriptions.firstOrNull { it.id == sourceId }?.name ?: "Missing source"
    }

    fun refreshLibrarySource(sourceId: String) {
        when (sourceId) {
            "all" -> refreshAll()
            "manual" -> message = "Manual source has no remote subscription to refresh"
            else -> {
                val sub = subscriptions.firstOrNull { it.id == sourceId }
                when {
                    sub == null -> message = "Selected server source no longer exists"
                    sub.url.isBlank() -> message = "${sub.name} is a local source • nothing remote to refresh"
                    else -> refresh(sub.id)
                }
            }
        }
    }

    private fun migrateLocalSourceOwnershipIfNeeded() {
        val localIds = subscriptions.asSequence()
            .filter { it.url.isBlank() }
            .mapTo(mutableSetOf()) { it.id }
        var changed = false
        for (index in profiles.indices) {
            val current = profiles[index]
            val userOwnedBucket = current.subscriptionId == "manual" ||
                current.subscriptionId in localIds
            if (userOwnedBucket && current.sourceManaged) {
                profiles[index] = current.copy(sourceManaged = false)
                changed = true
            }
        }
        if (changed) store.saveProfiles(profiles)
    }

    private fun reconcileProfilesWithTheirLinks() {
        var changed = false
        val repaired = mutableListOf<String>()
        for (index in profiles.indices) {
            val current = profiles[index]
            val repairedProfile = runCatching { reconcileWithLink(current) }.getOrNull() ?: continue
            profiles[index] = repairedProfile
            repaired += current.name
            changed = true
        }
        if (!changed) return
        store.saveProfiles(profiles)
        diagnostics.event(
            "APP",
            "profile-link-reconcile",
            "repaired" to repaired.size,
            "profiles" to repaired.take(12).joinToString(",")
        )
    }

    private fun reconcileWithLink(profile: ProxyProfile): ProxyProfile? {
        val link = SingBoxConfigBuilder.shareLink(profile) ?: return null
        val derived = ProxyParser.parseInput(link).singleOrNull() ?: return null
        val derivedJson = derived.configJson.takeIf { it.isNotBlank() } ?: return null

        if (LinkWireParity.matches(profile, derived)) return null
        return profile.copy(
            scheme = derived.scheme,
            configJson = derivedJson,
            host = derived.host,
            port = derived.port,
            transport = derived.transport,
            security = derived.security
        )
    }

    var networkSnapshot by mutableStateOf(intelligence.currentSnapshot()); private set
    var intelligenceStatus by mutableStateOf(IntelligenceStatus()); private set
    var sentinel by mutableStateOf(PrivacySentinelState()); private set
    var iranMode by mutableStateOf(IranModeState()); private set
    var state by mutableStateOf("DISCONNECTED"); private set
    var stateDetail by mutableStateOf(""); private set

    var activeProfileId by mutableStateOf(""); private set
    var activeProfileSourceId by mutableStateOf(""); private set

    var selectedProfileId by mutableStateOf(store.lastProfileId()); private set
    var selectedProfileSourceId by mutableStateOf(store.lastProfileSourceId()); private set
    var busy by mutableStateOf(false); private set

    private var messageState by mutableStateOf("")

    /**
     * MARBLE_NOTIFICATION_COUNCIL_V231 — a notification tap names the page it wants. The activity
     * writes it here, the root shell consumes it once and does the navigation; no notification
     * knows how the app's navigation graph is built.
     */
    var pendingNotificationPage by mutableStateOf(""); private set

    fun requestNotificationPage(routeId: String) {
        if (routeId.isBlank()) return
        pendingNotificationPage = routeId.trim()
    }

    fun consumeNotificationPage(): String {
        val page = pendingNotificationPage
        pendingNotificationPage = ""
        return page
    }

    var message: String
        get() = messageState
        private set(value) {
            postToMain { messageState = value }
        }

    var benchmarks by mutableStateOf(rememberedBenchmarks()); private set
    var privacy by mutableStateOf<PrivacyReport?>(null); private set
    var bugReport by mutableStateOf<BugReport?>(null); private set

    var serverIntel by mutableStateOf<ServerIntelInfo?>(null); private set
    var serverIntelLoading by mutableStateOf(false); private set
    var serverIntelError by mutableStateOf(""); private set
    private val serverIntelGeneration = AtomicLong(0L)

    // MARBLE_IP_IDENTITY_V251 — the fourth tab is an IP page, and it is opened in every state:
    // connected, connecting, or bare. Its report therefore cannot depend on a live tunnel the way
    // `serverIntel` does, so it is assembled here from three planes — the device's own interfaces,
    // the public address the exit shows, and a reachability witness for each family — and it is
    // kept after a disconnect instead of being cleared with the tunnel.
    var ipStackReport by mutableStateOf<IpStackReport?>(null); private set
    var ipStackScanning by mutableStateOf(false); private set
    var ipStackError by mutableStateOf(""); private set
    private val ipStackGeneration = AtomicLong(0L)
    private val ipStackInFlight = AtomicBoolean(false)

    val serverLocations: MutableMap<String, ServerCountry> = initialServerLocations()
    var serverLocationScanning by mutableStateOf(false); private set
    private val locationInFlight = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val locationBudget = java.util.concurrent.atomic.AtomicInteger(LOCATION_SESSION_BUDGET)

    val serverLocationVerdicts: MutableMap<String, ServerLocationVerdict> =
        java.util.concurrent.ConcurrentHashMap()

    val serverLocationProvisional: MutableMap<String, Boolean> = initialServerLocationProvisional()

    fun serverLocationIsProvisional(profile: ProxyProfile?): Boolean = profile?.let {
        serverLocationProvisional[ServerLocationKey.of(it.host, it.port)] == true
    } ?: false

    private fun initialServerLocationProvisional(): MutableMap<String, Boolean> =
        mutableStateMapOf<String, Boolean>().apply {
            putAll(runCatching { store.loadServerLocationProvisional() }.getOrDefault(emptyMap()))
        }

    fun serverLocationEvidence(profile: ProxyProfile): String =
        serverLocationVerdicts[ServerLocationKey.of(profile.host, profile.port)]?.evidence.orEmpty()

    fun serverLocation(profile: ProxyProfile): ServerCountry =
        serverLocations[ServerLocationKey.of(profile.host, profile.port)] ?: ServerCountry.UNKNOWN

    val ipFamilyScans: MutableMap<String, IpFamilyScan> = initialIpFamilyScans()

    var ipFamilyScanning by mutableStateOf(false); private set

    var ipFamilyScanDone by mutableStateOf(0); private set
    var ipFamilyScanTotal by mutableStateOf(0); private set

    var ipFamilyScanResult by mutableStateOf<IpFamilyScan?>(null); private set

    var ipFamilyScanSummary by mutableStateOf<IpFamilySummary?>(null); private set

    private val ipFamilyScanInFlight = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    private fun initialIpFamilyScans(): MutableMap<String, IpFamilyScan> {
        val map = mutableStateMapOf<String, IpFamilyScan>()
        runCatching { store.loadIpFamilyScans() }.getOrDefault(emptyMap()).forEach { (k, v) ->
            map[k] = v
        }
        return map
    }

    fun ipFamilyScan(profile: ProxyProfile): IpFamilyScan? =
        ipFamilyScans[IpFamilyScanner.endpointKey(profile.host, profile.port)]

    fun dismissIpFamilyScanResult() {
        ipFamilyScanResult = null
        ipFamilyScanSummary = null
    }

    fun familyResolutionFor(profile: ProxyProfile): FamilyResolution =
        intelligence.familyResolution(profile, settings)

    fun scanIpFamily(profile: ProxyProfile): Boolean =
        task("Scanning ${profile.name} • IPv4 / IPv6") {
            postToMain {
                ipFamilyScanning = true
                ipFamilyScanDone = 0
                ipFamilyScanTotal = 1
                ipFamilyScanResult = null
                ipFamilyScanSummary = null
            }

            val scan = runFamilyScan(profile, com.marbleng.app.core.ScanMode.DEEP)
            postToMain {
                ipFamilyScanning = false
                ipFamilyScanDone = 1
                ipFamilyScanResult = scan
                message = scan?.headline ?: "Scan failed • ${profile.name} has no usable address"
            }
        }

    fun scanIpFamilyForProfiles(targets: List<ProxyProfile>, label: String): Boolean {
        val unique = targets
            .filter { IpFamilyScanner.endpointKey(it.host, it.port).isNotBlank() }
            .distinctBy { IpFamilyScanner.endpointKey(it.host, it.port) }
        if (unique.isEmpty()) {
            message = "Nothing to scan • no server in $label has a usable address"
            return false
        }
        return task("Scanning $label • IPv4 / IPv6 (${unique.size})") {
            postToMain {
                ipFamilyScanning = true
                ipFamilyScanDone = 0
                ipFamilyScanTotal = unique.size
                ipFamilyScanResult = null
                ipFamilyScanSummary = null
            }
            val done = java.util.concurrent.atomic.AtomicInteger(0)
            val results = java.util.Collections.synchronizedList(mutableListOf<IpFamilyScan>())
            val pool = Executors.newFixedThreadPool(
                unique.size.coerceIn(1, IP_FAMILY_SCAN_CONCURRENCY)
            )
            try {
                val futures = unique.map { profile ->
                    pool.submit {
                        val scan = runFamilyScan(profile, com.marbleng.app.core.ScanMode.BALANCED)
                        if (scan != null) results += scan
                        val n = done.incrementAndGet()
                        postToMain { ipFamilyScanDone = n }
                    }
                }

                val deadline = System.currentTimeMillis() +
                    IpFamilyScanner.budgetMsFor(unique.size, IP_FAMILY_SCAN_CONCURRENCY, com.marbleng.app.core.ScanMode.BALANCED)
                for (f in futures) {
                    val left = deadline - System.currentTimeMillis()
                    if (left <= 0L) {
                        f.cancel(true)
                        continue
                    }
                    runCatching { f.get(left, java.util.concurrent.TimeUnit.MILLISECONDS) }
                        .onFailure { f.cancel(true) }
                }
            } finally {
                pool.shutdownNow()
            }
            val summary = IpFamilyScanner.summarize(results.toList())
            postToMain {
                ipFamilyScanning = false
                ipFamilyScanSummary = summary
                message = summary.line
            }
        }
    }

    private fun runFamilyScan(
        profile: ProxyProfile,
        mode: com.marbleng.app.core.ScanMode = com.marbleng.app.core.ScanMode.BALANCED
    ): IpFamilyScan? {
        val key = IpFamilyScanner.endpointKey(profile.host, profile.port)
        if (key.isBlank()) return null
        if (!ipFamilyScanInFlight.add(key)) return ipFamilyScans[key]
        return try {
            val scan = IpFamilyScanner.scanWithMode(
                host = profile.host,
                port = profile.port,
                networkKey = runCatching { intelligence.currentSnapshot().key() }.getOrDefault(""),
                mode = mode
            )
            runCatching { store.saveIpFamilyScan(scan) }
            postToMain { ipFamilyScans[key] = scan }
            diagnostics.event(
                "NET",
                "ip-family-scan",
                "endpoint" to key,
                "verdict" to scan.verdict.name,
                "v4" to scan.ipv4Ok,
                "v6" to scan.ipv6Ok
            )
            scan
        } catch (t: Throwable) {
            if (t is InterruptedException) Thread.currentThread().interrupt()
            diagnostics.error("NET", "ip-family-scan-failed", t, "endpoint" to key)
            null
        } finally {
            ipFamilyScanInFlight.remove(key)
        }
    }

    private fun ensureIpFamilyEvidence(profile: ProxyProfile) {
        val key = IpFamilyScanner.endpointKey(profile.host, profile.port)
        if (key.isBlank()) return
        val networkKey = runCatching { intelligence.currentSnapshot().key() }.getOrDefault("")
        val known = ipFamilyScans[key]
        if (known != null && known.usableOn(networkKey, System.currentTimeMillis())) return
        io.execute { runCatching { runFamilyScan(profile, com.marbleng.app.core.ScanMode.FAST) } }
    }

    fun serverLocationSummary(): Pair<Int, Int> {
        val visible = libraryProfiles
        val known = visible.count { p ->
            val key = ServerLocationKey.of(p.host, p.port)
            key.isNotBlank() && serverLocations[key]?.isKnown == true
        }
        return known to visible.size
    }

    private fun initialServerLocations(): MutableMap<String, ServerCountry> {
        val learned = runCatching { store.loadServerLocations() }.getOrDefault(emptyMap())
        val map = mutableStateMapOf<String, ServerCountry>()
        for (p in profiles) {
            val key = ServerLocationKey.of(p.host, p.port)
            if (key.isBlank()) continue
            val learnedCode = learned[key]?.first
            if (!learnedCode.isNullOrBlank()) {
                map[key] = ServerCountry(
                    learnedCode,
                    ServerCountry.nameFor(learnedCode),
                    ServerCountry.flagFor(learnedCode)
                )
            }
        }
        return map
    }

    var sessionBytes by mutableStateOf(0L); private set
    var lastSessionBytes by mutableStateOf(0L); private set
    var totalUsageBytes by mutableStateOf(runCatching { store.loadTotalUsageBytes() }.getOrDefault(0L)); private set
    var usageSessions by mutableStateOf(runCatching { store.loadUsageSessions() }.getOrDefault(emptyList())); private set
    private var usageSessionStartBytes = -1L
    private var usageSessionProfileId = ""
    private var usageSessionProfileName = ""
    private var usageSessionStartAtMs = 0L
    private var usageSessionFinalized = true
    private val usageTickHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val usageTickRunnable = object : Runnable {
        override fun run() {
            if (state == "CONNECTED" && !usageSessionFinalized) {
                val now = currentUidTrafficBytes()
                if (now >= usageSessionStartBytes) sessionBytes = now - usageSessionStartBytes
                usageTickHandler.postDelayed(this, USAGE_TICK_MS)
            }
        }
    }

    private fun currentUidTrafficBytes(): Long {
        val uid = runCatching { context.applicationInfo.uid }.getOrNull() ?: return -1L
        val rx = runCatching { android.net.TrafficStats.getUidRxBytes(uid) }.getOrDefault(-1L)
        val tx = runCatching { android.net.TrafficStats.getUidTxBytes(uid) }.getOrDefault(-1L)
        if (rx < 0 || tx < 0) return -1L
        return rx + tx
    }

    private fun beginUsageSession(profile: ProxyProfile) {
        usageSessionStartBytes = currentUidTrafficBytes().takeIf { it >= 0L } ?: 0L
        usageSessionProfileId = profile.id
        usageSessionProfileName = profile.name
        usageSessionStartAtMs = System.currentTimeMillis()
        usageSessionFinalized = false
        sessionBytes = 0L
        runCatching {
            store.saveSessionAnchor(
                JSONObject()
                    .put("profileId", profile.id)
                    .put("name", profile.name)
                    .put("startedAt", usageSessionStartAtMs)
                    .put("startBytes", usageSessionStartBytes)
            )
        }
        usageTickHandler.removeCallbacks(usageTickRunnable)
        usageTickHandler.postDelayed(usageTickRunnable, USAGE_TICK_MS)
    }

    private fun finishUsageSession() {
        usageTickHandler.removeCallbacks(usageTickRunnable)
        if (usageSessionFinalized) return
        usageSessionFinalized = true
        runCatching { store.clearSessionAnchor() }
        val used = if (usageSessionStartBytes >= 0L) {
            (currentUidTrafficBytes().takeIf { it >= 0L } ?: usageSessionStartBytes) - usageSessionStartBytes
        } else 0L
        recordFinishedUsageSession(
            UsageSessionRecord(
                usageSessionProfileId,
                usageSessionProfileName,
                usageSessionStartAtMs,
                System.currentTimeMillis(),
                used.coerceAtLeast(0L)
            )
        )
    }

    private fun finishOrphanedUsageSession() {
        val anchor = runCatching { store.loadSessionAnchor() }.getOrNull() ?: return
        runCatching { store.clearSessionAnchor() }
        val startBytes = anchor.optLong("startBytes", 0L)
        val now = currentUidTrafficBytes()
        if (now < startBytes) return
        recordFinishedUsageSession(
            UsageSessionRecord(
                anchor.optString("profileId"),
                anchor.optString("name"),
                anchor.optLong("startedAt", 0L),
                System.currentTimeMillis(),
                (now - startBytes).coerceAtLeast(0L)
            )
        )
    }

    private fun recordFinishedUsageSession(rec: UsageSessionRecord) {
        if (rec.bytes <= 0L) {
            lastSessionBytes = 0L
            return
        }
        lastSessionBytes = rec.bytes
        totalUsageBytes += rec.bytes
        usageSessions = (listOf(rec) + usageSessions).take(60)
        val snapshot = usageSessions
        val total = totalUsageBytes
        io.execute {
            runCatching { store.saveUsageSessions(snapshot) }
            runCatching { store.saveTotalUsageBytes(total) }
        }
    }

    fun ensureServerLocations(force: Boolean = false) {
        if (!settings.serverLocationAutoDetect) {
            postToMain { serverLocationScanning = false }
            return
        }
        io.execute {
            if (!settings.serverLocationAutoDetect) return@execute
            val learned = runCatching { store.loadServerLocations() }.getOrDefault(emptyMap())

            val provisional: Map<String, Boolean> =
                runCatching { store.loadServerLocationProvisional() }.getOrDefault(emptyMap())

            val queue = LinkedHashMap<String, ProxyProfile>()
            val upgradable = LinkedHashMap<String, ProxyProfile>()
            for (p in profiles) {
                val key = ServerLocationKey.of(p.host, p.port)
                if (key.isBlank()) continue
                if (queue.containsKey(key) || upgradable.containsKey(key)) continue
                val learnedCode = learned[key]?.first.orEmpty()
                when {
                    force -> queue[key] = p
                    learnedCode.isBlank() -> queue[key] = p

                    provisional[key] == true -> upgradable[key] = p
                    else -> Unit
                }
            }

            val ordered = queue.values.sortedBy { p -> if (ServerCountry.of(p.name, p.host).isKnown) 1 else 0 } +
                upgradable.values.sortedBy { p -> if (ServerCountry.of(p.name, p.host).isKnown) 1 else 0 }
            if (ordered.isEmpty()) {
                postToMain { serverLocationScanning = false }
                return@execute
            }

            postToMain { serverLocationScanning = true }
            val workers = ordered.size.coerceIn(1, LOCATION_SWEEP_CONCURRENCY)
            val pool = Executors.newFixedThreadPool(workers)
            try {
                val futures = ordered.map { profile ->
                    pool.submit(Runnable { measureLocationOf(profile) })
                }

                val deadline = System.currentTimeMillis() +
                    LOCATION_SWEEP_DEADLINE_MS
                for (f in futures) {
                    val left = deadline - System.currentTimeMillis()
                    if (left <= 0L) {
                        f.cancel(true)
                        continue
                    }
                    runCatching { f.get(left, java.util.concurrent.TimeUnit.MILLISECONDS) }
                        .onFailure { f.cancel(true) }
                }
            } finally {
                pool.shutdownNow()
                postToMain { serverLocationScanning = false }
            }
        }
    }

    private fun measureLocationOf(profile: ProxyProfile) {
        if (!settings.serverLocationAutoDetect) return
        if (locationBudget.get() <= 0) return
        val key = ServerLocationKey.of(profile.host, profile.port)
        if (!locationInFlight.add(key)) return
        try {
            if (locationBudget.decrementAndGet() < 0) return
            val verdict = ServerLocationResolver.resolveCountryDetailed(
                host = profile.host,
                port = profile.port
            )
            if (!verdict.isKnown) return
            runCatching {
                store.saveServerLocation(key, verdict.code, verdict.provisional)
            }
            postToMain {
                serverLocations[key] = ServerCountry(
                    verdict.code,
                    ServerCountry.nameFor(verdict.code),
                    ServerCountry.flagFor(verdict.code)
                )
                serverLocationVerdicts[key] = verdict

                serverLocationProvisional[key] = verdict.provisional
            }
            diagnostics.event(
                "GEO",
                "server-location",
                "endpoint" to key,
                "code" to verdict.code,
                "confidence" to verdict.confidence.name,
                "witnesses" to verdict.witnesses,
                "providers" to verdict.providers
            )
        } finally {
            locationInFlight.remove(key)
        }
    }

    fun ensureServerInsights(force: Boolean = false) {
        ensureServerLocations(force)
        io.execute {
            val networkKey = runCatching { intelligence.currentSnapshot().key() }.getOrDefault("")
            val nowMs = System.currentTimeMillis()
            val pending = profiles.distinctBy { ServerLocationKey.of(it.host, it.port) }
                .filter { p ->
                    val key = IpFamilyScanner.endpointKey(p.host, p.port)
                    if (key.isBlank()) return@filter false
                    val known = ipFamilyScans[key]
                    force || known == null || !known.usableOn(networkKey, nowMs)
                }

                .take(INSIGHT_FAMILY_BATCH)
            if (pending.isEmpty()) return@execute
            val pool = Executors.newFixedThreadPool(
                pending.size.coerceIn(1, IP_FAMILY_SCAN_CONCURRENCY)
            )
            try {
                val futures = pending.map { profile ->

                    pool.submit(java.util.concurrent.Callable { runCatching { runFamilyScan(profile, com.marbleng.app.core.ScanMode.FAST) } })
                }
                val deadline = System.currentTimeMillis() +
                    IpFamilyScanner.budgetMsFor(pending.size, IP_FAMILY_SCAN_CONCURRENCY, com.marbleng.app.core.ScanMode.FAST)
                for (f in futures) {
                    val left = deadline - System.currentTimeMillis()
                    if (left <= 0L) {
                        f.cancel(true)
                        continue
                    }
                    runCatching { f.get(left, java.util.concurrent.TimeUnit.MILLISECONDS) }
                        .onFailure { f.cancel(true) }
                }
            } finally {
                pool.shutdownNow()
            }
        }
    }

    var availableUpdate by mutableStateOf<AppUpdateInfo?>(null); private set

    private val updateCheckInFlight = AtomicBoolean(false)
    @Volatile private var lastUpdateCheckAt = 0L
    @Volatile private var dismissedUpdateTag = ""

    var probeBatch by mutableStateOf<Set<String>>(emptySet()); private set
    var probeRunning by mutableStateOf<Set<String>>(emptySet()); private set
    var probeFinished by mutableStateOf<Set<String>>(emptySet()); private set
    var probeTotal by mutableStateOf(0); private set
    var probeCancelling by mutableStateOf(false); private set
    private val probeCancelGate = ProbeCancelGate()

    var probeLocalFault by mutableStateOf(""); private set
    private val probeLocalFaultGate = ProbeLocalFaultGate()
    var probeCurrentName by mutableStateOf(""); private set
    var probeLastName by mutableStateOf(""); private set
    var probeLastOutcome by mutableStateOf(""); private set
    var probeLastLatencyMs by mutableStateOf(0); private set
    var refreshingSources by mutableStateOf<Set<String>>(emptySet()); private set

    val probeDone: Int get() = probeFinished.size
    val probeActive: Boolean get() = probeTotal > 0

    val inlineProgressActive: Boolean get() = probeActive || refreshingSources.isNotEmpty()

    fun probeStateOf(id: String): ProbeState = when {
        id in probeRunning -> ProbeState.TESTING
        probeTotal > 0 && id in probeBatch && id !in probeFinished -> ProbeState.QUEUED
        else -> ProbeState.IDLE
    }

    private fun beginProbeBatch(candidates: List<ProxyProfile>) {
        probeLocalFaultGate.reset()
        postToMain {
            probeLocalFault = ""
            probeBatch = candidates.mapTo(mutableSetOf()) { it.id }
            probeRunning = emptySet()
            probeFinished = emptySet()
            probeTotal = probeBatch.size
            probeCurrentName = ""
            probeLastName = ""
            probeLastOutcome = ""
            probeLastLatencyMs = 0
            probeCancelling = false
        }
    }

    fun cancelProbes() {
        if (!probeActive && !probeCancelling) return

        if (!probeCancelGate.arm()) return
        diagnostics.event(
            "BENCHMARK",
            "probe-cancel-requested",
            "done" to probeDone,
            "total" to probeTotal
        )
        message = "Cancelling • keeping the ${probeDone} measurements already made"
        postToMain { probeCancelling = true }

        runCatching { activeTask.get()?.cancel(true) }
    }

    private fun markProbeStart(profile: ProxyProfile) = postToMain {
        probeRunning = probeRunning + profile.id
        probeCurrentName = profile.name
        probeLastName = profile.name
        probeLastOutcome = "TESTING"
        probeLastLatencyMs = 0
    }

    private fun markProbeResult(profile: ProxyProfile, result: BenchmarkResult) {
        if (probeLocalFaultGate.trip(result.failureReason, result.success)) {
            stopProbesForLocalFault(result.failureReason)
        }
        postToMain {
            probeRunning = probeRunning - profile.id
            probeFinished = probeFinished + profile.id
            probeCurrentName = profile.name
            probeLastName = profile.name
            probeLastOutcome = when {
                result.success > 0 -> "OK"
                CoreFailurePolicy.isLocal(result.failureReason) -> "CORE / CONFIG ERROR"
                else -> "FAILED"
            }
            probeLastLatencyMs = if (result.success > 0) {
                LinkQualityEstimator.sanitaryRtt(result.latencyMs.toInt())
            } else 0
            mergeBenchmarks(listOf(result))
        }
    }

    private fun stopProbesForLocalFault(reason: String) {
        val summary = ProbeLocalFaultGate.summary(reason)
        diagnostics.event(
            "BENCHMARK",
            "probe-stopped-local-fault",
            "reason" to ProbeLocalFaultGate.headline(reason),
            "done" to probeDone,
            "total" to probeTotal
        )

        probeCancelGate.arm()
        postToMain {
            val left = (probeTotal - probeDone).coerceAtLeast(0)
            message = if (left > 0) {
                "Stopped • $summary — the $left queued nodes were not measured " +
                    "(device fault, not a server verdict)"
            } else {
                "Stopped • $summary (device fault, not a server verdict)"
            }
            probeCancelling = true
            probeLocalFault = reason
        }
        runCatching { activeTask.get()?.cancel(true) }
    }

    private fun endProbeBatch() {
        probeCancelGate.reset()

        probeLocalFaultGate.reset()
        postToMain {
            probeBatch = emptySet()
            probeRunning = emptySet()
            probeFinished = emptySet()
            probeTotal = 0
            probeCurrentName = ""
            probeCancelling = false
        }
    }

    private val probeShouldStop: () -> Boolean = {
        probeCancelGate.isRequested || probeLocalFaultGate.isTripped
    }

    private fun batchSummary(summary: String): String {
        val fault = probeLocalFaultGate.reason.ifBlank { probeLocalFault }
        return if (fault.isBlank()) summary else "$summary • stopped: ${ProbeLocalFaultGate.summary(fault)}"
    }

    private fun beginRefresh(ids: Collection<String>) = postToMain {
        refreshingSources = ids.toSet()
    }

    private fun endRefresh(id: String) = postToMain {
        refreshingSources = refreshingSources - id
    }

    var connectedSinceMs by mutableStateOf(0L); private set

    var connectionPingMs by mutableStateOf(0); private set
    var connectionPingState by mutableStateOf(ConnectionPingState.IDLE); private set

    var connectionPingFailure by mutableStateOf(""); private set
    private val connectionPingInFlight = AtomicBoolean(false)

    var connectionPingProvisional by mutableStateOf(false); private set

    var homePingInjectedReset by mutableStateOf(false); private set
    var homePingStabilityClass by mutableStateOf(""); private set
    var nationalEventCause by mutableStateOf(""); private set
    var nationalEventConfidence by mutableStateOf(0f); private set

    var selectedPingMs by mutableStateOf(0); private set
    var selectedPingState by mutableStateOf(ConnectionPingState.IDLE); private set
    var selectedPingFailure by mutableStateOf(""); private set
    private val selectedPingInFlight = AtomicBoolean(false)

    var selectedPingProvisional by mutableStateOf(false); private set

    var livePingMs by mutableStateOf(0); private set
    var liveJitterMs by mutableStateOf(0); private set
    var liveDownBps by mutableStateOf(0L); private set
    var liveUpBps by mutableStateOf(0L); private set
    var liveRouteScore by mutableStateOf(-1); private set
    var liveRouteSamples by mutableStateOf(0); private set
    var liveRouteAttempts by mutableStateOf(0); private set
    var liveRouteSuccessPercent by mutableStateOf(0); private set
    var liveTailLatencyMs by mutableStateOf(0); private set
    var liveJitterSamples by mutableStateOf(0); private set
    var liveRouteProbeStatus by mutableStateOf(""); private set

    var geoGateNote by mutableStateOf("")
        private set

    init {
        intelligence.ipFamilyEvidence = { host, port ->
            ipFamilyScans[IpFamilyScanner.endpointKey(host, port)]
        }
        migrateLocalSourceOwnershipIfNeeded()
        installUrlTestHook()
        installRealDelayHook()

        reconcileProfilesWithTheirLinks()

        ensureServerInsights()

        finishOrphanedUsageSession()
        RuntimeDiagnostics.setDebugEnabled(context, settings.debugModeEnabled)
        diagnostics.event("APP", "repository-init", "debugMode" to settings.debugModeEnabled)
        notifier.ensureChannels()
        intelligence.startMonitoring()
        intelligence.addNetworkListener { next ->
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                networkSnapshot = next
                refreshIntelligenceStatus()
            }

            scanIranMode(force = true, deep = false)

            ensureServerInsights()
            warmRoutes()
        }
        refreshIntelligenceStatus()

        scanIranMode(force = true, deep = false)
        val remoteSubscriptions = subscriptions.filter { it.url.isNotBlank() }
        if (settings.subscriptionAutoRefresh && remoteSubscriptions.isNotEmpty()) {
            val maxAgeMs = settings.subscriptionRefreshHours.coerceIn(1, 168) * 3_600_000L
            val stale = remoteSubscriptions.any {
                it.updatedAt <= 0L || System.currentTimeMillis() - it.updatedAt >= maxAgeMs
            }
            if (stale) {
                android.os.Handler(android.os.Looper.getMainLooper()).post { refreshAll() }
            }
        }

        ensureGeoAssetsInBackground()
        warmRoutes()
    }

    private fun installUrlTestHook() {
        RouteProbe.urlTestHook = { profile, probeSettings, timeoutMs ->
            val targets = DelayTest.candidates(probeSettings.delayTestUrl)
            val effective = intelligence.effectiveSettings(profile, probeSettings)
            val sameLiveProfile = activeProfileId == profile.id && state == "CONNECTED"
            val result = if (effective.coreEngine() == CoreEngine.SINGBOX) {
                if (activeCoreEngine == CoreEngine.SINGBOX && singBox.isAlive && sameLiveProfile) {
                    singBox.urlTestLiveTargets(targets, timeoutMs)
                } else {
                    singBox.urlTestProfileTargets(profile, effective, targets, timeoutMs)
                }
            } else {
                CoreUrlTestResult(0, false, RouteProbe.URL_TEST_ENGINE_GATE)
            }
            if (result.ok) {
                RouteProbe.ProbeResult(
                    method = RouteProbe.METHOD_URL_TEST,
                    latencyMs = result.delayMs.toDouble(),
                    successPercent = 100,
                    samples = 1,
                    failureReason = if (result.live) "urltest-live" else "urltest-throwaway"
                )
            } else {
                RouteProbe.ProbeResult(
                    method = RouteProbe.METHOD_URL_TEST,
                    latencyMs = RouteProbe.UNREACHABLE,
                    successPercent = 0,
                    samples = 1,
                    lossPercent = 100.0,
                    failureReason = result.detail.ifBlank { "urltest-failed" }.take(160)
                )
            }
        }
    }

    private fun installRealDelayHook() {
        RouteProbe.realDelayHook = { profile, timeoutMs, samples, probeSettings, onSample ->
            val effective = intelligence.effectiveSettings(profile, probeSettings)

            val targets = DelayTest.candidates(probeSettings.delayTestUrl)
            var measured: RouteProbe.ProbeResult? = null
            fun attempt() {
                runCatching {
                    xray.temporary(profile, 0, effective) { port ->
                        measured = RouteProbe.tunnelHttpsMeasureTargets(
                            socksPort = port,
                            timeoutMs = timeoutMs,
                            samples = samples,
                            urls = targets,

                            sampleSpacingMs = probeSettings.pingSampleSpacingMs(),

                            onSample = onSample
                        )
                    }
                }.onFailure { error ->
                    if (error is InterruptedException) {
                        Thread.currentThread().interrupt()
                        throw error
                    }
                }
            }
            attempt()
            if (measured == null) attempt()
            val result = measured
            if (result != null) {
                result.copy(method = RouteProbe.METHOD_REAL_DELAY)
            } else {
                RouteProbe.ProbeResult(
                    RouteProbe.METHOD_REAL_DELAY,
                    RouteProbe.UNREACHABLE,
                    0,
                    PingBudget.samples(samples),
                    lossPercent = 100.0,
                    failureReason = "${effective.coreEngine().id}-start"
                )
            }
        }
    }

    private fun ensureGeoAssetsInBackground() {
        io.execute {
            runCatching {
                if (state != "DISCONNECTED") return@runCatching
                val status = xray.routingAssetStatus()
                val needIp = RoutingEngine.needsGeoIp(settings) && !status.geoIpReady
                val needSite = RoutingEngine.needsGeoSite(settings) && !status.geoSiteReady
                if (!needIp && !needSite) return@runCatching
                diagnostics.event(
                    "ROUTING",
                    "geo-assets-autoprepare",
                    "geoip" to status.geoIpReady,
                    "geosite" to status.geoSiteReady
                )
                val prepared = xray.prepareRoutingAssets(settings, force = false)
                diagnostics.event(
                    "ROUTING",
                    "geo-assets-autoprepare-done",
                    "geoip" to prepared.geoIpReady,
                    "geosite" to prepared.geoSiteReady
                )
                postToMain { geoGateNote = geoGateReason() }
            }
        }
    }

    fun geoGateReason(): String {
        val status = runCatching { xray.routingAssetStatus() }.getOrNull() ?: return ""
        return RoutingEngine.geoDowngradeReason(settings, status.geoIpReady, status.geoSiteReady)
    }

    /**
     * MARBLE_IP_IDENTITY_V251 — one sweep of every address this phone can see.
     *
     * It runs in four bounded stages, and each one may fail without taking the report with it:
     *
     * 1. **the device** — every address on every live interface, classified by its own bytes, with
     *    the tunnel interfaces (`tun`, `utun`, `ppp`, `wg`, `clat`) marked as lent rather than owned;
     * 2. **the exit** — the public address as the internet sees it. When a healthy core is up the
     *    probe goes *through* the tunnel (`SocksHttpClient`, port 10808/ the local proxy port), so
     *    the answer is the exit identity; when there is no tunnel the same probe goes direct, so the
     *    page still has an answer;
     * 3. **the metadata** — country, city and ASN for the two addresses, from the same public
     *    endpoint the home page already trusts (`ipwho.is`), never more than once per address;
     * 4. **the witnesses** — one TCP connect per family to a well-known literal, timed. The result
     *    distinguishes "the interface advertises IPv6" from "IPv6 actually answers", which is the
     *    difference that matters on the networks this app is built for.
     *
     * Nothing here is cached across a forced refresh, and the cheap path (a bare device with no
     * tunnel) still finishes well inside the page's own spinner budget.
     */
    fun refreshIpStack(force: Boolean = false) {
        val cached = ipStackReport
        if (!force && cached != null && System.currentTimeMillis() - cached.capturedAtMs < IP_STACK_TTL_MS) {
            return
        }
        if (!ipStackInFlight.compareAndSet(false, true)) return
        val generation = ipStackGeneration.incrementAndGet()
        postToMain {
            ipStackScanning = true
            ipStackError = ""
        }

        io.execute {
            var report: IpStackReport? = null
            try {
                val device = captureIpDevicePlane()
                val tunnelUp = state == "CONNECTED" && if (activeCoreEngine == CoreEngine.SINGBOX) {
                    singBox.isAlive
                } else {
                    xray.isAlive
                }
                val probe = probeIpExit(tunnelUp)
                val witnesses = probeIpReachability()
                val exit = probe.first
                val direct = probe.second
                val enriched = enrichIpEgress(
            listOfNotNull(exit, direct).distinctBy { "${it.viaTunnel}|${it.address}" }
        )

                val built = IpStackReport(
                    capturedAtMs = System.currentTimeMillis(),
                    transport = device.transport,
                    metered = device.metered,
                    validated = device.validated,
                    mtu = device.mtu,
                    addresses = device.addresses,
                    dnsServers = device.dnsServers,
                    reachability = witnesses,
                    egress = enriched,
                    tunnelActive = tunnelUp,
                    note = probe.third
                )
                report = built
                postToMain {
                    if (ipStackGeneration.get() == generation) {
                        ipStackReport = built
                        ipStackError = ""
                    }
                }
                diagnostics.event(
                    "IP_STACK",
                    "sweep-ready",
                    "tunnel" to tunnelUp,
                    "v4" to built.hasIpv4,
                    "v6" to built.hasIpv6,
                    "witnesses" to witnesses.count { it.ok }
                )
            } catch (t: Throwable) {
                val fallback = ipStackReport
                postToMain {
                    if (ipStackGeneration.get() == generation) {
                        ipStackError = "Could not finish the address sweep · showing the last complete answer"
                        if (fallback == null) ipStackReport = null
                    }
                }
                diagnostics.event("IP_STACK", "sweep-failed", "type" to t::class.java.simpleName)
            } finally {
                postToMain {
                    if (ipStackGeneration.get() == generation) ipStackScanning = false
                    ipStackInFlight.set(false)
                }
            }
        }
    }

    /** Stage 1: the device's own interfaces, read straight off the kernel's table. */
    private fun captureIpDevicePlane(): IpDeviceSnapshot {
        val entries = mutableListOf<IpAddressEntry>()
        runCatching {
            java.net.NetworkInterface.getNetworkInterfaces()?.asSequence()
                ?.filter { it.isUp && !it.isVirtual }
                ?.forEach { network ->
                    val name = network.name.orEmpty()
                    val tunnel = IpAddressBook.isTunnelInterface(name)
                    network.interfaceAddresses.forEach { iface ->
                        val address = iface.address ?: return@forEach
                        val literal = address.hostAddress?.substringBefore('%')?.trim().orEmpty()
                        if (literal.isBlank()) return@forEach
                        entries.add(
                            IpAddressEntry(
                                address = literal,
                                prefixLength = iface.networkPrefixLength.toInt(),
                                kind = IpAddressBook.kindOf(literal),
                                scope = IpAddressBook.scopeOf(literal),
                                interfaceName = name,
                                tunnel = tunnel
                            )
                        )
                    }
                }
        }
        val unique = entries
            .distinctBy { "${it.interfaceName}|${it.address}" }
            .let { IpAddressBook.ordered(it) }

        val snapshot = runCatching { intelligence.currentSnapshot() }.getOrNull()
        val link = runCatching {
            val connectivity = context.getSystemService(android.net.ConnectivityManager::class.java)
            val active = connectivity?.activeNetwork
            connectivity?.getLinkProperties(active)
        }.getOrNull()

        val dns = runCatching {
            link?.dnsServers.orEmpty().mapNotNull { it?.hostAddress?.substringBefore('%') }
        }.getOrDefault(emptyList())

        val wifi = snapshot?.transport?.equals("wifi", ignoreCase = true) == true

        return IpDeviceSnapshot(
            addresses = unique,
            dnsServers = dns,
            transport = snapshot?.transport.orEmpty().ifBlank {
                when {
                    link == null -> ""
                    wifi -> "wifi"
                    else -> "mobile"
                }
            },
            metered = snapshot?.metered ?: false,
            validated = snapshot?.validated ?: false,
            mtu = snapshot?.mtu ?: (runCatching { link?.mtu }.getOrNull() ?: 0),
            tunnelActive = unique.any { it.tunnel }
        )
    }

    /**
     * Stage 2: the public address, twice. `first` is the exit the app is using (through the tunnel
     * when one is healthy, direct otherwise); `second` is the direct observation, and it is asked
     * for **only** when a tunnel is up, because that is the only case in which a second, different
     * answer can prove the real address is being replaced. `third` carries the sentence the page
     * shows when an observation failed.
     *
     * MARBLE_IP_IDENTITY_V251 — the dialing itself lives in [IpEchoProbe]; this function only
     * decides *which planes to ask*, which is the part that depends on the app's state.
     */
    private fun probeIpExit(tunnelUp: Boolean): Triple<IpEgress?, IpEgress?, String> {
        val userAgent = "MarbleNG/${BuildConfig.VERSION_NAME}"
        val exitPlane = runCatching {
            IpEchoProbe.observe(
                port = if (tunnelUp) activeProxyPort() else 0,
                viaTunnel = tunnelUp,
                userAgent = userAgent
            )
        }.getOrDefault(emptyList())

        val exit = exitPlane.firstOrNull { it.family == IpKind.IPV4 } ?: exitPlane.firstOrNull()
        val direct = if (tunnelUp) {
            runCatching {
                IpEchoProbe.observe(port = 0, viaTunnel = false, userAgent = userAgent)
                    .firstOrNull { it.family == IpKind.IPV4 }
            }.getOrNull()
        } else {
            exit
        }

        val note = when {
            exit == null && direct == null -> "The public address service could not be reached"
            exit == null -> "The tunnel did not answer the address question"
            else -> ""
        }
        // A v6 question the tunnel never answered is normal on a v4-only exit; a v6 answer that
        // differs from the v4 one is the interesting case, and it stays on its own line.
        return Triple(exit, direct, note)
    }

    /**
     * Stage 3: country, city and ASN for the observed addresses. The same public endpoint the home
     * page already uses, asked once per distinct address, and every field is optional: a rate limit
     * costs the page a line of metadata, never the address it just measured.
     */
    private fun enrichIpEgress(observations: List<IpEgress>): List<IpEgress> {
        val cache = mutableMapOf<String, IpEgress>()
        return observations.map { observation ->
            if (observation.address.isBlank()) return@map observation
            cache[observation.address]?.let { known -> return@map observation.copy(
                country = known.country,
                countryCode = known.countryCode,
                city = known.city,
                asn = known.asn,
                organization = known.organization,
                region = known.region,
                timezone = known.timezone
            ) }
            val enriched = runCatching { lookupIpMetadata(observation) }.getOrDefault(observation)
            cache[observation.address] = enriched
            enriched
        }
    }

    private fun lookupIpMetadata(observation: IpEgress): IpEgress {
        val encoded = java.net.URLEncoder.encode(observation.address, Charsets.UTF_8.name())
        // MARBLE_IP_PASSPORT_V253 — region and time zone join the set the IP page shows beside the
        // flag; they were already in the answer and were being thrown away.
        val fields = "success,country,country_code,region,city,connection,timezone"
        val connection = (URL("https://ipwho.is/$encoded?fields=$fields").openConnection() as HttpURLConnection)
            .apply {
                requestMethod = "GET"
                connectTimeout = 4_000
                readTimeout = 5_000
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "MarbleNG/${BuildConfig.VERSION_NAME}")
            }
        return try {
            if (connection.responseCode !in 200..299) return observation
            val payload = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val json = JSONObject(payload)
            if (!json.optBoolean("success", false)) return observation
            val network = json.optJSONObject("connection")
            val asnNumber = network?.optLong("asn") ?: 0L
            observation.copy(
                country = json.optString("country"),
                countryCode = json.optString("country_code"),
                city = json.optString("city"),
                asn = asnNumber.takeIf { it > 0L }?.let { "AS$it" }.orEmpty(),
                organization = network?.optString("org").orEmpty().ifBlank {
                    network?.optString("isp").orEmpty()
                },
                region = json.optString("region"),
                timezone = json.optJSONObject("timezone")?.optString("id").orEmpty()
            )
        } catch (t: Throwable) {
            observation
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Stage 4: the witnesses. A TCP connect to a well-known literal, once per target, timed with the
     * monotonic clock.
     *
     * The socket is deliberately a bare one: this app excludes itself from its own VPN, so a plain
     * connect from inside the process measures the *physical* network — which is exactly the
     * question "does this network carry IPv6", independent of what the tunnel does with it.
     */
    private fun probeIpReachability(): List<IpReachability> {
        val targets = listOf(
            Triple("Cloudflare", "1.1.1.1", IpKind.IPV4),
            Triple("Google", "8.8.8.8", IpKind.IPV4),
            Triple("Cloudflare", "2606:4700:4700::1111", IpKind.IPV6),
            Triple("Google", "2001:4860:4860::8888", IpKind.IPV6)
        )
        return targets.map { (label, target, kind) ->
            val started = SystemClock.elapsedRealtime()
            val ok = runCatching {
                java.net.Socket().use { socket ->
                    socket.connect(java.net.InetSocketAddress(target, 443), IP_PROBE_TIMEOUT_MS)
                    true
                }
            }.getOrDefault(false)
            val elapsed = (SystemClock.elapsedRealtime() - started).toInt()
            IpReachability(
                label = label,
                target = target,
                kind = kind,
                ok = ok,
                latencyMs = if (ok) elapsed else -1,
                detail = if (ok) "" else "no answer within ${IP_PROBE_TIMEOUT_MS} ms"
            )
        }
    }

    fun refreshServerIntel(targetProfile: ProxyProfile? = null, force: Boolean = false) {
        val target = targetProfile
            ?: profile(activeProfileId, activeProfileSourceId)
            ?: lastProfile()
        val endpoint = target?.host
            ?.trim()
            ?.removeSurrounding("[", "]")
            .orEmpty()

        if (target == null || endpoint.isBlank()) {
            postToMain {
                serverIntel = null
                serverIntelLoading = false
                serverIntelError = "Choose a server with a valid endpoint first"
            }
            return
        }

        val now = System.currentTimeMillis()
        val cached = serverIntel
        if (!force &&
            cached != null &&
            cached.endpoint.equals(endpoint, ignoreCase = true) &&
            now - cached.fetchedAt in 0L until 15 * 60_000L
        ) {
            return
        }

        val familyPlan = AddressFamilyPolicy.plan(settings = settings)
        val generation = serverIntelGeneration.incrementAndGet()
        postToMain {
            serverIntelLoading = true
            serverIntelError = ""
        }

        io.execute {
            var connection: HttpURLConnection? = null
            var basic: ServerIntelInfo? = null
            try {
                val addresses = AddressFamilyPolicy.resolveCandidates(
                    host = endpoint,
                    plan = familyPlan,
                    timeoutMs = 3_000
                ).filterNot {
                    it.isAnyLocalAddress || it.isLoopbackAddress || it.isLinkLocalAddress
                }

                if (addresses.isEmpty()) {
                    throw IllegalStateException("Server endpoint did not resolve to a usable IP")
                }

                val preferred = addresses.first()

                val resolvedIp = preferred.hostAddress
                    ?.substringBefore('%')
                    ?.trim()
                    .orEmpty()
                if (resolvedIp.isBlank()) {
                    throw IllegalStateException("Server endpoint resolved without an address")
                }

                val baseInfo = ServerIntelInfo(
                    endpoint = endpoint,
                    ip = resolvedIp,
                    ipType = if (preferred.address.size == 16) "IPv6" else "IPv4",
                    fetchedAt = System.currentTimeMillis()
                )
                basic = baseInfo
                postToMain {
                    if (serverIntelGeneration.get() == generation) {
                        serverIntel = baseInfo
                    }
                }

                val encodedIp = java.net.URLEncoder.encode(
                    resolvedIp,
                    Charsets.UTF_8.name()
                )
                val fields = "success,message,ip,type,country,country_code,region,city,flag,connection,security"
                connection = (URL(
                    "https://ipwho.is/$encodedIp?fields=$fields"
                ).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 5_000
                    readTimeout = 6_000
                    instanceFollowRedirects = true
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("User-Agent", "MarbleNG/${BuildConfig.VERSION_NAME}")
                }

                val code = connection.responseCode
                if (code !in 200..299) {
                    throw IllegalStateException("Server metadata lookup returned HTTP $code")
                }

                val payload = connection.inputStream
                    .bufferedReader(Charsets.UTF_8)
                    .use { it.readText() }
                val json = JSONObject(payload)
                if (!json.optBoolean("success", false)) {
                    throw IllegalStateException(
                        json.optString("message").ifBlank { "Server metadata lookup failed" }
                    )
                }

                val flag = json.optJSONObject("flag")
                val network = json.optJSONObject("connection")
                val security = json.optJSONObject("security")
                val asnNumber = network?.optLong("asn") ?: 0L

                val enriched = baseInfo.copy(
                    ip = json.optString("ip").ifBlank { resolvedIp },
                    ipType = json.optString("type").ifBlank { baseInfo.ipType },
                    city = json.optString("city"),
                    region = json.optString("region"),
                    country = json.optString("country"),
                    countryCode = json.optString("country_code"),
                    flag = flag?.optString("emoji").orEmpty(),
                    asn = asnNumber.takeIf { it > 0L }?.let { "AS$it" }.orEmpty(),
                    organization = network?.optString("org").orEmpty(),
                    isp = network?.optString("isp").orEmpty(),
                    domain = network?.optString("domain").orEmpty(),
                    hosting = security?.optBoolean("hosting", false) == true,
                    proxy = security?.optBoolean("proxy", false) == true,
                    vpn = security?.optBoolean("vpn", false) == true,
                    tor = security?.optBoolean("tor", false) == true,
                    fetchedAt = System.currentTimeMillis()
                )

                postToMain {
                    if (serverIntelGeneration.get() == generation) {
                        serverIntel = enriched
                        serverIntelError = ""
                    }
                }
                diagnostics.event(
                    "SERVER_INTEL",
                    "lookup-ready",
                    "endpoint" to endpoint.take(80),
                    "ipType" to enriched.ipType,
                    "country" to enriched.countryCode,
                    "hosting" to enriched.hosting
                )
            } catch (t: Throwable) {
                val fallback = basic
                postToMain {
                    if (serverIntelGeneration.get() == generation) {
                        if (fallback != null) serverIntel = fallback
                        serverIntelError = when {
                            t.message?.contains("429") == true ->
                                "Metadata rate limit reached • resolved IP is still shown"
                            fallback != null ->
                                "Location/network metadata unavailable • resolved IP is still shown"
                            else ->
                                "Could not resolve server information"
                        }
                    }
                }
                diagnostics.event(
                    "SERVER_INTEL",
                    "lookup-failed",
                    "type" to t::class.java.simpleName
                )
            } finally {
                connection?.disconnect()
                postToMain {
                    if (serverIntelGeneration.get() == generation) {
                        serverIntelLoading = false
                    }
                }
            }
        }
    }

    fun checkForAppUpdate(force: Boolean = false) {
        if (!settings.appUpdateCheckEnabled) return

        val now = System.currentTimeMillis()
        if (!force && now - lastUpdateCheckAt < 60_000L) return
        if (!updateCheckInFlight.compareAndSet(false, true)) return
        lastUpdateCheckAt = now

        io.execute {
            var connection: HttpURLConnection? = null
            try {
                // MARBLE_LATEST_VERSION_RULE_V235 — the list, not GitHub's "latest" alias:
                // that endpoint is by definition the newest *stable*, so it structurally
                // cannot offer a newer beta, and a build published after the newest stable
                // stayed invisible. The rule is one (LatestReleaseRule): newest published
                // non-draft release by `published_at`, whatever its label — a stable
                // published after a beta wins, a beta published after a stable wins.
                connection = (URL(
                    "https://api.github.com/repos/marble098/MarbleNG/releases?per_page=30"
                ).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 6_000
                    readTimeout = 8_000
                    instanceFollowRedirects = true
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                    setRequestProperty("User-Agent", "MarbleNG/${BuildConfig.VERSION_NAME}")
                }

                val code = connection.responseCode
                if (code !in 200..299) {
                    diagnostics.event("UPDATE", "check-http", "code" to code)
                    return@execute
                }

                val payload = connection.inputStream.bufferedReader(Charsets.UTF_8).use {
                    it.readText()
                }
                val entries = org.json.JSONArray(payload)
                val byTag = HashMap<String, JSONObject>()
                val candidates = ArrayList<LatestReleaseRule.Candidate>(entries.length())
                for (i in 0 until entries.length()) {
                    val entry = entries.optJSONObject(i) ?: continue
                    val candidate = LatestReleaseRule.candidate(
                        tag = entry.optString("tag_name"),
                        publishedAt = entry.optString("published_at"),
                        createdAt = entry.optString("created_at"),
                        prerelease = entry.optBoolean("prerelease"),
                        draft = entry.optBoolean("draft")
                    ) ?: continue
                    candidates += candidate
                    byTag[candidate.tag] = entry
                }

                val winner = LatestReleaseRule.newest(candidates) ?: run {
                    postToMain { availableUpdate = null }
                    return@execute
                }
                val tag = winner.tag
                val json = byTag[tag] ?: return@execute

                // The date picked the candidate; the version guards the direction, so a
                // freshly published hotfix of an older line can never offer a downgrade.
                if (!LatestReleaseRule.isUpdate(tag, BuildConfig.VERSION_NAME)) {
                    postToMain { availableUpdate = null }
                    return@execute
                }

                if (tag == dismissedUpdateTag) return@execute

                val htmlUrl = json.optString("html_url").trim()
                    .takeIf { it.startsWith("https://github.com/") }
                    ?: "https://github.com/marble098/MarbleNG/releases"

                val release = AppUpdateInfo(
                    version = LatestReleaseRule.displayVersion(tag),
                    tag = tag,
                    title = json.optString("name").trim()
                        .ifBlank { "MarbleNG $tag" }
                        .take(120),
                    notes = json.optString("body")
                        .replace("\r\n", "\n")
                        .replace('\r', '\n')
                        .trim()
                        .take(1_800),
                    url = htmlUrl,
                    prerelease = winner.prerelease,
                    publishedAt = json.optString("published_at").trim()
                )

                postToMain {
                    if (settings.appUpdateCheckEnabled && release.tag != dismissedUpdateTag) {
                        availableUpdate = release
                    }
                }
                // MARBLE_NOTIFICATION_COUNCIL_V231 — `notifyCoreUpdates` existed in Settings and no
                // code ever raised a CORE alert, so the switch was dead. An available build is the
                // one event that switch was always meant to describe.
                notifier.alert(
                    SmartNotificationKind.CORE,
                    "app:${release.tag}",
                    "App update available",
                    "MarbleNG ${release.version} is ready to install",
                    settings,
                    minIntervalOverrideMs = 6 * 60 * 60 * 1000L
                )
                diagnostics.event(
                    "UPDATE",
                    "available",
                    "current" to BuildConfig.VERSION_NAME,
                    "latest" to release.version
                )
            } catch (error: Throwable) {
                // A lookup that cannot resolve is the device being offline (or the tunnel coming
                // up), not a broken updater; it is retried on the next foreground.
                diagnostics.event(
                    "UPDATE",
                    if (error is java.net.UnknownHostException) "check-deferred-offline" else "check-failed",
                    "type" to error::class.java.simpleName,
                    "message" to (error.message ?: "").take(160)
                )
            } finally {
                runCatching { connection?.disconnect() }
                updateCheckInFlight.set(false)
            }
        }
    }

    fun dismissAppUpdate() {
        availableUpdate?.tag?.takeIf { it.isNotBlank() }?.let { dismissedUpdateTag = it }
        postToMain { availableUpdate = null }
    }

    // MARBLE_LATEST_VERSION_RULE_V235 — the old stable-only semver pair is gone: a
    // strictly-`x.y.z` parser was the second half of the stable-only rule (a `-beta` tag
    // parsed to null and the check silently gave up). Version order lives in
    // LatestReleaseRule now, shared in spirit with the core and toolchain updaters.

fun updateTelemetry(downBps: Long, upBps: Long) {
        val down = downBps.coerceAtLeast(0)
        val up = upBps.coerceAtLeast(0)
        postToMain {
            liveDownBps = down
            liveUpBps = up
        }
    }

    fun updateRouteQuality(
        pingMs: Int,
        jitterMs: Int = -1,
        sampleCount: Int = -1,
        jitterSampleCount: Int = -1,
        attemptCount: Int = sampleCount,
        successPercent: Int = 100,
        tailLatencyMs: Int = -1,
        holdQuality: Boolean = false
    ) {
        /**
         * MARBLE_JITTER_WINDOW_V286 — a measured call must be able to say "not measured".
         *
         * V285 read `jitterSampleCount = -1` as "the caller did not say", which is right for the
         * default but became a stale-value bug on the live route: a cycle that answered
         * `JitterTruth.UNKNOWN_MS` with its own honest delta count still passed
         * `jitterSampleCount >= 0`, so the *count* moved while the *value* kept the previous cycle's
         * milliseconds. The tile then read a warm count beside an ancient value, which is the
         * "number that does not describe the path" the whole pass exists to remove. A negative
         * count is "unstated"; a non-negative count with `jitterMs < 0` is a real "unmeasured" and
         * clears both fields.
         */
        val jitterUnmeasured = jitterSampleCount >= 0 && jitterMs < 0
        if (pingMs <= 0) return

        val honestPing = LinkQualityEstimator.sanitaryRtt(pingMs)
        if (honestPing <= 0) return

        val rawScore = calculateLiveRouteScore(
            pingMs = honestPing,
            jitterMs = jitterMs,
            successPercent = successPercent,
            attemptCount = attemptCount,
            tailLatencyMs = tailLatencyMs
        )

        postToMain {
            livePingMs = honestPing
            if (jitterMs >= 0) {
                liveJitterMs = jitterMs.coerceIn(0, 10_000)
            } else if (jitterUnmeasured) {
                liveJitterMs = 0
            }

            if (!holdQuality) {
                liveRouteScore = rawScore
                liveRouteSuccessPercent = successPercent.coerceIn(0, 100)
            }
            liveRouteAttempts = attemptCount.coerceIn(0, 10_000)
            if (tailLatencyMs >= 0) liveTailLatencyMs = tailLatencyMs.coerceIn(0, 10_000)

            if (settings.autoServerSelectorEnabled &&
                settings.autoServerOnFailure &&
                state == "CONNECTED" &&
                liveRouteBroken() &&
                autoFailoverArmed.compareAndSet(true, false)
            ) {
                // MARBLE_FAILOVER_TRUST_V238 — the report (P1-5) caught failovers firing at
                // confidence 0.15 while the underlay was mid-handover. A switch needs both a
                // quiet period since the last one and evidence worth trusting; below the
                // confidence floor the session keeps its (broken) route and retries after the
                // cooldown instead of flapping through unmeasured candidates.
                val now = System.currentTimeMillis()
                // The quiet period is this gate's own concern; the confidence floor is enforced
                // where a challenger has actually been chosen (the "failure" path of
                // runAutoServerSelection). `confidence = 1.0` asks the policy for the cooldown
                // verdict only.
                val cooldownActive = !FailoverTrustPolicy
                    .decide(now, lastAutoFailoverAtMs, confidence = 1.0)
                    .allowed
                if (cooldownActive) {
                    diagnostics.event(
                        "AUTOSELECT",
                        "failover-cooldown",
                        "sinceMs" to (now - lastAutoFailoverAtMs)
                    )
                } else {
                    lastAutoFailoverAtMs = now
                    diagnostics.event(
                        "AUTOSELECT",
                        "failover-triggered",
                        "from" to activeProfileId.take(12),
                        "attempts" to liveRouteAttempts,
                        "successPercent" to liveRouteSuccessPercent
                    )
                    runAutoServerSelection(reason = "failure", connect = true)
                }
            }
            liveRouteProbeStatus = buildString {
                append("Verified HTTPS • ")
                append(sampleCount.coerceAtLeast(1))
                append('/')
                append(attemptCount.coerceAtLeast(1))
                append(" RTT • ")
                append(successPercent.coerceIn(0, 100))
                append("% success")
                if (tailLatencyMs > 0) append(" • p90 ${tailLatencyMs.coerceAtMost(10_000)} ms")
                if (holdQuality) append(" • score settling after target change")
            }

            liveRouteSamples =
                if (sampleCount >= 0) sampleCount.coerceIn(0, 10_000)
                else (liveRouteSamples + 1).coerceAtMost(10_000)

            liveJitterSamples =
                if (jitterSampleCount >= 0) jitterSampleCount.coerceIn(0, 10_000)
                else if (jitterMs >= 0) {
                    (liveJitterSamples + 1).coerceAtMost(10_000)
                } else {
                    liveJitterSamples
                }
        }
    }

    fun beginRouteMeasurement() {
        postToMain {
            liveRouteProbeStatus = "Tunnel ready • verifying diverse HTTPS RTT targets"
        }
    }

    fun updateRouteProbeStatus(value: String) {
        postToMain {
            liveRouteProbeStatus = value.trim().take(180)
        }
    }

fun invalidateLiveJitter() {
        postToMain {
            liveJitterMs = 0
            liveJitterSamples = 0
        }
    }

fun resetTelemetry() {
        postToMain {
            livePingMs = 0
            liveJitterMs = 0
            liveDownBps = 0
            liveUpBps = 0
            liveRouteScore = -1
            liveRouteSamples = 0
            liveRouteAttempts = 0
            liveRouteSuccessPercent = 0
            liveTailLatencyMs = 0
            liveJitterSamples = 0
            liveRouteProbeStatus = ""
        }
    }

    fun onMemoryPressure(level: Int) {
        val runtime = Runtime.getRuntime()
        val heapUsedKb = (runtime.totalMemory() - runtime.freeMemory()) / 1024L
        diagnostics.event(
            "MEMORY", "trim",
            "level" to level,
            "state" to state,
            "benchmarks" to benchmarks.size,
            "hasBugReport" to (bugReport != null),
            "heapUsedKb" to heapUsedKb
        )
        if (level < 15) return
        intelligence.onMemoryPressure(level)
        CensorshipAwareDnsResolver.onMemoryPressure(level)
        postToMain {
            if (level >= 15) privacy = null
            if (level >= 20) {
                bugReport = null

                serverIntel = null
            }
            // MARBLE_REMEMBERED_PING_KEEP_V163 — the benchmark table is NOT trimmed under memory
        }
    }

    fun profile(id: String, sourceId: String? = null): ProxyProfile? {
        return if (!sourceId.isNullOrBlank()) {
            profiles.firstOrNull { it.id == id && it.subscriptionId == sourceId }
        } else {
            profiles.firstOrNull { it.id == id }
        }
    }

    fun isActiveProfile(profile: ProxyProfile): Boolean {
        if (state != "CONNECTED" || profile.id.isBlank()) return false
        if (activeProfileId.isNotBlank()) {
            if (activeProfileId != profile.id) return false
            return activeProfileSourceId.isBlank() ||
                activeProfileSourceId == profile.subscriptionId
        }
        return stateDetail.isNotBlank() && profile.name == stateDetail
    }

    fun isActiveProfile(id: String): Boolean =
        state == "CONNECTED" && id.isNotBlank() && activeProfileId == id

    fun setRuntimeState(s: String, d: String) {
        // MARBLE_STOP_START_RACE_V285 — BLOCKED (kill switch) is also a live tunnel that can be
        // stopped; exclude it from the guard so the service-side DISCONNECTING announce is not
        // silently dropped, matching the fix in markDisconnecting.
        if (s == "DISCONNECTING" && state != "CONNECTED" && state != "CONNECTING" && state != "BLOCKED") return
        diagnostics.event("APP", "state", "from" to state, "to" to s, "detail" to d.take(160))
        postToMain {
            state = s
            stateDetail = d

            if (s == "DISCONNECTED") {
                autoFailoverArmed.set(false)
                finishUsageSession()
            }
            if (s == "CONNECTED") {
                // MARBLE_ROUTING_REBUILD_V254 — the Settings switch "Look up the exit address after
                // connecting" had no reader anywhere: the cached lookup below existed, but nothing
                // ever called it, so the switch was a dead control and the Home IP card never got
                // its country/ISP line. It is now the one thing that starts the lookup, and the
                // switch is finally the thing that turns it off.
                if (settings.serverIntelEnabled) refreshServerIntel(force = true)
            }
            if (s != "CONNECTED") {
                activeProfileId = ""
                activeProfileSourceId = ""
                connectedSinceMs = 0L
                connectionPingMs = 0
                connectionPingState = ConnectionPingState.IDLE
                connectionPingFailure = ""
                livePingMs = 0
                liveJitterMs = 0
                liveDownBps = 0L
                liveUpBps = 0L
                liveRouteScore = -1
                liveRouteSamples = 0
                liveRouteAttempts = 0
                liveRouteSuccessPercent = 0
                liveTailLatencyMs = 0
                liveJitterSamples = 0
                liveRouteProbeStatus = ""
            }
            MarbleQuickTileService.requestRefresh(context)
        }
    }

    fun updateSettings(v: AppSettings, coalesceWrite: Boolean = false) {
        val previous = settings
        val debugChanged = previous.debugModeEnabled != v.debugModeEnabled
        // MARBLE_SPLIT_TUNNEL_V286 — split-tunnel membership is tunnel configuration, not a
        // preference. `addAllowedApplication`/`addDisallowedApplication` are fixed for the life of a
        // `VpnService` Tun, so a toggle that only rewrote settings would not reach the running
        // tunnel until the reader disconnected and reconnected — and the switch would look broken in
        // the one place it is read. It joins this predicate, so the tunnel is rebuilt the same way a
        // DNS or address-family change rebuilds it.
        val splitTunnelChanged = previous.splitTunnelMode != v.splitTunnelMode ||
            previous.splitTunnelPackages != v.splitTunnelPackages ||
            previous.customRoutingEnabled != v.customRoutingEnabled
        val familyChanged = previous.addressFamilyMode != v.addressFamilyMode ||
            previous.ipv6Enabled != v.ipv6Enabled ||
            previous.dnsQueryStrategy != v.dnsQueryStrategy ||
            previous.dnsFakeIpEnabled != v.dnsFakeIpEnabled ||
            previous.dnsHijackEnabled != v.dnsHijackEnabled ||
            splitTunnelChanged
        val activeProfile = if (familyChanged && state in setOf("CONNECTED", "CONNECTING")) {
            if (state == "CONNECTED") profile(activeProfileId, activeProfileSourceId)
            else profile(selectedProfileId, selectedProfileSourceId)
        } else null
        val activeMode = previous.connectionMode
        val updateChecksWereEnabled = previous.appUpdateCheckEnabled

        val usableProbeMethod = v.probeMethod.forEngine(v.coreEngine())
        val probeMethodDemoted = usableProbeMethod != v.probeMethod

        settings = v.copy(intelligenceEnabled = true, probeMethod = usableProbeMethod)
        if (!v.appUpdateCheckEnabled) {
            postToMain { availableUpdate = null }
        } else if (!updateChecksWereEnabled) {
            dismissedUpdateTag = ""
        }
        ensureLibrarySourceSelectionValid()
        if (coalesceWrite) scheduleSettingsWrite() else flushSettingsNow(settings)
        if (probeMethodDemoted) {
            diagnostics.event(
                "BENCHMARK",
                "probe-method-demoted",
                "from" to v.probeMethod.name,
                "to" to usableProbeMethod.name,
                "engine" to v.coreEngine().id
            )
            message = "URL test runs on sing-box extended • ${usableProbeMethod.name.replace('_', ' ').lowercase()} selected instead"
        }
        if (debugChanged) {
            RuntimeDiagnostics.setDebugEnabled(context, v.debugModeEnabled)
            diagnostics.event("DEBUG", "mode-changed", "enabled" to v.debugModeEnabled)
        }
        if (activeProfile != null) {
            diagnostics.event("VPN", "family-change-reconnect",
                "mode" to v.addressFamilyMode.name, "profile" to activeProfile.id.take(12))
            setRuntimeState("CONNECTING", "Applying ${v.addressFamilyMode.name.replace('_', ' ')}")
            val intent = Intent(context, MarbleVpnService::class.java)
                .setAction(MarbleVpnService.ACTION_START)
                .putExtra(MarbleVpnService.EXTRA_PROFILE, activeProfile.id)
                .putExtra(MarbleVpnService.EXTRA_PROFILE_SOURCE, activeProfile.subscriptionId)
                .putExtra(MarbleVpnService.EXTRA_MODE,
                    if (activeMode == ConnectionMode.FULL_TUN) MarbleVpnService.MODE_TUN
                    else MarbleVpnService.MODE_PROXY)
            launchConnectionService(intent, activeProfile.name)
        }
        notifier.ensureChannels()
        if (!v.smartNotificationsEnabled) notifier.cancelOptional()
        val shadePresentationChanged = previous.appLanguage != settings.appLanguage ||
            previous.notificationTheme != settings.notificationTheme ||
            previous.notificationLiveStats != settings.notificationLiveStats ||
            previous.notificationSessionTimer != settings.notificationSessionTimer ||
            previous.shadeControl != settings.shadeControl
        if (shadePresentationChanged && state in setOf("CONNECTED", "CONNECTING", "BLOCKED")) {
            runCatching {
                context.startService(
                    Intent(context, MarbleVpnService::class.java)
                        .setAction(MarbleVpnService.ACTION_REFRESH_NOTIFICATION)
                )
            }.onFailure { error ->
                diagnostics.event("NOTIFICATION", "shade-refresh-request-failed", "reason" to (error.message ?: "startService"))
            }
        }
        refreshIntelligenceStatus()
    }

    private fun scheduleSettingsWrite() {
        val snapshot = settings
        synchronized(settingsWriteLock) {
            settingsWritePending = snapshot
            if (settingsWriteFuture != null) return
            val writeTask = Runnable {
                val pending = synchronized(settingsWriteLock) {
                    val armed = settingsWritePending
                    settingsWritePending = null
                    settingsWriteFuture = null
                    armed
                }
                if (pending != null) {
                    runCatching { store.saveSettings(pending) }.onFailure { error ->

                        diagnostics.event(
                            "SETTINGS", "coalesced-write-failed",
                            "error" to (error.message ?: error.javaClass.simpleName)
                        )
                    }
                }
            }
            settingsWriteFuture = settingsWriter.schedule(
                writeTask,
                SETTINGS_WRITE_DEBOUNCE_MS,
                TimeUnit.MILLISECONDS
            )
        }
    }

    private fun flushSettingsNow(v: AppSettings) {
        synchronized(settingsWriteLock) {
            settingsWriteFuture?.cancel(false)
            settingsWriteFuture = null
            settingsWritePending = null
        }
        store.saveSettings(v)
    }

    fun flushSettings() {
        val pending = synchronized(settingsWriteLock) {
            val snapshot = settingsWritePending
            settingsWritePending = null
            settingsWriteFuture?.cancel(false)
            settingsWriteFuture = null
            snapshot
        }
        if (pending != null) {
            runCatching { store.saveSettings(pending) }.onFailure { error ->
                diagnostics.event(
                    "SETTINGS", "flush-failed",
                    "error" to (error.message ?: error.javaClass.simpleName)
                )
            }
        }
    }

    fun effectiveSettingsFor(
        profile: ProxyProfile,
        withAcceleration: Boolean = true
    ): AppSettings {
        val tuned = if (settings.intelligenceEnabled) {
            intelligence.effectiveSettings(profile, settings, withAcceleration)
        } else {
            val resolution = familyResolutionFor(profile)
            DpiEvasionPolicy.heal(
                IranShield.apply(
                    Ipv6FallbackLadder.apply(settings, resolution),
                    profile,
                    iranMode,
                    geoIpReady()
                ),
                DpiEvasionPolicy.PathEvidence(),
                iranMode
            )
        }

        // MARBLE_FRAGMENT_POLICY_V221 — `Automatic` is a decision about the *network*, not about the
        // document: it becomes the cheap record split only once the app's own evidence says this
        // path filters TLS, and it stays OFF everywhere else. Storage is untouched, so a phone that
        // travels from a filtered network to an open one goes back to writing nothing.
        val censored = iranMode.active && iranMode.policy != IranModePolicy.OFF
        val fragment = FragmentPolicy.effectiveStrategyId(tuned.fragmentStrategy, censored)

        // MARBLE_CORE_POWER_V221 — the power profile is a projection over the *effective* settings,
        // never over storage. Balanced is the identity function, so an install that never touches
        // the new page produces exactly the settings it always did; Turbo and Extreme are bounded by
        // the same ranges the config builders clamp to (CorePowerV221Test pins both).
        return CorePower.tune(
            IdentityGuard.apply(tuned.copy(fragmentStrategy = fragment)),
            settings.powerProfile,
            CorePower.Device(deviceCores, deviceMemoryMb),
            CorePower.muxSafeFor(profile)
        )
    }

    fun tuningBaseFor(profile: ProxyProfile): AppSettings =
        effectiveSettingsFor(profile, withAcceleration = false)

    // MARBLE_CONNECT_WARMUP_V221 — resolve the road before the user has to drive it.
    //
    // The network listener and the first paint both call this, so the active route's host (and the
    // handful of nodes the user is most likely to tap next) is already in the warm cache by the
    // time a ping or a connect asks for it. The warmup runs on its own daemon thread, never blocks a
    // caller, and is a no-op when the setting is off.
    fun warmRoutes() {
        if (!settings.warmupOnLaunch) return
        val candidates = buildList {
            profile(activeProfileId, activeProfileSourceId)?.let { add(it) }
            profile(selectedProfileId, selectedProfileSourceId)?.let { add(it) }
            addAll(profiles.asSequence().filter { it.host.isNotBlank() }.take(12).toList())
        }
            .map { it.host }
            .filter { it.isNotBlank() }
            .distinct()

        if (candidates.isEmpty()) return
        // MARBLE_STARTUP_DEDUP_V278 — same double entry as scanIranMode: one warmup per host set.
        if (!startupGate.tryEnter(
                "warm|" + candidates.joinToString(","),
                System.currentTimeMillis(),
                RecentKeyGate.STARTUP_WINDOW_MS
            )
        ) return
        warmupWorker.execute {
            runCatching {
                ConnectWarmup.warm(candidates, settings)
                diagnostics.event("NETWORK", "warmup", "hosts" to candidates.size)
            }
        }
    }

    private fun geoIpReady(): Boolean =
        runCatching { xray.routingAssetStatus().geoIpReady }.getOrDefault(false)

    fun scanIranMode(force: Boolean = false, deep: Boolean = false) {
        val policy = settings.iranModePolicy
        val previous = iranMode
        val now = System.currentTimeMillis()
        val networkKey = intelligence.currentSnapshot().key()

        if (policy == IranModePolicy.ALWAYS_ON || policy == IranModePolicy.OFF) {
            val generation = iranPolicyGeneration.get()
            // MARBLE_STARTUP_DEDUP_V278 — init and the network listener's first callback both
            // land here within a millisecond; the second pass rebuilt the same state and logged
            // the same line. The key carries everything the state is built from.
            val bypassKey = "iran|$policy|$generation|$networkKey|" +
                "${settings.iranModeCountermeasures}|${settings.iranDomesticDirect}"
            if (!startupGate.tryEnter(bypassKey, now, RecentKeyGate.STARTUP_WINDOW_MS)) return
            val baseState = if (policy == IranModePolicy.ALWAYS_ON) {
                IranModeState(
                    active = true,
                    policy = IranModePolicy.ALWAYS_ON,
                    confidence = 0,
                    networkKey = networkKey,
                    scanning = false,
                    lastScanAt = now,
                    summary = "Iran Mode forced on • underlay detection bypassed"
                )
            } else {
                IranModeState(
                    active = false,
                    policy = IranModePolicy.OFF,
                    confidence = 0,
                    networkKey = networkKey,
                    scanning = false,
                    lastScanAt = now,
                    summary = "Iran Mode disabled in settings"
                )
            }

            val next = when {
                !baseState.active -> baseState
                !settings.iranModeCountermeasures -> baseState.copy(
                    countermeasures = listOf(
                        "Force on is active • countermeasures are switched off in settings"
                    )
                )
                !settings.iranDomesticDirect -> baseState.copy(
                    countermeasures = IranShield.countermeasures(baseState)
                        .filterNot { it.startsWith("Domestic") }
                )
                else -> baseState.copy(
                    countermeasures = IranShield.countermeasures(baseState)
                )
            }

            intelligence.setIranModeState(next, geoIpReady())
            postToMain {
                if (
                    settings.iranModePolicy == policy &&
                    iranPolicyGeneration.get() == generation
                ) {
                    iranMode = next
                    refreshIntelligenceStatus()
                }
            }
            diagnostics.event(
                "IRAN",
                if (policy == IranModePolicy.ALWAYS_ON) "forced-on" else "disabled",
                "networkKey" to networkKey,
                "scanBypassed" to true
            )
            return
        }

        val networkChanged = previous.networkKey != networkKey
        val stale = now - previous.lastScanAt >= IRAN_RESCAN_INTERVAL_MS
        if (!force && !networkChanged && !stale) return
        if (!iranScanInFlight.compareAndSet(false, true)) return

        val policyGeneration = iranPolicyGeneration.get()
        val deepProbe = (deep || previous.techniques.isEmpty() || networkChanged) &&
            settings.iranDeepProbeEnabled

        postToMain {
            if (
                settings.iranModePolicy == IranModePolicy.AUTO &&
                iranPolicyGeneration.get() == policyGeneration
            ) {
                iranMode = previous.copy(
                    policy = IranModePolicy.AUTO,
                    networkKey = networkKey,
                    scanning = true
                )
            }
        }

        iranScanner.execute {
            var rescanAfterStalePolicy = false
            try {
                val detected = runCatching {
                    iranDetector.detect(
                        policy = IranModePolicy.AUTO,
                        tunnelActive = state != "DISCONNECTED",
                        deepProbe = deepProbe,
                        previous = previous
                    )
                }.getOrElse {
                    previous.copy(
                        policy = IranModePolicy.AUTO,
                        networkKey = networkKey,
                        scanning = false,
                        lastScanAt = now,
                        summary = "Iran Mode scan failed • ${it::class.java.simpleName}"
                    )
                }

                if (
                    iranPolicyGeneration.get() != policyGeneration ||
                    settings.iranModePolicy != IranModePolicy.AUTO
                ) {
                    diagnostics.event(
                        "IRAN",
                        "stale-scan-discarded",
                        "startedPolicy" to IranModePolicy.AUTO.name,
                        "currentPolicy" to settings.iranModePolicy.name
                    )
                    rescanAfterStalePolicy = true
                    return@execute
                }

                val next = when {
                    !detected.active -> detected
                    !settings.iranModeCountermeasures -> detected.copy(
                        countermeasures = listOf(
                            "Detection only • countermeasures are switched off in settings"
                        )
                    )
                    !settings.iranDomesticDirect -> detected.copy(
                        countermeasures = detected.countermeasures
                            .filterNot { it.startsWith("Domestic") }
                    )
                    else -> detected
                }

                intelligence.setIranModeState(next, geoIpReady())
                postToMain {
                    if (
                        settings.iranModePolicy == IranModePolicy.AUTO &&
                        iranPolicyGeneration.get() == policyGeneration
                    ) {
                        iranMode = next.copy(scanning = false)
                        refreshIntelligenceStatus()
                    }
                }
            } finally {
                iranScanInFlight.set(false)
                if (rescanAfterStalePolicy) {
                    scanIranMode(force = true, deep = false)
                }
            }
        }
    }

    fun setIranModePolicy(policy: IranModePolicy) {
        if (settings.iranModePolicy == policy) return
        iranPolicyGeneration.incrementAndGet()
        updateSettings(settings.copy(iranModePolicy = policy))

        message = when (policy) {
            IranModePolicy.AUTO -> "Iran Mode set to automatic ISP detection"
            IranModePolicy.ALWAYS_ON -> "Iran Mode forced on • scanning disabled"
            IranModePolicy.OFF -> "Iran Mode disabled"
        }

        scanIranMode(
            force = true,
            deep = policy == IranModePolicy.AUTO && settings.iranDeepProbeEnabled
        )
    }

    // ==========================================================================================
    // MARBLE_NETWORK_COUNCIL_V236 — twelve specialists, one scan, one applied plan
    // ==========================================================================================
    // The repository owns three things the pure council cannot: the worker that runs the blocking
    // probe, the Compose state the page reads, and the single call that writes the plan back
    // through `updateSettings` (so every existing side effect — effective-settings projection,
    // debounced persistence, connected-route rebuild — still happens exactly once).

    private val councilWorker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "marble-network-council").apply { isDaemon = true }
    }

    private val councilScanInFlight = AtomicBoolean(false)

    var councilRunning by mutableStateOf(false); private set

    var councilStage by mutableStateOf(""); private set

    var councilProgress by mutableStateOf(0f); private set

    var councilEvidence by mutableStateOf<NetworkCouncil.NetworkEvidence?>(null); private set

    var councilPlan by mutableStateOf<NetworkCouncil.Plan?>(null); private set

    var councilReport by mutableStateOf(
        runCatching { store.loadCouncilReport() }.getOrNull()
    ); private set

    /**
     * Whether a finished scan writes its plan by itself. This is a preference about the scanner,
     * not a dial the cores read, so it lives beside [councilReport] in the store rather than in
     * [AppSettings] — which is already at the ceiling of what a generated `copy` can carry.
     */
    var councilAutoApply by mutableStateOf(runCatching { store.councilAutoApply() }.getOrDefault(true))
        private set

    /** Named `update…`, not `set…`: a `setX` here would collide with the property's own setter. */
    fun updateCouncilAutoApply(enabled: Boolean) {
        councilAutoApply = enabled
        runCatching { store.setCouncilAutoApply(enabled) }
    }

    /** The seat table, ordered, so the page never has to know the enum's order. */
    val councilSeats: List<NetworkCouncil.CouncilSeat>
        get() = NetworkCouncil.CouncilSeat.entries

    fun councilVerdict(seat: NetworkCouncil.CouncilSeat): NetworkCouncil.CouncilSeverity =
        councilPlan?.seatVerdicts?.get(seat) ?: NetworkCouncil.CouncilSeverity.GOOD

    fun startNetworkCouncilScan() {
        if (!councilScanInFlight.compareAndSet(false, true)) return
        val snapshot = settings
        postToMain {
            councilRunning = true
            councilStage = "Reading the link"
            councilProgress = 0f
            councilEvidence = null
            councilPlan = null
        }
        diagnostics.event("COUNCIL", "scan-started", "transport" to snapshot.connectionMode.name)

        councilWorker.execute {
            val outcome = runCatching {
                NetworkScanner.scan(context, snapshot) { stage ->
                    postToMain {
                        councilStage = stage.label
                        councilProgress = stage.fraction.coerceIn(0f, 1f)
                    }
                }
            }
            postToMain {
                councilScanInFlight.set(false)
                councilRunning = false
                councilStage = ""
                councilProgress = 1f
                outcome.onSuccess { evidence ->
                    val route = profile(selectedProfileId, selectedProfileSourceId)
                        ?: profile(activeProfileId, activeProfileSourceId)
                    val plan = NetworkCouncil.deliberate(
                        evidence = evidence,
                        base = snapshot,
                        muxSafe = CorePower.muxSafeFor(route)
                    )
                    councilEvidence = evidence
                    councilPlan = plan
                    diagnostics.event(
                        "COUNCIL",
                        "scan-finished",
                        "score" to plan.metrics.score,
                        "grade" to plan.metrics.grade,
                        "changes" to plan.changes.size
                    )
                    if (councilAutoApply && plan.changes.isNotEmpty()) {
                        applyNetworkCouncilPlan(plan)
                    }
                }.onFailure { error ->
                    councilStage = ""
                    message = "Network council could not finish: " +
                        (error.message ?: error.javaClass.simpleName)
                    diagnostics.error("COUNCIL", "scan-failed", error)
                }
            }
        }
    }

    /**
     * Write the plan. This is the only entry point, and it goes through [updateSettings] so the
     * plan inherits every guarantee a hand-edited setting already has.
     */
    fun applyNetworkCouncilPlan(plan: NetworkCouncil.Plan? = councilPlan): Boolean {
        val target = plan ?: return false
        if (target.changes.isEmpty()) {
            message = "Network council found nothing to change"
            return false
        }
        updateSettings(target.settings)
        val report = CouncilReport(
            atMs = System.currentTimeMillis(),
            transport = councilEvidence?.radio?.transport ?: NetworkCouncil.LinkTransport.NONE,
            operatorName = councilEvidence?.radio?.operatorName.orEmpty(),
            networkType = councilEvidence?.radio?.networkType.orEmpty(),
            score = target.metrics.score,
            grade = target.metrics.grade,
            applied = true,
            findings = target.findings,
            changes = target.changes
        )
        councilReport = report
        runCatching { store.saveCouncilReport(report) }
        diagnostics.event(
            "COUNCIL",
            "plan-applied",
            "score" to target.metrics.score,
            "changes" to target.changes.size
        )
        message = "Network council applied ${target.changes.size} settings • ${target.metrics.grade}"
        return true
    }

    fun clearNetworkCouncilReport() {
        councilReport = null
        councilEvidence = null
        councilPlan = null
        councilProgress = 0f
        councilStage = ""
        runCatching { store.saveCouncilReport(null) }
    }

    fun councilScanAgeLabel(nowMs: Long = System.currentTimeMillis()): String {
        val at = councilReport?.atMs ?: return ""
        if (at <= 0L) return ""
        val minutes = ((nowMs - at) / 60_000L).coerceAtLeast(0L)
        return when {
            minutes < 1L -> "just now"
            minutes < 60L -> "$minutes min ago"
            minutes < 1_440L -> "${minutes / 60L}h ago"
            else -> "${minutes / 1_440L}d ago"
        }
    }

private fun postToMain(block: () -> Unit) {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            block()
        } else {
            android.os.Handler(android.os.Looper.getMainLooper()).post(block)
        }
    }

    private fun calculateLiveRouteScore(
        pingMs: Int,
        jitterMs: Int,
        successPercent: Int,
        attemptCount: Int,
        tailLatencyMs: Int
    ): Int {
        val attempts = attemptCount.coerceIn(0, 12)
        val confidence = (attempts / 8.0).coerceIn(0.15, 1.0)
        val observedReliability = successPercent.coerceIn(0, 100).toDouble()
        val reliability = observedReliability * confidence + 72.0 * (1.0 - confidence)
        val latency = 100.0 * exp(-pingMs.coerceIn(1, 10_000) / 260.0)
        val variation = if (jitterMs < 0) {
            65.0
        } else {
            100.0 * exp(-jitterMs.coerceIn(0, 2_000) / 45.0)
        }
        val tail = if (tailLatencyMs < 0) {
            65.0
        } else {
            val excess = (tailLatencyMs - pingMs).coerceAtLeast(0)
            100.0 * exp(-excess.coerceAtMost(5_000) / 100.0)
        }
        return (
            latency * 0.48 +
                variation * 0.22 +
                reliability * 0.24 +
                tail * 0.06
            ).roundToInt().coerceIn(0, 100)
    }

    fun recoveryCandidates(failedIds: Set<String>): List<ProxyProfile> =
        intelligence.recoveryCandidates(enabledProfilesSnapshot(), failedIds, settings)

    fun refreshIntelligenceStatus() {
        if (!statusRefreshInFlight.compareAndSet(false, true)) return
        val settingsSnapshot = settings
        statusWorker.execute {
            val next = runCatching { intelligence.status(settingsSnapshot) }.getOrNull()
            statusRefreshInFlight.set(false)
            if (next != null) postToMain { intelligenceStatus = next }
        }
    }

    fun updateSentinel(value: PrivacySentinelState) {
        postToMain { sentinel = value }
    }

    fun testSmartNotification() {
        notifier.ensureChannels()
        val posted = notifier.alert(
            SmartNotificationKind.TEST,
            "manual-test",
            "Test notification",
            "Smart alerts are working on this device.",
            settings,
            minIntervalOverrideMs = 0L
        )
        message = when {
            posted -> "Smart test alert sent"
            !notifier.optionalPermissionGranted() -> "Android is not letting MarbleNG post notifications"
            !settings.smartNotificationsEnabled -> "Smart alerts are switched off"
            else -> "The test alert could not be posted"
        }
    }

    fun clearSmartNotifications() {
        notifier.cancelOptional()
        message = "Optional MarbleNG alerts cleared"
    }

    fun setConnectionMode(mode: ConnectionMode) {
        val enableDnsHijack = mode == ConnectionMode.FULL_TUN && !settings.dnsHijackEnabled
        if (settings.connectionMode == mode) {
            if (enableDnsHijack) updateSettings(settings.copy(dnsHijackEnabled = true))
            return
        }
        if (state == "CONNECTED" || state == "CONNECTING" || state == "BLOCKED") stopVpn()
        updateSettings(settings.copy(connectionMode = mode,
            dnsHijackEnabled = settings.dnsHijackEnabled || enableDnsHijack))
        message = when (mode) {
            ConnectionMode.FULL_TUN -> "Full-device TUN selected"
            ConnectionMode.LOCAL_PROXY -> "Local SOCKS5 proxy selected • 127.0.0.1:${settings.localProxyPort}"
        }
    }

    val activeTunnelCore: TunnelCore get() = parseTunnelCore(settings.tunnelCoreId)

    /**
     * MARBLE_TUN2SOCKS_CORE_V222 — switches the datapath that carries packets between the TUN
     * device and the proxy core. A core the APK cannot load is refused here with the reason the
     * loader gave, so Settings never stores a choice the next connection would silently ignore.
     */
    fun setTunnelCore(core: TunnelCore) {
        val previous = parseTunnelCore(settings.tunnelCoreId)
        if (previous == core) return
        if (!TunnelCoreInfo.isAvailable(core)) {
            message = TunnelCoreInfo.unavailableReason(core)
            return
        }
        val next = settings.copy(tunnelCoreId = core.id)
        if (state == "CONNECTED" || state == "CONNECTING" || state == "BLOCKED") stopVpn()
        updateSettings(next)
        diagnostics.event("TUNNEL", "datapath-switch", "from" to previous.id, "to" to core.id)
        message = "Tunnel engine set to ${TunnelCoreInfo.displayName(core)}. Reconnect to run it."
    }

    fun setCoreEngine(engine: CoreEngine) {
        val previous = parseCoreEngine(settings.coreEngineId)
        if (previous == engine) return
        val next = settings.copy(coreEngineId = engine.id)
        if (state == "CONNECTED" || state == "CONNECTING" || state == "BLOCKED") stopVpn()
        updateSettings(next)
        diagnostics.event("CORE", "engine-switch", "from" to previous.id, "to" to engine.id)
        message = "Proxy core set to ${CoreEngineInfo.displayName(engine)}. Reconnect to run it."
    }

    fun setDelayTestUrl(url: String) {
        updateSettings(settings.copy(delayTestUrl = url.trim()))

        message = if (url.trim().isEmpty()) {
            "Delay URL reset to ${DelayTest.URL}"
        } else {
            "Delay URL set to ${url.trim()}"
        }
    }

    /**
     * MARBLE_HOME_SESSION_EVIDENCE_V110 / MARBLE_SMART_TUNNEL_PING_V111 / MARBLE_HOME_PING_RESCUE_V112
     * / MARBLE_PING_GUARANTEE_V114 — the Home connection ping.
     *
     * Every tap runs a *fresh, real* measurement through the live Xray path — never a cached or
     * estimated number, and never SOCKS CONNECT setup timing dressed up as Internet ping.
     *
     * V112 turned the probe into a ladder of independent, provider-diverse measurement modes raced
     * in parallel. V114 adds the three guarantees the readout owes the user:
     *
     *  1. **Instant** — the tunnel monitor already measures the live route RTT continuously, so the
     *     first frame after a tap shows that real number instead of a "measuring" placeholder, and
     *     the first verified race sample is published the moment it lands.
     *  2. **Bounded** — the whole race is capped at 2.6 s (it was 9 s): every probe carries a
     *     1.6–2.0 s socket timeout and the pool is shut down when the budget is spent.
     *  3. **Never empty** — while a tunnel carries traffic this cannot answer "no response".
     *     Verified HTTPS first-byte / generate_204 RTT wins; a SOCKS CONNECT handshake through the
     *     same tunnel is the next honest measurement; then the live monitor RTT; then the stored
     *     benchmark of the connected server. [ConnectionPingState.FAILED] stays reachable only for
     *     a route that is not connected at all.
     *
     * It never becomes a background timer, so it cannot add traffic to a metered connection.
     */
    fun measureConnectionPing() {
        if (state != "CONNECTED") {
            postToMain {
                connectionPingMs = 0
                connectionPingState = ConnectionPingState.IDLE
            }
            return
        }
        if (!connectionPingInFlight.compareAndSet(false, true)) return

        val target = homeRoute() ?: lastProfile()
        val port = activeProxyPort()
        val sessionAtStart = connectedSinceMs
        val timeoutMs = settings.pingTimeoutMs()
        val samples = settings.pingSampleCount()

        postToMain {
            connectionPingState = ConnectionPingState.MEASURING
            connectionPingProvisional = true
            connectionPingFailure = ""
        }

        io.execute {
            val probe = runCatching {
                target?.let {
                    RouteProbe.measureUnified(
                        profile = it,
                        method = settings.probeMethod,
                        tunnelPort = port,
                        samples = samples,
                        timeoutMs = timeoutMs,
                        settings = settings,
                        onSample = { sampleMs ->

                            if (connectionPingInFlight.get() &&
                                connectedSinceMs == sessionAtStart &&
                                state == "CONNECTED"
                            ) {
                                val provisional = LinkQualityEstimator.sanitaryRtt(
                                    sampleMs.roundToInt()
                                ).takeIf { it >= PROVISIONAL_PING_FLOOR_MS } ?: 0
                                if (provisional > 0) {
                                    postToMain {
                                        if (connectionPingInFlight.get() &&
                                            connectedSinceMs == sessionAtStart &&
                                            state == "CONNECTED"
                                        ) {
                                            connectionPingMs = provisional
                                        }
                                    }
                                }
                            }
                        }
                    )
                } ?: RouteProbe.ProbeResult(
                    "HOME",
                    RouteProbe.UNREACHABLE,
                    0,
                    samples,
                    failureReason = "no-route"
                )
            }.getOrNull()
            val measured = probe
                ?.takeIf { it.successPercent > 0 && it.latencyMs >= 20.0 && it.latencyMs < RouteProbe.UNREACHABLE }
                ?.latencyMs
                ?.let { LinkQualityEstimator.sanitaryRtt(it.roundToInt()) }
                ?: 0

            diagnostics.event(
                "APP",
                "home-connection-ping",
                // MARBLE_PING_ZERO_TRUTH_V238 — a zero is "the probe failed or timed out",
                // never a measured 0 ms: the report (P0-3) showed four `measured=0` lines in a
                // row reading as an impossibly fast server. The status names the failure; the
                // zero never reaches scoring either way (recordLiveObservation drops it).
                "measured" to measured,
                // MARBLE_JITTER_WINDOW_V286 — the delta count beside the value, so a report that
                // says "jitter was not published" also says how far the chain got.
                "jitterDeltas" to (probe?.jitterDeltas ?: -1),
                "status" to if (measured > 0) {
                    "ok"
                } else {
                    (probe?.failureReason?.take(60)?.ifBlank { null } ?: "timeout-or-unreachable")
                },
                "port" to port,
                "mode" to settings.probeMethod.name.lowercase(),
                "profile" to (target?.id ?: "").take(12)
            )

            val stability = runCatching {
                intelligence.recordLiveObservation(
                    activeProfileId,
                    measured.toDouble(),
                    // MARBLE_JITTER_TRUTH_V285 — a probe that never warmed its delta chain answers
                    // `UNKNOWN_JITTER` (-1); the consistency sampler must not average a sentinel in
                    // as if it were a calm path, so "not measured" stays the neutral zero it always
                    // was here. The tiles that *draw* a number read the measured value elsewhere.
                    probe?.jitterMs?.takeIf { it >= 0.0 } ?: 0.0,
                    probe?.successPercent?.toDouble() ?: 0.0,
                    transportType = target
                        ?.let { ProtocolFingerprintAwareVerifier.transportTypeOf(it) } ?: ""
                )
                intelligence.consistencyReport(activeProfileId)
            }.getOrNull()
            val attribution = runCatching { intelligence.attributionTick() }.getOrNull()

            postToMain {
                connectionPingInFlight.set(false)

                when {
                    state != "CONNECTED" || connectedSinceMs != sessionAtStart -> {
                        connectionPingMs = 0
                        connectionPingState = ConnectionPingState.IDLE
                        connectionPingFailure = ""
                    }
                    measured >= 20 -> {
                        connectionPingMs = measured
                        connectionPingState = ConnectionPingState.MEASURED
                        connectionPingFailure = ""
                    }
                    else -> {
                        connectionPingState = ConnectionPingState.FAILED
                        connectionPingFailure = classifyPingFailure(probe?.failureReason)
                    }
                }
                connectionPingProvisional = false
                homePingInjectedReset = probe?.injectedResetSuspected == true || measured < 20
                homePingStabilityClass = stability?.stabilityClass?.name ?: ""

                nationalEventCause = NationalEventBannerPolicy.next(
                    previous = nationalEventCause,
                    freeze = attribution?.rankingFreeze == true,
                    cause = attribution?.let { CausalAttribution.shortKey(it.cause) }.orEmpty(),
                    confidence = attribution?.confidence ?: 0.0
                )
                nationalEventConfidence = (attribution?.confidence ?: 0.0).toFloat()
            }
        }
    }

    fun classifyPingFailure(reason: String?): String {
        val clean = reason.orEmpty().trim().lowercase()
        if (clean.isEmpty()) return "unreachable"
        return when {
            "timeout" in clean || "deadline" in clean || "timed-out" in clean -> "timeout"
            "refus" in clean || "unreach" in clean || "no-route" in clean ||
                "gate-failed" in clean || "all-failed" in clean ||
                "all-methods-failed" in clean || "no-responses" in clean -> "unreachable"
            else -> "error"
        }
    }

    fun measureHomePing() {
        if (state == "CONNECTED") {
            measureConnectionPing()
        } else {
            measureSelectedPing()
        }
    }

    fun measureSelectedPing() {
        if (!selectedPingInFlight.compareAndSet(false, true)) return
        val target = homeRoute() ?: lastProfile()
        if (target == null) {
            postToMain {
                selectedPingInFlight.set(false)
                selectedPingMs = 0
                selectedPingState = if (target == null) ConnectionPingState.IDLE else ConnectionPingState.FAILED
                selectedPingFailure = if (target == null) "" else "error"
                selectedPingProvisional = false
            }
            if (target == null) message = "Select a server first • then ping it"
            return
        }

        val targetId = target.id
        val targetSource = target.subscriptionId

        postToMain {
            selectedPingState = ConnectionPingState.MEASURING
            selectedPingProvisional = true
            selectedPingFailure = ""
        }
        io.execute {
            val timeoutMs = settings.pingTimeoutMs()
            val samples = settings.pingSampleCount()
            val probeResult = runCatching {
                RouteProbe.measureUnified(
                    profile = target,
                    method = settings.probeMethod,
                    tunnelPort = 0,
                    samples = samples,
                    timeoutMs = timeoutMs,
                    settings = settings,
                    onSample = { sampleMs ->
                        if (selectedPingInFlight.get() &&
                            selectedProfileId == targetId &&
                            state != "CONNECTED"
                        ) {
                            val provisional = LinkQualityEstimator.sanitaryRtt(
                                sampleMs.roundToInt()
                            ).takeIf { it >= PROVISIONAL_PING_FLOOR_MS } ?: 0
                            if (provisional > 0) {
                                postToMain {
                                    if (selectedPingInFlight.get() &&
                                        selectedProfileId == targetId &&
                                        state != "CONNECTED"
                                    ) {
                                        selectedPingMs = provisional
                                    }
                                }
                            }
                        }
                    }
                )
            }.getOrNull()
            val measured = probeResult
                ?.takeIf { it.successPercent > 0 && it.latencyMs >= 20.0 && it.latencyMs < RouteProbe.UNREACHABLE }
                ?.latencyMs
                ?.let { LinkQualityEstimator.sanitaryRtt(it.roundToInt()) }
                ?: 0
            diagnostics.event(
                "APP",
                "home-selected-ping",
                "measured" to measured,
                "mode" to settings.probeMethod.name.lowercase(),
                "profile" to targetId.take(12)
            )
            postToMain {
                selectedPingInFlight.set(false)
                val stillSelected = selectedProfileId == targetId &&
                    (selectedProfileSourceId.isBlank() || selectedProfileSourceId == targetSource)

                val stability = runCatching {
                    intelligence.recordLiveObservation(
                        targetId,
                        measured.toDouble(),
                        probeResult?.jitterMs?.takeIf { it >= 0.0 } ?: 0.0,
                        probeResult?.successPercent?.toDouble() ?: 0.0,
                        transportType = ProtocolFingerprintAwareVerifier.transportTypeOf(target)
                    )
                    intelligence.consistencyReport(targetId)
                }.getOrNull()
                postToMain {
                    when {
                        state == "CONNECTED" || !stillSelected -> {
                            selectedPingMs = 0
                            selectedPingState = ConnectionPingState.IDLE
                            selectedPingFailure = ""
                        }
                        measured >= 20 -> {
                            selectedPingMs = measured
                            selectedPingState = ConnectionPingState.MEASURED
                            selectedPingFailure = ""
                        }
                        else -> {
                            selectedPingState = ConnectionPingState.FAILED
                            selectedPingFailure = classifyPingFailure(probeResult?.failureReason)
                        }
                    }
                    selectedPingProvisional = false
                    homePingInjectedReset = probeResult?.injectedResetSuspected == true || measured < 20
                    homePingStabilityClass = stability?.stabilityClass?.name ?: ""
                }
            }
        }
    }

    fun activeProxyPort(): Int = when (settings.connectionMode) {
        ConnectionMode.FULL_TUN -> settings.socksPort
        ConnectionMode.LOCAL_PROXY -> settings.localProxyPort
    }

    private fun randomSourceName(): String {
        val first = listOf("Nova", "Orbit", "Aurora", "Pulse", "Nebula", "Comet", "Vector", "Marble")
        val second = listOf("Nest", "Vault", "Dock", "Link", "Hub", "Lab", "Cloud", "Box")
        repeat(64) {
            val suffix = java.util.UUID.randomUUID().toString().replace("-", "").take(4).uppercase()
            val candidate = "${first.random()} ${second.random()} $suffix"
            if (subscriptions.none { it.name.equals(candidate, true) }) return candidate
        }
        return "Local ${System.currentTimeMillis().toString(36).takeLast(6).uppercase()}"
    }

    fun addSubscription(name: String, url: String) {
        val cleanUrl = url.trim()
        if (cleanUrl.isNotBlank() && !isHttpsSubscriptionUrl(cleanUrl)) {
            message = "Remote subscriptions must use HTTPS • leave URL empty for a local source"
            return
        }
        if (cleanUrl.isNotBlank()) {
            val duplicate = subscriptions.firstOrNull {
                it.url.isNotBlank() && it.url.trim().equals(cleanUrl, true)
            }
            if (duplicate != null) {
                message = "Subscription already exists • ${duplicate.name}"
                return
            }
        }
        val sourceName = name.trim().ifBlank { randomSourceName() }
        val seed = cleanUrl.ifBlank { "local:${System.nanoTime()}:${java.util.UUID.randomUUID()}" }
        val baseId = sha(seed).take(12)
        var id = baseId
        var suffix = 1
        while (subscriptions.any { it.id == id }) id = "${baseId.take(9)}-${suffix++}"
        subscriptions += Subscription(
            id = id,
            name = sourceName,
            url = cleanUrl,
            updatedAt = if (cleanUrl.isBlank()) System.currentTimeMillis() else 0L
        )
        store.saveSubscriptions(subscriptions)
        if (cleanUrl.isBlank()) {
            message = "Local source created • $sourceName"
        } else {
            message = "Subscription added • refreshing source"
            refresh(id)
        }
    }

    private fun replaceManagedProfilesForSource(
        sub: Subscription,
        parsed: List<ProxyProfile>
    ): Int {
        val userOwnedIds = profiles.asSequence()
            .filter { it.subscriptionId == sub.id && !it.sourceManaged }
            .mapTo(mutableSetOf()) { it.id }

        val activeSnapshot = profiles.firstOrNull { current ->
            state == "CONNECTED" &&
                current.sourceManaged &&
                current.subscriptionId == sub.id &&
                current.id == activeProfileId &&
                (activeProfileSourceId.isBlank() || activeProfileSourceId == sub.id)
        }

        val incoming = parsed.asSequence()
            .filterNot { it.id in userOwnedIds }
            .map { it.copy(sourceManaged = true) }
            .toList()

        profiles.removeAll { it.subscriptionId == sub.id && it.sourceManaged }
        profiles.addAll(incoming)

        if (activeSnapshot != null && profiles.none {
                it.id == activeSnapshot.id && it.subscriptionId == activeSnapshot.subscriptionId
            }) {
            profiles += activeSnapshot
            diagnostics.event(
                "LIBRARY",
                "active-profile-preserved-on-refresh",
                "profile" to activeSnapshot.id.take(12),
                "source" to sub.id.take(16)
            )
        }

        ensureServerInsights()
        return incoming.size
    }

    fun refresh(id: String) {
        val sub = subscriptions.firstOrNull { it.id == id } ?: return
        if (state == "CONNECTING" || state == "BLOCKED") {
            message = "Wait until the connection is stable or disconnected before refreshing"
            return
        }
        if (sub.url.isBlank()) {
            message = "${sub.name} is a local source • add Manual/SSH servers into it"
            return
        }
        task("Refreshing ${sub.name}") {
            beginRefresh(listOf(sub.id))

            val outcome = runCatching {
                val payload = httpSubscription(sub.url)
                val parsed = ProxyParser.parseInput(payload.text, sub.id, sub.name)
                require(parsed.isNotEmpty()) {
                    "No supported profiles returned; previous servers were kept"
                }

                val meta = parseSubscriptionUserInfo(payload.userInfo)

                applyStateOnMainThread {
                    val count = replaceManagedProfilesForSource(sub, parsed)
                    val index = subscriptions.indexOfFirst { it.id == sub.id }
                    if (index >= 0) {
                        val current = subscriptions[index]
                        subscriptions[index] = current.copy(
                            updatedAt = System.currentTimeMillis(),
                            uploadBytes = meta?.upload ?: current.uploadBytes,
                            downloadBytes = meta?.download ?: current.downloadBytes,
                            totalBytes = meta?.total ?: current.totalBytes,
                            expireAt = meta?.expireAt ?: current.expireAt
                        )
                    }
                    Triple(count, subscriptions.toList(), profiles.toList())
                }
            }
            outcome.fold(
                onSuccess = { (refreshedCount, subsSnapshot, profilesSnapshot) ->
                    store.saveSubscriptions(subsSnapshot)
                    store.saveProfiles(profilesSnapshot)
                    notifier.alert(
                        SmartNotificationKind.SUBSCRIPTION,
                        "subscription:${sub.id}",
                        "Subscription refreshed",
                        "${sub.name} • $refreshedCount servers",
                        settings
                    )
                    message = "$refreshedCount profiles refreshed"
                },
                onFailure = { error ->
                    if (error is InterruptedException) {
                        Thread.currentThread().interrupt()
                        diagnostics.event("APP", "task-cancelled", "label" to "Refreshing ${sub.name}")
                        message = "Refresh cancelled • previous servers kept"
                    } else {
                        diagnostics.error("APP", "subscription-refresh-unreachable", error, "source" to sub.name)
                        message = "Could not refresh ${sub.name} • ${refreshFailureKind(error)} • previous servers kept"
                    }
                }
            )
        }
    }

    private fun refreshFailureKind(error: Throwable): String {
        val cause = generateSequence(error) { it.cause }.last()
        return when (cause) {
            is java.net.ConnectException -> "the server refused the connection"
            is java.net.UnknownHostException -> "the server name did not resolve"
            is java.net.SocketTimeoutException -> "the server did not answer in time"
            is javax.net.ssl.SSLException -> "the secure handshake failed"
            is java.io.IOException -> "the network dropped the request"
            else -> (cause.message ?: cause::class.java.simpleName).take(80)
        }
    }

    fun refreshAll() {
        if (state == "CONNECTING" || state == "BLOCKED") {
            message = "Wait until the connection is stable or disconnected before refreshing"
            return
        }
        val remote = subscriptions.filter { it.url.isNotBlank() }
        if (remote.isEmpty()) {
            message = "No remote subscriptions to refresh • local sources were left untouched"
            return
        }
        task("Refreshing subscriptions") {
            var refreshed = 0
            var nodeCount = 0
            val failed = mutableListOf<String>()
            val pending = remote.toList()
            beginRefresh(pending.map { it.id })
            pending.forEach { sub ->
                val result = runCatching {
                    val payload = httpSubscription(sub.url)
                    val parsed = ProxyParser.parseInput(payload.text, sub.id, sub.name)
                    require(parsed.isNotEmpty()) { "No supported profiles returned; previous servers were kept" }
                    val meta = parseSubscriptionUserInfo(payload.userInfo)

                    applyStateOnMainThread {
                        val refreshedCount = replaceManagedProfilesForSource(sub, parsed)
                        val index = subscriptions.indexOfFirst { it.id == sub.id }
                        if (index >= 0) {
                            val current = subscriptions[index]
                            subscriptions[index] = current.copy(
                                updatedAt = System.currentTimeMillis(),
                                uploadBytes = meta?.upload ?: current.uploadBytes,
                                downloadBytes = meta?.download ?: current.downloadBytes,
                                totalBytes = meta?.total ?: current.totalBytes,
                                expireAt = meta?.expireAt ?: current.expireAt
                            )
                        }
                        refreshedCount
                    }
                }
                endRefresh(sub.id)
                result.onSuccess { count ->
                    refreshed++
                    nodeCount += count
                }.onFailure { error ->
                    failed += "${sub.name}: ${error.message ?: error::class.java.simpleName}"
                }
            }

            val (subsSnapshot, profilesSnapshot) = applyStateOnMainThread {
                subscriptions.toList() to profiles.toList()
            }
            store.saveSubscriptions(subsSnapshot)
            store.saveProfiles(profilesSnapshot)
            val summary = when {
                failed.isEmpty() -> "$refreshed sources refreshed • $nodeCount servers"
                refreshed == 0 -> "Refresh failed • ${failed.take(2).joinToString(" • ")}"
                else -> "$refreshed refreshed • ${failed.size} failed • ${failed.take(2).joinToString(" • ")}"
            }
            message = summary
            notifier.alert(
                SmartNotificationKind.SUBSCRIPTION,
                "refresh-all",
                if (failed.isEmpty()) "Subscriptions refreshed" else "Subscription refresh issues",
                summary,
                settings,
                minIntervalOverrideMs = 30_000L
            )
        }
    }

    fun addManualProfile(
        draft: ManualConfigDraft,
        targetSubscriptionId: String = "manual"
    ): Boolean {
        if (busy) {
            message = "Wait for the current task before adding a manual config"
            return false
        }
        val built = runCatching { ManualConfigBuilder.build(draft) }.getOrElse { error ->
            message = "Manual config invalid • ${error.message ?: error::class.java.simpleName}"
            return false
        }
        val target = resolveLibraryTarget(targetSubscriptionId)
        if (target == null) {
            message = "Select one source in Servers before adding a manual config"
            return false
        }
        val stored = built.copy(
            subscriptionId = target.id,
            subscriptionName = target.name,
            sourceManaged = false
        )
        if (profiles.any { it.id == stored.id && it.subscriptionId == stored.subscriptionId }) {
            message = "Config already exists in ${target.name}"
            return false
        }
        profiles += stored
        store.saveProfiles(profiles)
        diagnostics.event(
            "LIBRARY",
            "manual-profile-added",
            "profile" to stored.id.take(12),
            "protocol" to stored.scheme,
            "transport" to stored.transport,
            "security" to stored.security,
            "source" to stored.subscriptionId.take(16)
        )
        message = "${stored.scheme.uppercase()} added • ${stored.name}"
        ensureServerInsights()
        return true
    }

    fun addManualChain(
        requestedName: String,
        hopRefs: List<Pair<String, String>>,
        targetSubscriptionId: String = "manual"
    ): Boolean {
        if (busy) {
            message = "Wait for the current task before adding a chain"
            return false
        }
        val target = resolveLibraryTarget(targetSubscriptionId) ?: run {
            message = "Select one server source before saving the chain"
            return false
        }
        val hops = hopRefs.mapNotNull { (sourceId, profileId) -> profile(profileId, sourceId) }
        if (hops.size != hopRefs.size || hops.size < 2) {
            message = "A chain needs at least two available hops"
            return false
        }
        if (hops.any { it.scheme.equals("ssh", true) }) {
            message = "SSH cannot be embedded in a persisted Xray chain"
            return false
        }

        val config = runCatching {
            XrayConfigHardener.composeChain(hops.map { it.configJson })
        }.getOrElse { error ->
            message = "Chain invalid • ${error.message ?: error::class.java.simpleName}"
            return false
        }
        val exit = hops.last()
        val name = requestedName.trim().ifBlank { "Chain • ${hops.size} hops" }.take(120)
        val id = sha("chain:${System.nanoTime()}:${hopRefs.joinToString { "${it.first}:${it.second}" }}").take(16)
        val stored = ProxyProfile(
            id = id,
            name = name,
            scheme = "chain",
            raw = "chain://${hopRefs.joinToString(",") { it.second }}",
            configJson = config,
            host = exit.host,
            port = exit.port,
            transport = "chain-${hops.size}",
            security = "multi-hop",
            subscriptionId = target.id,
            subscriptionName = target.name,
            sourceManaged = false
        )
        profiles += stored
        store.saveProfiles(profiles)
        diagnostics.event(
            "LIBRARY",
            "manual-chain-added",
            "profile" to stored.id.take(12),
            "hops" to hops.size,
            "source" to target.id.take(16)
        )
        message = "${hops.size}-hop chain saved • $name"
        ensureServerInsights()
        return true
    }
    fun importQrImage(uri: android.net.Uri, targetSubscriptionId: String) {
        io.execute {
            val decoded = runCatching { QrImageDecoder.decode(context, uri) }.getOrNull()
            postToMain {
                if (decoded.isNullOrBlank()) {
                    message = "No QR code found in that image"
                } else {
                    val addedId = importClipboard(decoded, targetSubscriptionId)
                    selectLibrarySource(addedId ?: intakeTargetOrManual(targetSubscriptionId))
                }
            }
        }
    }

    fun importQrBitmap(bitmap: android.graphics.Bitmap, targetSubscriptionId: String) {
        io.execute {
            val decoded = runCatching { QrImageDecoder.decode(bitmap) }.getOrNull()
            postToMain {
                if (decoded.isNullOrBlank()) {
                    message = "No QR code found • hold the camera steady and fill the frame"
                } else {
                    val addedId = importClipboard(decoded, targetSubscriptionId)
                    selectLibrarySource(addedId ?: intakeTargetOrManual(targetSubscriptionId))
                }
            }
        }
    }

    fun importText(
        text: String,
        name: String = "Manual",
        targetSubscriptionId: String = "manual"
    ) {
        val target = resolveLibraryTarget(targetSubscriptionId)
        if (target == null) {
            message = "Select one source in Servers before importing configs"
            return
        }
        task("Importing into ${target.name}") {
            val parsed = ProxyParser.parseInput(text, target.id, target.name)
                .map {
                    it.copy(
                        subscriptionId = target.id,
                        subscriptionName = target.name,
                        sourceManaged = false
                    )
                }

            val (addedCount, profilesSnapshot) = applyStateOnMainThread {
                val fresh = parsed.filter { incoming ->
                    profiles.none {
                        it.id == incoming.id && it.subscriptionId == target.id
                    }
                }
                profiles.addAll(fresh)
                fresh.size to profiles.toList()
            }
            store.saveProfiles(profilesSnapshot)
            message = "$addedCount profile${if (addedCount == 1) "" else "s"} imported into ${target.name}"
            ensureServerInsights()
        }
    }

    fun importClipboard(text: String, targetSubscriptionId: String = "manual"): String? {
        val clean = text.trim()
        if (clean.isBlank()) {
            message = "Clipboard is empty"
            return null
        }

        val lines = clean.lineSequence().map(String::trim).filter(String::isNotBlank).toList()
        val looksLikeJson = clean.startsWith("{") || clean.startsWith("[")
        val hasShareLinks = Regex(
            "(?im)^(vless|vmess|trojan|ss|socks5?|hysteria2|hy2|ssh)://"
        ).containsMatchIn(clean)

        val hasAuthenticatedHttpProxy = lines.any { line ->
            Regex("(?i)^https?://[^\\s/@:]+:[^\\s/@]*@[^\\s/]+/?$").matches(line)
        }

        if (looksLikeJson || hasShareLinks || hasAuthenticatedHttpProxy) {
            importText(clean, "Clipboard", targetSubscriptionId)
            return null
        }

        val allWebUrls = lines.isNotEmpty() && lines.all {
            it.startsWith("https://", ignoreCase = true) ||
                it.startsWith("http://", ignoreCase = true)
        }
        if (!allWebUrls) {
            importText(clean, "Clipboard", targetSubscriptionId)
            return null
        }
        if (lines.any { it.startsWith("http://", ignoreCase = true) }) {
            message = "Remote subscriptions must use HTTPS"
            return null
        }

        var firstAddedId: String? = null
        var added = 0
        lines.distinct().take(32).forEachIndexed { index, rawUrl ->
            val cleanUrl = rawUrl.trim()
            if (subscriptions.any { it.url.trim().equals(cleanUrl, true) }) return@forEachIndexed
            val baseId = sha(cleanUrl).take(12)
            var id = baseId
            var suffix = 1
            while (subscriptions.any { it.id == id }) id = "${baseId.take(9)}-${suffix++}"
            val host = runCatching { URL(cleanUrl).host.removePrefix("www.") }.getOrDefault("")
            subscriptions += Subscription(
                id = id,
                name = host.ifBlank { "Clipboard source ${index + 1}" },
                url = cleanUrl,
                updatedAt = 0L
            )
            if (firstAddedId == null) firstAddedId = id
            added++
        }

        if (added == 0) {
            message = "Clipboard subscriptions are already in Servers"
            return lines.firstNotNullOfOrNull { line ->
                subscriptions.firstOrNull { it.url.trim().equals(line.trim(), true) }?.id
            }
        }
        store.saveSubscriptions(subscriptions)
        message = "$added clipboard source${if (added == 1) "" else "s"} added • refreshing"
        refreshAll()
        return firstAddedId
    }

    fun subscriptionRawText(id: String): String =
        profilesRawText(profiles.filter { it.subscriptionId == id })

    // MARBLE_COPY_GROUP_SERVERS_V220 — the share links of any visible group (subscription, Manual
    // or a country bucket), one per line, de-duplicated. Manual and country groups have no stored
    // subscription text, so they copy from the same per-profile links the row menu copies.
    fun profilesRawText(targets: List<ProxyProfile>): String =
        targets.asSequence()
            .map { it.raw.trim().ifBlank { it.configJson.trim() } }
            .filter(String::isNotBlank)
            .distinct()
            .joinToString("\n")

    fun updateProfileJson(
        id: String,
        jsonText: String,
        sourceId: String? = null
    ): Boolean {
        if (busy) {
            message = "Wait for the current background task before editing a server"
            return false
        }
        val target = profile(id, sourceId)
        if (target != null && isActiveProfile(target)) {
            message = "Disconnect this server before editing its Xray JSON"
            return false
        }
        val index = profiles.indexOfFirst {
            it.id == id && (sourceId.isNullOrBlank() || it.subscriptionId == sourceId)
        }
        if (index < 0) {
            message = "Server no longer exists"
            return false
        }
        val normalized = runCatching {
            val root = JSONObject(jsonText)
            require(root.has("outbounds")) { "Xray JSON must contain outbounds" }
            root.toString(2)
        }.getOrElse {
            message = "Invalid Xray JSON • ${it.message ?: it::class.java.simpleName}"
            return false
        }
        val current = profiles[index]
        val newId = sha(normalized).take(16)
        if (profiles.indices.any { other ->
                other != index &&
                    profiles[other].id == newId &&
                    profiles[other].subscriptionId == current.subscriptionId
            }) {
            message = "Edited config would duplicate another server in this source"
            return false
        }

        profiles[index] = current.copy(
            id = newId,
            configJson = normalized,

            raw = normalized
        )
        benchmarks = benchmarks.filterNot {
            it.profileId == current.id || it.profileId == newId
        }

        persistBenchmarks()
        intelligence.forgetAcceleration(current.id)
        intelligence.forgetAcceleration(newId)

        val remembered = lastProfile()
        if (remembered?.id == current.id &&
            remembered.subscriptionId == current.subscriptionId) {
            store.setLastProfileRef(newId, current.subscriptionId)
        }

        store.saveProfiles(profiles)
        message = "Server JSON saved • identity and learned acceleration refreshed"
        return true
    }

    fun duplicateProfile(id: String, sourceId: String? = null): Boolean {
        if (busy) {
            message = "Wait for the current background task before duplicating a server"
            return false
        }
        val source = profile(id, sourceId) ?: run {
            message = "Server no longer exists"
            return false
        }
        val newId = sha("${source.id}:${System.nanoTime()}:${profiles.size}").take(12)
        var name = "${source.name} • copy"
        var n = 2
        while (profiles.any { it.name.equals(name, true) && it.subscriptionId == "manual" }) {
            name = "${source.name} • copy $n"
            n++
        }
        profiles += source.copy(
            id = newId,
            name = name,
            subscriptionId = "manual",
            subscriptionName = "Manual",
            sourceManaged = false
        )
        store.saveProfiles(profiles)
        message = "Manual copy created • $name"
        ensureServerInsights()
        return true
    }

    fun updateSubscription(id: String, name: String, url: String): Boolean {
        if (busy) {
            message = "Wait for the current background task before editing a subscription"
            return false
        }
        val index = subscriptions.indexOfFirst { it.id == id }
        if (index < 0) {
            message = "Subscription no longer exists"
            return false
        }
        val cleanUrl = url.trim()
        val cleanName = name.trim().ifBlank { randomSourceName() }
        if (cleanUrl.isNotBlank() && !isHttpsSubscriptionUrl(cleanUrl)) {
            message = "Remote subscription URL must use HTTPS, or stay empty for a local source"
            return false
        }
        if (cleanUrl.isNotBlank() && subscriptions.any {
                it.id != id && it.url.isNotBlank() && it.url.trim().equals(cleanUrl, true)
            }) {
            message = "Another subscription already uses this URL"
            return false
        }
        subscriptions[index] = subscriptions[index].copy(name = cleanName, url = cleanUrl)
        for (i in profiles.indices) {
            if (profiles[i].subscriptionId == id) profiles[i] = profiles[i].copy(subscriptionName = cleanName)
        }
        store.saveSubscriptions(subscriptions)
        store.saveProfiles(profiles)
        message = if (cleanUrl.isBlank()) "Local source updated • $cleanName" else "Subscription updated • $cleanName"
        return true
    }

    fun removeSubscription(id: String) {
        if (busy) {
            message = "Wait for the current background task before deleting a subscription"
            return
        }
        val sub = subscriptions.firstOrNull { it.id == id } ?: run {
            message = "Subscription no longer exists"
            return
        }
        if (state != "DISCONNECTED") {
            message = "Disconnect before deleting a subscription source"
            return
        }
        val doomedIds = profiles.filter { it.subscriptionId == id }.map { it.id }.toSet()
        val remembered = lastProfile()
        if (remembered != null && remembered.subscriptionId == id) {
            store.clearLastProfile()
        }
        doomedIds.forEach(intelligence::forgetAcceleration)
        if (librarySourceFilter == id) {
            selectLibrarySource("all")
        }
        subscriptions.removeAll { it.id == id }
        profiles.removeAll { it.subscriptionId == id }
        if (selectedProfileId in doomedIds || selectedProfileSourceId == id) {
            selectedProfileId = ""
            selectedProfileSourceId = ""
            selectedPingMs = 0
            selectedPingState = ConnectionPingState.IDLE
            selectedPingFailure = ""
            store.clearLastProfile()
        }
        benchmarks = benchmarks.filterNot { it.profileId in doomedIds }
        persistBenchmarks()
        store.saveSubscriptions(subscriptions)
        store.saveProfiles(profiles)
        message = "Removed ${sub.name} • ${doomedIds.size} servers deleted"
    }

    fun removeProfile(id: String, sourceId: String? = null) {
        if (busy) {
            message = "Wait for the current task before deleting a server"
            return
        }
        if (state != "DISCONNECTED") {
            message = "Disconnect before deleting servers"
            return
        }

        val index = profiles.indexOfFirst {
            it.id == id && (sourceId.isNullOrBlank() || it.subscriptionId == sourceId)
        }
        if (index < 0) {
            message = "Server no longer exists"
            return
        }

        val target = profiles.removeAt(index)
        val sameConfigRemains = profiles.any { it.id == target.id }

        if (!sameConfigRemains) {
            benchmarks = benchmarks.filterNot { it.profileId == target.id }
            persistBenchmarks()
            intelligence.forgetAcceleration(target.id)
        }

        val remembered = lastProfile()
        if (remembered?.id == target.id &&
            remembered.subscriptionId == target.subscriptionId) {
            val surviving = profiles.firstOrNull { it.id == target.id }
            if (surviving != null) {
                store.setLastProfileRef(surviving.id, surviving.subscriptionId)
                selectedProfileId = surviving.id
                selectedProfileSourceId = surviving.subscriptionId
            } else {
                store.clearLastProfile()

                selectedProfileId = ""
                selectedProfileSourceId = ""
                selectedPingMs = 0
                selectedPingState = ConnectionPingState.IDLE
                selectedPingFailure = ""
            }
        }

        store.saveProfiles(profiles)
        message = "Server removed • ${target.name}"
    }

    fun moveProfile(id: String, sourceId: String?, targetSourceId: String): Boolean {
        if (busy) {
            message = "Wait for the current task before moving a server"
            return false
        }
        val index = profiles.indexOfFirst {
            it.id == id && (sourceId.isNullOrBlank() || it.subscriptionId == sourceId)
        }
        if (index < 0) {
            message = "Server no longer exists"
            return false
        }
        val target = resolveLibraryTarget(targetSourceId)
        if (target == null) {
            message = "Select one server source before moving a server"
            return false
        }
        val moving = profiles[index]
        if (moving.subscriptionId == target.id) {
            message = "${moving.name} is already in ${target.name}"
            return false
        }
        if (profiles.any { it.id == moving.id && it.subscriptionId == target.id }) {
            message = "That server already exists in ${target.name}"
            return false
        }
        val remembered = lastProfile()
        profiles[index] = moving.copy(
            subscriptionId = target.id,
            subscriptionName = target.name,
            sourceManaged = false
        )
        if (remembered?.id == moving.id && remembered.subscriptionId == moving.subscriptionId) {
            store.setLastProfileRef(moving.id, target.id)
            if (selectedProfileId == moving.id) selectedProfileSourceId = target.id
        }
        store.saveProfiles(profiles)
        diagnostics.event(
            "LIBRARY",
            "profile-moved",
            "profile" to moving.id.take(12),
            "from" to moving.subscriptionId.take(16),
            "to" to target.id.take(16)
        )
        message = "${moving.name} moved to ${target.name}"
        return true
    }

    fun renameProfile(id: String, name: String, sourceId: String? = null) {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return
        val idx = profiles.indexOfFirst {
            it.id == id && (sourceId.isNullOrBlank() || it.subscriptionId == sourceId)
        }
        if (idx < 0) return
        profiles[idx] = profiles[idx].copy(name = trimmed)
        store.saveProfiles(profiles)
    }

    fun subscriptionNodeCount(id: String): Int = profiles.count { it.subscriptionId == id }

    val PRUNE_TARGET_MANUAL = "manual"
    val PRUNE_TARGET_ALL = "all"

    fun failedSubscriptionNodeCount(id: String, probeKind: String): Int {
        val kind = probeKind.trim().uppercase()
        if (kind !in setOf("SMART", "TUNNEL")) return 0
        val failedIds = failedNodeIds(kind)
        return profiles.count { inPruneScope(it, id) && it.id in failedIds }
    }

    private fun failedNodeIds(probeKind: String): Set<String> =
        benchmarks.asSequence()
            .filter { it.success <= 0 && it.probeKind.equals(probeKind, ignoreCase = true) }
            .mapTo(mutableSetOf()) { it.profileId }

    fun failedNodeCount(target: String): Int {
        val failed = failedNodeIds("SMART") + failedNodeIds("TUNNEL")
        if (failed.isEmpty()) return 0
        return profiles.count { inPruneScope(it, target) && it.id in failed }
    }

    fun failedNodeCountEverywhere(): Int = failedNodeCount(PRUNE_TARGET_ALL)

    private fun inPruneScope(profile: ProxyProfile, target: String): Boolean = when (target) {
        PRUNE_TARGET_ALL -> true
        PRUNE_TARGET_MANUAL -> profile.subscriptionId == PRUNE_TARGET_MANUAL
        else -> profile.subscriptionId == target
    }

    fun removeFailedSubscriptionNodes(id: String, probeKind: String): Int {
        if (busy) {
            message = "Wait for the current task before removing failed servers"
            return 0
        }
        if (state != "DISCONNECTED") {
            message = "Disconnect before removing failed servers"
            return 0
        }

        val kind = probeKind.trim().uppercase()
        if (kind !in setOf("SMART", "TUNNEL")) {
            message = "Unsupported failed-server evidence type"
            return 0
        }

        val isSynthetic = id == PRUNE_TARGET_MANUAL || id == PRUNE_TARGET_ALL
        if (!isSynthetic && subscriptions.none { it.id == id }) {
            message = "Subscription no longer exists"
            return 0
        }
        val scopeName = libraryScopeLabel(id)

        val failedIds = failedNodeIds(kind)
        val doomedIds = profiles.asSequence()
            .filter { inPruneScope(it, id) && it.id in failedIds }
            .mapTo(linkedSetOf()) { it.id }

        if (doomedIds.isEmpty()) {
            message = "No failed $kind servers recorded in $scopeName"
            return 0
        }

        val remembered = lastProfile()
        if (remembered != null &&
            remembered.id in doomedIds &&
            (id == PRUNE_TARGET_ALL || remembered.subscriptionId == id)) {
            store.clearLastProfile()
        }
        doomedIds.forEach(intelligence::forgetAcceleration)
        profiles.removeAll { it.id in doomedIds }
        benchmarks = benchmarks.filterNot { it.profileId in doomedIds }
        persistBenchmarks()
        store.saveProfiles(profiles)

        diagnostics.event(
            "LIBRARY",
            "failed-nodes-removed",
            "source" to id.take(16),
            "sourceName" to scopeName,
            "probeKind" to kind,
            "removed" to doomedIds.size
        )
        message = "Removed ${doomedIds.size} failed $kind server" +
            (if (doomedIds.size == 1) "" else "s") + " from $scopeName"
        return doomedIds.size
    }

    fun lastProfile(): ProxyProfile? {
        val id = store.lastProfileId()
        if (id.isNotBlank()) {
            val sourceId = store.lastProfileSourceId()
            val exact = profile(id, sourceId)
            val candidate = (exact ?: profile(id))
            if (candidate != null) return candidate
        }

        val fromHistory = history.asReversed().asSequence()
            .mapNotNull { rec -> profile(rec.profileId) }
            .firstOrNull()
        if (fromHistory != null) return fromHistory

        return null
    }

    fun selectProfile(p: ProxyProfile, stopRunningSweep: Boolean = true) {
        if (stopRunningSweep && probeActive) cancelProbes()
        diagnostics.event("APP", "select-server", "profile" to p.id.take(12), "name" to p.name.take(80))
        val changed = selectedProfileId != p.id || selectedProfileSourceId != p.subscriptionId
        if (p.subscriptionId.isNotBlank()) selectLibrarySource(p.subscriptionId)
        postToMain {
            selectedProfileId = p.id
            selectedProfileSourceId = p.subscriptionId

            if (changed) {
                selectedPingMs = 0
                selectedPingState = ConnectionPingState.IDLE
                selectedPingFailure = ""
            }
        }
        io.execute { runCatching { store.setLastProfileRef(p.id, p.subscriptionId) } }
    }

    /**
     * MARBLE_NOTIFICATION_SWITCH_V234 — the shade's own route switch, resolved here because this is
     * the only class that knows the library, the live session and the remembered route.
     *
     * The walk itself is [NotificationRouteCycle] (pure Kotlin, host-JVM tested). What lives here is
     * the translation from that decision to a real profile: the active profile wins over the
     * selected one, the selected one over the remembered one, and the chosen route is written back
     * through [selectProfile] so the Servers page and the Home card follow the shade instead of
     * disagreeing with it.
     */
    fun notificationCycleRoute(kind: NotificationCycleKind): ProxyProfile? {
        val all = profiles.toList().distinctBy { it.id }
        val current = profile(activeProfileId, activeProfileSourceId)
            ?: profile(selectedProfileId, selectedProfileSourceId)
            ?: lastProfile()
        val routes = all.map {
            CycleRoute(
                id = it.id,
                name = it.name,
                sourceId = it.subscriptionId,
                sourceName = it.subscriptionName
            )
        }
        val next = NotificationRouteCycle.next(
            kind = kind,
            routes = routes,
            currentId = current?.id.orEmpty(),
            currentSourceId = current?.subscriptionId.orEmpty()
        )
        if (next == null) {
            diagnostics.event(
                "APP",
                "notification-switch-empty",
                "kind" to kind.id,
                "routes" to routes.size,
                "current" to current?.id?.take(12)
            )
            return null
        }
        val target = profile(next.id, next.sourceId) ?: profile(next.id)
        if (target == null) {
            diagnostics.event("APP", "notification-switch-missing", "kind" to kind.id)
            return null
        }
        diagnostics.event(
            "APP",
            "notification-switch",
            "kind" to kind.id,
            "profile" to target.id.take(12),
            "name" to target.name.take(80),
            "source" to target.subscriptionName.take(60)
        )
        // The shade calls this from the tunnel service's worker thread; `selectProfile` touches
        // Compose state (the selection and the library source), so it is handed to the main thread
        // like every other repository mutation. Persisting the last route is inside it and is safe
        // from either thread.
        postToMain { selectProfile(target) }
        return target
    }

    /**
     * MARBLE_NOTIFICATION_PICKER_V238 — the shade's full-control answer: a *named* tap.
     *
     * The V234 verbs walked; the picker taps a row the user read. Validation mirrors the cycle
     * path (only a real profile of the library may go live), the tap is logged with the row it
     * came from, and the selection is published through [selectProfile] so every surface follows.
     */
    fun notificationSelectRoute(profileId: String, sourceId: String?): ProxyProfile? {
        val id = profileId.trim()
        if (id.isBlank()) return null
        val target = profile(id, sourceId?.trim()?.ifBlank { null }) ?: profile(id)
        if (target == null) {
            diagnostics.event(
                "APP",
                "notification-picker-missing",
                "profile" to id.take(12),
                "source" to (sourceId ?: "").take(24)
            )
            return null
        }
        diagnostics.event(
            "APP",
            "notification-picker-select",
            "profile" to target.id.take(12),
            "name" to target.name.take(80),
            "source" to target.subscriptionName.take(60)
        )
        postToMain { selectProfile(target) }
        return target
    }

    /** The routes the shade picker draws, in the Servers page's own order, de-duplicated. */
    fun notificationPickerRoutes(): List<CycleRoute> =
        profiles.toList()
            .distinctBy { it.id }
            .map {
                CycleRoute(
                    id = it.id,
                    name = it.name,
                    sourceId = it.subscriptionId,
                    sourceName = it.subscriptionName
                )
            }

    // ------------------------------------------------------------------------------------------
    // MARBLE_SHADE_DECK_V273 — where the shade's route control is standing.
    // ------------------------------------------------------------------------------------------

    /**
     * The floor, the opened subscription and the page the deck is showing.
     *
     * All three are *session* state and deliberately not settings. They answer "where is the user
     * browsing right now", and the honest answer after a reconnect — or after a phone that was off
     * for a day — is the servers of the live subscription, page one. Persisting them would open the
     * shade on page four of a subscription that is no longer live, which is a bookmark, not a
     * control.
     *
     * [shadeRouteScopeState] is the V273 addition and the one that makes the deck a browser: the
     * studio had no way to say "open Provider B", so a library of six subscriptions was browsable
     * one server deep and every other server in it was unreachable from the shade.
     */
    private val shadeRouteLevelState = mutableStateOf(ShadeFloor.SERVERS)
    private val shadeRouteScopeState = mutableStateOf("")
    private val shadeRoutePageState = mutableStateOf(0)

    val shadeRouteLevel: ShadeFloor get() = shadeRouteLevelState.value
    val shadeRouteScope: String get() = shadeRouteScopeState.value
    val shadeRoutePage: Int get() = shadeRoutePageState.value

    /**
     * The floor control: servers ⇄ subscriptions. The page resets with the floor, because page
     * three of a forty-server subscription means nothing on a six-subscription floor; the opened
     * subscription is *kept*, so stepping back onto the servers floor returns to the subscription
     * the reader was in rather than to the live one they did not ask for.
     *
     * These mutators write snapshot state directly instead of through [postToMain], and that is
     * deliberate: the tunnel service calls them from its control worker and re-publishes the
     * notification in the *same* call, so a write that lands on the next main-loop turn would draw
     * the shade as it was before the tap. One `Int` and two short values in a `MutableState` is a
     * legal write from any thread, and unlike [selectProfile] there is nothing else to sequence —
     * no persistence, no flow, no second state that has to agree.
     */
    fun flipShadeRouteLevel() {
        shadeRouteLevelState.value = ShadeFloor.other(shadeRouteLevelState.value)
        shadeRoutePageState.value = 0
    }

    /** "Open this subscription": the sources floor's row verb, and what the studio could not do. */
    fun openShadeRouteSource(sourceId: String) {
        shadeRouteLevelState.value = ShadeFloor.SERVERS
        shadeRouteScopeState.value = sourceId.trim()
        shadeRoutePageState.value = 0
    }

    /** "← Live": leave the opened subscription and stand on the live one again. */
    fun clearShadeRouteScope() {
        shadeRouteLevelState.value = ShadeFloor.SERVERS
        shadeRouteScopeState.value = ""
        shadeRoutePageState.value = 0
    }

    /**
     * One page turn. The deck clamps the page against the library when it draws, so a library that
     * shrank between the tap and the redraw cannot leave the shade on a page that does not exist;
     * this clamps here too so the state itself never says "page 9 of 2".
     */
    fun stepShadeRoutePage(delta: Int) {
        if (delta == 0) return
        val geometry = shadeDeckGeometry()
        shadeRoutePageState.value = ShadeDeck.clampPage(
            shadeRoutePageState.value + delta,
            geometry.itemCount,
            geometry.dataRows
        )
    }

    /**
     * The deck's one pager row, applied: advance one page, wrapping from the last back to the first.
     *
     * The deck spends a *single* row on paging (chrome is part of the height budget, so two rows of
     * arrows would cost a server), and a single forward row only reaches every page if it wraps.
     */
    fun cycleShadeRoutePage() {
        val geometry = shadeDeckGeometry()
        if (geometry.pageCount <= 1) return
        shadeRoutePageState.value = (geometry.page + 1) % geometry.pageCount
    }

    /** Back to where the deck starts: the live subscription's servers, page one, nothing opened. */
    fun resetShadeRouteControl() {
        shadeRouteLevelState.value = ShadeFloor.SERVERS
        shadeRouteScopeState.value = ""
        shadeRoutePageState.value = 0
    }

    /** The deck's geometry for the current library and the standing state. */
    fun shadeDeckGeometry(): ShadeDeckLayout = ShadeDeck.layout(
        routes = notificationPickerRoutes(),
        currentId = activeProfileId.ifBlank { selectedProfileId },
        currentSourceId = activeProfileSourceId.ifBlank { selectedProfileSourceId },
        state = ShadeDeckState(
            floor = shadeRouteLevelState.value,
            scopeSourceId = shadeRouteScopeState.value,
            page = shadeRoutePageState.value,
            rows = ShadeControlDefaults.rowChoice(settings.shadeControl.rows),
            showPing = settings.shadeControl.showPing
        )
    )

    /**
     * How many rows the deck lists on [level], with the standing scope applied.
     *
     * Kept as a public question because the settings page's preview asks it; the answer comes from
     * [ShadeDeck.layout] so the number the shade draws and the number this page counts cannot
     * disagree.
     */
    fun shadeRouteItemCount(level: ShadeFloor): Int {
        val geometry = shadeDeckGeometry()
        if (level == geometry.floor) return geometry.itemCount
        return ShadeDeck.layout(
            routes = notificationPickerRoutes(),
            currentId = activeProfileId.ifBlank { selectedProfileId },
            currentSourceId = activeProfileSourceId.ifBlank { selectedProfileSourceId },
            state = ShadeDeckState(
                floor = level,
                scopeSourceId = shadeRouteScopeState.value,
                page = 0,
                rows = ShadeControlDefaults.rowChoice(settings.shadeControl.rows)
            )
        ).itemCount
    }

    /**
     * The measured latency of every route the shade may offer, already formatted.
     *
     * The numbers come from [benchmarks] — the same remembered sweep the Servers page prints — so
     * the shade never measures anything itself and never shows a ping the app would not show. A
     * route that has not answered, or has never been measured, is simply absent from the map: the
     * studio draws no meta for it, which is the difference between "not measured" and "42 ms".
     */
    fun notificationShadePingLabels(): Map<String, String> {
        val snapshot = benchmarks
        if (snapshot.isEmpty()) return emptyMap()
        val labels = HashMap<String, String>(snapshot.size)
        // [benchmarks] is a list, already sorted best-score-first, so the first honest reading of a
        // profile is the one the Servers page would print. A profile with more than one entry (a
        // second probe kind, a remembered sweep from before an update) keeps its best.
        snapshot.forEach { result ->
            val id = result.profileId
            if (id.isBlank() || labels.containsKey(id)) return@forEach
            val ms = result.latencyMs
            if (result.success <= 0 || ms <= 0.0 || ms >= RouteProbe.UNREACHABLE) return@forEach
            labels[id] = NotificationCopy.latency(ms.roundToInt())
        }
        return labels
    }

    /**
     * MARBLE_SERVER_PLAN_V273 — one short plan per subscription, for the shade's sources floor.
     *
     * This is the same [PlanStatus.summarize] the Servers page's strip draws, cut down to the two
     * numbers that change a decision: how much of the ceiling is spent, and how long is left. The
     * strings are already in the reader's language (the day label goes through the same translator
     * the notification's own copy uses), because `RemoteViews` gets no second chance to translate
     * anything at draw time.
     *
     * A subscription whose panel never reported a plan is *absent* from the map. That is the whole
     * point: the deck prints its server count alone, rather than telling a reader that a library
     * with an unreported plan has spent 0 % of 0 bytes.
     */
    fun notificationSourcePlans(): Map<String, String> {
        val list = subscriptions
        if (list.isEmpty()) return emptyMap()
        val now = System.currentTimeMillis()
        // [AppSettings.appLanguage] is already the id string the notification layer normalizes —
        // the same one [SmartNotifier] is constructed with one screen up.
        val language = NotificationCopy.languageFor(
            settings.appLanguage,
            java.util.Locale.getDefault().language
        )
        val persian = language == NotificationLanguage.FA
        val labels = HashMap<String, String>(list.size)
        list.forEach { subscription ->
            val summary = PlanStatus.summarize(subscription, now, persian = persian)
            if (!summary.reported) return@forEach
            labels[subscription.id] = buildString {
                if (summary.hasQuota) append(summary.percentLabel)
                if (summary.hasQuota && summary.hasExpiry) append(" · ")
                if (summary.hasExpiry) append(NotificationCopy.translate(summary.daysLabel, language))
            }
        }
        return labels
    }

    // ------------------------------------------------------------------------------------------
    // MARBLE_SMART_JITTER_V238 — the Smart Jitter Reducer's host bindings.
    // ------------------------------------------------------------------------------------------

    /**
     * The controller instance the VPN service drives for the live session. The UI reads
     * [jitterReducerState]; nothing here probes unless the service started a session AND the
     * mode is not OFF.
     */
    val jitterReducer = SmartJitterController()

    // Home live jitter has exactly one writer: updateRouteQuality() receives the route probe's
    // rolling LinkQualityEstimator window. The Smart Jitter controller owns its separate reducer
    // state for its settings page; bridging that second probe window here made the Home value jump
    // between two targets and two differently aged sample sets.

    val jitterReducerState: com.marbleng.app.jitter.SmartJitterController.State
        get() = jitterReducer.state.value

    fun jitterReducerTuning(): SmartJitterController.Tuning {
        val s = settings
        return SmartJitterController.Tuning(
            mode = JitterMode.fromId(s.jitterSmartMode),
            baseIntervalMs = s.jitterProbeIntervalSec
                .coerceIn(SmartJitterDefaultsKeys.INTERVAL_SEC_MIN, SmartJitterDefaultsKeys.INTERVAL_SEC_MAX) * 1_000L,
            switchMinImproveFraction = s.jitterSwitchImprovePercent
                .coerceIn(SmartJitterDefaultsKeys.IMPROVE_PERCENT_MIN, SmartJitterDefaultsKeys.IMPROVE_PERCENT_MAX) / 100.0,
            switchCooldownMs = s.jitterSwitchCooldownSec
                .coerceIn(SmartJitterDefaultsKeys.COOLDOWN_SEC_MIN, SmartJitterDefaultsKeys.COOLDOWN_SEC_MAX) * 1_000L,
            minSamples = s.jitterMinSamples
                .coerceIn(SmartJitterDefaultsKeys.MIN_SAMPLES_MIN, SmartJitterDefaultsKeys.MIN_SAMPLES_MAX),
            probeHost = s.jitterProbeHost.trim().ifBlank { SmartJitterDefaultsKeys.PROBE_HOST_DEFAULT }
        )
    }

    /**
     * Starts (or re-tunes) the reducer for a live session. Safe to call on every connect: with
     * the mode OFF this only resets the visible state, no thread is kept alive with work.
     */
    fun startJitterReducer(sessionName: String) {
        jitterReducer.start(jitterHost(), jitterReducerTuning())
        diagnostics.event(
            "JITTER",
            "reducer-start",
            "mode" to settings.jitterSmartMode,
            "intervalSec" to settings.jitterProbeIntervalSec,
            "target" to sessionName.take(60)
        )
    }

    fun stopJitterReducer() {
        jitterReducer.close()
    }

    fun refreshJitterReducerTuning() {
        jitterReducer.updateTuning(jitterReducerTuning())
    }

    fun onJitterNetworkChanged() {
        jitterReducer.onNetworkChangedAsync()
    }

    private fun jitterHost(): SmartJitterController.Host = object : SmartJitterController.Host {
        override fun socksPort(): Int = if (state == "CONNECTED") settings.socksPort else 0

        override fun liveRouteName(): String =
            profile(activeProfileId, activeProfileSourceId)?.name
                ?: profile(selectedProfileId, selectedProfileSourceId)?.name
                ?: ""

        override fun liveRouteId(): String =
            if (activeProfileId.isNotBlank()) activeProfileId else selectedProfileId

        override fun liveRouteSinceMs(): Long = activeSessionStartedAtMs

        override fun candidates(): List<SmartJitterController.Candidate> {
            if (state != "CONNECTED") return emptyList()
            val nowMs = System.currentTimeMillis()
            return autoServerCandidates(autoServerPool()).take(MAX_JITTER_CANDIDATES).map { candidate ->
                val benchmark = candidate.benchmark
                SmartJitterController.Candidate(
                    id = candidate.id,
                    name = candidate.profile.name,
                    muxCapable = settings.muxEnabled,
                    score = if (benchmark == null || benchmark.success <= 0) {
                        null
                    } else {
                        ScoreEngine.score(
                            ScoreEngine.PathSample(
                                jitterMs = benchmark.jitterMs,
                                p95RttMs = benchmark.latencyMs * P95_ESTIMATE_FACTOR,
                                rttMeanMs = benchmark.latencyMs,
                                lossPercent = benchmark.lossPercent,
                                validSamples = benchmark.success.coerceAtMost(30)
                            ),
                            minSamples = 1
                        )
                    }
                )
            }
        }

        override fun powerStatus(): SmartJitterController.PowerStatus =
            SmartJitterController.PowerStatus(
                powerSave = (context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager)
                    ?.isPowerSaveMode == true,
                doze = (context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager)
                    ?.isDeviceIdleMode == true
            )

        override fun applySwitch(candidateId: String): Boolean {
            val target = profile(candidateId) ?: return false
            diagnostics.event(
                "JITTER",
                "switch-requested",
                "to" to target.id.take(12),
                "name" to target.name.take(60)
            )
            postToMain { selectProfile(target) }
            // The service rebuilds the tunnel the same way the shade's cycle verb does: the
            // request lands as a service intent, so the VPN service — not the repository — owns
            // the teardown order.
            jitterSwitchRequestedId = target.id
            jitterSwitchRequestedSource = target.subscriptionId
            jitterSwitchRequestedAt = SystemClock.elapsedRealtime()
            return true
        }

        override fun onEvent(event: String, detail: String) {
            diagnostics.event("JITTER", event, "detail" to detail.take(160))
        }
    }

    /**
     * The handoff between the reducer's background thread and the VPN service: `applySwitch`
     * records the request, the service polls it from its own worker and performs the actual
     * reconnect. A request older than [JITTER_SWITCH_REQUEST_TTL_MS] is dropped — a stale
     * switch must never resurrect a dead session.
     */
    @Volatile var jitterSwitchRequestedId: String = ""
        private set
    @Volatile var jitterSwitchRequestedSource: String = ""
        private set
    @Volatile var jitterSwitchRequestedAt: Long = 0L
        private set

    fun consumeJitterSwitchRequest(): Pair<String, String>? {
        val id = jitterSwitchRequestedId
        if (id.isBlank()) return null
        val age = SystemClock.elapsedRealtime() - jitterSwitchRequestedAt
        jitterSwitchRequestedId = ""
        jitterSwitchRequestedSource = ""
        jitterSwitchRequestedAt = 0L
        if (age > JITTER_SWITCH_REQUEST_TTL_MS) return null
        return id to jitterSwitchRequestedSource
    }

    @Volatile var activeSessionStartedAtMs: Long = 0L

    fun noteSessionStarted(atMs: Long) {
        activeSessionStartedAtMs = atMs
    }

    fun writeBackup(uri: Uri) {
        task("Creating backup") {
            context.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter()?.use {
                it.write(store.createBackup())
            } ?: error("Could not open backup destination")
            message = "Backup created"
        }
    }

    fun restoreBackup(uri: Uri) {
        if (state == "CONNECTED" || state == "CONNECTING") {
            message = "Disconnect before restoring a backup"
            return
        }
        task("Restoring backup") {
            val limit = 8 * 1024 * 1024
            val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
                val text = StringBuilder()
                val buffer = CharArray(8 * 1024)
                while (true) {
                    val count = reader.read(buffer)
                    if (count < 0) break
                    require(text.length + count <= limit) { "Backup is larger than 8 MiB" }
                    text.append(buffer, 0, count)
                }
                text.toString()
            } ?: error("Could not open backup")
            store.restoreBackup(raw)
            postToMain { message = "Backup restored • restart MarbleNG to apply every setting" }
        }
    }

    fun isSelectedProfile(p: ProxyProfile): Boolean =
        selectedProfileId.isNotBlank() &&
            selectedProfileId == p.id &&
            (selectedProfileSourceId.isBlank() || selectedProfileSourceId == p.subscriptionId)

    fun tunnelIntentActive(): Boolean = runCatching { store.tunnelIntentActive() }.getOrDefault(false)

    fun clearTunnelIntent(reason: String) {
        diagnostics.event("APP", "tunnel-intent-cleared", "reason" to reason)
        io.execute { runCatching { store.setTunnelIntentActive(false) } }
    }

    fun reconnectLastOrAuto(onConnect: (ProxyProfile) -> Unit) {
        val remembered = lastProfile()
        if (remembered != null) {
            diagnostics.event(
                "APP",
                "one-tap-reconnect-v37",
                "profile" to remembered.id.take(12),
                "name" to remembered.name.take(80)
            )
            message = "Reconnect • ${remembered.name}"
            onConnect(remembered)
            return
        }
        auto(onConnect)
    }

    fun auto(
        onConnect: (ProxyProfile) -> Unit
    ) {
        val available = enabledProfilesSnapshot()
        if (available.isEmpty()) {
            message = "No servers yet • add a subscription or import configs first"
            return
        }

        if (settings.autoServerSelectorEnabled && settings.autoServerOnConnect) {
            val chosen = runAutoServerSelection(reason = "connect", connect = false)
            chosen?.profile?.let {
                onConnect(it)
                return
            }
        }
        val remembered = lastProfile()
        val measured = benchmarks
            .asSequence()
            .filter { it.success > 0 }
            .sortedWith(
                compareByDescending<BenchmarkResult> { it.probeKind == "TUNNEL" }
                    .thenByDescending { it.score }
                    .thenBy { it.latencyMs }
            )
            .mapNotNull { result -> available.firstOrNull { it.id == result.profileId } }
            .firstOrNull()
        val rememberedResult = remembered?.let { p -> benchmarks.firstOrNull { it.profileId == p.id } }
        val rememberedUsable = remembered != null && (rememberedResult == null || rememberedResult.success > 0)
        val candidate = when {
            rememberedUsable -> remembered
            measured != null -> measured
            else -> available.firstOrNull { it.scheme != "vless" || (it.security.isNotBlank() && it.security != "none") }
                ?: available.first()
        } ?: available.first()
        diagnostics.event(
            "APP",
            "fast-connect-v25",
            "profile" to candidate.id.take(12),
            "remembered" to (candidate.id == remembered?.id),
            "measured" to (candidate.id == measured?.id),
            "taskBusy" to busy
        )
        message = "Fast connect • ${candidate.name}"
        onConnect(candidate)
    }

    fun markConnected(p: ProxyProfile) {
        postToMain {
            val previousState = state
            val settingsSnapshot = settings

            state = "CONNECTED"
            stateDetail = p.name
            activeProfileId = p.id
            activeProfileSourceId = p.subscriptionId

            selectedProfileId = p.id
            selectedProfileSourceId = p.subscriptionId

            if (previousState != "CONNECTED" || connectedSinceMs <= 0L) {
                connectedSinceMs = System.currentTimeMillis()

                autoFailoverArmed.set(true)

                beginUsageSession(p)
                connectionPingMs = 0
                connectionPingState = ConnectionPingState.IDLE
                connectionPingFailure = ""

                selectedPingMs = 0
                selectedPingState = ConnectionPingState.IDLE
                selectedPingFailure = ""
            }

            history += ConnectionRecord(
                p.id,
                p.name,
                System.currentTimeMillis(),
                "connected:${settingsSnapshot.connectionMode.name}"
            )
            while (history.size > MAX_HISTORY_RECORDS) history.removeAt(0)

            val historySnapshot = history.toList()
            io.execute {
                runCatching { store.setLastProfileRef(p.id, p.subscriptionId) }

                runCatching { store.setTunnelIntentActive(true) }
                runCatching {
                    store.saveHistory(historySnapshot)
                }.onFailure {
                    message = "Connected • history persistence skipped"
                }
            }

            diagnostics.event(
                "APP",
                "state",
                "from" to previousState,
                "to" to "CONNECTED",
                "detail" to p.name.take(160)
            )
            MarbleQuickTileService.requestRefresh(context)
        }
    }

    fun startVpn(p: ProxyProfile) {
        if (settings.warmupOnLaunch && p.host.isNotBlank()) {
            warmupWorker.execute { runCatching { ConnectWarmup.warm(listOf(p.host), settings) } }
        }
        privacy = null
        runCatching { scanIranMode() }
        ensureIpFamilyEvidence(p)
        setRuntimeState("CONNECTING", p.name)
        val intent = Intent(context, MarbleVpnService::class.java)
            .setAction(MarbleVpnService.ACTION_START)
            .putExtra(MarbleVpnService.EXTRA_PROFILE, p.id)
            .putExtra(MarbleVpnService.EXTRA_PROFILE_SOURCE, p.subscriptionId)
            .putExtra(MarbleVpnService.EXTRA_MODE, MarbleVpnService.MODE_TUN)
        launchConnectionService(intent, p.name)
    }

    fun startLocalProxy(p: ProxyProfile) {
        privacy = null
        runCatching { scanIranMode() }
        ensureIpFamilyEvidence(p)
        setRuntimeState("CONNECTING", p.name)
        val intent = Intent(context, MarbleVpnService::class.java)
            .setAction(MarbleVpnService.ACTION_START)
            .putExtra(MarbleVpnService.EXTRA_PROFILE, p.id)
            .putExtra(MarbleVpnService.EXTRA_PROFILE_SOURCE, p.subscriptionId)
            .putExtra(MarbleVpnService.EXTRA_MODE, MarbleVpnService.MODE_PROXY)
        launchConnectionService(intent, p.name)
    }

    private fun launchConnectionService(intent: Intent, profileName: String) {
        runCatching {
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
        }.onFailure { error ->
            val detail = "Could not start connection service for $profileName: ${error::class.java.simpleName}: ${error.message ?: "unknown error"}"
            setRuntimeState("BLOCKED", detail)
            message = detail
        }
    }

    fun boostActiveRoute() {
        if (state != "CONNECTED") {
            message = "Marble Turbo needs an active connection"
            return
        }
        if (!settings.connectTuningEnabled) {
            message = "Marble Turbo is switched off in Settings → Engine"
            return
        }
        runCatching {
            context.startService(
                Intent(context, MarbleVpnService::class.java).setAction(MarbleVpnService.ACTION_TUNE)
            )
        }.onSuccess {
            message = "Marble Turbo • learning a faster method without interrupting this route"
        }.onFailure { error ->
            message = "Could not start Marble Turbo: ${error::class.java.simpleName}: ${error.message ?: "unknown error"}"
        }
    }

    fun stopVpn() {
        io.execute { runCatching { store.setTunnelIntentActive(false) } }
        markDisconnecting()
        val stopIntent = Intent(context, MarbleVpnService::class.java).setAction(MarbleVpnService.ACTION_STOP)
        runCatching {
            // MARBLE_STOP_START_RACE_V285 — use startForegroundService when the target service is
            // in the foreground, which is always true while we are CONNECTED/CONNECTING/BLOCKED.
            // On Android 8+ startService from certain contexts can throw IllegalStateException when
            // the app is in the background; the VPN service is already a foreground service so
            // startForegroundService is the safe, correct dispatch.
            if (Build.VERSION.SDK_INT >= 26) {
                context.startForegroundService(stopIntent)
            } else {
                context.startService(stopIntent)
            }
        }.onFailure { error ->
            message = "Could not stop connection service: ${error::class.java.simpleName}: ${error.message ?: "unknown error"}"

            setRuntimeState("DISCONNECTED", "")
        }
    }

    private fun markDisconnecting() {
        // MARBLE_STOP_START_RACE_V285 — a kill-switch BLOCKED state also transitions to
        // DISCONNECTING on Reset; the ConnectControl table maps BLOCKED→RESET→stopVpn(),
        // so excluding it here left the UI stuck on "Reset" for 2 seconds while the service
        // was tearing down. RECOVERING is already a form of "starting, not connected" and is
        // handled as CONNECTING for stop purposes.
        if (state != "CONNECTED" && state != "CONNECTING" && state != "BLOCKED") return
        diagnostics.event("APP", "state", "from" to state, "to" to "DISCONNECTING")
        val detail = stateDetail
        postToMain {
            state = "DISCONNECTING"
            stateDetail = detail
            MarbleQuickTileService.requestRefresh(context)
        }
        val token = System.nanoTime()
        disconnectWatchdogToken = token
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            if (disconnectWatchdogToken == token && state == "DISCONNECTING") {
                setRuntimeState("DISCONNECTED", "")
            }
        }, DISCONNECT_WATCHDOG_MS)
    }

    private var disconnectWatchdogToken: Long = 0L


    private fun rememberedBenchmarks(): List<BenchmarkResult> {
        val liveIds = profiles.mapTo(mutableSetOf()) { it.id }
        return runCatching { store.loadBenchmarks() }
            .getOrDefault(emptyList())
            .filter { it.profileId in liveIds }
            .sortedWith(
                compareByDescending<BenchmarkResult> { it.score }
                    .thenBy { it.latencyMs }
            )
    }

    private fun persistBenchmarks() {
        val snapshot = benchmarks.toList()
        io.execute { runCatching { store.saveBenchmarks(snapshot) } }
    }

    private fun mergeBenchmarks(fresh: List<BenchmarkResult>) {
        if (fresh.isEmpty()) return
        val stampedAt = System.currentTimeMillis()

        val incoming = fresh.map { if (it.measuredAtMs > 0L) it else it.copy(measuredAtMs = stampedAt) }
        postToMain {
            val freshIds = incoming.mapTo(mutableSetOf()) { it.profileId }
            val liveIds = profiles.mapTo(mutableSetOf()) { it.id }
            benchmarks = (incoming + benchmarks.filterNot { it.profileId in freshIds })
                .distinctBy { it.profileId }
                .filter { it.profileId in liveIds || it.profileId in freshIds }
                .sortedWith(
                    compareByDescending<BenchmarkResult> { it.score }
                        .thenBy { it.latencyMs }
                )
            persistBenchmarks()
        }
    }

    /**
     * MARBLE_MAGIC_CONNECT_V286 — one tap, two questions, one answer.
     *
     * The reader asked for a button that "finds the best server in every respect and connects" on
     * *both* Home and Servers. The product already had the two halves and neither was that button:
     *
     *  - `smart { best -> onConnect(best) }` runs a full race/rank over the library and hands the
     *    winner to whatever the caller does with it — the Servers long-press, and nowhere else;
     *  - `runAutoServerSelection(connect = true)` applies the automatic-connect *policy*'s pick and
     *    starts it, but it ranks only what has already been measured, and from Home there was no way
     *    to reach it at all.
     *
     * Magic connect is the join: rank the whole library (so "best" means measured, not stored), then
     * connect to the winner through the same `onConnect` path every other connect uses, so the VPN
     * consent gate and the permission queue are unchanged. A few consequences are deliberate:
     *
     *  - **It refuses to be a second flow.** `repo.task()` is a global gate and `smart` already owns
     *    it; two magic taps in the same second would otherwise land on "MarbleNG is busy". The
     *    [SmartRankGate] is the same one Smart Rank uses, so the cooldown and the busy answer are the
     *    ones the product already speaks.
     *  - **A running sweep is stopped, not raced.** `smart`'s own preflight cancels a batch it
     *    replaces; both entry points call this while `probeActive` is true (Servers offers Stop in
     *    that state), so the tap is ignored with the reason said out loud rather than silently
     *    halving two measurements.
     *  - **An already-live route is not rebuilt.** If the winner is the connected profile the tunnel
     *    is left alone: `startConnection` would debounce it into a no-op anyway, and saying "already
     *    on the best route" is more useful than a flash of CONNECTING.
     *
     * @return true when a ranking run was started. The caller's label was already switched to the
     * progress state by `task`; false means nothing will happen and [message] says why.
     */
    fun magicConnect(onConnect: (ProxyProfile) -> Unit): Boolean {
        if (probeActive || probeCancelling) {
            message = "Magic connect • wait for the running measurement to finish"
            return false
        }
        if (taskInFlight.get()) {
            message = "Magic connect • MarbleNG is busy with another task"
            return false
        }
        if (magicConnectInFlight) {
            message = "Magic connect • the ranking is already running"
            return false
        }
        // The gate is acquired only once there is work to protect, so an empty library or a busy
        // app cannot leave a cooldown behind that the reader never spent.
        if (enabledProfilesSnapshot().isEmpty()) {
            message = "Magic connect • add a server first"
            return false
        }
        val gate = magicGate.tryAcquire()
        if (gate.verdict != SmartRankGate.Verdict.ACCEPTED) {
            message = gate.message
            diagnostics.event(
                "APP", "magic-connect-gated",
                "verdict" to gate.verdict.name,
                "retryMs" to gate.retryInMs
            )
            return false
        }
        // MARBLE_MAGIC_CONNECT_V286 — `inFlight` is set by the completion contract, never before it.
        //
        // These two statements are one unit: every path that can leave `smart` without running must
        // also clear the flag, or both buttons stay on "Finding the best route" for the rest of the
        // session. `smart`'s `onDone` is called from a `finally` *and* on a rejected task, so the
        // only window that needs closing here is the one between arming the flag and handing the run
        // over — `accepted` tells us whether a run exists at all.
        postToMain { magicConnectInFlight = true }
        message = "Magic connect • measuring the library"
        diagnostics.event(
            "APP", "magic-connect",
            "profiles" to enabledProfilesSnapshot().size,
            "connected" to (state == "CONNECTED"),
            "current" to activeProfileId.take(12)
        )
        smart(
            onBest = { best ->
                val live = state == "CONNECTED" && activeProfileId == best.id
                if (live) {
                    message = "Magic connect • ${best.name} is already the best route"
                } else {
                    message = "Magic connect • ${best.name}"
                    onConnect(best)
                }
            },
            // MARBLE_MAGIC_CONNECT_V286 — the gate is released on *completion*, not on success.
            // A run that finds no working candidate never calls `onBest`, and a `finally`-style hook
            // is the only place that covers "finished", "cancelled" and "found nothing" alike; the
            // first draft released the gate inside `onBest`, so one empty ranking left both buttons
            // permanently on "Finding the best route".
            onDone = {
                magicGate.release()
                postToMain { magicConnectInFlight = false }
                diagnostics.event("APP", "magic-connect-done")
            }
        )
        return true
    }

    /**
     * Rank the library and hand the winner to [onBest].
     *
     * [onDone] runs when the run is over for any reason — winner found, nothing found, cancelled or
     * thrown. Magic connect uses it to release its gate; Smart Rank ignores it.
     */
    fun smart(onBest: (ProxyProfile) -> Unit, onDone: () -> Unit = {}) {
        val accepted = task("Marble Intelligence • selecting route") {
            try {
                val available = enabledProfilesSnapshot()
                if (available.isEmpty()) {
                    message = "No enabled servers to test"
                    return@task
                }
                val engine = BenchmarkEngine(xray, intelligence)

                val selectSettings = if (settings.probeMethod != ProbeMethod.REAL_DELAY) {
                    settings.copy(probeMethod = ProbeMethod.REAL_DELAY)
                } else {
                    settings
                }
                if (settings.intelligenceEnabled && settings.raceConnectEnabled && available.size > 1) {
                    val raced = engine.race(
                        available,
                        selectSettings,
                        onCandidates = ::beginProbeBatch,
                        onStart = ::markProbeStart,
                        onResult = ::markProbeResult
                    ) { n -> message = "Connection race • $n" }
                    if (probeShouldStop()) return@task
                    endProbeBatch()
                    if (raced != null) {
                        mergeBenchmarks(listOf(raced.second))
                        message = "Race winner: ${raced.first.name}"
                        android.os.Handler(android.os.Looper.getMainLooper()).post { onBest(raced.first) }
                        return@task
                    }
                }
                val results = engine.run(
                    available,
                    selectSettings,
                    onCandidates = ::beginProbeBatch,
                    onStart = ::markProbeStart,
                    onResult = ::markProbeResult,
                    shouldStop = probeShouldStop
                ) { a, b, n -> message = "Tunnel intelligence $a/$b • $n" }
                mergeBenchmarks(results)
                val best = results.firstOrNull { it.success > 0 }?.let { profile(it.profileId) }
                message = if (best == null) "No working candidate" else "Best: ${best.name}"
                best?.let { android.os.Handler(android.os.Looper.getMainLooper()).post { onBest(it) } }
            } finally {
                // MARBLE_MAGIC_CONNECT_V286 — "finished" includes "found nothing" and "thrown".
                postToMain { onDone() }
            }
        }
        if (!accepted) postToMain { onDone() }
    }

    fun smartRank() = smartRankSource("all")

    fun smartRankSource(sourceId: String) {
        val gate = rankGate.tryAcquire()
        if (gate.verdict != SmartRankGate.Verdict.ACCEPTED) {
            message = gate.message
            diagnostics.event(
                "BENCHMARK", "rank-gate-rejected",
                "verdict" to gate.verdict.name,
                "source" to sourceId.take(24)
            )
            return
        }

        val candidates = libraryScopeSnapshot(sourceId).distinctBy { it.id }
        val scope = libraryScopeLabel(sourceId)
        if (candidates.isEmpty()) {
            rankGate.release()
            message = "Nothing enabled to rank in $scope"
            return
        }

        val accepted = task("Smart rank • $scope") {
            try {
                smartRankRun(sourceId, scope, candidates)
            } finally {
                rankGate.release()
            }
        }

        if (!accepted) rankGate.release()
    }

    private fun rankCrossCheckSources(): ProfileAddressCrossCheck.CrossCheckSources =
        ProfileAddressCrossCheck.CrossCheckSources(
            freshSubscriptionProfiles = profiles.toList(),
            freshSubscriptionRaw = subscriptions.joinToString("\n") { sub ->
                runCatching { subscriptionRawText(sub.id) }.getOrDefault("")
            }
        )

    private fun multiSignalSignals(r: BenchmarkResult): MultiSignalRankScorer.Signals =
        MultiSignalRankScorer.Signals(
            tcpHandshakeSuccessRatio = r.tcpHandshakeSuccessRatio.coerceIn(0.0, 1.0),
            handshakeAttempts = r.handshakeAttempts.coerceAtLeast(0),
            rttMedianMs = r.latencyMs.takeIf { it in 1.0..9_000.0 }
                ?: MultiSignalRankScorer.UNKNOWN_RTT,
            rttP95Ms = r.p95LatencyMs.takeIf { it in 1.0..9_000.0 }
                ?: MultiSignalRankScorer.UNKNOWN_RTT,
            jitterMs = r.jitterMs.takeIf { it >= 0.0 } ?: 0.0,
            retransmitRate = 0.0,
            lossRate = r.lossPercent.coerceIn(0.0, 100.0) / 100.0,
            sessionLifetimeMs = 0L,
            uncertain = r.success <= 0 && r.failureReason.isNotBlank() &&
                (CoreFailurePolicy.isLocal(r.failureReason) || r.failureReason.contains("inconclusive", true) ||
                    r.failureReason.contains("backoff", true) ||
                    (r.failureReason.contains("timeout", true) &&
                        r.handshakeAttempts < MultiSignalRankScorer.MIN_ATTEMPTS_TO_CONVICT))
        )

    private fun smartRankRun(sourceId: String, scope: String, candidates: List<ProxyProfile>) {
        val crossCheckSources = rankCrossCheckSources()

        val (securitySafe, deprecated) = ProfileSecurityAuditor.partitionForRank(candidates, settings)
        if (deprecated.isNotEmpty()) {
            diagnostics.event(
                "BENCHMARK", "rank-deprecated-hidden",
                "source" to sourceId.take(24),
                "hidden" to deprecated.size,
                "profiles" to deprecated.joinToString { "${it.first.name.take(40)}=${it.second}" }
            )
        }

        val (_, invalidCandidates) = ProfilePreflightValidator.partition(
            securitySafe,
            crossCheckSources,
            settings.coreEngine(),
            settings
        )
        if (invalidCandidates.isNotEmpty()) {
                diagnostics.event(
                    "BENCHMARK", "rank-preflight-quarantine",
                    "source" to sourceId.take(24),
                    "quarantined" to invalidCandidates.size,
                    "profiles" to invalidCandidates.joinToString { it.first.name.take(40) },
                    "reasons" to invalidCandidates.map { it.second.reason }.distinct().joinToString(",")
                )
                diagnostics.event(
                    "BENCHMARK", "rank-preflight-report",
                    "block" to ProfilePreflightValidator.renderMachineReadable(
                        ProfilePreflightValidator.validateAll(candidates, settings.coreEngine(), settings)
                    ),
                    "repairs" to XrayConfigRepairs.lastSummary().ifBlank { "none" }
                )
                message = "Rank • $scope • preflight flagged ${invalidCandidates.size} • testing all servers"
            }

            val scoped = candidates

            val rankSettings = settings.copy(
                benchMode = BenchMode.CUSTOM,
                benchCandidates = scoped.size.coerceAtLeast(1),
                benchSamples = 2,
                benchTimeoutSec = settings.benchTimeoutSec.coerceIn(4, 6),

                tcpWorkers = maxOf(settings.tcpWorkers, 64).coerceAtMost(128),
                probeMethod = ProbeMethod.REAL_DELAY,
                appBehavior = settings.appBehavior.copy(probeSpeedTest = false),
                verifiedPerformanceTuning = false,
                udpProbeEnabled = false
            )

            fun executeRank(): List<BenchmarkResult> = PattRankEngine(
                context = context,
                xray = xray,
                intelligence = intelligence
            ).run(
                scoped,
                rankSettings,
                onCandidates = ::beginProbeBatch,
                onStart = ::markProbeStart,
                onResult = ::markProbeResult,
                shouldStop = probeShouldStop
            ) { done, total, name ->
                message = "Rank • $scope • $done/$total • $name"
            }

            val startedAt = System.currentTimeMillis()
            val startedNetwork = intelligence.currentSnapshot().key()
            var results = executeRank()
            val finishedNetwork = intelligence.currentSnapshot().key()

            if (finishedNetwork != startedNetwork) {
                diagnostics.event(
                    "BENCHMARK",
                    "rank-network-changed-retry",
                    "from" to startedNetwork,
                    "to" to finishedNetwork
                )
                message = "Network changed • restarting Rank once"
                try {
                    Thread.sleep(350L)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                }
                if (!Thread.currentThread().isInterrupted) {
                    results = executeRank()
                }
            }

            val quarantinedIds = buildSet {
                invalidCandidates.forEach { add(it.first.id) }
                deprecated.forEach { add(it.first.id) }
            }
            val healthHistories = intelligence.healthSnapshot().entries
                .mapNotNull { e -> SurvivalFirstRanker.fromNodeHealth(e.value)?.let { e.key to it } }
                .toMap()
            val iranActive = iranMode.active
            val reordered = SurvivalFirstRanker.reorderResults(
                results, healthHistories, settings, iranActive, quarantinedIds
            )
            val rankingDecision = SurvivalFirstRanker.categorize(
                reordered, healthHistories, settings, iranActive, quarantinedIds
            ).copy(selectedProfileId = reordered.firstOrNull()?.profileId.orEmpty())
            results = reordered

            val multiSignal = results.associate { r ->
                r.profileId to MultiSignalRankScorer.score(multiSignalSignals(r))
            }
            diagnostics.event(
                "BENCHMARK", "rank-multi-signal",
                "source" to sourceId.take(24),
                "servers" to multiSignal.size,
                "healthy" to multiSignal.count { it.value.classification == MultiSignalRankScorer.Classification.HEALTHY },
                "degraded" to multiSignal.count { it.value.classification == MultiSignalRankScorer.Classification.DEGRADED },
                "uncertain" to multiSignal.count { it.value.classification == MultiSignalRankScorer.Classification.UNCERTAIN },
                "dead" to multiSignal.count { it.value.classification == MultiSignalRankScorer.Classification.DEAD },
                "invalid" to multiSignal.count { it.value.classification == MultiSignalRankScorer.Classification.INVALID }
            )
            results = results.map { r ->
                val ms = multiSignal[r.profileId]
                if (r.success > 0 && r.handshakeAttempts > 0 && ms != null) r.copy(score = ms.score) else r
            }

            diagnostics.event(
                "BENCHMARK", "rank-survival-decision",
                "reason" to rankingDecision.decisionReason.take(200),
                "selected" to rankingDecision.selectedProfileId.take(24),
                "healthy" to rankingDecision.healthCount,
                "uncertain" to rankingDecision.uncertainCount,
                "failed" to rankingDecision.failedCount,
                "quarantined" to quarantinedIds.size,
                "block" to DiagnosticsSummary.render(
                    ResolverFailureSummary(),
                    ProfilePreflightValidator.validateAll(candidates),
                    rankingDecision,
                    DiagnosticsSummary.ShutdownCounters()
                ).take(1200)
            )

            mergeBenchmarks(results)

            val healthy = results.count { it.success > 0 }
            val best = results.firstOrNull { it.success > 0 }
            results.filter { it.success <= 0 }.forEach { failed ->
                diagnostics.event(
                    "BENCHMARK",
                    "rank-node-failed",
                    "profile" to failed.profileId.take(24),
                    "name" to failed.name.take(48),
                    "stage" to failed.failureReason.take(180)
                )
            }
            diagnostics.event(
                "BENCHMARK",
                "smart-rank-source-finish",
                "source" to sourceId.take(24),
                "scope" to scope,
                "requested" to scoped.size,
                "tested" to results.size,
                "healthy" to healthy,
                "method" to "TUNNEL",
                "engine" to "pattng-core-dial-batch-v62",
                "elapsedMs" to (System.currentTimeMillis() - startedAt),
                "stoppedByLocalFault" to (probeLocalFaultGate.isTripped || probeLocalFault.isNotBlank())
            )

            message = batchSummary(
                if (best == null) {
                    "Rank • $scope • ${results.size}/${scoped.size} • 0 reachable"
                } else {
                    "Rank • $scope • $healthy/${scoped.size} reachable • " +
                        "${best.name} • ${best.latencyMs.toInt()} ms"
                }
            )
    }

    fun fullTest(p: ProxyProfile) {
        task("Full test ${p.name}") {
            val result = BenchmarkEngine(xray, intelligence).run(
                listOf(p),
                settings.copy(benchCandidates = 1),
                onCandidates = ::beginProbeBatch,
                onStart = ::markProbeStart,
                onResult = ::markProbeResult
            )
            mergeBenchmarks(result)
            message = result.firstOrNull()?.let {
                "${it.success}% • ${String.format(Locale.US, "%.0f", it.latencyMs)} ms • ${String.format(Locale.US, "%.1f", it.score)}"
            } ?: "Test failed"
        }
    }

    fun testAll() = testSource("all")

    fun pingAutoServerPool() {
        val pool = autoServerPool()
        if (pool.isEmpty()) {
            message = "No servers in the selector pool"
            return
        }
        pingProfiles(
            profiles = pool,
            scopeLabel = "Auto selector • ${AutoServerSelector.scopeLabel(settings.autoServerScopeEnum)}",
            scopeId = "auto-selector"
        )
    }

    fun pingHomeGroup() {
        val sourceId = HomePingScope.sourceId(homeRoute()?.subscriptionId)
        testSource(sourceId)
    }

    private fun publishHomeRoutePing(results: List<BenchmarkResult>) {
        if (state == "CONNECTED") return
        val route = homeRoute() ?: return
        val result = results.firstOrNull { it.profileId == route.id } ?: return
        val latency = result.latencyMs
        val reachable = result.success > 0 && latency >= 20
        postToMain {
            if (reachable) {
                selectedPingMs = latency.toInt()
                selectedPingState = ConnectionPingState.MEASURED
                selectedPingFailure = ""
            } else {
                selectedPingState = ConnectionPingState.FAILED
                selectedPingFailure = "unreachable"
            }
            selectedPingProvisional = false
        }
    }

    fun homeRoute(): ProxyProfile? {
        if (state == "CONNECTED") {
            profile(activeProfileId, activeProfileSourceId)?.let { return it }
        }
        return profile(selectedProfileId, selectedProfileSourceId)
            ?: profile(selectedProfileId)
            ?: lastProfile()
    }

    fun homeGroupPingLabel(): String {
        val sourceId = HomePingScope.sourceId(homeRoute()?.subscriptionId)
        return libraryScopeLabel(sourceId)
    }

    val homeGroupPingRunning: Boolean
        get() = probeActive

    private fun quickPingEndpointKey(profile: ProxyProfile): String =
        "${profile.host.trim().lowercase()}:${profile.port}"

    private fun quickPingConfigKey(profile: ProxyProfile): String {
        val link = profile.raw
        val document = profile.configJson
        val endpoint = "${profile.host.trim().lowercase()}:${profile.port}"
        return "${link.length}:$link${document.length}:$document${endpoint.length}:$endpoint"
    }

    fun autoServerPool(): List<ProxyProfile> = when (settings.autoServerScopeEnum) {
        AutoServerScope.SOURCE -> {
            val sourceId = librarySourceFilter.takeIf { it.isNotBlank() && it != "all" }
                ?: homeRoute()?.subscriptionId?.takeIf { it.isNotBlank() }
                ?: "manual"
            libraryScopeSnapshot(sourceId)
        }
        AutoServerScope.ALL -> libraryProfiles.toList()
    }

    private fun liveRouteBroken(): Boolean =
        liveRouteAttempts >= AUTO_FAILOVER_MIN_ATTEMPTS &&
            liveRouteScore >= 0 &&
            liveRouteSuccessPercent in 1..49

    private val AUTO_FAILOVER_MIN_ATTEMPTS = 6

    private val autoFailoverArmed = java.util.concurrent.atomic.AtomicBoolean(false)

    /** MARBLE_FAILOVER_TRUST_V238 — the last failure-driven switch, for its cooldown. */
    @Volatile private var lastAutoFailoverAtMs = 0L

    fun autoServerCandidates(pool: List<ProxyProfile> = autoServerPool()): List<ServerCandidate> {
        val measured = benchmarks.associateBy { it.profileId }
        val currentId = if (state == "CONNECTED") activeProfileId else selectedProfileId

        val liveBroken = state == "CONNECTED" && liveRouteBroken()
        return pool.distinctBy { it.id }.map { profile ->
            ServerCandidate(
                profile = profile,
                benchmark = measured[profile.id],
                failureStreak = if (liveBroken && profile.id == currentId) {
                    AutoServerSelector.QUARANTINE_STREAK
                } else {
                    runCatching {
                        intelligence.healthOf(profile.id)?.failureStreak ?: 0
                    }.getOrDefault(0)
                },
                current = profile.id == currentId
            )
        }
    }

    private fun autoServerWeights(): AutoServerWeights = AutoServerWeights(
        ping = settings.autoServerPingWeight,
        load = settings.autoServerLoadWeight,
        stability = settings.autoServerStabilityWeight,
        freshness = settings.autoServerFreshnessWeight
    ).clamped()

    fun previewAutoServerChoice(): AutoServerChoice {
        val strategy = settings.autoServerStrategyEnum
        return AutoServerSelector.choose(
            candidates = autoServerCandidates(),
            strategy = strategy,
            nowMs = System.currentTimeMillis(),
            roundRobinCursor = store.loadAutoServerCursor(),
            randomSeed = System.nanoTime(),
            switchMarginPercent = settings.autoServerSwitchMarginPercent,
            scope = settings.autoServerScopeEnum,
            weights = autoServerWeights()
        )
    }

    fun runAutoServerSelection(
        pool: List<ProxyProfile> = autoServerPool(),
        reason: String = "manual",
        connect: Boolean = false
    ): AutoServerChoice? {
        val strategy = settings.autoServerStrategyEnum
        val candidates = autoServerCandidates(pool)
        var cursor = store.loadAutoServerCursor()
        val choice = AutoServerSelector.choose(
            candidates = candidates,
            strategy = strategy,
            nowMs = System.currentTimeMillis(),
            roundRobinCursor = cursor,

            randomSeed = System.nanoTime(),
            switchMarginPercent = settings.autoServerSwitchMarginPercent,
            scope = settings.autoServerScopeEnum,
            weights = autoServerWeights()
        )
        val winner = choice.profile
        diagnostics.event(
            "AUTOSELECT",
            "round",
            "trigger" to reason,
            "strategy" to strategy.id,
            "pool" to candidates.size,
            "picked" to (winner?.id ?: "").take(12),
            "held" to choice.held,
            "confidence" to String.format(
                Locale.US, "%.2f",
                AutoServerSelector.confidenceOf(choice, System.currentTimeMillis())
            ),
            "reason" to choice.reason.take(120)
        )
        if (winner == null) {
            message = "Auto-select • ${choice.reason}"
            return null
        }
        if (strategy == AutoServerStrategy.ROUND_ROBIN) {
            cursor = AutoServerSelector.nextCursor(candidates, cursor)
            store.saveAutoServerCursor(cursor)
        }
        if (choice.held) {
            message = "Auto-select • ${AutoServerSelector.shortLabel(strategy)} • ${choice.reason}"
            return choice
        }

        // MARBLE_FAILOVER_TRUST_V238 — a failure-driven switch below the confidence floor is
        // refused: with 42 % probe success and a fresh candidate ranking, "the best measured
        // candidate" is a guess, and the report (P1-5) showed the session paying for it. The
        // route keeps its evidence window and the next cycle decides again.
        if (reason == "failure") {
            val confidence = AutoServerSelector.confidenceOf(choice, System.currentTimeMillis())
            val verdict = FailoverTrustPolicy.decide(
                System.currentTimeMillis(),
                lastSwitchAtMs = 0L,
                confidence = confidence
            )
            if (verdict.reason == FailoverTrustPolicy.Reason.LOW_CONFIDENCE) {
                diagnostics.event(
                    "AUTOSELECT",
                    "failover-held-low-confidence",
                    "confidence" to String.format(Locale.US, "%.2f", confidence),
                    "floor" to FailoverTrustPolicy.MIN_CONFIDENCE.toString()
                )
                message =
                    "Auto-select • waiting for trustworthy evidence • ${(confidence * 100).toInt()}% confidence"
                return choice
            }
        }
        postToMain {
            selectProfile(winner, stopRunningSweep = false)
            val alreadyLive = state == "CONNECTED" && activeProfileId == winner.id
            if (connect && !alreadyLive) {
                if (settings.connectionMode == ConnectionMode.FULL_TUN) startVpn(winner)
                else startLocalProxy(winner)
            }
        }
        message = "Auto-select • ${AutoServerSelector.shortLabel(strategy)} • ${winner.name}"
        return choice
    }

    fun testSource(sourceId: String) {
        pingProfiles(
            profiles = libraryScopeSnapshot(sourceId),
            scopeLabel = libraryScopeLabel(sourceId),
            scopeId = sourceId
        )
    }

    fun pingProfiles(
        profiles: List<ProxyProfile>,
        scopeLabel: String,
        scopeId: String = "custom"
    ) {
        val scoped = profiles.distinctBy { it.id }
        val scope = scopeLabel
        val sourceId = scopeId
        if (scoped.isEmpty()) {
            message = "Nothing enabled to ping in $scope"
            return
        }

        val method = settings.probeMethod
        val methodLabel = when (method) {
            ProbeMethod.REAL_DELAY -> "Real delay"
            ProbeMethod.TCP_PING -> "TCP ping"
            ProbeMethod.URL_TEST -> "URL test (sing-box extended)"
        }

        val dedupe = method.isEndpointLevel()
        val configLevel = method == ProbeMethod.REAL_DELAY || method == ProbeMethod.URL_TEST
        val groupKey: (ProxyProfile) -> String = when {
            dedupe -> ::quickPingEndpointKey
            configLevel -> ::quickPingConfigKey
            else -> { profile -> profile.id }
        }

        task("$methodLabel • $scope") {
            val groups = scoped.groupBy(groupKey)

            val representatives = groups.values.mapNotNull { members ->
                members.maxByOrNull { candidate -> if (candidate.id == activeProfileId) 1 else 0 }
            }

            val quickSettings = settings.copy(
                benchMode = BenchMode.CUSTOM,
                benchCandidates = representatives.size.coerceAtLeast(1),
                // Jitter needs a delta between successful samples; a one-sample ping can never
                // report it. Always collect at least two quick probes in Test all/source runs.
                benchSamples = PingBudget.jitterSamples(settings.pingSampleCount()),
                benchTimeoutSec = PingBudget.timeoutSec(settings.pingTimeoutSec),
                tcpPrecheckTimeoutMs = settings.tcpPrecheckTimeoutMs,

                tcpWorkers = settings.pingWorkers(
                    cores = deviceCores,
                    memoryMb = deviceMemoryMb,
                    method = method
                ),
                appBehavior = settings.appBehavior.copy(probeSpeedTest = false),
                verifiedPerformanceTuning = false,
                udpProbeEnabled = false
            )

            fun membersFor(representative: ProxyProfile): List<ProxyProfile> =
                groups[groupKey(representative)].orEmpty()

            fun runQuickPass(): List<BenchmarkResult> =
                BenchmarkEngine(xray, intelligence).run(
                    representatives,
                    quickSettings,
                    usePrecheck = false,
                    shouldStop = probeShouldStop,
                    onCandidates = { beginProbeBatch(scoped) },
                    onStart = { representative ->
                        membersFor(representative).forEach(::markProbeStart)
                    },
                    onResult = { representative, result ->
                        membersFor(representative).forEach { member ->
                            markProbeResult(
                                member,
                                result.copy(profileId = member.id, name = member.name)
                            )
                        }
                    }
                ) { done, total, name ->
                    val unit = when {
                        dedupe -> "endpoints"
                        configLevel -> "configs"
                        else -> "servers"
                    }
                    message = "$methodLabel • $scope • $done/$total $unit • $name"
                }

            val firstStartedNs = System.nanoTime()
            val representativeResults = runQuickPass()
            val firstElapsedMs =
                ((System.nanoTime() - firstStartedNs) / 1_000_000L).coerceAtLeast(0L)

            val canaryNeeded =
                representatives.size >= 4 &&
                    representativeResults.isNotEmpty() &&
                    representativeResults.none { it.success > 0 } &&
                    !probeLocalFaultGate.isTripped &&
                    probeLocalFault.isBlank() &&
                    !probeCancelGate.isRequested

            val settledResults = if (!canaryNeeded) {
                representativeResults
            } else {
                val canary = representatives.take(CANARY_NODES)
                val retried = runCatching {
                    BenchmarkEngine(xray, intelligence).run(
                        canary,
                        quickSettings.copy(benchCandidates = canary.size.coerceAtLeast(1)),
                        usePrecheck = false,
                        shouldStop = probeShouldStop,
                        onCandidates = {},
                        onStart = {},
                        onResult = { _, _ -> }
                    )
                }.getOrDefault(emptyList())
                diagnostics.event(
                    "BENCHMARK",
                    "ping-canary-recheck",
                    "source" to sourceId.take(24),
                    "scope" to scope,
                    "servers" to scoped.size,
                    "endpoints" to representatives.size,
                    "canary" to canary.size,
                    "recovered" to retried.count { it.success > 0 },
                    "firstElapsedMs" to firstElapsedMs
                )
                if (retried.any { it.success > 0 }) {
                    val recovered = retried.associateBy { it.profileId }
                    representativeResults.map { first -> recovered[first.profileId] ?: first }
                } else {
                    representativeResults
                }
            }

            val expanded = settledResults.flatMap { result ->
                val representative = representatives.firstOrNull { it.id == result.profileId }
                if (representative == null) {
                    listOf(result)
                } else {
                    membersFor(representative).map { member ->
                        result.copy(profileId = member.id, name = member.name)
                    }
                }
            }

            mergeBenchmarks(expanded)

            publishHomeRoutePing(expanded)
            if (!probeCancelGate.isRequested && state == "DISCONNECTED") {
                if (settings.autoServerSelectorEnabled && settings.autoServerOnScan) {
                    runAutoServerSelection(
                        pool = scoped,
                        reason = "scan",
                        connect = settings.autoConnectBestAfterScan
                    )
                } else if (settings.autoConnectBestAfterScan) {
                    val winnerResult = expanded.filter { it.success > 0 }.minByOrNull { it.latencyMs }
                    val winner = winnerResult?.let { result -> scoped.firstOrNull { it.id == result.profileId } }
                    if (winner != null) {
                        postToMain {
                            selectProfile(winner, stopRunningSweep = false)
                            if (settings.connectionMode == ConnectionMode.FULL_TUN) startVpn(winner)
                            else startLocalProxy(winner)
                        }
                    }
                }
            }
            val passed = expanded.count { it.success > 0 }
            diagnostics.event(
                "BENCHMARK",
                "ping-source-finish",
                "source" to sourceId.take(24),
                "scope" to scope,
                "requested" to scoped.size,
                "uniqueEndpoints" to representatives.size,
                "tested" to expanded.size,
                "reachable" to passed,
                "stoppedByLocalFault" to (probeLocalFaultGate.isTripped || probeLocalFault.isNotBlank())
            )
            message = batchSummary(
                if (dedupe) {
                    "$methodLabel • $scope • ${expanded.size} servers / " +
                        "${representatives.size} endpoints • $passed reachable"
                } else {
                    "$methodLabel • $scope • ${expanded.size} servers • $passed reachable"
                }
            )
        }
    }

    fun audit() {
        val coreAlive = if (activeCoreEngine == CoreEngine.SINGBOX) singBox.isAlive else xray.isAlive
        if (state != "CONNECTED" || !coreAlive) {
            privacy = null
            message = "Privacy audit needs an active healthy connection"
            return
        }
        privacy = null
        task("Privacy audit • comparing both IP families and tunnel DNS") {
            privacy = PrivacyAuditor.audit(
                activeProxyPort(),
                intelligence.currentUnderlyingNetwork(),
                requireIpv6 = settings.ipv6Enabled,
                underlayHasIpv6 = intelligence.currentSnapshot().hasIpv6
            )
            val report = privacy
            if (report != null) {
                sentinel = sentinel.copy(
                    exitIp = report.proxyIp,
                    dnsObservation = report.dnsServers,
                    updatedAt = System.currentTimeMillis()
                )
            }
            message = privacy?.note.orEmpty().ifBlank { "Privacy audit finished" }
        }
    }

    fun routingAssetStatus(): RoutingAssetStatus = xray.routingAssetStatus()

    /**
     * MARBLE_ROUTING_CLARITY_V280 — one writer for the routing decision.
     *
     * The page offers two outcomes (Iranian sites direct, or everything through the tunnel) and
     * this is the only function that writes them. It changes the mode and `iranDomesticDirect`
     * together, so the switch that the Iran-mode card also shows can never disagree with the
     * policy, and it never touches the hand-made rules: they always run, and they are edited in
     * one place.
     */
    fun setRoutingPolicy(policy: RoutingOverview.Policy) {
        val next = RoutingOverview.applyPolicy(settings, policy)
        if (next == settings) return
        updateSettings(next)
        message = "Routing • ${RoutingOverview.summary(policy)}"
    }

    /** The ad/tracker list is a policy layer of its own, so it has a switch of its own. */
    fun setAdBlocking(enabled: Boolean) {
        if (settings.routeBlockAds == enabled) return
        updateSettings(settings.copy(routeBlockAds = enabled))
        message = if (enabled) "Ads and trackers are blocked" else "The ad list is off"
    }

    /**
     * MARBLE_ROUTING_CLARITY_V280 — the five lists the old expert sheet wrote.
     *
     * The core still reads `routeDirectDomains`, `routeDirectIps`, `routeProxyDomains`,
     * `routeBlockDomains` and `routeBlockIps`, but the page no longer offers a box for each one:
     * they were a second way to say what a rule already says, and the two could contradict each
     * other. A reader who still has entries gets one action that turns every list into ordinary
     * rules (in the order the core reads the lists) and empties the boxes, so from then on there is
     * a single place where routing intent lives.
     */
    fun importLegacyRoutingLists() {
        fun tokens(raw: String): List<String> = raw
            .split(',', '\n', '\r', ';')
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.equals("private", true) }

        fun domainRule(raw: String, outbound: com.marbleng.app.model.RoutingOutbound, remark: String) =
            RoutingEngine.newRule().copy(
                kind = com.marbleng.app.model.RoutingRuleKind.DOMAIN,
                matcher = raw,
                outbound = outbound,
                remark = remark
            )

        fun addressRule(raw: String, outbound: com.marbleng.app.model.RoutingOutbound, remark: String) =
            if (raw.startsWith("geoip:", true)) {
                val tag = raw.substringAfter(':').trim()
                if (tag.equals("private", true)) {
                    null
                } else {
                    RoutingEngine.newRule().copy(
                        kind = com.marbleng.app.model.RoutingRuleKind.GEOIP,
                        matcher = tag,
                        outbound = outbound,
                        remark = remark
                    )
                }
            } else {
                RoutingEngine.newRule().copy(
                    kind = com.marbleng.app.model.RoutingRuleKind.IP,
                    matcher = raw,
                    outbound = outbound,
                    remark = remark
                )
            }

        val blocked = com.marbleng.app.model.RoutingOutbound.BLOCK
        val tunnel = com.marbleng.app.model.RoutingOutbound.PROXY
        val direct = com.marbleng.app.model.RoutingOutbound.DIRECT
        val additions = buildList {
            tokens(settings.routeBlockDomains).forEach { add(domainRule(it, blocked, "Blocked site")) }
            tokens(settings.routeBlockIps).forEach { raw ->
                addressRule(raw, blocked, "Blocked address")?.let(::add)
            }
            tokens(settings.routeProxyDomains).forEach {
                add(domainRule(it, tunnel, "Always through the tunnel"))
            }
            tokens(settings.routeDirectDomains).forEach { add(domainRule(it, direct, "Direct site")) }
            tokens(settings.routeDirectIps).forEach { raw ->
                addressRule(raw, direct, "Direct address")?.let(::add)
            }
        }
        if (additions.isEmpty()) return
        val merged = RoutingEngine.effectiveRules(settings) + additions
        updateSettings(
            settings.copy(
                routingRulesJson = RoutingEngine.serializeRules(merged),
                routeDirectDomains = "",
                routeDirectIps = "",
                routeProxyDomains = "",
                routeBlockDomains = "",
                routeBlockIps = ""
            )
        )
        message = "Moved ${additions.size} entries into your rules"
    }

    fun applyGeoAssetSource(sourceId: String) {
        val source = RoutingDefaults.sourceById(sourceId)

        val ids = com.marbleng.app.core.GeoAssetRegistry.withPrimary(
            com.marbleng.app.core.GeoAssetRegistry.parseIds(settings.geoAssetSourceIds),
            source.id
        )
        val next = if (source.id == "custom") {
            settings.copy(geoAssetSourceId = source.id, geoAssetSourceIds = ids.joinToString(","))
        } else {
            settings.copy(
                geoAssetSourceId = source.id,
                geoAssetSourceIds = ids.joinToString(","),
                geoIpUrl = source.geoIpUrl,
                geoSiteUrl = source.geoSiteUrl
            )
        }
        updateSettings(next)
    }

    fun toggleGeoAssetSource(sourceId: String) {
        val clean = sourceId.trim().lowercase()
        val ids = com.marbleng.app.core.GeoAssetRegistry.parseIds(settings.geoAssetSourceIds)
        val next = if (clean in ids) {
            if (ids.size == 1) {
                message = "Routing needs at least one geo database"
                return
            }
            com.marbleng.app.core.GeoAssetRegistry.without(ids, clean)
        } else {
            if (!com.marbleng.app.core.GeoAssetRegistry.hasRoom(settings.geoAssetSourceIds)) {
                message = "At most ${com.marbleng.app.core.GeoAssetRegistry.MAX_SOURCES} geo sources at once"
                return
            }
            com.marbleng.app.core.GeoAssetRegistry.withAdded(ids, clean)
        }
        val primary = next.first()
        updateSettings(
            settings.copy(
                geoAssetSourceIds = next.joinToString(","),
                geoAssetSourceId = primary,
                geoIpUrl = RoutingDefaults.sourceById(primary).geoIpUrl,
                geoSiteUrl = RoutingDefaults.sourceById(primary).geoSiteUrl
            )
        )
        message = "Routing reads ${next.size} geo source${if (next.size == 1) "" else "s"}"
    }

    fun geoSourceStates(): List<com.marbleng.app.core.GeoAssetRegistry.SourceState> =
        runCatching { xray.geoSourceStates(settings) }.getOrDefault(emptyList())

    fun setGeoPrecision(precision: com.marbleng.app.model.GeoPrecision) {
        updateSettings(settings.copy(geoPrecision = precision.id))
    }

    fun setRoutingRules(rules: List<com.marbleng.app.model.RoutingRule>) {
        updateSettings(settings.copy(routingRulesJson = RoutingEngine.serializeRules(rules)))
    }

    /** MARBLE_ROUTING_REBUILD_V254 — one row of the rebuilt list: pause it without losing it. */
    fun setRoutingRuleEnabled(ruleId: String, enabled: Boolean) {
        val rules = RoutingEngine.effectiveRules(settings).map { rule ->
            if (rule.id == ruleId) rule.copy(enabled = enabled) else rule
        }
        setRoutingRules(rules)
    }

    /** MARBLE_ROUTING_REBUILD_V254 — order is policy, so a rule can be moved one step either way. */
    fun moveRoutingRule(ruleId: String, steps: Int) {
        val rules = RoutingEngine.effectiveRules(settings)
        val from = rules.indexOfFirst { it.id == ruleId }
        if (from < 0) return
        setRoutingRules(RoutingEngine.move(rules, from, from + steps))
    }

    /** MARBLE_ROUTING_REBUILD_V254 — a copy is inserted right below its original. */
    fun duplicateRoutingRule(ruleId: String) {
        val rules = RoutingEngine.effectiveRules(settings)
        val index = rules.indexOfFirst { it.id == ruleId }
        if (index < 0) return
        val copy = RoutingEngine.duplicate(rules[index])
        setRoutingRules(rules.toMutableList().apply { add(index + 1, copy) })
    }

    fun simulateRoute(host: String): RoutingEngine.RouteSimulation? {
        val clean = host.trim()
        if (clean.isEmpty()) return null
        val status = routingAssetStatus()
        return RoutingEngine.simulate(settings, clean, status.geoIpReady, status.geoSiteReady)
    }

    /**
     * MARBLE_ROUTING_CLARITY_V280 — the one-tap Iran setup.
     *
     * It writes the policy through the same seam as the page and seeds the flags the country layer
     * needs. It no longer seeds a rule list: those rules restated `geoip:ir` and `geosite:ir`,
     * which the policy already emits, and since rules now always run the copies would only make
     * the list longer than the decision it describes.
     */
    fun applyIranRoutingPreset(prepareAssets: Boolean = true) {
        updateSettings(
            RoutingOverview.applyPolicy(settings, RoutingOverview.Policy.IRAN_DIRECT).copy(
                geoAssetSourceId = RoutingDefaults.SOURCE_CHOCOLATE4U,
                geoIpUrl = RoutingDefaults.GEOIP_URL,
                geoSiteUrl = RoutingDefaults.GEOSITE_URL,
                routeGeoIpTags = RoutingDefaults.GEOIP_DIRECT_TAGS,
                routeGeoSiteTags = RoutingDefaults.GEOSITE_DIRECT_TAGS,
                routeBypassPrivate = true,
                routeBlockAds = true,
                routeAdsTag = RoutingDefaults.ADS_TAG,
                routeDomainStrategy = RoutingDefaults.DOMAIN_STRATEGY,
                iranDomesticDirect = true
            )
        )

        when {
            state != "DISCONNECTED" ->
                message = "Iran routing saved • reconnect to apply it to the active tunnel"
            prepareAssets && !busy ->
                prepareRoutingAssets(force = false)
            else ->
                message = "Iran routing saved"
        }
    }

    fun prepareRoutingAssets(force: Boolean = false) {
        if (state != "DISCONNECTED" && !force && (settings.geoIpUrl.isNotBlank() || settings.geoSiteUrl.isNotBlank())) {
            message = "Routing assets are managed while disconnected • tap “Force update” to refresh over the active tunnel"
            return
        }
        task(if (force) "Updating routing assets" else "Preparing routing assets") {
            val status = xray.prepareRoutingAssets(settings, force)
            postToMain { geoGateNote = geoGateReason() }
            // MARBLE_ROUTING_REBUILD_V254 — the summary names the two files the person can see on
            // the page (address list, site list) instead of the storage marker "geoip / geosite"
            // and a suggestion to paste a URL into a box that no page offered any more.
            val parts = mutableListOf<String>()
            parts += if (status.geoIpReady) {
                "address list ${formatBytes(status.geoIpBytes)}"
            } else {
                "address list missing"
            }
            parts += if (status.geoSiteReady) {
                "site list ${formatBytes(status.geoSiteBytes)}"
            } else {
                "site list missing"
            }
            val perSource = xray.lastGeoAssetError
            val failure = if (perSource.isBlank()) "" else " • $perSource"
            message = "Country lists • ${parts.joinToString(" • ")}$failure"
        }
    }

    fun verifyRoutingPolicy() {
        val candidate = lastProfile() ?: enabledProfilesSnapshot().firstOrNull()
        if (candidate == null) {
            message = "Import at least one profile before verifying routing"
            return
        }
        if (state != "DISCONNECTED" && (settings.geoIpUrl.isNotBlank() || settings.geoSiteUrl.isNotBlank())) {
            message = "Disconnect before routing verification when remote geo data URLs are configured"
            return
        }
        task("Verifying routing policy with Xray") {
            message = xray.verifyRoutingPolicy(candidate, settings)
        }
    }

    fun runBugFinder() {
        task("Bug Finder Ultimate • collecting passive runtime evidence") {
            diagnostics.event("BUGFINDER", "scan-begin", "state" to state, "debugMode" to settings.debugModeEnabled)

            val activeProfile = profile(activeProfileId)
            val evidenceSettings = if (activeProfile != null) {
                runCatching { effectiveSettingsFor(activeProfile) }.getOrDefault(settings)
            } else {
                settings
            }
            val report = bugFinder.scan(
                appState = state,
                stateDetail = stateDetail,
                activeProfileId = activeProfileId,
                settings = evidenceSettings,
                profiles = profiles.toList(),
                history = history.toList(),
                networkLabel = networkSnapshot.label,
                sentinel = sentinel,
                privacy = privacy,

                tunnelUptimeMs = if (state == "CONNECTED" && connectedSinceMs > 0L) {
                    (System.currentTimeMillis() - connectedSinceMs).coerceAtLeast(0L)
                } else {
                    0L
                },

                lastProbeFault = probeLocalFault
            )
            if (settings.debugModeEnabled) diagnostics.exportReport("bugfinder-auto", report.asText())
            diagnostics.event("BUGFINDER", "scan-finish", "failures" to report.failures, "warnings" to report.warnings, "autoExport" to settings.debugModeEnabled)
            postToMain {
                bugReport = report
                message = if (settings.debugModeEnabled) {
                    "Bug Finder • ${report.headline} • TXT queued in ${RuntimeDiagnostics.reportFolderLabel()}"
                } else "Bug Finder • ${report.headline}"
            }
        }
    }

    fun setDebugMode(enabled: Boolean) {
        updateSettings(settings.copy(appBehavior = settings.appBehavior.copy(debugModeEnabled = enabled)))
        message = if (enabled) {
            "Debug Mode ON • async TXT stream → ${RuntimeDiagnostics.reportFolderLabel()}"
        } else "Debug Mode OFF • connection fast path unchanged"
    }

    fun debugReportLocation(): String = RuntimeDiagnostics.reportFolderLabel()

    fun bugFinderReportText(): String = bugReport?.asText() ?: "Run Bug Finder first"

    fun saveBugFinderReport() {
        val report = bugReport ?: run { message = "Run Bug Finder first"; return }
        val accepted = diagnostics.exportReport("bugfinder-manual", report.asText())
        message = if (accepted) {
            "Bug Finder TXT queued → ${RuntimeDiagnostics.reportFolderLabel()}"
        } else "Diagnostics queue is full • report was not allowed to slow the app"
    }

    fun safeRuntimeResetFromBugFinder() {
        bugReport = null
        if (state in setOf("CONNECTED", "CONNECTING", "BLOCKED")) {
            stopVpn()
            message = "Bug Finder • safe runtime reset requested"
        } else {
            xray.stop()
            resetTelemetry()
            setRuntimeState("DISCONNECTED", "")
            message = "Bug Finder • stale runtime state cleared"
        }
    }

    fun resetSettings() {
        updateSettings(AppSettings())
        message = "Settings reset • Iran direct routing + ad blocking restored"
    }

    fun doctor(): String {
        val checks = mutableListOf<String>()
        checks += if (java.io.File(context.applicationInfo.nativeLibraryDir, "libxray.so").exists()) "✔ Xray native binary" else "✖ Xray native binary missing"
        checks += if (runCatching { System.loadLibrary("marbleng") }.isSuccess) "✔ HEV/JNI bridge" else "✖ HEV/JNI bridge"
        checks += if (profiles.isNotEmpty()) "✔ ${profiles.size} profiles" else "⚠ No profiles yet"
        checks += "✔ TUN SOCKS bound to 127.0.0.1:${settings.socksPort}"
        checks += "✔ Local proxy bound to 127.0.0.1:${settings.localProxyPort}"
        val assets = routingAssetStatus()
        checks += if (assets.geoIpReady) "✔ geoip.dat ${formatBytes(assets.geoIpBytes)}" else "⚠ geoip.dat not prepared"
        checks += if (assets.geoSiteReady) "✔ geosite.dat ${formatBytes(assets.geoSiteBytes)}" else "⚠ geosite.dat not prepared"
        checks += "✔ Unmatched traffic falls back to proxy"
        checks += if (settings.dnsHijackEnabled) "✔ Traditional DNS :53 is hijacked into Xray DNS" else "⚠ DNS hijack disabled"
        checks += "✔ Intelligence network ${networkSnapshot.label}"
        checks += when {
            iranMode.active -> "✔ Iran Mode ACTIVE • ${iranMode.ispLine} • ${iranMode.confidence}% confidence"
            settings.iranModePolicy == IranModePolicy.OFF -> "⚠ Iran Mode disabled in settings"
            else -> "✔ Iran Mode standby • ${iranMode.summary}"
        }
        if (iranMode.active && iranMode.techniques.isNotEmpty()) {
            checks += "✔ Filtering observed • ${iranMode.techniques.joinToString(", ") { it.label }}"
        }
        checks += "✔ Thermal budget ${intelligenceStatus.thermalBudgetPercent}% • effective MTU ${intelligenceStatus.effectiveMtu.takeIf { it > 0 } ?: settings.mtuMax}"
        checks += if (notifier.optionalPermissionGranted()) "✔ Optional notification permission" else "⚠ Optional notification permission not granted"
        return checks.joinToString("\n")
    }

    fun setRuntimeMessage(value: String) { message = value }
    fun clearMessage() { message = "" }
    fun readLogs(): String = RuntimeDiagnostics(context).bundle(xray.logFile)

    /**
     * MARBLE_EXPRESSIVE_SHELL_V241 — the quick-log overlay reads only the core tail. Exporting a
     * full bundle is `readLogs()`; a panel that refreshes while you watch it must not.
     */
    fun readCoreLogTail(): String = RuntimeDiagnostics(context).coreLogTail(xray.logFile)

    fun backgroundExemptionGranted(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
        val power = context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
            ?: return true
        return runCatching { power.isIgnoringBatteryOptimizations(context.packageName) }
            .getOrDefault(false)
    }

    fun unrestrictedBackgroundDirectIntent(): Intent =
        Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
            .setData(android.net.Uri.parse("package:${context.packageName}"))

    fun unrestrictedBackgroundFallbackIntent(): Intent =
        Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)

    fun noteBackgroundAccessRequest() {
        diagnostics.event(
            "APP",
            "background-access-requested",
            "alreadyGranted" to backgroundExemptionGranted(),
            "surface" to "settings-card"
        )
    }

    fun requestUnrestrictedBackgroundAccess(uiContext: Context) {
        if (backgroundExemptionGranted()) {
            message = "Unrestricted background access is already granted"
            return
        }
        val newTask = if (uiContext is android.app.Activity) 0 else Intent.FLAG_ACTIVITY_NEW_TASK
        val launched = runCatching {
            uiContext.startActivity(unrestrictedBackgroundDirectIntent().addFlags(newTask))
        }.isSuccess || runCatching {
            uiContext.startActivity(unrestrictedBackgroundFallbackIntent().addFlags(newTask))
        }.isSuccess
        message = if (launched) {
            "Allow unrestricted background activity for MarbleNG on the Android page"
        } else {
            "Could not open Android's battery-optimization page"
        }
    }

    private fun <T> applyStateOnMainThread(block: () -> T): T {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) return block()
        val applied = java.util.concurrent.FutureTask { block() }
        postToMain { applied.run() }
        return try {
            applied.get()
        } catch (error: java.util.concurrent.ExecutionException) {
            throw error.cause ?: error
        }
    }

    private fun task(label: String, block: () -> Unit): Boolean {
        if (!taskInFlight.compareAndSet(false, true)) {
            message = "MarbleNG is busy • finish the current task before starting another"
            diagnostics.event("APP", "task-rejected-busy", "label" to label)
            return false
        }

        postToMain {
            busy = true
            message = label
        }
        diagnostics.event("APP", "task-start", "label" to label)

        val future = io.submit(Runnable {
            try {
                Thread.interrupted()
                block()
            } catch (t: Throwable) {
                if (t is InterruptedException) {
                    diagnostics.event("APP", "task-cancelled", "label" to label)
                    message = "Cancelled • ${probeDone} measurements kept"
                } else {
                    diagnostics.error("APP", "task-failed", t, "label" to label)
                    message = "${t::class.simpleName}: ${t.message}"
                }
            } finally {
                Thread.interrupted()
                diagnostics.event("APP", "task-finish", "label" to label)
                taskInFlight.set(false)
                activeTask.set(null)

                endProbeBatch()
                postToMain {
                    busy = false
                    refreshingSources = emptySet()
                }
            }
        })
        activeTask.set(future)
        return true
    }

    private data class SubscriptionPayload(
        val text: String,
        val userInfo: String = ""
    )

    private data class SubscriptionMeta(
        val upload: Long = 0,
        val download: Long = 0,
        val total: Long = 0,
        val expireAt: Long = 0
    )

    private fun isHttpsSubscriptionUrl(url: String): Boolean =
        url.trim().startsWith("https://", ignoreCase = true)

    /**
     * MARBLE_SUBSCRIPTION_REACH_V145 — a subscription link loads whatever the tunnel is doing.
     *
     * ## The bug this replaces
     *
     * A subscription URL and a proxy route are two independent reachability problems, and the
     * old code tied them together with two hard rules:
     *
     *  - **connected ⇒ SOCKS only** (`allowDirect = !connected`). MarbleNG excludes its own
     *    package from the TUN, so a "direct" request while connected travels over the physical
     *    underlay. Panels that only answer their own country (or that block datacentre exit
     *    IPs) are reachable exactly that way — and the app refused to try it, so those
     *    subscriptions "only work with the VPN off".
     *  - **connected ⇒ fail closed** (`check(xray.isAlive)`). A refresh during CONNECTING, or
     *    while the core was restarting, threw before a single byte was attempted, even though
     *    the underlay was perfectly able to answer.
     *  - **disconnected ⇒ direct only** (`throughSocks = null`). A DPI-blocked provider URL had
     *    no second path at all, so those subscriptions "only work with the VPN on".
     *
     * ## The rule now
     *
     * Both transports are always attempted; only their ORDER depends on the runtime state. When
     * a healthy tunnel exists the tunnel goes first (that is what the user asked for by being
     * connected) and the underlay is the fallback; otherwise the underlay goes first. When the
     * app is not connected at all and every direct path failed, a short-lived Xray instance is
     * started on a known-good profile purely to fetch the link, so a censored subscription URL
     * no longer requires the user to connect manually first.
     *
     * DPI evasion itself (browser UA, jsDelivr mirrors, no-cleartext redirects) still belongs to
     * [DpiAwareFetcher]; "Subscription redirect left HTTPS" is enforced in fetchDirect.
     */
    private fun httpSubscription(url: String): SubscriptionPayload {
        require(isHttpsSubscriptionUrl(url)) {
            "Remote subscriptions must use HTTPS"
        }
        val livePort = liveSocksPortOrZero()
        // MARBLE_SUBSCRIPTION_PLAN_V273 — the tunnel path keeps the response headers now. V145
        // through V272 built this payload from the body alone, so every refresh performed while
        // the VPN was up silently dropped `subscription-userinfo`: the plan's used/total bytes and
        // its expiry came back as zero and the Servers page had nothing to print. The header is on
        // the *response*, not in the body, so the only fix is to stop throwing it away.
        val throughSocks: ((String, String) -> DpiAwareFetcher.Payload)? =
            if (livePort > 0) {
                { candidate, agent ->
                    val response = SocksHttpClient.getTextUrlResponse(
                        livePort,
                        candidate,
                        maxBytes = MAX_SUBSCRIPTION_BYTES,
                        userAgent = agent
                    )
                    DpiAwareFetcher.Payload(
                        text = response.text,
                        userInfo = response.headers[SUBSCRIPTION_USERINFO_HEADER].orEmpty()
                    )
                }
            } else {
                null
            }

        val attempt = runCatching {
            DpiAwareFetcher.fetch(
                url = url,
                maxBytes = MAX_SUBSCRIPTION_BYTES,
                iranActive = iranMode.active,
                allowDirect = true,
                preferSocks = livePort > 0,
                throughSocks = throughSocks
            )
        }
        attempt.getOrNull()?.let { payload ->
            return SubscriptionPayload(payload.text, payload.userInfo)
        }

        val bootstrapped = if (livePort <= 0) fetchThroughTemporaryTunnel(url) else null
        if (bootstrapped != null) return bootstrapped

        throw attempt.exceptionOrNull()
            ?: IllegalStateException("Subscription fetch failed on every transport")
    }

    private fun liveSocksPortOrZero(): Int {
        if (state != "CONNECTED") return 0
        if (!(if (activeCoreEngine == CoreEngine.SINGBOX) singBox.isAlive else xray.isAlive)) return 0
        return activeProxyPort().takeIf { it in 1..65535 } ?: 0
    }

    private fun fetchThroughTemporaryTunnel(url: String): SubscriptionPayload? {
        val candidates = subscriptionBootstrapCandidates()
        if (candidates.isEmpty()) return null
        for (candidate in candidates) {
            var payload: DpiAwareFetcher.Payload? = null
            val started = runCatching {
                xray.temporary(
                    profile = candidate,
                    port = 0,
                    settings = effectiveSettingsFor(candidate),
                    link = LinkEvidence.UNKNOWN
                ) { port ->
                    payload = runCatching {
                        DpiAwareFetcher.fetch(
                            url = url,
                            maxBytes = MAX_SUBSCRIPTION_BYTES,
                            iranActive = iranMode.active,
                            allowDirect = false,
                            preferSocks = true,
                            throughSocks = { linkUrl, agent ->
                                val response = SocksHttpClient.getTextUrlResponse(
                                    port,
                                    linkUrl,
                                    maxBytes = MAX_SUBSCRIPTION_BYTES,
                                    userAgent = agent
                                )
                                DpiAwareFetcher.Payload(
                                    text = response.text,
                                    userInfo = response.headers[SUBSCRIPTION_USERINFO_HEADER].orEmpty()
                                )
                            }
                        )
                    }.getOrNull()
                }
            }.getOrDefault(false)
            val body = payload
            if (started && body != null) {
                diagnostics.event(
                    "SUBSCRIPTION",
                    "bootstrap-tunnel-fetch",
                    "profile" to candidate.id.take(12),
                    "bytes" to body.text.length
                )
                return SubscriptionPayload(body.text, body.userInfo)
            }
        }
        diagnostics.event("SUBSCRIPTION", "bootstrap-tunnel-exhausted", "tried" to candidates.size)
        return null
    }

    private fun subscriptionBootstrapCandidates(): List<ProxyProfile> {
        val ranked = benchmarks
            .asSequence()
            .filter { it.success > 0 && it.latencyMs > 0.0 }
            .sortedByDescending { it.score }
            .mapNotNull { result -> profiles.firstOrNull { it.id == result.profileId } }
            .toList()
        return (listOfNotNull(lastProfile()) + ranked + profiles)
            .distinctBy { it.id }
            .filter { it.host.isNotBlank() }
            .take(3)
    }

    private fun http(url: String): String = httpSubscription(url).text

    private fun parseSubscriptionUserInfo(raw: String): SubscriptionMeta? {
        if (raw.isBlank()) return null

        val values = raw.split(';')
            .mapNotNull { token ->
                val key = token.substringBefore('=', "").trim().lowercase()
                val value = token.substringAfter('=', "").trim().toLongOrNull()
                if (key.isBlank() || value == null) null else key to value
            }
            .toMap()

        if (values.isEmpty()) return null

        val expireSeconds = values["expire"] ?: 0L
        return SubscriptionMeta(
            upload = values["upload"] ?: 0L,
            download = values["download"] ?: 0L,
            total = values["total"] ?: 0L,
            expireAt = if (expireSeconds > 0) expireSeconds * 1000L else 0L
        )
    }

    private fun sha(s: String) = MessageDigest.getInstance("SHA-256")
        .digest(s.toByteArray())
        .joinToString("") { "%02x".format(it) }

    private fun formatBytes(bytes: Long): String = when {
        bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MiB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> String.format(Locale.US, "%.1f KiB", bytes / 1024.0)
        else -> "$bytes B"
    }

    private companion object {
        /**
         * MARBLE_SUBSCRIPTION_PLAN_V273 — the one header name both transports read. The plain
         * HTTP path reads it through [DpiAwareFetcher]; the tunnel path reads it through
         * [SocksHttpClient.getTextUrlResponse], which lowercases every header name — so the key
         * has to be the lowercase spelling in both.
         */
        const val SUBSCRIPTION_USERINFO_HEADER: String = "subscription-userinfo"

        /**
         * MARBLE_IP_IDENTITY_V251 — the IP page's own refresh window and witness budget. Short
         * enough that a network change is noticed, long enough that tapping the tab twice is not
         * two sweeps.
         */
        const val IP_STACK_TTL_MS: Long = 45_000L
        const val IP_PROBE_TIMEOUT_MS: Int = 2_500

        /** MARBLE_SMART_JITTER_V238 — the reducer's candidate and handoff budgets. */
        const val MAX_JITTER_CANDIDATES = 8

        /**
         * A benchmark stores mean latency, not a p95; the estimate widens it instead of
         * pretending the tail does not exist.
         */
        const val P95_ESTIMATE_FACTOR = 1.6

        const val JITTER_SWITCH_REQUEST_TTL_MS = 4_000L

        /** MARBLE_FAILOVER_TRUST_V238 — cooldown and confidence floor for failure-driven switches. */
        const val AUTO_FAILOVER_COOLDOWN_MS = FailoverTrustPolicy.COOLDOWN_MS
        const val AUTO_FAILOVER_MIN_CONFIDENCE = FailoverTrustPolicy.MIN_CONFIDENCE

        const val IRAN_RESCAN_INTERVAL_MS = 10L * 60L * 1000L

        const val MAX_HISTORY_RECORDS = 200

        const val MAX_SUBSCRIPTION_BYTES = 8 * 1024 * 1024

        const val DISCONNECT_WATCHDOG_MS = 6_000L

        const val LOCATION_SESSION_BUDGET = 48

        const val LOCATION_SWEEP_CONCURRENCY = 4

        const val LOCATION_SWEEP_DEADLINE_MS = 90_000L

        const val INSIGHT_FAMILY_BATCH = 12

        const val IP_FAMILY_SCAN_CONCURRENCY = 6

        const val USAGE_TICK_MS = 2_000L
    }
}

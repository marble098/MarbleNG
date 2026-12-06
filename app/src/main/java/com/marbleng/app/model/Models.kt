package com.marbleng.app.model

import com.marbleng.app.core.JitterTruth
import org.json.JSONObject
import kotlin.math.roundToInt
import kotlin.math.roundToLong

data class ProxyProfile(
    val id: String,
    val name: String,
    val scheme: String,
    val raw: String,
    val configJson: String,
    val host: String = "",
    val port: Int = 0,
    val transport: String = "",
    val security: String = "",
    val subscriptionId: String = "manual",
    val subscriptionName: String = "Manual",
    val sourceManaged: Boolean = true
) {
    fun toJson() = JSONObject().apply {
        put("id", id); put("name", name); put("scheme", scheme); put("raw", raw)
        put("configJson", configJson); put("host", host); put("port", port)
        put("transport", transport); put("security", security)
        put("subscriptionId", subscriptionId); put("subscriptionName", subscriptionName)
        put("sourceManaged", sourceManaged)
    }

    companion object {
        fun fromJson(o: JSONObject) = ProxyProfile(
            o.optString("id"), o.optString("name"), o.optString("scheme"), o.optString("raw"), o.optString("configJson"),
            o.optString("host"), o.optInt("port"), o.optString("transport"), o.optString("security"),
            o.optString("subscriptionId", "manual"), o.optString("subscriptionName", "Manual"),
            if (o.has("sourceManaged")) {
                o.optBoolean("sourceManaged", true)
            } else {
                o.optString("subscriptionId", "manual") != "manual"
            }
        )
    }
}

data class Subscription(
    val id: String,
    val name: String,
    val url: String,
    val updatedAt: Long = 0,
    val uploadBytes: Long = 0,
    val downloadBytes: Long = 0,
    val totalBytes: Long = 0,
    val expireAt: Long = 0
) {
    fun toJson() = JSONObject().apply {
        put("id", id); put("name", name); put("url", url); put("updatedAt", updatedAt)
        put("uploadBytes", uploadBytes); put("downloadBytes", downloadBytes)
        put("totalBytes", totalBytes); put("expireAt", expireAt)
    }

    companion object {
        fun fromJson(o: JSONObject) = Subscription(
            o.optString("id"), o.optString("name"), o.optString("url"), o.optLong("updatedAt"),
            o.optLong("uploadBytes"), o.optLong("downloadBytes"), o.optLong("totalBytes"), o.optLong("expireAt")
        )
    }
}

data class BenchmarkResult(
    val profileId: String,
    val name: String,
    val success: Int,
    val latencyMs: Double,
    val bytesPerSecond: Double,
    val score: Double,
    val udpSuccess: Int = 0,
    val interactiveScore: Double = 0.0,
    val streamingScore: Double = 0.0,
    val stabilityScore: Double = 0.0,
    val resilienceScore: Double = 0.0,
    val usedMux: Boolean = false,
    val probeKind: String = "TUNNEL",
    val jitterMs: Double = 0.0,
    val warmupMs: Double = 0.0,
    val sampleCount: Int = 0,
    val p90LatencyMs: Double = 0.0,
    val p95LatencyMs: Double = 0.0,
    val medianJitterMs: Double = 0.0,
    val p95JitterMs: Double = 0.0,
    val madLatencyMs: Double = 0.0,
    val lossPercent: Double = 0.0,
    val spikePercent: Double = 0.0,
    val loadedLatencyMs: Double = 0.0,
    val failureReason: String = "",
    /**
     * MARBLE_JITTER_WINDOW_V286 — how many adjacent RTT deltas produced [jitterMs], or -1 when the
     * benchmark predates the field (a row read from disk written by V285 or earlier).
     *
     * A reader that wants to know whether a jitter is publishable must compare *deltas* with
     * [JitterTruth.BENCHMARK_MIN_DELTAS]; comparing sample counts was one sample short by
     * construction, which is why the Home tile and the Servers row disagreed about the same
     * benchmark.
     */
    val jitterDeltas: Int = -1,
    val tcpHandshakeSuccessRatio: Double = 0.0,
    val handshakeAttempts: Int = 0,
    val measuredAtMs: Long = 0L
) {
    fun toJson() = JSONObject().apply {
        put("profileId", profileId)
        put("name", name)
        put("success", success)
        put("latencyMs", latencyMs)
        put("bytesPerSecond", bytesPerSecond)
        put("score", score)
        put("udpSuccess", udpSuccess)
        put("interactiveScore", interactiveScore)
        put("streamingScore", streamingScore)
        put("stabilityScore", stabilityScore)
        put("resilienceScore", resilienceScore)
        put("usedMux", usedMux)
        put("probeKind", probeKind)
        put("jitterMs", jitterMs)
        put("warmupMs", warmupMs)
        put("sampleCount", sampleCount)
        put("p90LatencyMs", p90LatencyMs)
        put("p95LatencyMs", p95LatencyMs)
        put("medianJitterMs", medianJitterMs)
        put("p95JitterMs", p95JitterMs)
        put("madLatencyMs", madLatencyMs)
        put("lossPercent", lossPercent)
        put("spikePercent", spikePercent)
        put("loadedLatencyMs", loadedLatencyMs)
        put("failureReason", failureReason)
        put("jitterDeltas", jitterDeltas)
        put("tcpHandshakeSuccessRatio", tcpHandshakeSuccessRatio)
        put("handshakeAttempts", handshakeAttempts)
        put("measuredAtMs", measuredAtMs)
    }

    companion object {
        fun fromJson(o: JSONObject) = BenchmarkResult(
            profileId = o.optString("profileId"),
            name = o.optString("name"),
            success = o.optInt("success"),
            latencyMs = o.optDouble("latencyMs"),
            bytesPerSecond = o.optDouble("bytesPerSecond"),
            score = o.optDouble("score"),
            udpSuccess = o.optInt("udpSuccess"),
            interactiveScore = o.optDouble("interactiveScore"),
            streamingScore = o.optDouble("streamingScore"),
            stabilityScore = o.optDouble("stabilityScore"),
            resilienceScore = o.optDouble("resilienceScore"),
            usedMux = o.optBoolean("usedMux"),
            probeKind = o.optString("probeKind").takeIf { it.isNotBlank() } ?: "TUNNEL",
            jitterMs = o.optDouble("jitterMs"),
            warmupMs = o.optDouble("warmupMs"),
            sampleCount = o.optInt("sampleCount"),
            p90LatencyMs = o.optDouble("p90LatencyMs"),
            p95LatencyMs = o.optDouble("p95LatencyMs"),
            medianJitterMs = o.optDouble("medianJitterMs"),
            p95JitterMs = o.optDouble("p95JitterMs"),
            madLatencyMs = o.optDouble("madLatencyMs"),
            lossPercent = o.optDouble("lossPercent"),
            spikePercent = o.optDouble("spikePercent"),
            loadedLatencyMs = o.optDouble("loadedLatencyMs"),
            failureReason = o.optString("failureReason"),
            jitterDeltas = if (o.has("jitterDeltas")) o.optInt("jitterDeltas", -1) else -1,
            tcpHandshakeSuccessRatio = o.optDouble("tcpHandshakeSuccessRatio"),
            handshakeAttempts = o.optInt("handshakeAttempts"),
            measuredAtMs = o.optLong("measuredAtMs")
        )
    }
}

data class ConnectionRecord(val profileId: String, val name: String, val at: Long, val reason: String)

data class UsageSessionRecord(
    val profileId: String,
    val name: String,
    val startedAtMs: Long,
    val endedAtMs: Long,
    val bytes: Long
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("profileId", profileId)
        put("name", name)
        put("startedAt", startedAtMs)
        put("endedAt", endedAtMs)
        put("bytes", bytes)
    }

    companion object {
        fun fromJson(o: JSONObject) = UsageSessionRecord(
            o.optString("profileId"),
            o.optString("name"),
            o.optLong("startedAt"),
            o.optLong("endedAt"),
            o.optLong("bytes")
        )
    }
}

enum class BenchMode { RELIABLE, BALANCED, FAST, TURBO, CUSTOM }
enum class ConnectionMode { FULL_TUN, LOCAL_PROXY }
enum class RoutingMode { PROXY_ALL, BYPASS_PRIVATE, GEO_DIRECT, CUSTOM }

/**
 * MARBLE_PLAIN_VOICE_V246 — a rule kind is a word on a chip, not a constant in a log.
 *
 * The routing page printed [name] into the row title and the match picker, so a person read
 * "GEOSITE: category-ads-all" and was asked to decode the storage format of the enum. [label] is
 * what the screen shows; [name] stays exactly as it was, because it is what gets persisted.
 */
enum class RoutingRuleKind(val label: String) {
    GEOSITE("Site"),
    GEOIP("Country IP"),
    DOMAIN("Domain"),
    IP("IP"),
    PORT("Port")
}
/** MARBLE_PLAIN_V246 — the tri-state of a rule, printed as a badge instead of as a constant. */
enum class RoutingOutbound(val label: String) {
    PROXY("Tunnel"),
    DIRECT("Direct"),
    BLOCK("Blocked")
}

data class RoutingRule(
    val id: String,
    val enabled: Boolean = true,
    val kind: RoutingRuleKind,
    val matcher: String,
    val outbound: RoutingOutbound,
    val remark: String = "",
    val network: String = "",
    val protocol: String = "",
    val port: String = ""
) {
    fun toJson() = JSONObject().apply {
        put("id", id)
        put("enabled", enabled)
        put("kind", kind.name)
        put("matcher", matcher)
        put("outbound", outbound.name)
        put("remark", remark)
        if (network.isNotBlank()) put("network", network)
        if (protocol.isNotBlank()) put("protocol", protocol)
        if (port.isNotBlank()) put("port", port)
    }

    companion object {
        fun fromJson(o: JSONObject) = RoutingRule(
            id = o.optString("id").ifBlank { java.util.UUID.randomUUID().toString().take(12) },
            enabled = o.optBoolean("enabled", true),
            kind = runCatching { RoutingRuleKind.valueOf(o.optString("kind", "DOMAIN")) }
                .getOrDefault(RoutingRuleKind.DOMAIN),
            matcher = o.optString("matcher"),
            outbound = runCatching { RoutingOutbound.valueOf(o.optString("outbound", "PROXY")) }
                .getOrDefault(RoutingOutbound.PROXY),
            remark = o.optString("remark"),
            network = o.optString("network"),
            protocol = o.optString("protocol"),
            port = o.optString("port")
        )
    }
}

data class GeoAssetSource(
    val id: String,
    val label: String,
    val geoIpUrl: String,
    val geoSiteUrl: String,
    val geoIpMirror: String = "",
    val geoSiteMirror: String = ""
)
enum class SplitTunnelMode { ALL_APPS, ONLY_SELECTED, BYPASS_SELECTED }
enum class WorkloadProfile { AUTO, INTERACTIVE, STREAMING, STABILITY, STEALTH }
enum class NodeSortMode { DEFAULT, PING, SCORE, NAME, PROTOCOL, SOURCE, COUNTRY }

enum class ServerLayout(val id: String) {
    ROW("row"),

    GRID("grid");

    companion object {
        val DEFAULT: ServerLayout get() = ROW
    }
}

fun parseServerLayout(raw: String): ServerLayout =
    ServerLayout.entries.firstOrNull { it.id.equals(raw.trim(), ignoreCase = true) }
        ?: when (raw.trim().lowercase()) {
            "list", "rows", "linear" -> ServerLayout.ROW
            "tiles", "box", "boxes", "compact", "card", "cards" -> ServerLayout.GRID
            else -> ServerLayout.DEFAULT
        }

enum class HomePingAction(val id: String) {
    ROUTE("route"),
    GROUP("group"),
    LIBRARY("library"),
    TESTS("tests");

    companion object {
        val DEFAULT: HomePingAction get() = ROUTE
    }
}

fun parseHomePingAction(raw: String): HomePingAction =
    HomePingAction.entries.firstOrNull { it.id.equals(raw.trim(), ignoreCase = true) }
        ?: when (raw.trim().lowercase()) {
            "node", "server", "route", "live", "current", "single" -> HomePingAction.ROUTE
            "group", "subscription", "source", "batch" -> HomePingAction.GROUP
            "all", "library", "everything", "sweep" -> HomePingAction.LIBRARY
            "tests", "test", "settings", "open" -> HomePingAction.TESTS
            else -> HomePingAction.DEFAULT
        }

enum class GeoPrecision(val id: String) {
    STANDARD("standard"),
    ENHANCED("enhanced"),
    MAXIMUM("maximum");

    companion object {
        val DEFAULT: GeoPrecision get() = ENHANCED
    }
}

fun parseGeoPrecision(raw: String): GeoPrecision =
    GeoPrecision.entries.firstOrNull { it.id.equals(raw.trim(), ignoreCase = true) }
        ?: when (raw.trim().lowercase()) {
            "off", "none", "basic", "geo", "tags" -> GeoPrecision.STANDARD
            "high", "max", "strict", "aggressive", "keyword" -> GeoPrecision.MAXIMUM
            "normal", "balanced", "default", "curated" -> GeoPrecision.ENHANCED
            else -> GeoPrecision.DEFAULT
        }

object XrayLogLevels {
    val ALL: List<String> = listOf("none", "error", "warning", "info", "debug")

    fun parse(raw: String): String =
        ALL.firstOrNull { it.equals(raw.trim(), ignoreCase = true) } ?: "error"
}

object SingBoxLogLevels {
    val ALL: List<String> = listOf("trace", "debug", "info", "warn", "error", "fatal", "panic")

    fun parse(raw: String): String =
        ALL.firstOrNull { it.equals(raw.trim(), ignoreCase = true) } ?: "warn"
}

object XrayDomainStrategies {
    val ALL: List<String> = listOf(
        "AsIs", "UseIP", "UseIPv4", "UseIPv6", "ForceIP", "ForceIPv4", "ForceIPv6"
    )

    fun parse(raw: String): String =
        ALL.firstOrNull { it.equals(raw.trim(), ignoreCase = true) } ?: "AsIs"
}

object SingBoxMuxProtocols {
    val ALL: List<String> = listOf("h2mux", "smux", "yamux")

    fun parse(raw: String): String =
        ALL.firstOrNull { it.equals(raw.trim(), ignoreCase = true) } ?: "h2mux"
}

object XrayMuxUdp443Modes {
    val ALL: List<String> = listOf("skip", "allow", "reject")

    fun parse(raw: String): String =
        ALL.firstOrNull { it.equals(raw.trim(), ignoreCase = true) } ?: "skip"
}

enum class HomeStyle(val id: String) {
    IOS_SLIDER("ios_slider"),

    IOS_FLOATING("ios_floating"),

    IOS_EMBOSSED("ios_embossed"),

    IOS_MODULAR("ios_modular"),

    ROUTE_ATELIER("route_atelier");

    companion object {
        val DEFAULT: HomeStyle get() = ROUTE_ATELIER
    }
}

enum class ModularCardSize(val id: String) {
    COMPACT("compact"),
    COMFORTABLE("comfortable"),
    SPACIOUS("spacious")
}

fun parseModularCardSize(raw: String): ModularCardSize = when (raw.trim().lowercase()) {
    "compact" -> ModularCardSize.COMPACT
    "spacious" -> ModularCardSize.SPACIOUS
    else -> ModularCardSize.COMFORTABLE
}

fun parseHomeStyle(raw: String): HomeStyle = when (raw.trim().lowercase()) {
    "ios_slider", "slider", "theme_1", "pro" -> HomeStyle.IOS_SLIDER
    "ios_floating", "floating", "theme_2", "cosmic_orbit" -> HomeStyle.IOS_FLOATING
    "ios_embossed", "embossed", "circle", "theme_3", "cosmic_immersion" -> HomeStyle.IOS_EMBOSSED
    "ios_modular", "modular", "custom", "theme_4" -> HomeStyle.IOS_MODULAR
    "route_atelier", "route", "atelier", "theme_5" -> HomeStyle.ROUTE_ATELIER

    else -> HomeStyle.DEFAULT
}

object TextScale {
    // MARBLE_UI_CUSTOM_SIZE_V220 — the ladder is finer and wider than V215's four rungs: presets
    // every 10 % from 80 % to 140 %, plus a 5 % slider in Settings for anything between.
    // MARBLE_CALM_DEFAULT_TEXT_V253 — the default is now the smallest rung: a new install opens on
    // a quiet, compact interface and the user grows the text only if they want to. Every value is
    // still clamped, so installs that already stored a size keep working untouched.
    const val MIN_PERCENT = 80
    const val DEFAULT_PERCENT = MIN_PERCENT
    const val MAX_PERCENT = 140
    const val SLIDER_STEP_PERCENT = 5
    val STEPS: List<Int> = listOf(80, 90, 100, 110, 120, 130, 140)

    fun clamp(percent: Int): Int = percent.coerceIn(MIN_PERCENT, MAX_PERCENT)

    fun snapped(percent: Int): Int {
        val clamped = clamp(percent)
        val steps = ((clamped - MIN_PERCENT + SLIDER_STEP_PERCENT / 2) / SLIDER_STEP_PERCENT)
        return (MIN_PERCENT + steps * SLIDER_STEP_PERCENT).coerceIn(MIN_PERCENT, MAX_PERCENT)
    }

    fun factor(percent: Int): Float = clamp(percent) / 100f
}

enum class AppLanguage(val id: String) {
    SYSTEM("system"),
    ENGLISH("en"),
    PERSIAN("fa")
}

fun parseAppLanguage(raw: String): AppLanguage =
    AppLanguage.entries.firstOrNull { it.id.equals(raw.trim(), ignoreCase = true) }
        ?: AppLanguage.SYSTEM

/**
 * MARBLE_APP_BEHAVIOR_GROUP_V238 — six independent app-behavior switches grouped into one
 * [AppSettings] constructor axis. The settings record sat at the JVM's hard limit of 255
 * argument slots per method (`copy$default` had reached 257), which does not even load;
 * readers keep their old names through accessors on [AppSettings], so only writers changed.
 */
data class AppBehaviorPrefs(
    val probeSpeedTest: Boolean = false,
    val iranDeepProbeEnabled: Boolean = true,
    val accentTheme: String = FlatAccent.DEFAULT.id,
    val dynamicColor: Boolean = true,
    val warmupOnLaunch: Boolean = true,
    val censorshipAutoApply: Boolean = false,
    val debugModeEnabled: Boolean = false,
    /**
     * MARBLE_PALETTE_STUDIO_V258 — the whole-scheme colour theme. Grouped here rather than added
     * to [AppSettings]' own constructor because that record already sits against the JVM's
     * 255-slot method limit; a behaviour axis is exactly what this class exists for.
     */
    val themePalette: String = MarblePalette.CLASSIC.id
)

/**
 * MARBLE_SMART_JITTER_V238 — the Smart Jitter Reducer's settings, one constructor axis of
 * [AppSettings] so the settings record stays under the JVM's 255-argument method limit.
 */
data class SmartJitterSettings(
    val mode: String = JitterSmartMode.OFF.id,
    val probeHost: String = SmartJitterDefaultsKeys.PROBE_HOST_DEFAULT,
    val probeIntervalSec: Int = SmartJitterDefaultsKeys.INTERVAL_SEC_DEFAULT,
    val switchImprovePercent: Int = SmartJitterDefaultsKeys.IMPROVE_PERCENT_DEFAULT,
    val switchCooldownSec: Int = SmartJitterDefaultsKeys.COOLDOWN_SEC_DEFAULT,
    val minSamples: Int = SmartJitterDefaultsKeys.MIN_SAMPLES_DEFAULT,
    val autoTunerEnabled: Boolean = false,
    val tunerMtu: Int = 0
)

/** MARBLE_SMART_JITTER_V238 — the reducer's persisted mode id (mirrors jitter.JitterMode). */
enum class JitterSmartMode(val id: String, val label: String) {
    OFF("off", "Off"),
    BALANCED("balanced", "Balanced"),
    AGGRESSIVE("aggressive", "Aggressive (calls & games)");

    companion object {
        val DEFAULT: JitterSmartMode get() = OFF

        fun fromId(raw: String?): JitterSmartMode =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: DEFAULT
    }
}

/** The persisted mode id as the typed enum, defaulting to OFF on any unknown value. */
val AppSettings.jitterSmartModeEnum: JitterSmartMode
    get() = JitterSmartMode.fromId(jitterSmartMode)

enum class AppFont(val id: String, val label: String) {
    VAZIR("vazir", "Vazir"),
    SYSTEM("system", "System"),
    GOOGLE_SANS("google_sans", "Google Sans"),
    TIMES_NEW_ROMAN("times_new_roman", "Times New Roman");

    companion object {
        val DEFAULT: AppFont get() = GOOGLE_SANS
    }
}

fun parseAppFont(raw: String): AppFont =
    AppFont.entries.firstOrNull { it.id.equals(raw.trim(), ignoreCase = true) }
        ?: AppFont.DEFAULT

enum class ConnectButtonStyle(val id: String) {
    ROUND("round"),
    SLIDE("slide"),
    CLASSIC("classic"),
    STREAM("stream"),
    FLOATING("floating")
}

fun parseConnectButtonStyle(raw: String): ConnectButtonStyle =
    ConnectButtonStyle.entries.firstOrNull { it.id.equals(raw.trim(), ignoreCase = true) }
        ?: when (raw.trim().uppercase()) {
            "SLIDER" -> ConnectButtonStyle.SLIDE
            "EMBOSSED" -> ConnectButtonStyle.ROUND
            else -> ConnectButtonStyle.ROUND
        }

enum class DarkOutlineStyle(val id: String) {
    SUBTLE("subtle"),
    BOLD("bold"),
    COLORED("colored"),
    HIDDEN("hidden")
}

fun parseDarkOutlineStyle(raw: String): DarkOutlineStyle =
    DarkOutlineStyle.entries.firstOrNull { it.id.equals(raw.trim(), ignoreCase = true) }
        ?: DarkOutlineStyle.SUBTLE

// MARBLE_FLAT_ACCENT_V221 — the product's accent is a choice, not a constant.
//
// Every colour the interface painted in "Marble blue" was one accent wearing one hue: the selected
// tab, the connected ring, the slider's trail, a selected server's rim. V221 lifts that single hue
// into a named palette the user owns. OCEAN is byte-identical to the V220 brand blue, so an install
// that never opens the new page keeps the face it had; every other value re-tints the same roles
// through AetherFlowTheme's accent pass, which is why one setting reaches every page at once.
enum class FlatAccent(val id: String, val label: String) {
    OCEAN("ocean", "Ocean"),
    VIOLET("violet", "Violet"),
    EMERALD("emerald", "Emerald"),
    AMBER("amber", "Amber"),
    ROSE("rose", "Rose"),
    GRAPHITE("graphite", "Graphite"),

    // MARBLE_HOME_STUDIO_V249 — three more seeds, because "pick a colour" that stops at six is a
    // menu, not a choice. Each one is a hue the first six do not cover (cyan, magenta, olive) and
    // each paints a *distinct* primary in both modes, so no two swatches can look like the same
    // theme with a different name.
    SKY("sky", "Sky"),
    PLUM("plum", "Plum"),
    MOSS("moss", "Moss");

    companion object {
        val DEFAULT: FlatAccent get() = OCEAN
    }
}

fun parseFlatAccent(raw: String): FlatAccent =
    FlatAccent.entries.firstOrNull { it.id.equals(raw.trim(), ignoreCase = true) }
        ?: when (raw.trim().lowercase()) {
            "blue", "azure", "cyan", "default" -> FlatAccent.OCEAN
            "purple", "amethyst", "indigo" -> FlatAccent.VIOLET
            "green", "mint", "teal" -> FlatAccent.EMERALD
            "gold", "yellow", "orange" -> FlatAccent.AMBER
            "pink", "red", "crimson" -> FlatAccent.ROSE
            "gray", "grey", "mono", "slate" -> FlatAccent.GRAPHITE
            "aqua", "turquoise", "ice", "sky blue" -> FlatAccent.SKY
            "magenta", "fuchsia", "orchid", "berry" -> FlatAccent.PLUM
            "olive", "lime", "khaki", "moss green" -> FlatAccent.MOSS
            else -> FlatAccent.DEFAULT
        }

/**
 * MARBLE_PALETTE_STUDIO_V258 — whole-app colour themes, not just another accent.
 *
 * [FlatAccent] seeds **one** ramp (primary) on a fixed neutral surface ladder, which is why every
 * accent still reads as the same app in a different blue. A palette is a different question: it
 * replaces the *whole* scheme — primary, secondary, tertiary, the four container tones and the
 * surface ladder — so a phone on [AURORA] and a phone on [EMBER] do not look like two settings of
 * one theme, they look like two designed products.
 *
 * [CLASSIC] is the default and means "the accent you chose, on the neutral ladder", i.e. the
 * behaviour of every build before this one. Picking a palette deliberately outranks both the accent
 * swatch and the wallpaper palette: a person who just chose Aurora is not asking the wallpaper to
 * overrule them. Switching back to Classic returns the accent and dynamic colour to control.
 */
enum class MarblePalette(val id: String, val label: String, val hint: String) {
    CLASSIC(
        id = "classic",
        label = "Marble Classic",
        hint = "Your accent colour on the neutral surface ladder"
    ),
    AURORA(
        id = "aurora",
        label = "Aurora",
        hint = "Arctic teal melting into violet — cool, luminous, quiet"
    ),
    EMBER(
        id = "ember",
        label = "Ember",
        hint = "Sunset coral and deep plum — warm, confident, dramatic"
    ),
    PRISM(
        id = "prism",
        label = "Neon Prism",
        hint = "Electric magenta and acid lime on near-black glass"
    );

    companion object {
        val DEFAULT: MarblePalette get() = CLASSIC

        /** Every palette that owns the whole scheme — i.e. everything except the accent-seeded default. */
        val brokenOut: List<MarblePalette> get() = entries.filter { it != CLASSIC }

        /**
         * A stored id, a hand-edited preference and a restored backup all arrive here. An unknown
         * value resolves to [CLASSIC], never to a half-applied theme.
         */
        fun fromId(raw: String?): MarblePalette {
            val value = raw?.trim().orEmpty()
            return entries.firstOrNull { it.id.equals(value, ignoreCase = true) }
                ?: when (value.lowercase()) {
                    "teal", "northern", "northern lights" -> AURORA
                    "sunset", "dusk", "fire" -> EMBER
                    "neon", "vapor", "cyber" -> PRISM
                    else -> DEFAULT
                }
        }
    }
}

fun parseMarblePalette(raw: String): MarblePalette = MarblePalette.fromId(raw)

// MARBLE_CORE_POWER_V221 — one dial for the whole tuning surface.
//
// The product had twenty expert knobs and no answer to "make it faster". A profile is that answer:
// it projects the device's own core count and memory onto the settings the two cores actually read
// (multiplexing, TCP fast open, socket buffers, measurement concurrency) without touching anything
// that changes identity, DNS fail-closed behaviour or route selection.
enum class PowerProfile(val id: String, val label: String) {
    EFFICIENT("efficient", "Efficient"),
    BALANCED("balanced", "Balanced"),
    TURBO("turbo", "Turbo"),
    EXTREME("extreme", "Extreme");

    companion object {
        val DEFAULT: PowerProfile get() = BALANCED
    }
}

fun parsePowerProfile(raw: String): PowerProfile =
    PowerProfile.entries.firstOrNull { it.id.equals(raw.trim(), ignoreCase = true) }
        ?: when (raw.trim().lowercase()) {
            "battery", "saver", "low", "eco" -> PowerProfile.EFFICIENT
            "normal", "default", "auto" -> PowerProfile.BALANCED
            "fast", "boost" -> PowerProfile.TURBO
            "max", "beast", "insane" -> PowerProfile.EXTREME
            else -> PowerProfile.DEFAULT
        }

// MARBLE_CENSORSHIP_LAB_V221 — how the TLS handshake is broken up.
//
// The pinned extended core fragments TLS in two ways, and they are not equivalent: `record_fragment`
// splits the ClientHello across several TLS records (cheap, first choice), while `fragment` splits
// the raw handshake across TCP segments with a fallback delay (heavier, for a name that is already
// known to be blocked). Both are client-side and need no root; the fork's `spoof` does need raw
// sockets, so the product never emits it.
enum class FragmentStrategy(val id: String, val label: String) {
    OFF("off", "Off"),
    AUTO("auto", "Automatic"),
    RECORD("record", "TLS records"),
    FULL("full", "Full handshake");

    companion object {
        val DEFAULT: FragmentStrategy get() = AUTO
    }
}

fun parseFragmentStrategy(raw: String): FragmentStrategy =
    FragmentStrategy.entries.firstOrNull { it.id.equals(raw.trim(), ignoreCase = true) }
        ?: when (raw.trim().lowercase()) {
            "none", "disabled", "false" -> FragmentStrategy.OFF
            "record_fragment", "records", "sni" -> FragmentStrategy.RECORD
            "fragment", "tls", "aggressive" -> FragmentStrategy.FULL
            else -> FragmentStrategy.DEFAULT
        }

enum class ConnectionPingState { IDLE, MEASURING, MEASURED, FAILED }

enum class ProbeState { IDLE, QUEUED, TESTING }

enum class ProbeMethod {
    REAL_DELAY,

    TCP_PING,

    URL_TEST;

    fun isEndpointLevel(): Boolean = this == TCP_PING
}

object DelayTest {
    const val URL = "https://www.gstatic.com/generate_204"

    const val URL_SECONDARY = "https://cp.cloudflare.com/generate_204"
    const val URL_TERTIARY = "https://detectportal.firefox.com/success.txt"

    const val TCP_GATE_TIMEOUT_MS = 1_000

    fun url(configured: String): String =
        configured.trim().takeIf {
            it.startsWith("http://", ignoreCase = true) ||
                it.startsWith("https://", ignoreCase = true)
        }?.let { candidate ->

            runCatching {
                val parsed = java.net.URI(candidate)
                require(parsed.host.orEmpty().isNotBlank())
                require(parsed.scheme.equals("http", true) || parsed.scheme.equals("https", true))
                candidate
            }.getOrNull()
        } ?: URL

    fun candidates(configured: String): List<String> = buildList {
        add(url(configured))
        add(URL_SECONDARY)
        add(URL_TERTIARY)
    }.distinct()
}

object PingBudget {
    const val TIMEOUT_MIN_SEC = 1
    const val TIMEOUT_MAX_SEC = 30
    const val SAMPLES_MIN = 1
    const val SAMPLES_MAX = 10
    const val CONCURRENCY_MIN = 1
    const val CONCURRENCY_MAX = 64

    const val SAMPLE_SPACING_MS = 60L

    val TIMEOUT_CHOICES = listOf(2, 3, 5, 10, 15)

    val SAMPLE_CHOICES = listOf(1, 2, 3, 5, 8)

    val CONCURRENCY_CHOICES = listOf(1, 2, 3, 4, 6, 8, 10, 12, 13, 16, 20, 24, 32, 48, 64)

    fun timeoutSec(value: Int): Int = value.coerceIn(TIMEOUT_MIN_SEC, TIMEOUT_MAX_SEC)

    fun samples(value: Int): Int = value.coerceIn(SAMPLES_MIN, SAMPLES_MAX)

    /**
     * MARBLE_JITTER_WINDOW_V286 — how many samples a probe that promises a jitter has to collect.
     *
     * V285 made jitter one honest statistic ([JitterTruth]) but left the *collection* untouched, and
     * the two disagreed. A probe drops the cold head of its sample list, so `n` collected samples
     * left `n − 1` warm readings, which carry `n − 2` adjacent deltas — and
     * [JitterTruth.BENCHMARK_MIN_DELTAS] = 3 of those is the smallest chain that may publish a
     * number. Two samples, the V285 floor, could therefore never publish: every "Test all" row
     * carried `jitterMs = -1` and both the Servers list and Home printed a dash however often the
     * library was measured.
     *
     * [JITTER_SAMPLE_FLOOR] is that arithmetic written down once: one cold sample + one sample to
     * close the first delta pair + [JitterTruth.BENCHMARK_MIN_DELTAS] deltas. The ceiling is the
     * `tunnelRttBatch` socket bound (a batch reuses one handshake and refuses more than eight
     * requests), so a hostile settings blob cannot ask for a batch that cannot exist.
     */
    val JITTER_SAMPLE_FLOOR: Int = JitterTruth.BENCHMARK_MIN_DELTAS + 2

    fun jitterSamples(value: Int): Int =
        maxOf(JitterTruth.BENCHMARK_MIN_DELTAS + 2, samples(value)).coerceAtMost(JITTER_SAMPLE_CEILING)

    /** The largest batch a real-delay batch can carry ([SocksHttpClient.tunnelRttBatch]). */
    const val JITTER_SAMPLE_CEILING: Int = 8

    fun concurrency(value: Int): Int = value.coerceIn(CONCURRENCY_MIN, CONCURRENCY_MAX)

    fun perServerBudgetMs(timeoutSec: Int, samples: Int, spacingMs: Long): Long {
        val perSample = timeoutSec(timeoutSec) * 1_000L
        val rounds = samples(samples)
        return perSample * rounds + spacingMs.coerceIn(0L, 5_000L) * (rounds - 1) + 750L
    }

    fun perServerBudgetMs(timeoutSec: Int, samples: Int): Long =
        perServerBudgetMs(timeoutSec, samples, SAMPLE_SPACING_MS)
}

enum class PingParallelMode(val id: String) {
    AUTO("auto"),
    MANUAL("manual");

    companion object {
        val DEFAULT: PingParallelMode get() = AUTO
    }
}

fun parsePingParallelMode(raw: String): PingParallelMode =
    PingParallelMode.entries.firstOrNull { it.id.equals(raw.trim(), ignoreCase = true) }
        ?: when (raw.trim().uppercase()) {
            "DEVICE", "CPU", "DETECT", "AUTO_DETECT" -> PingParallelMode.AUTO
            "FIXED", "USER", "CUSTOM", "CHIP" -> PingParallelMode.MANUAL
            else -> PingParallelMode.DEFAULT
        }

enum class PingDeviceClass(val id: String) {
    MODEST("modest"),
    STANDARD("standard"),
    CAPABLE("capable"),
    STRONG("strong");

    companion object {
        val DEFAULT: PingDeviceClass get() = STANDARD
    }
}

object PingParallel {
    const val MIN = PingBudget.CONCURRENCY_MIN
    const val MAX = PingBudget.CONCURRENCY_MAX

    const val CORES_FLOOR = 1

    const val CORES_CEILING = 16

    const val MEM_LOW_MB = 1_536L
    const val MEM_MID_MB = 3_072L
    const val MEM_HIGH_MB = 6_144L

    const val FALLBACK = 8

    fun deviceClass(cores: Int, memoryMb: Long): PingDeviceClass {
        val byCores = when (cores.coerceIn(CORES_FLOOR, 64)) {
            1 -> PingDeviceClass.MODEST
            2, 3 -> PingDeviceClass.STANDARD
            4, 5 -> PingDeviceClass.CAPABLE
            else -> PingDeviceClass.STRONG
        }
        val demote = memoryMb in 1..MEM_LOW_MB
        return if (demote) {
            when (byCores) {
                PingDeviceClass.STRONG -> PingDeviceClass.CAPABLE
                PingDeviceClass.CAPABLE -> PingDeviceClass.STANDARD
                else -> PingDeviceClass.MODEST
            }
        } else {
            byCores
        }
    }

    fun recommend(cores: Int, memoryMb: Long, method: ProbeMethod): Int {
        val c = cores.coerceIn(CORES_FLOOR, 64)
        val base = when (deviceClass(c, memoryMb)) {
            PingDeviceClass.MODEST -> if (c <= 1) 2 else 3
            PingDeviceClass.STANDARD -> if (c <= 2) 4 else 6
            PingDeviceClass.CAPABLE -> if (c <= 5) 10 else 12
            PingDeviceClass.STRONG -> if (c < CORES_CEILING) 16 else 20
        }

        val byMethod = if (method == ProbeMethod.REAL_DELAY) (base * 2) / 3 else base
        return byMethod.coerceIn(MIN, MAX)
    }

    fun resolve(
        settings: AppSettings,
        cores: Int,
        memoryMb: Long,
        method: ProbeMethod = settings.probeMethod
    ): Int = when (settings.pingParallelMode) {
        PingParallelMode.AUTO -> recommend(cores, memoryMb, method)
        PingParallelMode.MANUAL -> PingBudget.concurrency(settings.pingConcurrency)
    }

    fun autoFor(settings: AppSettings, cores: Int, memoryMb: Long): Int =
        recommend(cores, memoryMb, settings.probeMethod)

    fun describe(cores: Int, memoryMb: Long, method: ProbeMethod): String {
        val coresText = if (cores <= 1) "1 core" else "$cores cores"
        val memText = when {
            memoryMb <= 0L -> "memory unknown"
            memoryMb >= 1_024L -> "${(memoryMb / 1_024L).coerceAtLeast(1L)} GB RAM"
            else -> "$memoryMb MB RAM"
        }
        return "$coresText • $memText • ${recommend(cores, memoryMb, method)} at once"
    }
}

object PingSpeed {
    const val MIN_PERCENT = 50
    const val MAX_PERCENT = 200
    const val DEFAULT_PERCENT = 100
    const val STEP_PERCENT = 5

    const val DEFAULT_FACTOR = 1.5

    const val SLOW_PERCENT = 95

    const val FAST_PERCENT = 150

    fun percent(value: Int): Int = value.coerceIn(MIN_PERCENT, MAX_PERCENT)

    fun stepped(rawPercent: Double): Int =
        percent(((rawPercent / STEP_PERCENT).roundToInt()) * STEP_PERCENT)

    fun factor(custom: Boolean, dialPercent: Int): Double =
        if (!custom) DEFAULT_FACTOR else percent(dialPercent) / 100.0

    fun label(custom: Boolean, dialPercent: Int): String =
        if (!custom) {
            "Default"
        } else {
            when (val p = percent(dialPercent)) {
                in Int.MIN_VALUE until SLOW_PERCENT -> "Slow"
                in SLOW_PERCENT..FAST_PERCENT -> if (p == DEFAULT_PERCENT) "Classic" else "Standard"
                else -> "Fast"
            }
        }
}

fun AppSettings.pingTimeoutMs(): Int = PingBudget.timeoutSec(pingTimeoutSec) * 1_000

fun AppSettings.pingSampleCount(): Int = PingBudget.samples(pingSamples)

fun AppSettings.pingSpeedFactor(): Double = PingSpeed.factor(pingSpeedCustom, pingSpeedPercent)

fun AppSettings.pingWorkers(): Int =
    PingBudget.concurrency((pingConcurrency * pingSpeedFactor()).roundToInt())

fun AppSettings.pingWorkers(cores: Int, memoryMb: Long, method: ProbeMethod = probeMethod): Int =
    PingBudget.concurrency(
        (PingParallel.resolve(this, cores, memoryMb, method) * pingSpeedFactor()).roundToInt()
    )

fun AppSettings.pingSampleSpacingMs(): Long =
    (PingBudget.SAMPLE_SPACING_MS / pingSpeedFactor()).roundToLong().coerceIn(20L, 300L)

/**
 * MARBLE_FLOATING_DOCK_V258 — the dock has one presentation, so it is no longer a preference.
 *
 * V232 stored `<size>|<presentation>` and let the dock editor flip that second word between
 * attached and floating. The attached bar is gone, and with it the setting: the preference is now
 * the rung alone. A string written by an older build still parses, because [parseDockSize] takes
 * everything before the separator and ignores the rest — the size survives, the retired word does
 * not.
 */
fun encodeDockPreference(size: DockSize): String = size.id

enum class DockSize(val id: String) {
    SMALL("small"),
    MEDIUM("medium"),
    LARGE("large")
}

fun parseDockSize(raw: String): DockSize {
    val sizeId = raw.substringBefore('|').trim()
    return DockSize.entries.firstOrNull { it.id.equals(sizeId, ignoreCase = true) }
        ?: when (sizeId.uppercase()) {
            "COMPACT" -> DockSize.SMALL
            "SPACIOUS", "BIG" -> DockSize.LARGE
            else -> DockSize.MEDIUM
        }
}

/**
 * MARBLE_IP_IDENTITY_V251 — the fourth tab is no longer a user-chosen shortcut.
 *
 * It used to be one of three: a live pulse, a pinned subscription group, or one pinned server. The
 * three were shortcuts to answers that already lived elsewhere — pulse repeated Home's telemetry,
 * the group repeated Servers, the pinned server repeated both — and none of them answered the
 * question a phone using a tunnel actually asks: *what address am I on right now, and is it mine*.
 * The slot is that page, in every state, whether the tunnel is up or the phone is bare.
 *
 * The three ids survive as aliases so a phone that has one of them stored keeps opening a working
 * tab on the first launch after the update; they all resolve to [IP] now, because there is no
 * longer a second kind of fourth tab to resolve to.
 */
enum class DockSlotKind(val id: String) {
    IP("ip");

    companion object {
        val DEFAULT: DockSlotKind get() = IP
    }
}

fun parseDockSlotKind(raw: String): DockSlotKind =
    DockSlotKind.entries.firstOrNull { it.id.equals(raw.trim(), ignoreCase = true) }
        ?: when (raw.trim().uppercase()) {
            // Retired ids: the tab they used to name is the IP page now.
            "PULSE", "SUB", "SUBSCRIPTION", "GROUP", "SUBS",
            "NODE", "PROFILE", "SERVER", "CONFIGS" -> DockSlotKind.IP
            else -> DockSlotKind.DEFAULT
        }

enum class DockSlotIcon(val id: String) {
    PULSE("pulse"),
    SPARK("spark"),
    LAYERS("layers"),
    BEARING("bearing");

    companion object {
        val DEFAULT: DockSlotIcon get() = PULSE
    }
}

fun parseDockSlotIcon(raw: String): DockSlotIcon =
    DockSlotIcon.entries.firstOrNull { it.id.equals(raw.trim(), ignoreCase = true) }
        ?: when (raw.trim().uppercase()) {
            "BOLT", "STAR", "ACTIVITY" -> DockSlotIcon.SPARK
            "STACK", "LIBRARY", "BOOK" -> DockSlotIcon.LAYERS
            "COMPASS", "ROUTE", "GLOBE" -> DockSlotIcon.BEARING
            else -> DockSlotIcon.DEFAULT
        }

enum class DockSlotAccent(val id: String) {
    OCEAN("ocean"),
    MINT("mint"),
    VIOLET("violet"),
    AMBER("amber");

    companion object {
        val DEFAULT: DockSlotAccent get() = OCEAN
    }
}

fun parseDockSlotAccent(raw: String): DockSlotAccent =
    DockSlotAccent.entries.firstOrNull { it.id.equals(raw.trim(), ignoreCase = true) }
        ?: when (raw.trim().uppercase()) {
            "CYAN", "BLUE", "ICE" -> DockSlotAccent.OCEAN
            "GREEN", "EMERALD" -> DockSlotAccent.MINT
            "PURPLE", "AMETHYST" -> DockSlotAccent.VIOLET
            "GOLD", "YELLOW" -> DockSlotAccent.AMBER
            else -> DockSlotAccent.DEFAULT
        }

const val DOCK_SLOT_CAPTION_MAX: Int = 14

/** The fourth tab's own name. It is no longer a user-chosen shortcut, so the caption is fixed. */
const val DOCK_SLOT_CAPTION_IP: String = "IP"

const val DOCK_SLOT_CAPTION_PULSE: String = DOCK_SLOT_CAPTION_IP

const val DOCK_SLOT_CAPTION_FALLBACK: String = "Custom"

fun dockSlotCaption(configured: String): String =
    configured.trim().take(DOCK_SLOT_CAPTION_MAX)

fun dockSlotDefaultCaption(kind: DockSlotKind, targetName: String): String = when {
    // MARBLE_IP_IDENTITY_V251 — the tab has one name now; `targetName` is kept in the signature
    // because the call sites still pass the route they used to pin, and a rename is cheaper than
    // five edits that prove nothing.
    kind == DockSlotKind.IP -> DOCK_SLOT_CAPTION_IP
    targetName.isNotBlank() -> targetName.trim().take(DOCK_SLOT_CAPTION_MAX)
    else -> DOCK_SLOT_CAPTION_FALLBACK
}

fun <T> dockSlots(all: List<T>, optional: T, showOptional: Boolean): List<T> =
    if (showOptional) all.toList() else all.filterNot { it == optional }

fun <T> dockSlotIndex(slots: List<T>, remembered: T): Int {
    if (slots.isEmpty()) return 0
    return slots.indexOf(remembered).coerceIn(0, slots.lastIndex)
}

object ModularLayout {
    const val STATUS = "STATUS"
    const val SERVERS = "SERVERS"
    const val CONNECT = "CONNECT"
    const val STATS = "STATS"
    const val SHORTCUTS = "SHORTCUTS"

    val CANONICAL = listOf(STATUS, SERVERS, CONNECT, STATS, SHORTCUTS)

    val DEFAULT_ORDER: String = CANONICAL.joinToString(",")

    fun order(raw: String): List<String> {
        val requested = raw.split(',')
            .map { it.trim().uppercase() }
            .filter { it.isNotBlank() && it in CANONICAL }
            .distinct()
        return requested + CANONICAL.filterNot { it in requested }
    }

    fun serialize(order: List<String>): String = order(order.joinToString(",")).joinToString(",")
}

/**
 * MARBLE_SHADE_STUDIO_V249 — the persisted shape of the notification's route control.
 *
 * The ids live here and not in `core` because `AppSettings` stores them as strings and the model
 * layer may not reach up into the notification layer; `ShadeLevel` and `ShadePickerStyle` read
 * these constants, so the enum and the persisted default can never disagree about a spelling.
 *
 * The row bounds are the shade's height, not a taste: a notification is drawn inside a budget
 * SystemUI enforces, and nine 34dp rows already fill it. Four content rows plus the heading, the
 * two page controls, the floor control and the way back into the app is the most that fits.
 */
object ShadeControlDefaults {
    const val STYLE_STUDIO: String = "studio"
    const val STYLE_LIST: String = "list"
    const val LEVEL_SERVERS: String = "servers"
    const val LEVEL_SOURCES: String = "sources"

    const val ROWS: Int = 4
    const val ROWS_MIN: Int = 2
    const val ROWS_MAX: Int = 8

    /** The four row counts the settings page offers. A dial with nine positions is not a choice. */
    val ROW_CHOICES: List<Int> = listOf(2, 4, 6, 8)

    /**
     * One spelling for the persisted style, used on the way in *and* on the way out so the store
     * and the settings page cannot each invent their own normalization. An unknown value — a key
     * written by a newer build, a hand-edited backup — resolves to the studio rather than to
     * nothing: the one setting on this page whose absence the user notices at a glance.
     */
    fun styleId(raw: String?): String =
        if (raw?.trim().equals(STYLE_LIST, ignoreCase = true)) STYLE_LIST else STYLE_STUDIO

    /**
     * The row count, snapped to one of [ROW_CHOICES].
     *
     * Snapping — not merely clamping — is what keeps three readers of this number in agreement: the
     * store, the page that draws the dial, and the studio that counts pages. A clamped `5` would let
     * the shade offer five rows while the page counter assumed four, and "next page" would then be a
     * button that moves and changes nothing.
     */
    fun rowChoice(raw: Int): Int =
        ROW_CHOICES.minByOrNull { kotlin.math.abs(it - raw.coerceIn(ROWS_MIN, ROWS_MAX)) } ?: ROWS
}

/**
 * MARBLE_SHADE_STUDIO_V249 — how much route control the ongoing notification carries.
 *
 * One value instead of five loose settings, for two reasons. The first is the JVM's 255-argument
 * ceiling described on [AppSettings.shadeControl]: this class was four parameters away from a
 * `ClassFormatError` at load time. The second is that the five are one decision — "what may the
 * shade do" — and a page that changes one of them is describing the others beside it.
 *
 * The ids and bounds still live in [ShadeControlDefaults], so the persisted strings, the settings
 * dial and the studio's page counter keep one spelling between them. The stored keys are unchanged
 * (`notificationShadePicker`, `notificationShadeCycle`, `notificationShadeStyle`,
 * `notificationShadePing`, `notificationShadeRows`): grouping is a shape in memory, not a migration.
 */
data class ShadeRouteControl(
    /** Route rows inside the ongoing item at all. Off means the state, the route and the verbs. */
    val picker: Boolean = true,

    /** The two one-tap verbs, which work without a list. */
    val cycle: Boolean = true,

    /** [ShadeControlDefaults.STYLE_STUDIO] or [ShadeControlDefaults.STYLE_LIST]. */
    val style: String = ShadeControlDefaults.STYLE_STUDIO,

    /** The measured latency beside each server, from the sweep the app already ran. */
    val showPing: Boolean = true,

    /** The shade's height budget: servers or subscriptions listed per page. */
    val rows: Int = ShadeControlDefaults.ROWS
) {
    companion object {
        /**
         * The one place a stored control is normalized, so the store cannot invent a second
         * normalization beside the page that draws the dial.
         */
        fun of(
            picker: Boolean,
            cycle: Boolean,
            style: String?,
            showPing: Boolean,
            rows: Int
        ): ShadeRouteControl = ShadeRouteControl(
            picker = picker,
            cycle = cycle,
            style = ShadeControlDefaults.styleId(style),
            showPing = showPing,
            rows = ShadeControlDefaults.rowChoice(rows)
        )
    }
}

/**
 * MARBLE_HOME_STUDIO_V249 — the Home layout the user arranged: an order and a hidden set.
 *
 * Grouped for the same ceiling as [ShadeRouteControl], and because the two strings are one record:
 * an order without a hidden set (or the reverse) is a layout half of whose meaning is missing.
 */
data class HomeLayout(
    val sectionOrder: String = HomeQuiet.calmOrder(),
    val hiddenSections: String = HomeQuiet.CALM_HIDDEN,

    // MARBLE_HOME_WIDGETS_V256 — the four Home blocks that can be switched off on their own, plus
    // the one setting that decides *where* the connect control lives (dock island, dock centre, or
    // the Home hero card). They ride on this value instead of adding five parameters to
    // `AppSettings`, and the reason is the same hard ceiling the V249 note below records: this
    // class was at 244 parameters, and `copy$default` is already at 254 of the JVM's 255 argument
    // slots. One more field there is a `ClassFormatError` at runtime, not a compile error.
    val showRouteCard: Boolean = true,
    val showPresets: Boolean = true,
    val showSpeedGraph: Boolean = true,
    val showIpBox: Boolean = true,
    val connectionStyle: String = ConnectionWidgetStyle.DEFAULT.id
) {
    /** The typed style, resolved once so no screen has to remember the fallback rule. */
    val widgetStyle: ConnectionWidgetStyle get() = ConnectionWidgetStyle.fromId(connectionStyle)

    companion object {
        /** Canonical on the way in, so a hand-edited backup resolves to a complete layout. */
        fun of(
            sectionOrder: String?,
            hiddenSections: String?,
            showRouteCard: Boolean = true,
            showPresets: Boolean = true,
            showSpeedGraph: Boolean = true,
            showIpBox: Boolean = true,
            connectionStyle: String? = null
        ): HomeLayout = HomeLayout(
            sectionOrder = HomeStudio.canonicalOrder(sectionOrder ?: HomeQuiet.calmOrder()),
            hiddenSections = HomeStudio.canonicalHidden(hiddenSections ?: HomeQuiet.CALM_HIDDEN),
            showRouteCard = showRouteCard,
            showPresets = showPresets,
            showSpeedGraph = showSpeedGraph,
            showIpBox = showIpBox,
            connectionStyle = ConnectionWidgetStyle.fromId(connectionStyle).id
        )
    }
}

object RoutingDefaults {
    const val GEOIP_URL =
        "https://raw.githubusercontent.com/Chocolate4U/Iran-v2ray-rules/release/geoip.dat"
    const val GEOSITE_URL =
        "https://raw.githubusercontent.com/Chocolate4U/Iran-v2ray-rules/release/geosite.dat"
    const val GEOIP_MIRROR =
        "https://cdn.jsdelivr.net/gh/chocolate4u/Iran-v2ray-rules@release/geoip.dat"
    const val GEOSITE_MIRROR =
        "https://cdn.jsdelivr.net/gh/chocolate4u/Iran-v2ray-rules@release/geosite.dat"
    const val GEOIP_DIRECT_TAGS = "ir,private"
    const val GEOSITE_DIRECT_TAGS = "ir"
    const val ADS_TAG = "category-ads-all"
    const val DOMAIN_STRATEGY = "IPIfNonMatch"
    const val PREFS_SCHEMA_VERSION = 3
    const val SOURCE_CHOCOLATE4U = "chocolate4u-iran"
    const val STALE_ASSET_MS = 7L * 24L * 60L * 60L * 1000L

    val SOURCES: List<GeoAssetSource> = listOf(
        GeoAssetSource(
            id = SOURCE_CHOCOLATE4U,
            label = "Chocolate4U Iran",
            geoIpUrl = GEOIP_URL,
            geoSiteUrl = GEOSITE_URL,
            geoIpMirror = GEOIP_MIRROR,
            geoSiteMirror = GEOSITE_MIRROR
        ),
        GeoAssetSource(
            id = "loyalsoldier",
            label = "Loyalsoldier",
            geoIpUrl = "https://github.com/Loyalsoldier/v2ray-rules-dat/releases/latest/download/geoip.dat",
            geoSiteUrl = "https://github.com/Loyalsoldier/v2ray-rules-dat/releases/latest/download/geosite.dat"
        ),
        GeoAssetSource(
            id = "v2fly",
            label = "v2fly",
            geoIpUrl = "https://github.com/v2fly/geoip/releases/latest/download/geoip.dat",
            geoSiteUrl = "https://github.com/v2fly/domain-list-community/releases/latest/download/dlc.dat"
        ),

        GeoAssetSource(
            id = "v2fly-geoip",
            label = "v2fly geoip only",
            geoIpUrl = "https://github.com/v2fly/geoip/releases/latest/download/geoip.dat",
            geoSiteUrl = ""
        ),
        GeoAssetSource(
            id = "custom",
            label = "Custom HTTPS URLs",
            geoIpUrl = "",
            geoSiteUrl = ""
        )
    )

    fun sourceById(id: String): GeoAssetSource =
        SOURCES.firstOrNull { it.id == id } ?: SOURCES.first()
}

enum class IranModePolicy { AUTO, ALWAYS_ON, OFF }

enum class AddressFamilyMode {
    SMART,
    PREFER_IPV4,
    PREFER_IPV6,
    FORCE_IPV4,
    FORCE_IPV6
}

enum class AutoServerStrategy(val id: String) {
    LEAST_PING("least_ping"),
    LEAST_LOAD("least_load"),
    CUSTOM("custom"),
    ROUND_ROBIN("round_robin"),
    RANDOM("random"),
    SMART("smart");

    companion object {
        val DEFAULT: AutoServerStrategy get() = SMART
    }
}

fun parseAutoServerStrategy(raw: String): AutoServerStrategy =
    AutoServerStrategy.entries.firstOrNull { it.id.equals(raw.trim(), ignoreCase = true) }
        ?: when (raw.trim().uppercase()) {
            "PING", "FASTEST", "LOW_LATENCY", "LOWEST_PING" -> AutoServerStrategy.LEAST_PING
            "LOAD", "LEAST_BUSY", "LEAST_CONGESTED" -> AutoServerStrategy.LEAST_LOAD
            "RR", "ROTATE", "ROTATION" -> AutoServerStrategy.ROUND_ROBIN
            "RND", "SHUFFLE" -> AutoServerStrategy.RANDOM
            "BEST", "AUTO", "BALANCED" -> AutoServerStrategy.SMART
            else -> AutoServerStrategy.DEFAULT
        }

enum class AutoServerScope(val id: String) {
    SOURCE("source"),
    ALL("all");

    companion object {
        val DEFAULT: AutoServerScope get() = SOURCE
    }
}

fun parseAutoServerScope(raw: String): AutoServerScope =
    AutoServerScope.entries.firstOrNull { it.id.equals(raw.trim(), ignoreCase = true) }
        ?: when (raw.trim().uppercase()) {
            "SUB", "SUBSCRIPTION", "GROUP", "LIBRARY_SOURCE" -> AutoServerScope.SOURCE
            "EVERYTHING", "GLOBAL", "ALL_SOURCES" -> AutoServerScope.ALL
            else -> AutoServerScope.DEFAULT
        }

val AppSettings.autoServerStrategyEnum: AutoServerStrategy
    get() = parseAutoServerStrategy(autoServerStrategy)

val AppSettings.autoServerScopeEnum: AutoServerScope
    get() = parseAutoServerScope(autoServerScope)

val AppSettings.serversLayoutEnum: ServerLayout
    get() = parseServerLayout(serversLayout)

data class AppSettings(
    val socksPort: Int = 10808,
    val localProxyPort: Int = 10101,
    val connectionMode: ConnectionMode = ConnectionMode.FULL_TUN,

    val probeMethod: ProbeMethod = ProbeMethod.REAL_DELAY,

    val delayTestUrl: String = DelayTest.URL,

    val coreEngineId: String = "xray",

    // MARBLE_TUN2SOCKS_CORE_V222 — the datapath that carries the TUN device's packets to the
    // proxy core's SOCKS inbound. "hev" is the historical default; "tun2socks" is the pinned
    // alternative, with its own options below.
    val tunnelCoreId: String = "hev",
    val tun2SocksMtu: Int = 0,
    val tun2SocksUdpTimeoutSec: Int = 60,
    val tun2SocksTcpSendBufferKb: Int = 0,
    val tun2SocksTcpReceiveBufferKb: Int = 0,
    val tun2SocksModerateReceiveBuffer: Boolean = false,
    val tun2SocksLogLevel: String = "warn",

    val singBoxUnifiedDelay: Boolean = true,

    val singBoxConnectTimeoutSec: Int = 10,

    val singBoxCacheFile: Boolean = true,

    val singBoxPreferParser: Boolean = true,

    val xrayLogLevel: String = "error",
    val xraySniffingEnabled: Boolean = true,
    val xraySniffingRouteOnly: Boolean = true,
    val xrayAllowLan: Boolean = false,
    val xrayHttpInboundPort: Int = 0,

    val singBoxLogLevel: String = "warn",
    val singBoxSniffEnabled: Boolean = true,
    val singBoxResolveDestination: Boolean = false,
    val singBoxAllowLan: Boolean = false,
    val singBoxHttpInboundPort: Int = 0,

    val benchMode: BenchMode = BenchMode.BALANCED,
    val benchCandidates: Int = 20,
    val benchSamples: Int = 3,
    val benchTimeoutSec: Int = 6,
    val benchBytes: Int = 262144,
    val tcpPrecheckTimeoutMs: Int = 1000,
    val tcpWorkers: Int = 20,

    val pingTimeoutSec: Int = 5,
    val pingSamples: Int = 3,
    val pingConcurrency: Int = PingBudget.CONCURRENCY_MAX,

    val pingParallelMode: PingParallelMode = PingParallelMode.MANUAL,

    val pingSpeedCustom: Boolean = false,
    val pingSpeedPercent: Int = PingSpeed.DEFAULT_PERCENT,

    val nodeSortMode: NodeSortMode = NodeSortMode.DEFAULT,
    val nodeSortReverse: Boolean = false,

    val serversProtocolFilter: String = "",
    val serversOnlyReachable: Boolean = false,
    val serversMaxPingMs: Int = 0,
    val serversGroupByCountry: Boolean = false,
    /** Subscription navigation on the Servers page: `dropdown` or `rail`. */
    val serversSourcePickerMode: String = "dropdown",
    val serversLayout: String = ServerLayout.DEFAULT.id,

    val subscriptionAutoRefresh: Boolean = true,

    val appUpdateCheckEnabled: Boolean = true,
    val subscriptionRefreshHours: Int = 12,

    val homeShowLiveQuality: Boolean = true,
    val homeSpeedWidgetEnabled: Boolean = false,
    val autoConnectBestAfterScan: Boolean = false,

    val serverIntelEnabled: Boolean = true,

    val serverLocationAutoDetect: Boolean = true,

    val homeShowDataUsage: Boolean = false,

    val homeAmbientBackdrop: Boolean = true,

    val homePingGaugeAction: String = HomePingAction.ROUTE.id,

    val homePingChipAction: String = HomePingAction.GROUP.id,

    val homePingHeaderAction: String = HomePingAction.ROUTE.id,

    val smartNotificationsEnabled: Boolean = true,
    val notifyConnectionEvents: Boolean = false,
    val notifyRecoveryEvents: Boolean = true,
    val notifyPrivacyWarnings: Boolean = true,
    val notifyNetworkChanges: Boolean = false,
    val notifySubscriptionEvents: Boolean = true,
    val notifyCoreUpdates: Boolean = true,
    val notificationLiveStats: Boolean = true,
    val notificationCooldownSec: Int = 20,

    // MARBLE_NOTIFICATION_COUNCIL_V231 — two switches the old page could not offer because the
    // notifier had no such behaviour. A privacy alarm gets its own channel and may therefore
    // interrupt; the session clock is the platform's chronometer rather than a re-posted string.
    val notifyPrivacyHeadsUp: Boolean = true,
    val notificationSessionTimer: Boolean = true,

    // MARBLE_NOTIFICATION_THEME_V276 — the colour the ongoing tunnel item is painted in. Valid
    // ids are [com.marbleng.app.core.NotificationTheme.all]; [com.marbleng.app.core.NotificationTheme.fromId]
    // normalises whatever is stored, so an id a newer build retired falls back to the brand theme.
    val notificationTheme: String = "brand",

    // MARBLE_SHADE_STUDIO_V249 — the shade's route control, in the user's hands. V234 added two
    // verbs and V238 added a list of rows, and neither could be turned off, shortened or shaped:
    // the notification decided for everybody. Five settings answer that, and every default is what
    // the app already did plus the studio, so an upgrade changes nothing until someone asks for less.
    //
    // They arrive as ONE parameter, and the reason is a hard ceiling rather than taste: this data
    // class was at 241 parameters, and Kotlin generates a `copy$default` bridge carrying one
    // argument per parameter plus one bitmask word per 32 of them. The JVM rejects a method with
    // more than 255 arguments, so five loose fields here did not compile *and run* — they produced a
    // class that fails to load with `ClassFormatError: Too many arguments in method signature`, in
    // every test and every screen that touches settings. See [ShadeRouteControl] and [HomeLayout].
    val shadeControl: ShadeRouteControl = ShadeRouteControl(),

    // MARBLE_HOME_STUDIO_V249 — Home as a layout the user owns. Two strings instead of six
    // booleans: the order every section is drawn in, and the ids that are switched off. The legacy
    // `modularShow*` switches stay as the floor for the two sections they already owned.
    val homeLayout: HomeLayout = HomeLayout(),

    // MARBLE_MAP_MOTION_V249 — the app's own motion, one switch. The map pan between tabs, the
    // ticker's roll and the dock's flight all read it; the platform's "remove animations" scale
    // keeps working on top of it, because that one is the user's phone asking, not the app.
    val appCalmMotion: Boolean = false,

    val routingMode: RoutingMode = RoutingMode.GEO_DIRECT,

    val customRoutingEnabled: Boolean = false,
    val geoAssetSourceId: String = RoutingDefaults.SOURCE_CHOCOLATE4U,

    val geoAssetSourceIds: String = RoutingDefaults.SOURCE_CHOCOLATE4U,

    val geoCustomSourcesJson: String = "",

    val geoPrecision: String = GeoPrecision.DEFAULT.id,

    val geoMultiSourceEnabled: Boolean = true,
    val routingRulesJson: String = "",
    val geoIpUrl: String = RoutingDefaults.GEOIP_URL,
    val geoSiteUrl: String = RoutingDefaults.GEOSITE_URL,
    val routeGeoIpTags: String = RoutingDefaults.GEOIP_DIRECT_TAGS,
    val routeGeoSiteTags: String = RoutingDefaults.GEOSITE_DIRECT_TAGS,
    val routeDirectDomains: String = "",
    val routeProxyDomains: String = "",
    val routeBlockDomains: String = "",
    val routeDirectIps: String = "",
    val routeBlockIps: String = "",
    val routeBypassPrivate: Boolean = true,
    val routeBlockAds: Boolean = true,
    val routeAdsTag: String = RoutingDefaults.ADS_TAG,
    val routeDomainStrategy: String = RoutingDefaults.DOMAIN_STRATEGY,
    val routeDomainMatcher: String = "hybrid",

    val splitTunnelMode: SplitTunnelMode = SplitTunnelMode.ALL_APPS,
    val splitTunnelPackages: String = "",

    val dnsPrimaryIp: String = "1.1.1.1",
    val dnsSecondaryIp: String = "8.8.8.8",
    val dnsPrimaryDoH: String = "https://1.1.1.1/dns-query",
    val dnsSecondaryDoH: String = "https://8.8.8.8/dns-query",
    val dnsQueryStrategy: String = "UseIP",

    val addressFamilyMode: AddressFamilyMode = AddressFamilyMode.SMART,
    val ipv6Enabled: Boolean = true,
    val preferIpv6: Boolean = true,

    val strictAddressFamily: Boolean = false,

    val measuredIpv6Unhealthy: Boolean = false,

    val measuredDnsDemotedEndpoints: String = "",

    val measuredDnsParallel: Boolean = false,

    val measuredDnsExcludedEndpoints: String = "",

    val measuredGeoReadyFiles: String = "",
    val measuredGeoTagsByFile: Map<String, Set<String>> = emptyMap(),
    val measuredGeoMembershipKnown: Boolean = false,

    val measuredDnsResolverOrder: String = "",
    val measuredSingBoxDnsParallel: Boolean = false,

    val adaptiveHappyEyeballsEnabled: Boolean = true,
    val happyEyeballsTryDelayMs: Int = 60,
    val happyEyeballsMaxConcurrent: Int = 4,
    val adaptiveTcpFastOpenEnabled: Boolean = true,
    val tcpFastOpenEnabled: Boolean = false,
    val adaptiveMssEnabled: Boolean = true,
    val tcpMaxSeg: Int = 0,

    val muxEnabled: Boolean = false,
    val muxConcurrency: Int = 8,
    val muxXudpConcurrency: Int = 16,
    val muxUdp443: String = "skip",

    val xrayDnsLog: Boolean = false,

    val xraySniffDestOverride: String = "http,tls,quic",
    val xraySniffMetadataOnly: Boolean = false,

    val xraySocksUdpEnabled: Boolean = true,

    val xraySockoptDomainStrategy: String = "AsIs",
    val xrayTcpNoDelay: Boolean = false,
    val xrayTcpKeepAliveIntervalSec: Int = 0,
    val xrayTcpUserTimeoutMs: Int = 0,
    val xrayTcpCongestion: String = "",
    val xrayTcpMptcp: Boolean = true,
    val xrayTcpWindowClamp: Int = 0,

    val xrayPolicyHandshakeSec: Int = 0,
    val xrayPolicyConnIdleSec: Int = 0,
    val xrayPolicyUplinkOnlySec: Int = 0,
    val xrayPolicyDownlinkOnlySec: Int = 0,
    val xrayPolicyBufferSizeKb: Int = 0,

    val xrayExtraJson: String = "",

    val singBoxLogTimestamp: Boolean = false,
    val singBoxSniffOverrideDestination: Boolean = false,
    val singBoxInboundUsername: String = "",
    val singBoxInboundPassword: String = "",

    val singBoxMuxEnabled: Boolean = false,
    val singBoxMuxProtocol: String = "h2mux",
    val singBoxMuxMaxConnections: Int = 4,
    val singBoxMuxMinStreams: Int = 4,
    val singBoxMuxMaxStreams: Int = 32,
    val singBoxMuxPadding: Boolean = false,

    val singBoxExtraJson: String = "",

    val iranModePolicy: IranModePolicy = IranModePolicy.OFF,
    val iranModeCountermeasures: Boolean = true,
    val iranDomesticDirect: Boolean = true,

    val intelligenceEnabled: Boolean = true,
    val configCompatibilityMode: Boolean = true,
    val verifiedPerformanceTuning: Boolean = true,

    val allowUnencryptedPublicOutbound: Boolean = true,

    val connectTuningEnabled: Boolean = false,
    val connectTuningBudgetSec: Int = 5,
    val connectTuningMethods: Int = 8,
    val liveTuningEnabled: Boolean = true,
    val liveTuningIntervalSec: Int = 300,
    val liveTuningPingTriggerMs: Int = 220,
    val liveTuningMinGainPercent: Int = 15,
    val adaptiveBufferEnabled: Boolean = true,

    val identityGuardEnabled: Boolean = true,
    val identityGuardStrictNoFailover: Boolean = true,
    val identityGuardSameRouteRetries: Int = 3,

    val continuousOptimizerEnabled: Boolean = false,
    val optimizerIntervalSec: Int = 120,
    val optimizerCandidateCount: Int = 4,
    val optimizerDeepScanEvery: Int = 8,
    val optimizerSwitchCooldownSec: Int = 300,
    val optimizerConfirmations: Int = 2,
    val optimizerAvoidHeavyTraffic: Boolean = true,

    val healthHistoryEnabled: Boolean = true,
    val raceConnectEnabled: Boolean = true,
    val raceWidth: Int = 4,
    val smartFallbackEnabled: Boolean = true,
    val fallbackCount: Int = 3,
    val autoReconnectAfterKillSwitch: Boolean = true,
    val networkChangeRecoveryEnabled: Boolean = true,
    val adaptiveMtuEnabled: Boolean = true,
    val mtuMin: Int = 1280,
    val mtuMax: Int = 1500,
    val dnsHijackEnabled: Boolean = true,

    val dnsFakeIpEnabled: Boolean = true,
    val adaptiveDnsEnabled: Boolean = true,
    val adaptiveDualStackEnabled: Boolean = true,
    val adaptiveThroughputEnabled: Boolean = true,
    val adaptiveThroughputMaxBytes: Int = 4 * 1024 * 1024,
    val udpProbeEnabled: Boolean = true,
    val thermalAwareEnabled: Boolean = true,
    val workloadProfile: WorkloadProfile = WorkloadProfile.AUTO,

    val theme: String = "light",
    val fontFamily: String = AppFont.GOOGLE_SANS.id,

    val homeStyle: String = HomeStyle.DEFAULT.id,

    val modularCardOrder: String = ModularLayout.DEFAULT_ORDER,
    val modularShowStats: Boolean = true,
    val modularShowSocks: Boolean = false,
    val modularShowShortcuts: Boolean = true,
    val modularShowStatus: Boolean = true,
    val modularShowServers: Boolean = true,
    val modularConnectStyle: String = "SLIDER",
    val modularCardSize: String = ModularCardSize.COMPACT.id,
    val modularCardHeightDp: Int = 180,

    val modularHideCustomizerButton: Boolean = false,

    val connectButtonStyle: String = ConnectButtonStyle.ROUND.id,

    val darkOutlineStyle: String = DarkOutlineStyle.SUBTLE.id,

    // MARBLE_DOCK_ICON_FIRST_V255 / MARBLE_QUIET_TABS_V263 — the bottom navigation is the
    // visual-first Android pattern: icons on, captions off, with the name on each tab's
    // contentDescription. There is no label switch: a tap never opens a word beside the glyph.
    val dockSize: String = DockSize.MEDIUM.id,
    /**
     * MARBLE_FLOATING_DOCK_V258 — how far the floating capsule sits above the bottom edge.
     *
     * The attached presentation is gone, so this is the one control over the dock's vertical
     * place: 8 dp hugs the gesture bar, 40 dp lifts the capsule into the page. Every screen's
     * scroll clearance is derived from it (see `DockStudio.clearanceDp`), so raising it can never
     * hide the last row of a list under the dock.
     */
    val dockBottomGapDp: Int = DockStudio.DEFAULT_BOTTOM_GAP_DP,

    val dockSlotEnabled: Boolean = true,
    val dockSlotKind: String = DockSlotKind.DEFAULT.id,
    val dockSlotSourceId: String = "all",
    val dockSlotProfileId: String = "",
    val dockSlotProfileSourceId: String = "",
    val dockSlotLabel: String = "",
    val dockSlotIcon: String = DockSlotIcon.DEFAULT.id,
    val dockSlotAccent: String = DockSlotAccent.DEFAULT.id,
    val dockSlotShowStatusBadge: Boolean = true,

    val appLanguage: String = AppLanguage.SYSTEM.id,

    val textScalePercent: Int = TextScale.DEFAULT_PERCENT,

    val autoServerSelectorEnabled: Boolean = false,
    val autoServerStrategy: String = AutoServerStrategy.SMART.id,
    val autoServerPingWeight: Int = 40,
    val autoServerLoadWeight: Int = 30,
    val autoServerStabilityWeight: Int = 20,
    val autoServerFreshnessWeight: Int = 10,
    val autoServerOnScan: Boolean = true,
    val autoServerOnConnect: Boolean = false,
    val autoServerOnFailure: Boolean = true,
    val autoServerScope: String = AutoServerScope.SOURCE.id,
    val autoServerSwitchMarginPercent: Int = 15,

    // MARBLE_MERIDIAN_V221 — the flat chapter's four decisions.
    //
    // flatInterface: the product's boxes lose their material and keep their structure — one tonal
    // fill, one hairline, no shadow, no specular wash. It is on by default because a flat surface
    // is cheaper to draw *and* easier to read; the switch exists so a user who liked the older
    // lifted cards can have them back.
    val flatInterface: Boolean = true,
    // powerProfile projects the device onto the cores' own knobs (see core/CorePower.kt).
    val powerProfile: String = PowerProfile.DEFAULT.id,
    // fragmentStrategy is the TLS-handshake treatment the extended core applies on the wire.
    val fragmentStrategy: String = FragmentStrategy.DEFAULT.id,
    // warmupOnLaunch pre-resolves the active route so the first ping and the first connection do
    // not pay for DNS.
    // censorshipAutoApply lets the Censorship Lab's prescription land without a second tap when a
    // scan finds a decisive block.

    // MARBLE_SMART_JITTER_V238 — the Smart Jitter Reducer. OFF by default: no probe, no
    // switch, no lock until the user asks for it. The switch guard rails (hysteresis percent,
    // cooldown) and the probe budget (endpoint, interval, minimum samples) are all exposed so
    // the module can be tuned for a call, a game or a quiet background session.
    val smartJitter: SmartJitterSettings = SmartJitterSettings(),

    val appBehavior: AppBehaviorPrefs = AppBehaviorPrefs()
) {
    // MARBLE_SMART_JITTER_V238 — the reducer's eight knobs live in one [SmartJitterSettings]
    // group: the AppSettings constructor sat one edit away from the JVM's 255-argument method
    // limit, and `copy$default` crossed it. Every reader keeps its old name via these accessors,
    // so only the writers need the group copy.
    val jitterSmartMode: String get() = smartJitter.mode

    val jitterProbeHost: String get() = smartJitter.probeHost

    val jitterProbeIntervalSec: Int get() = smartJitter.probeIntervalSec

    val jitterSwitchImprovePercent: Int get() = smartJitter.switchImprovePercent

    val jitterSwitchCooldownSec: Int get() = smartJitter.switchCooldownSec

    val jitterMinSamples: Int get() = smartJitter.minSamples

    val jitterAutoTunerEnabled: Boolean get() = smartJitter.autoTunerEnabled

    val jitterTunerMtu: Int get() = smartJitter.tunerMtu

    val probeSpeedTest: Boolean get() = appBehavior.probeSpeedTest

    val iranDeepProbeEnabled: Boolean get() = appBehavior.iranDeepProbeEnabled

    val accentTheme: String get() = appBehavior.accentTheme

    val themePalette: String get() = appBehavior.themePalette

    val dynamicColor: Boolean get() = appBehavior.dynamicColor

    val warmupOnLaunch: Boolean get() = appBehavior.warmupOnLaunch

    val censorshipAutoApply: Boolean get() = appBehavior.censorshipAutoApply

    val debugModeEnabled: Boolean get() = appBehavior.debugModeEnabled
}

/** Keys and bounds the settings store, the settings page and the reducer all agree on. */
object SmartJitterDefaultsKeys {
    const val PROBE_HOST_DEFAULT = "1.1.1.1"
    const val INTERVAL_SEC_DEFAULT = 5
    const val IMPROVE_PERCENT_DEFAULT = 20
    const val COOLDOWN_SEC_DEFAULT = 180
    const val MIN_SAMPLES_DEFAULT = 8

    const val INTERVAL_SEC_MIN = 2
    const val INTERVAL_SEC_MAX = 60
    const val IMPROVE_PERCENT_MIN = 5
    const val IMPROVE_PERCENT_MAX = 100
    const val COOLDOWN_SEC_MIN = 30
    const val COOLDOWN_SEC_MAX = 900
    const val MIN_SAMPLES_MIN = 4
    const val MIN_SAMPLES_MAX = 30
}

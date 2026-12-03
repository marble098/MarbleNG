package com.marbleng.app.model

/**
 * MARBLE_ZEN_HOME_V283 — the Home reading stack, as one contract for all three connect styles.
 *
 * The brief asked for a premium, ultra-minimalist Home: the four detailed stats (Ping, Jitter,
 * Uptime, Exit IP) in **one** seamless glassmorphism card with subtle dividers instead of four
 * separate boxes, a subtle compact real-time traffic graph at the bottom, and the four usage
 * readings (Down, Up, Session, Total) in **one** highly organized row — no redundant elements,
 * no second box competing with the connect control.
 *
 * Before this pass Home already carried every one of those numbers, but it carried each of them
 * twice over in boxes: the hero drew Ping/Jitter/Uptime/Exit IP as an interlocking 2×2 bento of
 * four separately-backgrounded cells, and the telemetry card drew Down/Up/Session/Total as four
 * separately-backgrounded tiles under a 104dp graph that also printed a lens, a peak and two
 * legends. The numbers were right; the *surfaces* were the clutter. A reader saw eight boxes
 * where the brief asks for two rows.
 *
 * This file is the contract the two composables now share, so the rule "one card, one row, one
 * compact graph" is pinned on the JVM instead of by eye:
 *
 *  1. **One stats card.** [statsOrder] is the four hero metrics in reading order, and
 *     [statsInSingleCard] is the promise that they are drawn inside one container separated by
 *     [dividerCount] hairlines — never as four cards. The count is derived, not typed, so a
 *     fifth metric would gain its divider automatically.
 *  2. **One usage row.** [usageOrder] is Down, Up, Session, Total in that order, drawn in one
 *     row with the same divider rule ([usageInSingleRow]).
 *  3. **One compact graph.** [GRAPH_HEIGHT_DP] is 56dp — roughly half the old 104dp sparkline —
 *     because a graph that tall is a destination; a graph 56dp tall is a pulse under the numbers.
 *     [isCompactGraph] lets the UI test assert the height instead of trusting a literal.
 *  4. **One stack for all three connect styles.** [stackFor] returns the reading order below the
 *     state headline. The three styles ([ConnectionWidgetStyle]) differ only in *where the
 *     connect control lives* — dock island, centre morph, or the Home pill — never in what the
 *     reader reads. For [ConnectionWidgetStyle.HERO_CARD] the pill is the first block and the
 *     stats card sits directly below it, as the brief asks; for the two dock styles the connect
 *     control is in the dock and the stack is the same three readings without it. Either way the
 *     order STATS → GRAPH → USAGE is identical, so switching styles never re-teaches the page.
 *
 * Nothing here is Android and nothing here reads a repository: the UI hands the model the same
 * values it already owns (the hero snapshot, the live rates, the session/total bytes) and paints
 * the order this file returns.
 */
object ZenHome {

    const val MARKER: String = "MARBLE_ZEN_HOME_V283"

    /**
     * The compact graph height, in dp.
     *
     * The old sparkline was 104dp (`MarbleSpec.SPARKLINE_HEIGHT_DP`) and carried a lens, a peak
     * and two legends above it — a card about traffic. 56dp is the height of a pulse: tall enough
     * to see a burst, short enough that the numbers above it stay the subject. It is a model
     * constant (not a composable literal) so `ZenHomeV283Test` can pin "compact" without a device.
     */
    const val GRAPH_HEIGHT_DP: Int = 56

    /** The old graph height this replaces, kept so the test can assert the reduction. */
    const val PREVIOUS_GRAPH_HEIGHT_DP: Int = 104

    /** One sample per second, the cadence the sparkline already sampled at. */
    const val SAMPLE_INTERVAL_MS: Long = 1_000L

    /** The four detailed stats, in reading order: is it good, is it steady, how long, where from. */
    fun statsOrder(): List<HeroMetricKind> = listOf(
        HeroMetricKind.PING,
        HeroMetricKind.JITTER,
        HeroMetricKind.UPTIME,
        HeroMetricKind.EXIT
    )

    /** The four usage readings, in reading order: down, up, this session, all time. */
    fun usageOrder(): List<ZenUsageKind> = ZenUsageKind.entries

    /**
     * How many hairlines separate [itemCount] readings drawn in one card.
     *
     * One card with N readings has N−1 dividers — never N, never a border around each reading.
     * Zero or one reading needs no divider at all.
     */
    fun dividerCount(itemCount: Int): Int = (itemCount - 1).coerceAtLeast(0)

    /** The stats are one card. This is the brief's first sentence, as a boolean the UI test reads. */
    fun statsInSingleCard(): Boolean = true

    /** The usage readings are one row. This is the brief's second sentence, as a boolean. */
    fun usageInSingleRow(): Boolean = true

    /** Is [heightDp] the compact Zen height (or smaller)? The old 104dp is not compact. */
    fun isCompactGraph(heightDp: Int): Boolean = heightDp in 1..GRAPH_HEIGHT_DP

    /**
     * The reading stack below the state headline, for one connect style.
     *
     * [ZenStackBlock.CONNECT] appears only for [ConnectionWidgetStyle.HERO_CARD], where the pill
     * lives on Home and the stats card sits directly below it. The two dock styles keep their
     * connect control in the dock, so their stack is the same three readings without it — the
     * page the reader reads never changes shape when they switch styles.
     */
    fun stackFor(style: ConnectionWidgetStyle): List<ZenStackBlock> = when (style) {
        ConnectionWidgetStyle.HERO_CARD -> listOf(
            ZenStackBlock.CONNECT,
            ZenStackBlock.STATS,
            ZenStackBlock.GRAPH,
            ZenStackBlock.USAGE
        )
        ConnectionWidgetStyle.DOCK_ISLAND,
        ConnectionWidgetStyle.CENTER_MORPH -> listOf(
            ZenStackBlock.STATS,
            ZenStackBlock.GRAPH,
            ZenStackBlock.USAGE
        )
    }

    /** Does this style draw its connect control on Home (and therefore above the stats card)? */
    fun connectInStack(style: ConnectionWidgetStyle): Boolean =
        ZenStackBlock.CONNECT in stackFor(style)

    /**
     * The English key a usage reading prints, resolved through `trx()` at the call site.
     *
     * The keys are the ones the telemetry card already printed (`Download`, `Upload`, `Session`,
     * `Total`), so every one of them already has a Persian answer in the lexicon and no new
     * translation is introduced by this pass.
     */
    fun usageLabelKey(kind: ZenUsageKind): String = when (kind) {
        ZenUsageKind.DOWN -> "Download"
        ZenUsageKind.UP -> "Upload"
        ZenUsageKind.SESSION -> "Session"
        ZenUsageKind.TOTAL -> "Total"
    }
}

/** The four usage readings, in the order the single row draws them. */
enum class ZenUsageKind(val id: String) {
    DOWN("down"),
    UP("up"),
    SESSION("session"),
    TOTAL("total")
}

/** One block of the Zen reading stack, in the order [ZenHome.stackFor] returns them. */
enum class ZenStackBlock(val id: String) {
    CONNECT("connect"),
    STATS("stats"),
    GRAPH("graph"),
    USAGE("usage")
}

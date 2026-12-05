package com.marbleng.app.model

/**
 * MARBLE_LUMEN_DOCK_V256 — the navigation dock's numbers, and the one setting that decides where
 * the connect control lives.
 *
 * Three things were reported about the bottom chrome and each of them is arithmetic rather than
 * taste, so each of them lives here where `DockStudioV256Test` can pin it on the host JVM:
 *
 *  1. **The pill clipped.** A floating bar is a `height + margin` object above the gesture bar, and
 *     the *scroll clearance* every page reserves has to be at least that. [fitsClearance] is the
 *     gate: a size that would not fit is a size the settings page must not offer, and the shell
 *     must never draw a capsule the last row of a list can hide under.
 *  2. **The bar had one height.** The setting offered Compact / Standard / Large of a fixed 68dp
 *     capsule. The ladder is now 56 / 68 / 82 dp of *capsule* (V258: V256's 48 / 56 / 64 was
 *     inside the noise of a screenshot), and the padding and the glyph are derived from it instead
 *     of being constants that could drift apart.
 *  3. **A selected tab opened its word beside the glyph.** MARBLE_QUIET_TABS_V263 retired the
 *     whole caption mechanism — timer, spring-animated slot weight and the largest rung's permanent
 *     word — so a tap changes the page and nothing else. The dock is an icon bar at every rung;
 *     each tab's name lives on its `contentDescription` for a screen reader. See
 *     `docs/QUIET_TABS_AND_READABLE_SURFACES_V263.md`.
 *
 * Nothing here is Android: the numbers, the ladder and the style enum are the contract, and the
 * composable that draws them reads this file rather than repeating it.
 */
object DockStudio {
    const val MARKER: String = "MARBLE_LUMEN_DOCK_V256"

    /**
     * Air between the pill and the screen edge. The pill floats; it is never full-bleed.
     *
     * MARBLE_GLASS_DOCK_V261 — 18dp of air on a 360dp phone left a 324dp bar: a full-width strip
     * with rounded ends, which is the shape the brief called *simple*. A bar that is deliberately
     * narrower than the page reads as an object floating over it, so the margin is now 30dp and the
     * four tabs on a 360dp phone get a 300dp capsule. The setting that owns the *vertical* air
     * (`dockBottomGapDp`) is untouched: this is the horizontal inset only.
     */
    const val HORIZONTAL_MARGIN_DP: Int = 30

    /**
     * MARBLE_GLASS_DOCK_V261 — the capsule never grows past this, however wide the window is.
     *
     * A tablet would otherwise get a 780dp bar: the margin alone caps a phone correctly and says
     * nothing useful on a 900dp foldable. The cap keeps the *object* the same object on every
     * screen, which is what "much narrower" has to mean once the window is wider than a phone.
     */
    const val MAX_WIDTH_DP: Int = 520

    /** The rung the dock ships on. Larger than V256's 16dp: the capsule now visibly floats. */
    const val DEFAULT_BOTTOM_GAP_DP: Int = 22

    /**
     * MARBLE_FLOATING_DOCK_V258 — the old name for that default.
     *
     * Two generations of call sites, one pinned invariant and the dock's own KDoc name it, so the
     * alias stays; it is the *default* of the user's adjustable gap now, not a constant the dock
     * obeys.
     */
    const val BOTTOM_MARGIN_DP: Int = DEFAULT_BOTTOM_GAP_DP

    /** The adjustable range of [DEFAULT_BOTTOM_GAP_DP] — the setting's own bounds. */
    const val MIN_BOTTOM_GAP_DP: Int = 8
    const val MAX_BOTTOM_GAP_DP: Int = 44
    const val BOTTOM_GAP_STEP_DP: Int = 2

    /** The scroll clearance every screen reserved before the gap became adjustable. */
    const val BASE_CLEARANCE_DP: Int = 112

    /** Air the dock keeps between its own top rim and the last row of a list. */
    const val CLEARANCE_BREATHING_DP: Int = 26

    // ── MARBLE_CENTER_MORPH_STUDIO_V259 ─────────────────────────────────────────────────────────
    //
    // The centre trigger used to be a circle of exactly `restingTabSizeDp` — the same circle as a
    // tab — so the third connection style drew a fifth tab in the middle of the bar. The brief asks
    // for the opposite: at the centre it is a *different* object, slightly larger than everything
    // beside it, with Google's newer Expressive material. The numbers below are that object, and
    // they are here rather than in the composable so `DockStudioCenterMorphV259Test` can pin them.

    /**
     * How much taller the centre dock is than the same dock in another style.
     *
     * The trigger is not a fifth tab: the whole bar grows by 8dp while a centre trigger is drawn,
     * and the trigger fills that taller row. Two things follow from one constant — the capsule the
     * reader sees is bigger, and the circle inside it is bigger than the tab circles beside it.
     */
    const val CENTER_PROUD_DP: Int = 8

    /** The dock capsule while a centre trigger is drawn: the rung's height plus [CENTER_PROUD_DP]. */
    fun centerDockHeightDp(size: DockSize): Int = heightDp(size) + CENTER_PROUD_DP

    /**
     * The centre trigger at rest: the inner row of the taller capsule, which is exactly
     * [CENTER_PROUD_DP] wider than the resting circle of a tab at the same rung.
     */
    fun centerTriggerSizeDp(size: DockSize): Int =
        centerDockHeightDp(size) - pillPaddingDp(size) * 2

    /**
     * The scroll clearance a page must reserve while the centre style is chosen.
     *
     * The taller capsule replaces the rung's own height in the same arithmetic `clearanceDp` uses:
     * the dock's height, the air the reader chose under it, and the breathing room above the last
     * row. Without it, switching to the centre style would push the last row of every list under
     * the bar — the same clipping the V256 pass fixed, from the other side.
     */
    fun centerClearanceDp(size: DockSize, gapDp: Int = DEFAULT_BOTTOM_GAP_DP): Int =
        maxOf(BASE_CLEARANCE_DP, centerDockHeightDp(size) + bottomGapDp(gapDp) + CLEARANCE_BREATHING_DP)

    /**
     * MARBLE_STEADY_CONNECT_V264 — the centre trigger's **fixed** footprint.
     *
     * V259 animated this width from a circle to a 130…196dp bloom so a state word and a latency
     * could open beside the knob. That width was measured inside the dock's weighted `Row`, so a tap
     * — and every connection-state change — moved all four tabs. The bloom and the word are gone;
     * the trigger is now a square of exactly [centerTriggerSizeDp] in every phase, and the dock
     * reserves exactly this many dp for its slot. Fixed, not clamped: a state must never resize a
     * neighbour.
     */
    fun centerTriggerWidthDp(size: DockSize): Int = centerTriggerSizeDp(size)

    /** The glyph inside the trigger: one step above the tab glyph at every rung. */
    fun centerGlyphDp(size: DockSize): Int = iconSizeDp(size) + 2

    /**
     * The spring under every dock movement.
     *
     * `DampingRatioMediumBouncy` + `StiffnessMediumLow` is the brief's own pair: the capsule
     * overshoots a little on arrival (which is what makes it read as an object rather than a
     * rectangle fading), and the low stiffness keeps the stretch legible instead of a snap.
     */
    const val SPRING_DAMPING_RATIO: Float = 0.6f
    const val SPRING_STIFFNESS: Float = 380f

    /** The circle a tab rests in before it becomes a capsule: half the dock height, no wider. */
    fun restingTabSizeDp(size: DockSize): Int = heightDp(size) - pillPaddingDp(size) * 2

    /**
     * MARBLE_FLOATING_DOCK_V258 — the ladder is now 56 / 68 / 82 dp of *capsule*.
     *
     * V256 shipped 48 / 56 / 64, and the report was right about it: eight dp between two rungs is
     * inside the noise of a screenshot. Ten to fourteen dp, a glyph that grows 20 → 24 → 28, and a
     * third rung that keeps its captions drawn are three differences a person can see side by side.
     */
    fun heightDp(size: DockSize): Int = when (size) {
        DockSize.SMALL -> 56
        DockSize.MEDIUM -> 68
        DockSize.LARGE -> 82
    }

    /**
     * Inner air: 6 / 8 / 11 dp. The glyph never touches the rim, and the difference between two
     * rungs is what makes the ladder visible at a glance.
     */
    fun pillPaddingDp(size: DockSize): Int = when (size) {
        DockSize.SMALL -> 6
        DockSize.MEDIUM -> 8
        DockSize.LARGE -> 11
    }

    /** 20 / 24 / 28 dp glyphs: the icon grows with the capsule, never past the row icon size. */
    fun iconSizeDp(size: DockSize): Int = when (size) {
        DockSize.SMALL -> 20
        DockSize.MEDIUM -> 24
        DockSize.LARGE -> 28
    }

    /**
     * MARBLE_DOCK_RADII_V260 / MARBLE_GLASS_DOCK_V261 — the capsule's corner, and the reason it is
     * a stadium again.
     *
     * V260's report was *"the bar should be round, and its buttons should be round to the same
     * degree as it"*, and it answered with 44 % of the short side and an explicit refusal of a
     * stadium. A second screenshot reversed that half of the judgement: the bar still read as a
     * *rectangle with soft ends*, and the reference the brief named — a floating glass bar — is a
     * capsule whose ends are two half-circles.
     *
     * The rule is kept and its constant moves, rather than the rule being abandoned:
     *
     * ```
     * capsule corner = round(height × 0.50)   →  28 / 34 / 41 dp at 56 / 68 / 82
     * inner radius   = capsule corner − 6dp   →  22 / 28 / 35 dp
     * ```
     *
     * The button inside a stadium does not have to be a circle any more, because V261 retired the
     * tinted pill a selected tab used to wear: a slot paints no background at all, and what sits
     * inside the bar at a 28dp radius is the *glass lens*, which is a window rather than an object
     * with its own silhouette. The 6dp pull still keeps every nested curve concentric with the
     * surface that contains it — the rule Material uses for every inset container — so the island
     * capsule, the centre groove and the trigger all still curve with the bar.
     */
    fun cornerRadiusDp(size: DockSize): Float =
        kotlin.math.round(heightDp(size) * CORNER_RATIO).toFloat()

    /** The capsule's corner as the whole dp value the inner objects subtract from. */
    fun cornerRadiusIntDp(size: DockSize): Int = cornerRadiusDp(size).toInt()

    /** How far inside the capsule's own curve a nested object's curve is pulled. */
    const val INNER_CORNER_INSET_DP: Int = 6

    /**
     * The corner every object *inside* the capsule reads: a selected tab's pill, the island capsule,
     * the centre trigger and the chrome drawn over the dock. One number, so "round like the
     * bar" is a rule rather than a judgement.
     */
    fun innerRadiusDp(size: DockSize): Float =
        (cornerRadiusIntDp(size) - INNER_CORNER_INSET_DP).coerceAtLeast(INNER_CORNER_INSET_DP).toFloat()

    /** The air between the centre groove's rim and the knob it holds. */
    const val CENTER_GROOVE_INSET_DP: Int = 4

    /** The knob: the groove minus the rim it sits inside, so the two are visibly one object. */
    fun centerKnobSizeDp(size: DockSize): Int =
        (centerTriggerSizeDp(size) - CENTER_GROOVE_INSET_DP * 2).coerceAtLeast(24)

    /**
     * The radius the centre knob reads — the *same* inner curve a tab reads, so "as round as the
     * bar" is one rule for the whole product rather than a per-object decision.
     */
    fun centerTriggerRadiusDp(size: DockSize): Float = innerRadiusDp(size)

    /**
     * MARBLE_GLASS_DOCK_V261 — the bar is a *lens*, so its corner is the radius that still reads as
     * a cap rather than as a rectangle with soft ends.
     *
     * V260 answered "make it round" with 44 % of the short side and explicitly refused a stadium. A
     * second look at a screenshot reversed that half of the judgement: the reported shape was *too
     * square*, and a floating glass capsule whose ends are two half-circles is the shape the brief
     * points at (`KernelSU`'s liquid bar is a capsule; so is every iOS floating bar). The ratio is
     * therefore 0.5 — a stadium — and everything inside it keeps reading
     * [innerRadiusDp] one rim inside, so the corner rule is still *one* rule: a nested object is
     * exactly [INNER_CORNER_INSET_DP] less round than the surface that contains it.
     */
    const val CORNER_RATIO: Float = 0.5f

    /** The user's chosen air under the capsule, clamped into the setting's own range. */
    fun bottomGapDp(gapDp: Int): Int = gapDp.coerceIn(MIN_BOTTOM_GAP_DP, MAX_BOTTOM_GAP_DP)

    /** The pill plus the air under it — what the bottom of the screen actually loses. */
    fun occupiedHeightDp(size: DockSize, gapDp: Int = DEFAULT_BOTTOM_GAP_DP): Int =
        heightDp(size) + bottomGapDp(gapDp)

    /**
     * The scroll clearance a page must reserve for this rung at this gap.
     *
     * It is derived, never a second constant that could drift: the dock's own height, the air the
     * user chose under it, and [CLEARANCE_BREATHING_DP] so the last row of a list does not touch
     * the rim. [BASE_CLEARANCE_DP] is the floor, so a slim dock at 8dp never makes the pages
     * tighter than they were before the gap existed.
     */
    fun clearanceDp(size: DockSize, gapDp: Int = DEFAULT_BOTTOM_GAP_DP): Int =
        maxOf(BASE_CLEARANCE_DP, occupiedHeightDp(size, gapDp) + CLEARANCE_BREATHING_DP)

    /**
     * Does this rung fit the clearance a page reserves?
     *
     * The argument order is deliberate: [clearanceDp] stays second, because that is the call every
     * existing site makes, and [gapDp] is the new axis.
     */
    fun fitsClearance(
        size: DockSize,
        clearanceDp: Int = BASE_CLEARANCE_DP,
        gapDp: Int = DEFAULT_BOTTOM_GAP_DP
    ): Boolean = occupiedHeightDp(size, gapDp) <= clearanceDp

    /** Every rung has to fit, or the settings page is offering a size the shell cannot honour. */
    fun ladderFits(clearanceDp: Int = BASE_CLEARANCE_DP): Boolean =
        DockSize.entries.all { fitsClearance(it, clearanceDp) }

    /** The settings labels, in ladder order, as the English keys `trx` translates. */
    fun ladderTitle(size: DockSize): String = when (size) {
        DockSize.SMALL -> "Slim"
        DockSize.MEDIUM -> "Classic"
        DockSize.LARGE -> "Grand"
    }

    /**
     * One line per rung that says what is actually different, not only how tall it is. V263: the
     * old hints promised a word that opened on selection; all three rungs are icon-only now, so the
     * hints describe the things that really change — height, inner air and glyph size.
     */
    fun ladderHint(size: DockSize): String = when (size) {
        DockSize.SMALL -> "Icons only, tightest capsule"
        DockSize.MEDIUM -> "Bigger glyphs, a roomier capsule"
        DockSize.LARGE -> "Largest glyphs, the widest capsule"
    }

    fun ladderHeightLabel(size: DockSize): String = "${heightDp(size)} dp"

    /**
     * The right edge's power button: a circle as tall as the inner row, so it is the same tactile
     * object at every rung and never taller than the capsule it is embedded in.
     */
    fun powerButtonSizeDp(size: DockSize): Int = restingTabSizeDp(size)

    /** The island capsule's height and its two pill paddings — compact enough to leave tabs room. */
    fun islandHeightDp(size: DockSize): Int = (heightDp(size) - pillPaddingDp(size) * 2).coerceAtLeast(32)

    fun islandPaddingDp(size: DockSize): Int = when (size) {
        DockSize.SMALL -> 10
        DockSize.MEDIUM -> 12
        DockSize.LARGE -> 14
    }

    /**
     * The island is a *badge*, not a banner: its width is bounded so four tabs always keep their
     * glyphs on a 360dp phone even while it shows a batch counter.
     */
    fun islandMaxWidthDp(size: DockSize): Int = when (size) {
        DockSize.SMALL -> 96
        DockSize.MEDIUM -> 108
        DockSize.LARGE -> 120
    }

    /**
     * MARBLE_STEADY_CONNECT_V264 — the island's width is **fixed**, not `widthIn(max = …)`.
     *
     * The readout is an `AnimatedContent` ("—" → "48 ms" → "12/79 pinging…") and the batch bar is an
     * `AnimatedVisibility`. With a content-driven width, every one of those readings resized the
     * leading wing and therefore shifted the weighted tabs. One fixed width per rung — safely below
     * [islandMaxWidthDp] — keeps the row's geometry identical in all five connection phases; the
     * text ellipsizes inside its own reserved space instead of borrowing space from a tab.
     */
    fun islandWidthDp(size: DockSize): Int = islandMaxWidthDp(size) - 12

    /** "48 ms" — the inline latency the capsule carries after a tap. */
    fun pingLabel(latencyMs: Int): String = if (latencyMs <= 0) "" else "$latencyMs ms"

    /**
     * MARBLE_DYNAMIC_ISLAND_V285 — what the dock's island says while it is not counting a batch.
     *
     * It used to say the latency, and Home's hero card says the latency too: one reading, printed
     * twice, two hundred pixels apart. The reader's report was exactly that. The island is the
     * *state* badge of the dock — visible on every tab, next to the connect control — so it now
     * names the phase, and the number lives in the one place that owns readings for the page the
     * reader is looking at (Home's hero card, the Servers rows, the IP page).
     *
     * The four words are short English keys; `trx()` translates them at the call site, so the model
     * stays pure and Persian keeps its voice.
     */
    fun islandStateKey(phase: ConnectPhase): String = when (phase) {
        ConnectPhase.CONNECTED -> "Live"
        ConnectPhase.CONNECTING -> "Dialing"
        ConnectPhase.DISCONNECTING -> "Closing"
        ConnectPhase.BLOCKED -> "Held"
        ConnectPhase.IDLE -> "Idle"
    }

    /**
     * "12/79 pinging…" — the silent batch tracker. The word is the English key `trx` translates;
     * the numbers use the caller's digit shaper.
     */
    fun batchLabel(done: Int, total: Int): String {
        val safeTotal = total.coerceAtLeast(0)
        val safeDone = done.coerceIn(0, safeTotal)
        return "$safeDone/$safeTotal pinging…"
    }

    /**
     * MARBLE_STEADY_CONNECT_V264 — "12/79" for the fixed-width island. The word `pinging…` is
     * still printed by the screen-wide banner that owns a whole row; inside a badge whose width may
     * never change, the micro bar already says the same thing and the two digits are what a glance
     * needs. A truncated "12/79 ping…" was the price of pinning the width, so the copy got shorter
     * instead of the geometry getting loose again.
     */
    fun batchCompactLabel(done: Int, total: Int): String {
        val safeTotal = total.coerceAtLeast(0)
        return "${done.coerceIn(0, safeTotal)}/$safeTotal"
    }

    /** The micro bar under the counter, clamped so a shrinking batch cannot draw backwards. */
    fun batchProgress(done: Int, total: Int): Float =
        if (total <= 0) 0f else done.coerceIn(0, total).toFloat() / total.toFloat()

    /** True while a batch is running: the capsule is the only surface allowed to say so. */
    fun showsBatch(probeActive: Boolean): Boolean = probeActive
}

/**
 * MARBLE_LUMEN_DOCK_V256 — where the connect control lives.
 *
 * The three shapes are not skins of one control: each answers a different complaint, so the choice
 * is a real preference rather than a theme colour.
 *
 * | style | the complaint it answers |
 * |---|---|
 * | [DOCK_ISLAND] | "I never want to leave the page to disconnect." The pill grows a status badge on the left and a power button on the right. |
 * | [CENTER_MORPH] | "The dock is a toolbar, not a switchboard." One fixed-footprint button in the middle; V264 retired the bloom, the state word and the tooltip so a tap never moves a tab. |
 * | [HERO_CARD] | "Keep Home the way it was, just calmer." The large card stays, flattened and quiet. |
 *
 * The default is [DOCK_ISLAND] because it is the one that keeps the connect control reachable on
 * every tab, and because a power button inside the dock is the smallest number of taps the product
 * has ever offered for the action it exists for.
 */
enum class ConnectionWidgetStyle(val id: String, val title: String, val hint: String) {
    DOCK_ISLAND(
        id = "dock_island",
        title = "Dock island",
        hint = "Status capsule on the left, power button on the right, inside the navigation dock"
    ),
    CENTER_MORPH(
        id = "center_morph",
        title = "Center morph",
        hint = "One steady button in the middle of the dock; a long press measures the route"
    ),
    HERO_CARD(
        id = "hero_card",
        title = "Hero card",
        hint = "The large connect card stays on Home, flattened and calm"
    );

    /** The style that keeps Home the shape it always had. */
    val showsHomeHero: Boolean get() = this == HERO_CARD

    /** The style that puts a power button in the dock's right edge. */
    val showsDockPower: Boolean get() = this == DOCK_ISLAND

    /** The style that puts a single morphing trigger in the dock's centre. */
    val showsCenterTrigger: Boolean get() = this == CENTER_MORPH

    companion object {
        val DEFAULT: ConnectionWidgetStyle = DOCK_ISLAND

        /** Unknown ids resolve to the default, so a restored backup never blanks the dock. */
        fun fromId(raw: String?): ConnectionWidgetStyle =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: DEFAULT

        fun labelOf(raw: String?): String = fromId(raw).title
    }
}

/**
 * MARBLE_HOME_WIDGETS_V256 — the four Home blocks the brief asked to be switchable on their own.
 *
 * [HomeStudio] already owned the *section* list; this is the finer grain inside two of those
 * sections, and the two are deliberately different questions:
 *
 *  - a section is "does Home draw this at all" — the layout the user arranges;
 *  - a widget is "does this card exist inside a section that stays" — the identity box under the
 *    route, the live graph under the preset strip.
 *
 * The title and hint strings are the English keys `trx` translates, spelled exactly as the Persian
 * dictionary spells them.
 */
enum class HomeWidget(val id: String, val title: String, val hint: String) {
    ROUTE_CARD(
        id = "route_card",
        title = "Active Route Card",
        hint = "The live server, its flag and its measured ping"
    ),
    PRESETS(
        id = "presets",
        title = "Tuned for You presets",
        hint = "Gaming, streaming and blocked-network one-tap modes"
    ),
    SPEED_GRAPH(
        id = "speed_graph",
        title = "Live speed graph",
        hint = "Download and upload throughput as they happen"
    ),
    IP_BOX(
        id = "ip_box",
        title = "Detailed IP & classification",
        hint = "The exit address, its family and how the internet sees it"
    );

    companion object {
        fun fromId(raw: String?): HomeWidget? =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) }
    }
}

/**
 * MARBLE_HOME_WIDGETS_V256 — the resolution between the two layers.
 *
 * Written as one function because there are exactly two callers that must agree (the Home page and
 * the settings page's "n of 4" badge) and a second copy of these rules is how they stop agreeing.
 */
object HomeWidgets {
    /** Visible when the section is drawn *and* its own switch is on. */
    fun isVisible(widget: HomeWidget, showRouteCard: Boolean, showPresets: Boolean, showSpeedGraph: Boolean, showIpBox: Boolean): Boolean =
        when (widget) {
            HomeWidget.ROUTE_CARD -> showRouteCard
            HomeWidget.PRESETS -> showPresets
            HomeWidget.SPEED_GRAPH -> showSpeedGraph
            HomeWidget.IP_BOX -> showIpBox
        }

    fun visibleCount(showRouteCard: Boolean, showPresets: Boolean, showSpeedGraph: Boolean, showIpBox: Boolean): Int =
        listOf(showRouteCard, showPresets, showSpeedGraph, showIpBox).count { it }

    /** Every widget back on — what "Reset Home settings" writes. */
    const val ALL_ON: Boolean = true
}

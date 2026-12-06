package com.marbleng.app.core

import com.marbleng.app.model.SplitTunnelMode

/**
 * The split-tunnel decision, separated from the `VpnService.Builder` that carries it out.
 *
 * The rule is one sentence, and it is Android's own: a `Builder` may have **a set of allowed
 * applications or a set of disallowed ones, but never both**. `addAllowedApplication` throws
 * `UnsupportedOperationException` once `addDisallowedApplication` has been called on the same
 * builder, and vice versa.
 *
 * V281's `establishTun` broke that rule. It disallowed its own package (so the app never loops
 * through its own tunnel) *before* allowing the selected apps, so every `addAllowedApplication`
 * threw; the failure was swallowed into a `split-allow-failed` diagnostic, and
 * [SplitTunnelMode.ONLY_SELECTED] silently behaved as [SplitTunnelMode.ALL_APPS] — the one mode
 * whose entire promise is "only these apps" doing the opposite. Nothing on screen could catch it,
 * because the tunnel really was up and *almost* everything worked: it simply worked too widely,
 * which is the failure a privacy product must not have.
 *
 * So the decision lives here as a pure value and the service only executes it. Two shapes exist
 * and both are honest:
 *
 * - **allow-only** — the selected packages, and nothing else, capture. The app itself stays out by
 *   *absence* from the list, because a disallow call is forbidden on the same builder.
 * - **disallow-only** — everything captures except the listed packages, and the app itself is
 *   always on that list.
 *
 * An empty selected list is the awkward case. "No app uses the tunnel" is a promise V281 already
 * made, and Android cannot spell it as an allow-set of zero (zero allowed packages is not "allow
 * none", it is "never call the method"), so it is spelled as the disallowed set of every package
 * the device will admit to having. That list is only as long as `PackageManager` visibility
 * allows — see [Plan.note], which says so in the log rather than pretending otherwise.
 */
object SplitTunnelPolicy {

    /**
     * What the builder must do, and why — the "why" is a diagnostic string, never shown to the
     * reader.
     *
     * @param allowOnly true when the plan is the allowed set, false when it is the disallowed set.
     * @param packages the packages to add, deduplicated and in a stable order.
     * @param note the phrase that explains this plan in the diagnostic stream.
     */
    data class Plan(
        val allowOnly: Boolean,
        val packages: List<String>,
        val note: String
    )

    /**
     * Packages named in the settings field. The field is free text — a comma-separated list, or one
     * package per line — because it is edited by people pasting from a store page, so every
     * separator the product has ever accepted is accepted here.
     *
     * [selfPackage] is removed: it can never be a member of either set, since a list naming the app
     * either duplicates what the mode already adds or, in allow-only mode, would route the app's
     * own proxy traffic *into* its own tunnel.
     */
    fun parsePackages(raw: String, selfPackage: String): List<String> =
        raw.split(',', '\n', '\r', ';', ' ', '\t')
            .map(String::trim)
            .filter { it.isNotBlank() && it != selfPackage }
            .distinct()

    /**
     * The plan for one tunnel establishment.
     *
     * @param installedPackages every package the device will admit to having, or `null` when the
     *   caller could not read the list. Only the empty-selected rule consults it, because that rule
     *   has no other way to say "nothing at all".
     */
    fun plan(
        mode: SplitTunnelMode,
        selected: List<String>,
        selfPackage: String,
        installedPackages: List<String>?
    ): Plan = when (mode) {
        // EVERYTHING: the whole device, minus this app. This is the mode where "everything" is
        // the promise, so the excluded set is exactly one entry long.
        SplitTunnelMode.ALL_APPS -> Plan(
            allowOnly = false,
            packages = listOf(selfPackage),
            note = "every app tunnels • self excluded"
        )

        // ONLY THESE: the allowed set. Self stays out of the tunnel by never being named. An empty
        // set is spelled as the disallowed set of every package the device reports.
        SplitTunnelMode.ONLY_SELECTED -> if (selected.isNotEmpty()) {
            Plan(
                allowOnly = true,
                packages = selected,
                note = "only ${selected.size} app(s) tunnel"
            )
        } else {
            val known = installedPackages.orEmpty().filter { it.isNotBlank() }
            Plan(
                allowOnly = false,
                packages = (known + selfPackage).distinct(),
                note = if (installedPackages == null) {
                    "no app selected • installed list unreadable • mode needs a selected app"
                } else {
                    "no app selected • ${known.size} visible app(s) bypass • mode needs a selected app"
                }
            )
        }

        // EVERYTHING EXCEPT THESE: the disallowed set, self first so the entry that must never
        // leave still leads the log line.
        SplitTunnelMode.BYPASS_SELECTED -> Plan(
            allowOnly = false,
            packages = (listOf(selfPackage) + selected).distinct(),
            note = "bypass ${selected.size} app(s)"
        )
    }

    /**
     * True when the plan captures *nothing*. It is a legal tunnel — the reader asked for exactly
     * this — but an invisible one, so a caller can say so once instead of leaving the switch
     * looking dead.
     *
     * [installedCount] is the number of packages the caller saw *besides* this app, because the plan
     * already contains the self entry and counting it twice would make a plan of `n` exclusions look
     * short of `n + 1` apps.
     */
    fun capturesNothing(plan: Plan, selfPackage: String, installedCount: Int): Boolean =
        !plan.allowOnly &&
            installedCount > 0 &&
            plan.packages.count { it != selfPackage } >= installedCount

    /** The plan's one-line summary for the diagnostic stream. */
    fun describe(mode: SplitTunnelMode, plan: Plan): String =
        "${mode.name} • ${if (plan.allowOnly) "allow" else "disallow"} ${plan.packages.size} • ${plan.note}"
}

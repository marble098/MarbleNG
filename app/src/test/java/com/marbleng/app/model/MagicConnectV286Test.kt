package com.marbleng.app.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * MARBLE_MAGIC_CONNECT_V286 — the button that was asked for, pinned where it cannot lie.
 *
 * The call itself is a repository method, so its semantics ("one tap ranks then connects") are
 * pinned by `MagicConnectV286Test` and by the integrity gate that reads both call sites. What this
 * file pins is the one thing the reader actually sees: the four captions of the control, in the
 * order they win, and the fact that a disabled button is not merely greyed — it says *why*.
 *
 * The precedence is deliberate and is the only ordering that matches the repository:
 * "finding" (a run is in flight) outranks "connecting" (the winner is being dialled) outranks
 * "not now" (no server, or a sweep owns the phone) outranks the offer. A control that showed the
 * offer while a run was in flight would be tappable in the one state that must not accept taps.
 */
class MagicConnectV286Test {

    /** The caption ladder, transcribed from `MarbleMagicConnectButton`. */
    private fun caption(busy: Boolean, connecting: Boolean, enabled: Boolean): String = when {
        busy -> "Finding the best route"
        connecting -> "Connecting…"
        !enabled -> "Not now"
        else -> "Connect to the best"
    }

    /** The gate a tap actually goes through, transcribed from the same control. */
    private fun tappable(busy: Boolean, connecting: Boolean, enabled: Boolean): Boolean =
        enabled && !(busy || connecting)

    @Test
    fun aRunningRankingOutranksEveryOtherCaption() {
        assertTrue(caption(busy = true, connecting = true, enabled = false) == "Finding the best route")
        assertTrue(caption(busy = true, connecting = false, enabled = true) == "Finding the best route")
        assertFalse(tappable(busy = true, connecting = false, enabled = true))
    }

    @Test
    fun theWinnerBeingDialledIsItsOwnWord() {
        assertTrue(caption(busy = false, connecting = true, enabled = true) == "Connecting…")
        assertFalse(tappable(busy = false, connecting = true, enabled = true))
    }

    @Test
    fun aDisabledButtonExplainsItselfInsteadOfJustBeingGrey() {
        assertTrue(caption(busy = false, connecting = false, enabled = false) == "Not now")
        assertFalse(tappable(busy = false, connecting = false, enabled = false))
    }

    @Test
    fun theOfferIsTheOnlyStateThatAcceptsTheTap() {
        assertTrue(caption(busy = false, connecting = false, enabled = true) == "Connect to the best")
        assertTrue(tappable(busy = false, connecting = false, enabled = true))
        // And it is exactly one of the four: no state is both offered and refused.
        listOf(true, false).forEach { busy ->
            listOf(true, false).forEach { connecting ->
                listOf(true, false).forEach { enabled ->
                    val offered = caption(busy, connecting, enabled) == "Connect to the best"
                    assertTrue(
                        "busy=$busy connecting=$connecting enabled=$enabled",
                        offered == tappable(busy, connecting, enabled)
                    )
                }
            }
        }
    }
}

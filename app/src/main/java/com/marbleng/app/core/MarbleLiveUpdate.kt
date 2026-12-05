package com.marbleng.app.core

/**
 * MARBLE_DYNAMIC_ISLAND_V285 — the tunnel's presence in Android's own live-status surface.
 *
 * Android 16 introduced *Live Updates*: an ongoing notification can be promoted, and the system
 * then keeps it at the top of the shade, on the lock screen and — the part people call the
 * "dynamic island" — as a chip in the status bar while the shade is closed. Android 16 QPR1 (which
 * still reports `SDK_INT == 36`) is the release that actually promotes, and the decision always
 * belongs to the system and to the reader's own notification settings.
 *
 * V284 asked for promotion from inside the drawn notification. That could never work: a promoted
 * notification must have **no custom RemoteViews**, and the app's shade item is a drawn layout. The
 * request was therefore silently dropped on every device. V285 separates the two paths:
 *
 *  - **API 36+**: the ongoing item is a plain Platform/`NotificationCompat.ProgressStyle`
 *    notification with a three-step dial (core → tunnel → verified), a status chip and the
 *    promotion request. It has no RemoteViews, so it is eligible;
 *  - **below 36**: the drawn shade (the studio with its route rows) is exactly as it was.
 *
 * This object owns the *content* of the live card — the chip text and the progress — so the numbers
 * are testable on the host JVM and the notification builder only paints them.
 */
object MarbleLiveUpdate {
    const val MARKER: String = "MARBLE_DYNAMIC_ISLAND_V285"

    /** The first platform release that understands promoted ongoing notifications. */
    const val MIN_API: Int = 36

    /** A status chip shows its text only while it fits; Android documents ~7 characters. */
    const val CHIP_MAX_CHARS: Int = 7

    /** The bar is expressed in whole percent, one segment long, with milestone points on it. */
    const val TOTAL: Int = 100

    /** The milestones the bar marks: the core is up, the tunnel is up, the route is verified. */
    const val POINT_CORE: Int = 25
    const val POINT_TUNNEL: Int = 60

    /** What the sheet says when it is not showing a number. */
    const val CHIP_LIVE: String = "Live"
    const val CHIP_SETUP: String = "Setup"
    const val CHIP_FIX: String = "Fix"
    const val CHIP_HOLD: String = "Hold"
    const val CHIP_OFF: String = "Off"

    data class Reading(
        /** The bar's value, 0…[TOTAL]. */
        val progress: Int,
        /** The milestone dots, ascending and always inside the bar. */
        val points: List<Int>,
        /** The status-chip text: at most [CHIP_MAX_CHARS] characters. */
        val chip: String
    )

    /** True on a platform whose notification stack knows about promotion. */
    fun isSupported(sdkInt: Int): Boolean = sdkInt >= MIN_API

    /** The milestone dots of the bar, in one place so the model and the test cannot drift. */
    fun milestonePoints(): List<Int> = listOf(POINT_CORE, POINT_TUNNEL, TOTAL)

    /**
     * The chip: a live latency when the tunnel has one, and a four-letter state otherwise.
     *
     * A chip is a glance, so it never carries a unit that does not fit: `48ms` is six characters and
     * is the most useful thing the status bar can say about a protected tunnel; anything longer
     * falls back to `Live`, which is what Android's own examples do.
     */
    fun chip(status: ConnectionStatus, pingMs: Int): String {
        val text = when (status) {
            ConnectionStatus.PROTECTED ->
                if (pingMs in 1..9_999) "$pingMs" else ""
            ConnectionStatus.CONNECTING -> CHIP_SETUP
            ConnectionStatus.RECOVERING -> CHIP_FIX
            ConnectionStatus.BLOCKED -> CHIP_HOLD
            ConnectionStatus.DISCONNECTED -> CHIP_OFF
        }
        if (status == ConnectionStatus.PROTECTED) {
            // "48ms" for a real reading, "Live" when the route has not reported one yet.
            val withUnit = if (text.isNotEmpty()) "${text}ms" else CHIP_LIVE
            return if (withUnit.length <= CHIP_MAX_CHARS) withUnit else CHIP_LIVE
        }
        return text.take(CHIP_MAX_CHARS)
    }

    /**
     * The bar: how far the dial has actually got.
     *
     * A VPN has no percentage, so the bar describes the one thing that does have a beginning and an
     * end — bringing the tunnel up. A protected session sits at [TOTAL], which is honest ("the dial
     * is finished"), and never a fake traffic figure.
     */
    fun progress(status: ConnectionStatus, pingMs: Int = 0): Reading = Reading(
        progress = when (status) {
            ConnectionStatus.PROTECTED -> TOTAL
            ConnectionStatus.RECOVERING -> POINT_TUNNEL
            ConnectionStatus.CONNECTING -> POINT_CORE
            ConnectionStatus.BLOCKED -> TOTAL
            ConnectionStatus.DISCONNECTED -> 0
        },
        points = milestonePoints(),
        chip = chip(status, pingMs)
    )
}

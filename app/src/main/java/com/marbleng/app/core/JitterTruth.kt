package com.marbleng.app.core

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * MARBLE_JITTER_TRUTH_V285 — one honest jitter, from one rule.
 *
 * The complaint was exact and it was fair: "jitter starts low and then climbs", so the number on
 * the dashboard described *how long the app had been measuring* rather than how the path behaves.
 * Three things produced it:
 *
 *  1. **Nobody agreed on what jitter was.** The live tunnel used the mean of adjacent RTT changes
 *     over a 12-sample window, the direct probes rebuilt the same mean from two or three samples,
 *     and each caller decided on its own when a window was "warm enough" to publish.
 *  2. **Two samples can invent any number.** `|a − b|` over a pair is not a statistic; a 40 ms and
 *     a 220 ms reading average to 180 ms of "jitter" and the tile prints it as a fact.
 *  3. **One spike could own the mean.** A single handshake or a single retransmit moved the whole
 *     average for as long as it stayed in the window, so the reading sagged and then jumped.
 *
 * This object is the single answer, and everything that draws or ranks jitter reads it:
 *
 *  - a delta exists only between two *valid* adjacent samples (a timeout breaks the chain, so two
 *    unrelated measurements are never paired);
 *  - a number exists only once the chain is long enough — [BENCHMARK_MIN_DELTAS] for a short
 *    on-demand probe, [LIVE_MIN_DELTAS] for the live tunnel, matching the eight-delta warm-up the
 *    live reducer already required;
 *  - the aggregate is a trimmed mean: above four deltas the single largest is dropped first, so one
 *    spike can raise the reading a little but cannot invent it;
 *  - anything unmeasured answers [UNKNOWN_MS], never a confident zero. Zero still means zero when
 *    the samples really are identical.
 *
 * Pure JVM: no Android, no Compose, no clock. `JitterTruthV285Test` pins every rule above.
 */
object JitterTruth {
    const val MARKER: String = "MARBLE_JITTER_TRUTH_V285"

    /** Below this many adjacent deltas a live tunnel has not earned a jitter verdict yet. */
    const val LIVE_MIN_DELTAS: Int = 8

    /** The floor for a short, on-demand probe: three deltas is the smallest honest sample. */
    const val BENCHMARK_MIN_DELTAS: Int = 3

    /** "Nobody has measured this." Not a zero, and never drawn as one. */
    const val UNKNOWN_MS: Int = -1

    /** The largest latency the statistic is allowed to describe, in milliseconds. */
    const val CEILING_MS: Int = 10_000

    /**
     * Adjacent absolute changes of a sample list. Non-positive readings (timeouts) and the samples
     * around them are skipped, which is the same "a loss breaks the chain" rule the ring window
     * uses: a failed probe is evidence of loss, not of a 900 ms delay.
     */
    fun deltas(samples: List<Double>): List<Double> = buildList {
        samples.zipWithNext { previous, current ->
            if (previous.isFinite() && current.isFinite() && previous > 0.0 && current > 0.0) {
                add(abs(current - previous))
            }
        }
    }

    /** The same rule for the integer outcome lists the probe parsers produce (`-1` is a loss). */
    fun deltas(samples: IntArray): List<Double> = deltas(samples.map { it.toDouble() })

    /**
     * …and for the integer sample lists the council and the route windows hold.
     *
     * `@JvmName` because `List<Doubles>` and `List<Int>` erase to the same JVM signature: the
     * Kotlin overload is real, the compiled method needs a name of its own.
     */
    @JvmName("deltasOfInts")
    fun deltas(samples: List<Int>): List<Double> = deltas(samples.map { it.toDouble() })

    /**
     * The trimmed mean of [deltas], or [UNKNOWN_MS] while the chain is shorter than [minDeltas].
     *
     * The largest delta is dropped once there are at least four, because one outlier is a fact
     * about one packet and the reading is supposed to describe the path.
     */
    fun aggregate(deltas: List<Double>, minDeltas: Int = 1): Int {
        val clean = deltas.filter { it.isFinite() && it >= 0.0 }.sorted()
        if (clean.size < minDeltas.coerceAtLeast(1)) return UNKNOWN_MS
        val kept = if (clean.size >= 4) clean.dropLast(1) else clean
        val mean = kept.average()
        if (!mean.isFinite()) return UNKNOWN_MS
        return mean.roundToInt().coerceIn(0, CEILING_MS)
    }

    /** One-shot: the jitter of [samples], or [UNKNOWN_MS] before the chain is warm enough. */
    fun estimate(samples: List<Double>, minDeltas: Int = BENCHMARK_MIN_DELTAS): Int =
        aggregate(deltas(samples), minDeltas)

    /** [estimate] for the integer outcomes a probe parser produces. */
    fun estimate(samples: IntArray, minDeltas: Int = BENCHMARK_MIN_DELTAS): Int =
        aggregate(deltas(samples), minDeltas)

    /** True only for a real measurement; [UNKNOWN_MS] is the absence of one. */
    fun isMeasured(value: Int): Boolean = value >= 0

    /** True while the live window still owes the reader a verdict. */
    fun isWarm(deltaCount: Int): Boolean = deltaCount >= LIVE_MIN_DELTAS
}

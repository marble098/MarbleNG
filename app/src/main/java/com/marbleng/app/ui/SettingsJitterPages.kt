package com.marbleng.app.ui

import com.marbleng.app.jitter.JitterWindow

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.marbleng.app.AppRepository
import com.marbleng.app.jitter.JitterAutoTuner
import com.marbleng.app.jitter.SmartJitterController
import com.marbleng.app.model.JitterSmartMode
import com.marbleng.app.model.SmartJitterDefaultsKeys
import com.marbleng.app.ui.theme.MarbleSpace
import com.marbleng.app.ui.theme.success
import com.marbleng.app.ui.theme.warning
import com.marbleng.app.core.JitterTruth

/**
 * MARBLE_SMART_JITTER_V238 — the Smart Jitter Reducer's page: the mode, the probe budget, the
 * switch rails, and the live readout the controller publishes from its own dispatcher.
 *
 * Persian is the lexicon (`trx`), the layout is the standard sub-page scaffold, and every value
 * shown comes from [AppRepository.jitterReducerState] — the page never measures anything itself.
 */
@Composable
fun SettingsSmartJitterPage(
    repo: AppRepository,
    onBack: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val s = repo.settings
    val live by repo.jitterReducer.state.collectAsState()
    val mode = JitterSmartMode.fromId(s.jitterSmartMode)

    MarbleExpressivePageScaffold(
        glyph = MarbleGlyph.GAUGE,
        tint = colors.success,
        title = trx("Smooth out the jitter"),
        onBack = onBack
    ) {
        item(key = "live") {
            Column(verticalArrangement = Arrangement.spacedBy(MarbleSpace.SM.dp)) {
                MarbleSectionHeader(title = trx("How the route feels right now"))
                MarbleCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(MarbleSpace.TILE.dp),
                        verticalArrangement = Arrangement.spacedBy(MarbleSpace.SM.dp)
                    ) {
                        val stateLabel = when {
                            mode == JitterSmartMode.OFF -> trx("Module is off")
                            live.running -> trx("Measuring the live tunnel")
                            else -> trx("Waiting for a live tunnel")
                        }
                        Text(
                            text = stateLabel,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            LiveStat(
                                label = trx("Jitter"),
                                value = if (live.jitterMs >= 0.0 && live.jitterSamples >= JitterTruth.LIVE_MIN_DELTAS) faDigits("${live.jitterMs.toInt()}") + " " + trx("ms") else "—"
                            )
                            LiveStat(
                                label = trx("Mean RTT"),
                                value = if (live.samples > 0) faDigits("${live.rttMeanMs.toInt()}") + " " + trx("ms") else "—"
                            )
                            LiveStat(
                                label = trx("Loss"),
                                value = if (live.samples > 0) faDigits("${live.lossPercent.toInt()}") + " ٪" else "—"
                            )
                            LiveStat(
                                label = trx("Score"),
                                value = live.currentScore?.let { faDigits("${it.toInt()}") } ?: "—"
                            )
                        }
                        if (live.series.size >= 2) {
                            JitterSparkline(series = live.series)
                            Text(
                                text = trx("Last two minutes"),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                        Text(
                            text = "${trx("Samples")}: ${faDigits("${live.validSamples}")} • " +
                                "${trx("Calm streak")}: ${faDigits("${live.calmStreak}")}" +
                                if (live.powerMultiplier > 1.0) {
                                    " • ${trx("Power saving: probing less")}"
                                } else {
                                    ""
                                },
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item(key = "switch-log") {
            Column(verticalArrangement = Arrangement.spacedBy(MarbleSpace.SM.dp)) {
                MarbleSectionHeader(title = trx("What changed lately"))
                MarbleCard {
                    if (live.switchLog.isEmpty()) {
                        Column(modifier = Modifier.fillMaxWidth().padding(MarbleSpace.TILE.dp)) {
                            Text(
                                text = trx("No switches yet — the current route is holding"),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                    } else {
                        live.switchLog.take(6).forEachIndexed { index, entry ->
                            if (index > 0) MarbleDivider()
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = MarbleSpace.TILE.dp, vertical = MarbleSpace.INNER.dp)
                            ) {
                                Text(
                                    text = "${entry.fromName.ifBlank { "—" }} → ${entry.toName}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = entry.reason,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "mode") {
            Column(verticalArrangement = Arrangement.spacedBy(MarbleSpace.SM.dp)) {
                MarbleSectionHeader(title = trx("How hard it should try"))
                MarbleCard {
                    val modes = listOf(
                        Triple(JitterSmartMode.OFF, trx("Off"), trx("No probe, no switch, no lock")),
                        Triple(
                            JitterSmartMode.BALANCED,
                            trx("Balanced"),
                            trx("Adaptive probe; switches only on clear, repeated evidence")
                        ),
                        Triple(
                            JitterSmartMode.AGGRESSIVE,
                            trx("Aggressive (calls & games)"),
                            trx("Fast probe, sensitive trigger, low-latency Wi-Fi lock")
                        )
                    )
                    modes.forEachIndexed { index, (candidate, title, subtitle) ->
                        if (index > 0) MarbleDivider()
                        MarbleChoiceRow(
                            title = title,
                            subtitle = subtitle,
                            selected = mode == candidate,
                            glyph = MarbleGlyph.GAUGE,
                            iconTint = when (candidate) {
                                JitterSmartMode.OFF -> colors.onSurfaceVariant
                                JitterSmartMode.BALANCED -> colors.primary
                                JitterSmartMode.AGGRESSIVE -> colors.warning
                            },
                            onClick = {
                                repo.updateSettings(s.copy(smartJitter = s.smartJitter.copy(mode = candidate.id)))
                                repo.refreshJitterReducerTuning()
                            }
                        )
                    }
                }
            }
        }

        item(key = "probe") {
            Column(verticalArrangement = Arrangement.spacedBy(MarbleSpace.SM.dp)) {
                MarbleSectionHeader(title = trx("How often it checks"))
                MarbleCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = MarbleSpace.TILE.dp, vertical = MarbleSpace.INNER.dp),
                        verticalArrangement = Arrangement.spacedBy(MarbleSpace.INNER.dp)
                    ) {
                        MarbleTextField(
                            label = trx("Probe endpoint (host)"),
                            value = s.jitterProbeHost,
                            monospace = true,
                            onValueChange = { raw ->
                                repo.updateSettings(
                                    s.copy(smartJitter = s.smartJitter.copy(probeHost = raw.trim().take(253)))
                                )
                            }
                        )
                        Text(
                            text = trx(
                                "A light HTTPS HEAD/204 request through the live tunnel — never ICMP, never user data"
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                    MarbleDivider()
                    MarbleNumberStepperRow(
                        title = trx("Probe interval"),
                        subtitle = trx("Stretches automatically while the network is calm"),
                        value = s.jitterProbeIntervalSec,
                        range = SmartJitterDefaultsKeys.INTERVAL_SEC_MIN..SmartJitterDefaultsKeys.INTERVAL_SEC_MAX,
                        suffix = " s",
                        glyph = MarbleGlyph.GAUGE,
                        iconTint = colors.tertiary,
                        onValueChange = {
                            repo.updateSettings(s.copy(smartJitter = s.smartJitter.copy(probeIntervalSec = it)))
                            repo.refreshJitterReducerTuning()
                        }
                    )
                    MarbleDivider()
                    MarbleNumberStepperRow(
                        title = trx("Minimum samples"),
                        subtitle = trx("No decision before this many valid probes"),
                        value = s.jitterMinSamples,
                        range = SmartJitterDefaultsKeys.MIN_SAMPLES_MIN..SmartJitterDefaultsKeys.MIN_SAMPLES_MAX,
                        glyph = MarbleGlyph.VAULT,
                        iconTint = colors.tertiary,
                        onValueChange = {
                            repo.updateSettings(s.copy(smartJitter = s.smartJitter.copy(minSamples = it)))
                            repo.refreshJitterReducerTuning()
                        }
                    )
                }
            }
        }

        item(key = "rails") {
            Column(verticalArrangement = Arrangement.spacedBy(MarbleSpace.SM.dp)) {
                MarbleSectionHeader(title = trx("When it may switch"))
                MarbleCard {
                    MarbleNumberStepperRow(
                        title = trx("Minimum improvement"),
                        subtitle = trx("A challenger must beat the live route by this much"),
                        value = s.jitterSwitchImprovePercent,
                        range = SmartJitterDefaultsKeys.IMPROVE_PERCENT_MIN..SmartJitterDefaultsKeys.IMPROVE_PERCENT_MAX,
                        suffix = " %",
                        glyph = MarbleGlyph.SPARK,
                        iconTint = colors.success,
                        onValueChange = {
                            repo.updateSettings(s.copy(smartJitter = s.smartJitter.copy(switchImprovePercent = it)))
                            repo.refreshJitterReducerTuning()
                        }
                    )
                    MarbleDivider()
                    MarbleNumberStepperRow(
                        title = trx("Switch cooldown"),
                        subtitle = trx("No two switches closer than this — no flapping"),
                        value = s.jitterSwitchCooldownSec,
                        range = SmartJitterDefaultsKeys.COOLDOWN_SEC_MIN..SmartJitterDefaultsKeys.COOLDOWN_SEC_MAX,
                        suffix = " s",
                        glyph = MarbleGlyph.POWER,
                        iconTint = colors.secondary,
                        onValueChange = {
                            repo.updateSettings(s.copy(smartJitter = s.smartJitter.copy(switchCooldownSec = it)))
                            repo.refreshJitterReducerTuning()
                        }
                    )
                }
            }
        }

        item(key = "tuner") {
            Column(verticalArrangement = Arrangement.spacedBy(MarbleSpace.SM.dp)) {
                MarbleSectionHeader(title = trx("Packet size tuner"))
                MarbleCard {
                    MarbleSwitchRow(
                        title = trx("Let the app settle on a packet size"),
                        subtitle = trx(
                            "Off by default. When on, a confirmed size can be written into the profile, and turning it off puts the old one back."
                        ),
                        checked = s.jitterAutoTunerEnabled,
                        glyph = MarbleGlyph.TUNERS,
                        iconTint = colors.secondary,
                        onCheckedChange = {
                            repo.updateSettings(s.copy(smartJitter = s.smartJitter.copy(autoTunerEnabled = it)))
                        }
                    )
                    if (s.jitterAutoTunerEnabled) {
                        MarbleDivider()
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(MarbleSpace.TILE.dp),
                            verticalArrangement = Arrangement.spacedBy(MarbleSpace.ROW_GAP.dp)
                        ) {
                            Text(
                                text = if (s.jitterTunerMtu in JitterAutoTuner.MTU_MIN..JitterAutoTuner.MTU_MAX) {
                                    trx("Applied packet size") + ": " + faDigits("${s.jitterTunerMtu}")
                                } else {
                                    trx("No MTU override applied — the adaptive policy decides")
                                },
                                style = MaterialTheme.typography.bodySmall
                            )
                            if (s.jitterTunerMtu != 0) {
                                Text(
                                    text = trx("Set to 0 to return to the adaptive policy"),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveStat(label: String, value: String) {
    // MARBLE_ONE_LANGUAGE_V281 — the live readout's four numbers used to be a fourth private
    // drawing of "a label and a value": `titleMedium` + Bold here, `titleMediumEmphasized` in
    // Subscriptions, `labelMedium` + tabular on Servers. One tile now, centred and value-first
    // because a gauge reads its number first, and flush because the card under it is the ground.
    MarbleStatTile(
        label = label,
        value = value,
        centered = true,
        valueFirst = true,
        emphasized = true,
        flush = true
    )
}

/** The two-minute series as one calm bar chart — Canvas only, no chart dependency. */
@Composable
private fun JitterSparkline(series: List<Double>) {
    val accent = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.surfaceContainer
    val samples = series.takeLast(SmartJitterController.SERIES_MAX)
    // The maximum is read before the draw scope: a @Composable value must not be read inside
    // Canvas (the compose-scope rule the project enforces).
    val peak = (samples.maxOrNull() ?: 1.0).coerceAtLeast(1.0)
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
    ) {
        if (samples.size < 2) return@Canvas
        val barWidth = size.width / samples.size
        samples.forEachIndexed { index, value ->
            val fraction = (value / peak).coerceIn(0.0, 1.0)
            val barHeight = (size.height * fraction).toFloat()
            drawRoundRect(
                color = if (fraction >= 0.999) accent else muted,
                topLeft = Offset(x = index * barWidth + barWidth * 0.15f, y = size.height - barHeight),
                size = Size(width = barWidth * 0.7f, height = barHeight),
                cornerRadius = CornerRadius(x = barWidth * 0.35f, y = barWidth * 0.35f)
            )
        }
    }
}

package com.marbleng.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.marbleng.app.model.AddServerAction
import com.marbleng.app.model.IntakeClassifier
import com.marbleng.app.model.IntakeKind
import com.marbleng.app.ui.theme.MarbleRadius
import com.marbleng.app.ui.theme.MarbleSpace
import com.marbleng.app.ui.theme.MarbleVeil
import com.marbleng.app.ui.theme.MarbleWash
import com.marbleng.app.ui.theme.warning

/**
 * MARBLE_INTAKE_GRID_V256 — the 2×2.
 *
 * The old sheet was four tabs over four verbs, each tab a list of rows, and the reader had to
 * classify their own clipboard before the app would look at it. This is the same four verbs as four
 * cards: one tap, no tab, and the clipboard card says what it found so nobody has to guess whether
 * copying a `vmess://` link was the right thing to do.
 *
 * Each cell is a `filledCardColors` card at 16dp — quieter than a row list and squarer than the
 * 24dp the rest of the app uses, because a control that is pressed and dismissed in one second
 * should feel like a key rather than a page.
 *
 * The grid is laid out as two rows of two `weight(1f)` cells rather than a `LazyVerticalGrid`: a
 * fixed four-item grid inside a bottom sheet has no scrolling to do, and a lazy grid inside a
 * `ColumnScope` sheet would need a height it does not own.
 */
@Composable
internal fun MarbleAddServerGrid(
    clipboardKind: IntakeKind,
    onAction: (AddServerAction) -> Unit,
    modifier: Modifier = Modifier
) {
    val cells = IntakeClassifier.gridOrder
    Column(
        modifier = modifier.fillMaxWidth().testTag("add-server-grid"),
        verticalArrangement = Arrangement.spacedBy(MarbleSpace.INNER.dp)
    ) {
        cells.chunked(2).forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(MarbleSpace.INNER.dp)
            ) {
                row.forEach { action ->
                    MarbleAddServerCell(
                        action = action,
                        detected = action == AddServerAction.CLIPBOARD &&
                            clipboardKind.isRecognised,
                        clipboardKind = clipboardKind,
                        onClick = { onAction(action) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

/**
 * One key. The glyph is a tonal chip in the top corner, the verb is the title, and the hint is the
 * one line that tells a reader what the verb will actually consume — including the clipboard card's
 * own reading of what is on it right now.
 */
@Composable
private fun MarbleAddServerCell(
    action: AddServerAction,
    detected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    clipboardKind: IntakeKind = IntakeKind.EMPTY
) {
    val colors = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val glyph = when (action) {
        AddServerAction.CLIPBOARD -> MarbleGlyph.COPY
        AddServerAction.SCAN_QR -> MarbleGlyph.QR
        AddServerAction.IMPORT_FILE -> MarbleGlyph.FOLDER
        AddServerAction.MANUAL -> MarbleGlyph.PENCIL
    }
    val motif = when (action) {
        AddServerAction.CLIPBOARD -> MarbleExpressiveMotif.CLOVER
        AddServerAction.SCAN_QR -> MarbleExpressiveMotif.DIAMOND
        AddServerAction.IMPORT_FILE -> MarbleExpressiveMotif.ARCH
        AddServerAction.MANUAL -> MarbleExpressiveMotif.SUNNY
    }
    val tint = when (action) {
        AddServerAction.CLIPBOARD -> colors.primary
        AddServerAction.SCAN_QR -> colors.secondary
        AddServerAction.IMPORT_FILE -> colors.tertiary
        AddServerAction.MANUAL -> colors.warning
    }
    val hint = if (action == AddServerAction.CLIPBOARD) {
        IntakeClassifier.clipboardCardHint(clipboardKind)
    } else {
        action.hint
    }

    // The clickable overload, not a `clickable` on the inner column: a card whose only tap target is
    // its content is a card with dead corners, and `fillMaxSize()` inside a `heightIn` card asks for
    // the whole screen's height — two rows of that push the second row off the window.
    // MARBLE_ONE_LANGUAGE_V281 — the four intake cells are the kit's card now: one corner (the
    // control rung, because a cell you tap is a control), one elevation answer and one colour slot.
    // The detected cell still lights up in the brand container, because that is meaning, not chrome.
    MarbleCard(
        onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        },
        modifier = modifier
            .heightIn(min = 112.dp)
            .testTag("add-server-cell-${action.id}"),
        shape = RoundedCornerShape(MarbleRadius.CONTROL.dp),
        containerColor = if (detected) colors.primaryContainer else colors.surfaceContainerHigh,
        contentColor = if (detected) colors.onPrimaryContainer else colors.onSurface,
        elevated = false
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(MarbleSpace.TILE.dp),
            verticalArrangement = Arrangement.spacedBy(MarbleSpace.SM.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(marbleExpressiveShape(motif))
                    .background(tint.copy(alpha = MarbleWash.TINT)),
                contentAlignment = Alignment.Center
            ) {
                MarbleGlyphIcon(
                    glyph = glyph,
                    color = tint,
                    weight = 1.18f,
                    modifier = Modifier.size(18.dp)
                )
            }
            Text(
                text = trx(action.title),
                color = if (detected) colors.onPrimaryContainer else colors.onSurface,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = trx(hint),
                color = if (detected) {
                    colors.onPrimaryContainer.copy(alpha = MarbleVeil.QUIET)
                } else {
                    colors.onSurfaceVariant
                },
                style = MaterialTheme.typography.labelSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * The one sentence the sheet owes the reader when it already knows what they copied. A tonal pill,
 * not an outline: the app is *offering* something it found, and an offer is a surface.
 */
@Composable
internal fun MarbleClipboardNotePill(
    kind: IntakeKind,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val note = IntakeClassifier.clipboardNote(kind)
    if (note.isBlank()) return

    // MARBLE_POLISH_V282 — this pill was the only *filled* secondary container on the intake page:
    // a 14dp spark sitting on a saturated lavender slab, which on Amoled/True-black was the
    // brightest object on the sheet and on every theme read as a warning rather than an offer. The
    // offer is now a wash of the ink it belongs to (one tone, one container, from the token file),
    // so it sits *under* the intake cells instead of over them, and the glyph keeps its contrast
    // because the ink is resolved with the ground instead of assumed.
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(percent = 50))
            .background(colors.secondary.copy(alpha = MarbleWash.SOFT))
            .clickable(role = Role.Button) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(horizontal = MarbleSpace.TILE.dp, vertical = MarbleSpace.MD.dp)
            .testTag("add-server-clipboard-note"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MarbleSpace.SM.dp)
    ) {
        MarbleGlyphIcon(
            glyph = MarbleGlyph.SPARK,
            color = colors.secondary,
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = trx(note),
            color = colors.onSurfaceVariant,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

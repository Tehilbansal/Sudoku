package com.example.sudoku.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.outlined.Backspace
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.JetBrainsMonoFamily

@Composable
fun GameActionToolbar(
    canUndo: Boolean,
    isNotesMode: Boolean,
    hintsRemaining: Int,
    onUndo: () -> Unit,
    onErase: () -> Unit,
    onToggleNotes: () -> Unit,
    onHint: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ActionToolButton(
            label = stringResource(R.string.action_undo),
            icon = Icons.AutoMirrored.Rounded.Undo,
            enabled = canUndo,
            isActive = false,
            badgeText = null,
            testTag = "undo_button",
            onClick = onUndo,
            modifier = Modifier.weight(1f)
        )
        ActionToolButton(
            label = stringResource(R.string.action_erase),
            icon = Icons.Outlined.Backspace,
            enabled = true,
            isActive = false,
            badgeText = null,
            testTag = "erase_button",
            onClick = onErase,
            modifier = Modifier.weight(1f)
        )
        ActionToolButton(
            label = stringResource(R.string.action_notes),
            icon = if (isNotesMode) Icons.Rounded.Edit else Icons.Outlined.Edit,
            enabled = true,
            isActive = isNotesMode,
            badgeText = stringResource(
                if (isNotesMode) R.string.action_notes_on else R.string.action_notes_off
            ),
            testTag = "notes_toggle_button",
            onClick = onToggleNotes,
            modifier = Modifier.weight(1f)
        )
        ActionToolButton(
            label = stringResource(R.string.action_hint),
            icon = Icons.Outlined.Lightbulb,
            enabled = hintsRemaining > 0,
            isActive = false,
            badgeText = hintsRemaining.toString(),
            testTag = "hint_button",
            onClick = onHint,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun ActionToolButton(
    label: String,
    icon: ImageVector,
    enabled: Boolean,
    isActive: Boolean,
    badgeText: String?,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val containerColor by animateColorAsState(
        targetValue = when {
            isActive -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.surface
        },
        label = "tool_bg_$testTag"
    )
    val contentColor by animateColorAsState(
        targetValue = when {
            isActive -> MaterialTheme.colorScheme.onPrimary
            else -> MaterialTheme.colorScheme.onSurface
        },
        label = "tool_fg_$testTag"
    )

    Surface(
        modifier = modifier
            .heightIn(min = 58.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTag),
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(
            width = 1.dp,
            color = if (isActive) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        ),
        tonalElevation = if (isActive) 3.dp else 1.dp
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp, horizontal = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = contentColor,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = contentColor
                )
            }

            if (badgeText != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = 4.dp)
                        .clip(CircleShape)
                        .background(
                            if (isActive) {
                                MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.22f)
                            } else {
                                MaterialTheme.colorScheme.primaryContainer
                            }
                        )
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                        color = if (isActive) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun SudokuNumberPad(
    remainingCounts: Map<Int, Int>,
    isNotesMode: Boolean,
    useGridLayout: Boolean,
    onDigitClick: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    if (useGridLayout) {
        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            for (row in 0 until 3) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (col in 0 until 3) {
                        val digit = row * 3 + col + 1
                        NumberPadKey(
                            digit = digit,
                            remaining = remainingCounts[digit] ?: 0,
                            isNotesMode = isNotesMode,
                            compact = false,
                            onClick = { onDigitClick(digit) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    } else {
        Row(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            for (digit in 1..9) {
                NumberPadKey(
                    digit = digit,
                    remaining = remainingCounts[digit] ?: 0,
                    isNotesMode = isNotesMode,
                    compact = true,
                    onClick = { onDigitClick(digit) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun NumberPadKey(
    digit: Int,
    remaining: Int,
    isNotesMode: Boolean,
    compact: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isExhausted = remaining <= 0
    val keyDesc = stringResource(R.string.cd_number_key, digit)

    Surface(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = if (compact) 58.dp else 64.dp)
            .alpha(if (isExhausted) 0.34f else 1f)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .semantics { contentDescription = keyDesc }
            .testTag("num_key_$digit"),
        shape = RoundedCornerShape(12.dp),
        color = if (isNotesMode) {
            MaterialTheme.colorScheme.surfaceVariant
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (isNotesMode) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        ),
        tonalElevation = if (isExhausted) 0.dp else 2.dp
    ) {
        Column(
            modifier = Modifier.padding(vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = digit.toString(),
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Bold,
                fontSize = if (compact) 21.sp else 24.sp,
                color = if (isNotesMode) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.primary
                }
            )
            Text(
                text = if (isExhausted) "✓" else remaining.toString(),
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
            )
        }
    }
}

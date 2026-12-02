package com.example.sudoku.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.outlined.Backspace
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.R
import com.example.sudoku.engine.Difficulty
import com.example.sudoku.online.EloUpdate
import com.example.sudoku.online.OnlineFlowState
import com.example.sudoku.online.OnlineMatch
import com.example.sudoku.ui.components.SudokuBoard
import com.example.sudoku.ui.components.SudokuNumberPad
import com.example.sudoku.ui.components.ToughnessPips
import com.example.sudoku.ui.components.accentColor
import com.example.sudoku.ui.components.containerColor
import com.example.sudoku.ui.formatDuration
import com.example.ui.theme.JetBrainsMonoFamily

@Composable
fun OnlineRaceScreen(
    flowState: OnlineFlowState,
    currentUserId: String,
    isDarkTheme: Boolean,
    onCellClick: (Int) -> Unit,
    onDigitClick: (Int) -> Unit,
    onUndo: () -> Unit,
    onErase: () -> Unit,
    onToggleNotes: () -> Unit,
    onRequestResign: () -> Unit,
    onDismissResign: () -> Unit,
    onConfirmResign: () -> Unit,
    onPlayAgain: () -> Unit,
    onBackToHub: () -> Unit,
    onToggleTheme: () -> Unit,
    modifier: Modifier = Modifier
) {
    val match = flowState.liveMatch
    val isActive = match?.status == "active"

    BackHandler {
        if (isActive) {
            onRequestResign()
        } else {
            onBackToHub()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing
    ) { innerPadding ->
        if (match == null || flowState.raceCells.size != 81) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(strokeWidth = 3.dp)
                    Text(
                        text = stringResource(R.string.race_syncing),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            return@Scaffold
        }

        val difficulty = match.difficultyEnum()
        val isFriendly = match.isFriendlyMatch()
        val editableTotal = match.editableCount.toInt().coerceAtLeast(1)
        val opponentName = match.opponentName(currentUserId)
        val myRating = match.myRating(currentUserId)
        val opponentRating = match.opponentRating(currentUserId)
        val opponentSolved = match.opponentSolved(currentUserId)
        val opponentMistakes = match.opponentMistakes(currentUserId)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            RaceTopBar(
                difficulty = difficulty,
                isFriendly = isFriendly,
                elapsedSeconds = flowState.raceElapsedSeconds,
                isDarkTheme = isDarkTheme,
                canResign = isActive,
                onToggleTheme = onToggleTheme,
                onRequestResign = onRequestResign,
                modifier = Modifier.widthIn(max = 920.dp)
            )

            Spacer(modifier = Modifier.height(6.dp))

            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 920.dp)
            ) {
                val availableWidth = maxWidth
                val availableHeight = maxHeight
                val isWideLayout = availableWidth >= 660.dp && availableWidth > availableHeight

                if (isWideLayout) {
                    val boardMaxSize = min(availableHeight - 16.dp, availableWidth * 0.54f)
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier.weight(1.1f),
                            contentAlignment = Alignment.Center
                        ) {
                            SudokuBoard(
                                cells = flowState.raceCells,
                                selectedIndex = flowState.selectedCellIndex,
                                conflictIndices = flowState.conflictIndices,
                                onCellClick = onCellClick,
                                modifier = Modifier.size(boardMaxSize)
                            )
                        }

                        Column(
                            modifier = Modifier
                                .weight(0.9f)
                                .fillMaxHeight(),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            HeadToHeadProgressCard(
                                isFriendly = isFriendly,
                                myRating = myRating,
                                mySolved = flowState.mySolvedCount,
                                myMistakes = flowState.myMistakes,
                                opponentName = opponentName,
                                opponentRating = opponentRating,
                                opponentSolved = opponentSolved,
                                opponentMistakes = opponentMistakes,
                                totalCells = editableTotal
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            RankedActionToolbar(
                                canUndo = flowState.canUndo,
                                isNotesMode = flowState.isNotesMode,
                                onUndo = onUndo,
                                onErase = onErase,
                                onToggleNotes = onToggleNotes
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            SudokuNumberPad(
                                remainingCounts = flowState.remainingCountsByDigit,
                                isNotesMode = flowState.isNotesMode,
                                useGridLayout = true,
                                onDigitClick = onDigitClick
                            )
                        }
                    }
                } else {
                    val boardMaxSize = min(availableWidth, (availableHeight - 252.dp).coerceAtLeast(220.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 540.dp)
                            .align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        HeadToHeadProgressCard(
                            isFriendly = isFriendly,
                            myRating = myRating,
                            mySolved = flowState.mySolvedCount,
                            myMistakes = flowState.myMistakes,
                            opponentName = opponentName,
                            opponentRating = opponentRating,
                            opponentSolved = opponentSolved,
                            opponentMistakes = opponentMistakes,
                            totalCells = editableTotal
                        )

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            SudokuBoard(
                                cells = flowState.raceCells,
                                selectedIndex = flowState.selectedCellIndex,
                                conflictIndices = flowState.conflictIndices,
                                onCellClick = onCellClick,
                                modifier = Modifier
                                    .size(boardMaxSize)
                                    .aspectRatio(1f)
                            )
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            RankedActionToolbar(
                                canUndo = flowState.canUndo,
                                isNotesMode = flowState.isNotesMode,
                                onUndo = onUndo,
                                onErase = onErase,
                                onToggleNotes = onToggleNotes
                            )
                            SudokuNumberPad(
                                remainingCounts = flowState.remainingCountsByDigit,
                                isNotesMode = flowState.isNotesMode,
                                useGridLayout = false,
                                onDigitClick = onDigitClick
                            )
                        }
                    }
                }
            }
        }

        if (flowState.showResignDialog) {
            val diffLabel = stringResource(difficulty.labelRes)
            AlertDialog(
                onDismissRequest = onDismissResign,
                title = {
                    Text(
                        stringResource(
                            if (isFriendly) R.string.race_friendly_resign_title
                            else R.string.race_resign_title
                        )
                    )
                },
                text = {
                    Text(
                        stringResource(
                            if (isFriendly) R.string.race_friendly_resign_message
                            else R.string.race_resign_message,
                            diffLabel
                        )
                    )
                },
                confirmButton = {
                    Button(
                        onClick = onConfirmResign,
                        modifier = Modifier.testTag("confirm_resign_button")
                    ) {
                        Text(stringResource(R.string.race_resign_confirm))
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismissResign) {
                        Text(stringResource(R.string.dialog_cancel))
                    }
                }
            )
        }

        if (match.status == "completed") {
            OnlineMatchResultDialog(
                match = match,
                currentUserId = currentUserId,
                mySolved = flowState.mySolvedCount,
                eloUpdate = flowState.appliedEloUpdate,
                onPlayAgain = onPlayAgain,
                onBackToHub = onBackToHub
            )
        }
    }
}

@Composable
private fun RaceTopBar(
    difficulty: Difficulty,
    isFriendly: Boolean,
    elapsedSeconds: Long,
    isDarkTheme: Boolean,
    canResign: Boolean,
    onToggleTheme: () -> Unit,
    onRequestResign: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = difficulty.containerColor(),
                border = BorderStroke(1.dp, difficulty.accentColor().copy(alpha = 0.35f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ToughnessPips(difficulty = difficulty)
                    Text(
                        text = stringResource(difficulty.labelRes),
                        style = MaterialTheme.typography.titleSmall,
                        color = difficulty.accentColor()
                    )
                }
            }

            Surface(
                shape = CircleShape,
                color = if (isFriendly) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    MaterialTheme.colorScheme.primaryContainer
                },
                modifier = Modifier.testTag(if (isFriendly) "race_badge_friendly" else "race_badge_ranked")
            ) {
                Text(
                    text = stringResource(
                        if (isFriendly) R.string.race_mode_friendly else R.string.race_mode_ranked
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isFriendly) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    },
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                )
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Text(
                text = formatDuration(elapsedSeconds),
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
            )
        }

        Spacer(modifier = Modifier.weight(1f))

        IconButton(
            onClick = onToggleTheme,
            modifier = Modifier.testTag("race_theme_toggle_button")
        ) {
            Icon(
                imageVector = if (isDarkTheme) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                contentDescription = stringResource(R.string.cd_toggle_theme),
                tint = MaterialTheme.colorScheme.onBackground
            )
        }

        IconButton(
            onClick = onRequestResign,
            enabled = canResign,
            modifier = Modifier.testTag("resign_match_button")
        ) {
            Icon(
                imageVector = Icons.Outlined.Flag,
                contentDescription = stringResource(R.string.cd_resign_match),
                tint = MaterialTheme.colorScheme.error
            )
        }
    }
}

@Composable
private fun HeadToHeadProgressCard(
    isFriendly: Boolean,
    myRating: Int,
    mySolved: Int,
    myMistakes: Int,
    opponentName: String,
    opponentRating: Int,
    opponentSolved: Int,
    opponentMistakes: Int,
    totalCells: Int
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("head_to_head_progress_card"),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PlayerProgressRow(
                label = stringResource(R.string.race_you_label),
                rating = if (isFriendly) null else myRating,
                solved = mySolved,
                total = totalCells,
                mistakes = myMistakes,
                barColor = MaterialTheme.colorScheme.primary
            )
            PlayerProgressRow(
                label = opponentName,
                rating = if (isFriendly) null else opponentRating,
                solved = opponentSolved,
                total = totalCells,
                mistakes = opponentMistakes,
                barColor = MaterialTheme.colorScheme.secondary
            )
        }
    }
}

@Composable
private fun PlayerProgressRow(
    label: String,
    rating: Int?,
    solved: Int,
    total: Int,
    mistakes: Int,
    barColor: Color
) {
    val targetFraction = (solved.toFloat() / total.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = tween(durationMillis = 220),
        label = "race_progress_$label"
    )

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(barColor)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (rating != null) {
                    Text(
                        text = "($rating)",
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // 3 mistake pips
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    for (m in 1..3) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(
                                    if (m <= mistakes) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant
                                    }
                                )
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.race_cells_progress, solved, total),
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.labelMedium,
                    color = barColor
                )
            }
        }

        LinearProgressIndicator(
            progress = { animatedProgress },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(CircleShape),
            color = barColor,
            trackColor = barColor.copy(alpha = 0.14f)
        )
    }
}

/**
 * Competitive ranked toolbar: Undo, Erase, and Notes only (Hints disabled in ranked online matches).
 */
@Composable
private fun RankedActionToolbar(
    canUndo: Boolean,
    isNotesMode: Boolean,
    onUndo: () -> Unit,
    onErase: () -> Unit,
    onToggleNotes: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RankedToolButton(
            label = stringResource(R.string.action_undo),
            icon = Icons.AutoMirrored.Rounded.Undo,
            enabled = canUndo,
            isActive = false,
            badgeText = null,
            testTag = "race_undo_button",
            onClick = onUndo,
            modifier = Modifier.weight(1f)
        )
        RankedToolButton(
            label = stringResource(R.string.action_erase),
            icon = Icons.Outlined.Backspace,
            enabled = true,
            isActive = false,
            badgeText = null,
            testTag = "race_erase_button",
            onClick = onErase,
            modifier = Modifier.weight(1f)
        )
        RankedToolButton(
            label = stringResource(R.string.action_notes),
            icon = if (isNotesMode) Icons.Rounded.Edit else Icons.Outlined.Edit,
            enabled = true,
            isActive = isNotesMode,
            badgeText = stringResource(
                if (isNotesMode) R.string.action_notes_on else R.string.action_notes_off
            ),
            testTag = "race_notes_toggle_button",
            onClick = onToggleNotes,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun RankedToolButton(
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
        targetValue = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
        label = "race_tool_bg_$testTag"
    )
    val contentColor by animateColorAsState(
        targetValue = if (isActive) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        label = "race_tool_fg_$testTag"
    )

    Surface(
        modifier = modifier
            .heightIn(min = 54.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTag),
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(
            width = 1.dp,
            color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        tonalElevation = if (isActive) 3.dp else 1.dp
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp, horizontal = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = contentColor,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.height(2.dp))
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
                        .clip(CircleShape)
                        .background(
                            if (isActive) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.22f)
                            else MaterialTheme.colorScheme.primaryContainer
                        )
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                        color = if (isActive) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }
    }
}

@Composable
private fun OnlineMatchResultDialog(
    match: OnlineMatch,
    currentUserId: String,
    mySolved: Int,
    eloUpdate: EloUpdate?,
    onPlayAgain: () -> Unit,
    onBackToHub: () -> Unit
) {
    val didWin = match.winnerId == currentUserId
    val isFriendly = match.isFriendlyMatch()
    val difficulty = match.difficultyEnum()
    val difficultyLabel = stringResource(difficulty.labelRes)
    val opponentName = match.opponentName(currentUserId)
    val editableTotal = match.editableCount.toInt().coerceAtLeast(1)

    val reasonText = when (match.finishReason) {
        "solved" -> if (didWin) {
            stringResource(R.string.race_reason_you_solved)
        } else {
            stringResource(R.string.race_reason_opponent_solved, opponentName)
        }
        "mistakes" -> if (didWin) {
            stringResource(R.string.race_reason_opponent_mistakes, opponentName)
        } else {
            stringResource(R.string.race_reason_you_mistakes)
        }
        "forfeit" -> if (didWin) {
            stringResource(R.string.race_reason_opponent_forfeit, opponentName)
        } else {
            stringResource(R.string.race_reason_you_forfeit)
        }
        else -> ""
    }

    Dialog(onDismissRequest = onBackToHub) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("online_match_result_dialog"),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (isFriendly) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Text(
                            text = stringResource(R.string.friends_unranked_badge),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }

                if (didWin) {
                    Image(
                        painter = painterResource(id = R.drawable.img_victory_seal_1796043770932),
                        contentDescription = stringResource(R.string.cd_victory_seal),
                        modifier = Modifier
                            .size(84.dp)
                            .clip(CircleShape),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.secondaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        ToughnessPips(difficulty = difficulty)
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = stringResource(
                        if (didWin) R.string.race_result_victory else R.string.race_result_defeat
                    ),
                    style = MaterialTheme.typography.headlineMedium,
                    color = if (didWin) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = reasonText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(18.dp))

                // Friendly notice OR Ranked Elo Rating Change Card
                if (isFriendly) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("friendly_match_unranked_notice"),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
                    ) {
                        Text(
                            text = stringResource(R.string.race_friendly_result_notice),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                } else if (eloUpdate != null) {
                    val deltaSign = if (eloUpdate.delta >= 0) "+" else ""
                    val deltaColor = if (eloUpdate.delta >= 0) {
                        difficulty.accentColor()
                    } else {
                        MaterialTheme.colorScheme.error
                    }
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = difficulty.containerColor()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = stringResource(R.string.race_elo_card_title, difficultyLabel),
                                style = MaterialTheme.typography.labelSmall,
                                color = difficulty.accentColor()
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "${eloUpdate.oldRating} → ${eloUpdate.newRating}",
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Surface(
                                    shape = CircleShape,
                                    color = deltaColor.copy(alpha = 0.16f)
                                ) {
                                    Text(
                                        text = "$deltaSign${eloUpdate.delta}",
                                        fontFamily = JetBrainsMonoFamily,
                                        fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = deltaColor,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }

                // Match summary stats
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp, horizontal = 12.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        ResultStat(
                            label = stringResource(R.string.race_you_label),
                            value = "$mySolved/$editableTotal"
                        )
                        ResultStat(
                            label = opponentName.take(12),
                            value = "${match.opponentSolved(currentUserId)}/$editableTotal"
                        )
                        ResultStat(
                            label = stringResource(R.string.game_time_label),
                            value = formatDuration(match.winnerTimeSeconds)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                if (isFriendly) {
                    Button(
                        onClick = onBackToHub,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("race_back_to_friends_button")
                    ) {
                        Text(stringResource(R.string.race_back_to_friends))
                    }
                } else {
                    Button(
                        onClick = onPlayAgain,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("race_play_again_button")
                    ) {
                        Text(stringResource(R.string.race_play_again))
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onBackToHub,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("race_back_to_hub_button")
                    ) {
                        Text(stringResource(R.string.race_back_to_hub))
                    }
                }
            }
        }
    }
}

@Composable
private fun ResultStat(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = value,
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

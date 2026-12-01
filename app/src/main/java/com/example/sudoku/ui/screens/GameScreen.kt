package com.example.sudoku.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import com.example.R
import com.example.sudoku.engine.Difficulty
import com.example.sudoku.ui.SudokuUiState
import com.example.sudoku.ui.components.GameActionToolbar
import com.example.sudoku.ui.components.MistakeLimitDialog
import com.example.sudoku.ui.components.NewGameDifficultyDialog
import com.example.sudoku.ui.components.SudokuBoard
import com.example.sudoku.ui.components.SudokuNumberPad
import com.example.sudoku.ui.components.ToughnessPips
import com.example.sudoku.ui.components.VictoryDialog
import com.example.sudoku.ui.components.accentColor
import com.example.sudoku.ui.components.containerColor
import com.example.sudoku.ui.formatDuration
import com.example.ui.theme.JetBrainsMonoFamily

@Composable
fun GameScreen(
    uiState: SudokuUiState,
    isDarkTheme: Boolean,
    onBackHome: () -> Unit,
    onCellClick: (Int) -> Unit,
    onDigitClick: (Int) -> Unit,
    onUndo: () -> Unit,
    onErase: () -> Unit,
    onToggleNotes: () -> Unit,
    onHint: () -> Unit,
    onTogglePause: () -> Unit,
    onOpenNewGameDialog: () -> Unit,
    onDismissNewGameDialog: () -> Unit,
    onStartNewGame: (Difficulty) -> Unit,
    onContinueAfterMistakeLimit: () -> Unit,
    onToggleTheme: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler {
        onBackHome()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            GameTopBar(
                difficulty = uiState.difficulty,
                isPaused = uiState.isPaused,
                isDarkTheme = isDarkTheme,
                onBackHome = onBackHome,
                onDifficultyPillClick = onOpenNewGameDialog,
                onNewGameClick = onOpenNewGameDialog,
                onToggleTheme = onToggleTheme,
                onTogglePause = onTogglePause,
                modifier = Modifier.widthIn(max = 920.dp)
            )

            Spacer(modifier = Modifier.height(8.dp))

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
                    val boardMaxSize = min(availableHeight - 16.dp, availableWidth * 0.56f)
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier.weight(1.15f),
                            contentAlignment = Alignment.Center
                        ) {
                            BoardContainer(
                                uiState = uiState,
                                onCellClick = onCellClick,
                                onTogglePause = onTogglePause,
                                onStartNewGame = { onStartNewGame(uiState.difficulty) },
                                modifier = Modifier.size(boardMaxSize)
                            )
                        }

                        Column(
                            modifier = Modifier
                                .weight(0.85f)
                                .fillMaxHeight(),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            GameStatsStrip(
                                difficulty = uiState.difficulty,
                                mistakes = uiState.mistakes,
                                maxMistakes = uiState.maxMistakes,
                                allowUnlimitedMistakes = uiState.allowUnlimitedMistakes,
                                elapsedSeconds = uiState.elapsedSeconds
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            GameActionToolbar(
                                canUndo = uiState.canUndo,
                                isNotesMode = uiState.isNotesMode,
                                hintsRemaining = uiState.hintsRemaining,
                                onUndo = onUndo,
                                onErase = onErase,
                                onToggleNotes = onToggleNotes,
                                onHint = onHint
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            SudokuNumberPad(
                                remainingCounts = uiState.remainingCountsByDigit,
                                isNotesMode = uiState.isNotesMode,
                                useGridLayout = true,
                                onDigitClick = onDigitClick
                            )
                        }
                    }
                } else {
                    val boardMaxSize = min(availableWidth, (availableHeight - 216.dp).coerceAtLeast(240.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 540.dp)
                            .align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        GameStatsStrip(
                            difficulty = uiState.difficulty,
                            mistakes = uiState.mistakes,
                            maxMistakes = uiState.maxMistakes,
                            allowUnlimitedMistakes = uiState.allowUnlimitedMistakes,
                            elapsedSeconds = uiState.elapsedSeconds
                        )

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            BoardContainer(
                                uiState = uiState,
                                onCellClick = onCellClick,
                                onTogglePause = onTogglePause,
                                onStartNewGame = { onStartNewGame(uiState.difficulty) },
                                modifier = Modifier.size(boardMaxSize)
                            )
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            GameActionToolbar(
                                canUndo = uiState.canUndo,
                                isNotesMode = uiState.isNotesMode,
                                hintsRemaining = uiState.hintsRemaining,
                                onUndo = onUndo,
                                onErase = onErase,
                                onToggleNotes = onToggleNotes,
                                onHint = onHint
                            )

                            SudokuNumberPad(
                                remainingCounts = uiState.remainingCountsByDigit,
                                isNotesMode = uiState.isNotesMode,
                                useGridLayout = false,
                                onDigitClick = onDigitClick
                            )
                        }
                    }
                }
            }
        }
    }

    if (uiState.isVictory) {
        VictoryDialog(
            difficulty = uiState.difficulty,
            elapsedSeconds = uiState.elapsedSeconds,
            mistakes = uiState.mistakes,
            isNewBestTime = uiState.isNewBestTime,
            onPlayAgain = { onStartNewGame(uiState.difficulty) },
            onChangeLevel = onBackHome
        )
    }

    if (uiState.showMistakeLimitDialog) {
        MistakeLimitDialog(
            difficulty = uiState.difficulty,
            onContinueSolving = onContinueAfterMistakeLimit,
            onStartNewPuzzle = { onStartNewGame(uiState.difficulty) }
        )
    }

    if (uiState.showNewGameDialog) {
        NewGameDifficultyDialog(
            currentDifficulty = uiState.difficulty,
            onSelectDifficulty = onStartNewGame,
            onDismiss = onDismissNewGameDialog
        )
    }
}

@Composable
private fun GameTopBar(
    difficulty: Difficulty,
    isPaused: Boolean,
    isDarkTheme: Boolean,
    onBackHome: () -> Unit,
    onDifficultyPillClick: () -> Unit,
    onNewGameClick: () -> Unit,
    onToggleTheme: () -> Unit,
    onTogglePause: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = onBackHome,
            modifier = Modifier.testTag("back_home_button")
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = stringResource(R.string.cd_back_home),
                tint = MaterialTheme.colorScheme.onBackground
            )
        }

        Surface(
            modifier = Modifier
                .clip(CircleShape)
                .clickable(onClick = onDifficultyPillClick)
                .testTag("difficulty_switch_pill"),
            shape = CircleShape,
            color = difficulty.containerColor(),
            border = BorderStroke(1.dp, difficulty.accentColor().copy(alpha = 0.35f))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ToughnessPips(difficulty = difficulty)
                Text(
                    text = stringResource(difficulty.labelRes),
                    style = MaterialTheme.typography.titleSmall,
                    color = difficulty.accentColor()
                )
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        IconButton(
            onClick = onNewGameClick,
            modifier = Modifier.testTag("new_puzzle_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = stringResource(R.string.cd_new_puzzle),
                tint = MaterialTheme.colorScheme.onBackground
            )
        }

        IconButton(
            onClick = onToggleTheme,
            modifier = Modifier.testTag("game_theme_toggle_button")
        ) {
            Icon(
                imageVector = if (isDarkTheme) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                contentDescription = stringResource(R.string.cd_toggle_theme),
                tint = MaterialTheme.colorScheme.onBackground
            )
        }

        IconButton(
            onClick = onTogglePause,
            modifier = Modifier.testTag("pause_toggle_button")
        ) {
            Icon(
                imageVector = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                contentDescription = stringResource(
                    if (isPaused) R.string.cd_resume_game else R.string.cd_pause_game
                ),
                tint = MaterialTheme.colorScheme.onBackground
            )
        }
    }
}

@Composable
private fun GameStatsStrip(
    difficulty: Difficulty,
    mistakes: Int,
    maxMistakes: Int,
    allowUnlimitedMistakes: Boolean,
    elapsedSeconds: Long
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatColumn(
                label = stringResource(R.string.game_difficulty_label),
                value = stringResource(difficulty.labelRes),
                valueColor = difficulty.accentColor(),
                alignment = Alignment.Start
            )
            StatColumn(
                label = stringResource(R.string.game_mistakes_label),
                value = if (allowUnlimitedMistakes) "$mistakes" else "$mistakes / $maxMistakes",
                valueColor = if (mistakes > 0) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                monospace = true,
                alignment = Alignment.CenterHorizontally
            )
            StatColumn(
                label = stringResource(R.string.game_time_label),
                value = formatDuration(elapsedSeconds),
                valueColor = MaterialTheme.colorScheme.onSurface,
                monospace = true,
                alignment = Alignment.End
            )
        }
    }
}

@Composable
private fun StatColumn(
    label: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color,
    alignment: Alignment.Horizontal,
    monospace: Boolean = false
) {
    Column(horizontalAlignment = alignment) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = if (monospace) {
                MaterialTheme.typography.titleSmall.copy(
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Bold
                )
            } else {
                MaterialTheme.typography.titleSmall
            },
            color = valueColor
        )
    }
}

@Composable
private fun BoardContainer(
    uiState: SudokuUiState,
    onCellClick: (Int) -> Unit,
    onTogglePause: () -> Unit,
    onStartNewGame: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.aspectRatio(1f),
        contentAlignment = Alignment.Center
    ) {
        if (uiState.cells.size == 81) {
            SudokuBoard(
                cells = uiState.cells,
                selectedIndex = uiState.selectedIndex,
                conflictIndices = uiState.conflictIndices,
                onCellClick = onCellClick,
                modifier = Modifier.fillMaxSize()
            )
        }

        // Generating overlay
        AnimatedVisibility(
            visible = uiState.isGenerating,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface
            ) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.primary,
                        strokeWidth = 3.dp
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = stringResource(R.string.game_generating_puzzle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Pause privacy curtain hiding board while clock is paused
        AnimatedVisibility(
            visible = uiState.isPaused && !uiState.isGenerating,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("pause_overlay"),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(28.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Pause,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = stringResource(R.string.pause_title),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.pause_message),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(22.dp))
                    Button(
                        onClick = onTogglePause,
                        modifier = Modifier
                            .fillMaxWidth(0.75f)
                            .height(48.dp)
                            .testTag("pause_resume_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.pause_resume_button))
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onStartNewGame,
                        modifier = Modifier
                            .fillMaxWidth(0.75f)
                            .height(48.dp)
                            .testTag("pause_new_puzzle_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(stringResource(R.string.pause_restart_button))
                    }
                }
            }
        }
    }
}

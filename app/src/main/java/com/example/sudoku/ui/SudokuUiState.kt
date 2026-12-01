package com.example.sudoku.ui

import com.example.sudoku.data.DifficultyStats
import com.example.sudoku.engine.Difficulty
import com.example.sudoku.engine.SudokuCell
import com.example.sudoku.engine.SudokuGenerator

enum class AppScreen {
    HOME,
    GAME
}

data class BoardSnapshot(
    val cells: List<SudokuCell>,
    val selectedIndex: Int?
)

data class SudokuUiState(
    val screen: AppScreen = AppScreen.HOME,
    val difficulty: Difficulty = Difficulty.EASY,
    val cells: List<SudokuCell> = emptyList(),
    val selectedIndex: Int? = null,
    val isNotesMode: Boolean = false,
    val isPaused: Boolean = false,
    val isGenerating: Boolean = false,
    val isVictory: Boolean = false,
    val isNewBestTime: Boolean = false,
    val showMistakeLimitDialog: Boolean = false,
    val allowUnlimitedMistakes: Boolean = false,
    val showNewGameDialog: Boolean = false,
    val mistakes: Int = 0,
    val maxMistakes: Int = 3,
    val hintsRemaining: Int = 3,
    val elapsedSeconds: Long = 0L,
    val canUndo: Boolean = false,
    val darkThemeOverride: Boolean? = null,
    val statsByDifficulty: Map<Difficulty, DifficultyStats> = Difficulty.entries.associateWith {
        DifficultyStats()
    }
) {
    val hasActiveGame: Boolean
        get() = cells.size == 81 && !isVictory

    val selectedCell: SudokuCell?
        get() = selectedIndex?.let { cells.getOrNull(it) }

    val conflictIndices: Set<Int>
        get() = if (cells.size == 81) SudokuGenerator.findConflictIndices(cells) else emptySet()

    val remainingCountsByDigit: Map<Int, Int>
        get() {
            if (cells.size != 81) return (1..9).associateWith { 9 }
            val validCounts = IntArray(10)
            for (cell in cells) {
                if (cell.value in 1..9 && cell.value == cell.solution) {
                    validCounts[cell.value]++
                }
            }
            return (1..9).associateWith { d -> (9 - validCounts[d]).coerceAtLeast(0) }
        }

    val progressPercent: Int
        get() {
            if (cells.size != 81) return 0
            val editableTotal = cells.count { !it.isGiven }
            if (editableTotal == 0) return 100
            val solvedEditable = cells.count { !it.isGiven && it.value == it.solution }
            return ((solvedEditable * 100f) / editableTotal).toInt().coerceIn(0, 100)
        }
}

fun formatDuration(seconds: Long): String {
    val safe = seconds.coerceAtLeast(0L)
    val mins = safe / 60
    val secs = safe % 60
    return "%02d:%02d".format(mins, secs)
}

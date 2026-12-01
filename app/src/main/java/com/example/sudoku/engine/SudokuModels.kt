package com.example.sudoku.engine

import androidx.annotation.StringRes
import com.example.R

enum class Difficulty(
    val id: String,
    val levelRank: Int,
    @StringRes val labelRes: Int,
    @StringRes val descriptionRes: Int,
    @StringRes val cluesLabelRes: Int,
    val targetCluesRange: IntRange,
    val maxHints: Int = 3
) {
    EASY(
        id = "easy",
        levelRank = 1,
        labelRes = R.string.difficulty_easy,
        descriptionRes = R.string.difficulty_easy_desc,
        cluesLabelRes = R.string.difficulty_easy_clues,
        targetCluesRange = 42..46
    ),
    MEDIUM(
        id = "medium",
        levelRank = 2,
        labelRes = R.string.difficulty_medium,
        descriptionRes = R.string.difficulty_medium_desc,
        cluesLabelRes = R.string.difficulty_medium_clues,
        targetCluesRange = 33..36
    ),
    HARD(
        id = "hard",
        levelRank = 3,
        labelRes = R.string.difficulty_hard,
        descriptionRes = R.string.difficulty_hard_desc,
        cluesLabelRes = R.string.difficulty_hard_clues,
        targetCluesRange = 25..28
    )
}

data class SudokuCell(
    val row: Int,
    val col: Int,
    val value: Int,
    val solution: Int,
    val isGiven: Boolean,
    val notes: Set<Int> = emptySet(),
    val isHinted: Boolean = false
) {
    val index: Int get() = row * 9 + col
    val box: Int get() = (row / 3) * 3 + (col / 3)
    val isWrong: Boolean get() = value != 0 && !isGiven && value != solution
}

data class GeneratedPuzzle(
    val difficulty: Difficulty,
    val puzzle: IntArray,
    val solution: IntArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is GeneratedPuzzle) return false
        return difficulty == other.difficulty &&
            puzzle.contentEquals(other.puzzle) &&
            solution.contentEquals(other.solution)
    }

    override fun hashCode(): Int {
        var result = difficulty.hashCode()
        result = 31 * result + puzzle.contentHashCode()
        result = 31 * result + solution.contentHashCode()
        return result
    }
}

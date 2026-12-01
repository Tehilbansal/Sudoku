package com.example

import com.example.sudoku.engine.Difficulty
import com.example.sudoku.engine.SudokuGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class SudokuGeneratorTest {

    @Test
    fun generatesValidUniquePuzzlesAcrossAllThreeDifficulties() {
        val random = Random(42)

        for (difficulty in Difficulty.entries) {
            val generated = SudokuGenerator.generate(difficulty, random)

            // Solution grid must be a valid complete Sudoku board.
            assertTrue(
                "Solution for $difficulty should be valid",
                SudokuGenerator.isValidCompleteGrid(generated.solution)
            )

            // Every given clue must match the solution.
            for (i in 0 until 81) {
                if (generated.puzzle[i] != 0) {
                    assertEquals(generated.solution[i], generated.puzzle[i])
                }
            }

            // Puzzle must have a mathematically unique solution.
            assertEquals(
                "Puzzle for $difficulty must have exactly one solution",
                1,
                SudokuGenerator.countSolutions(generated.puzzle, limit = 2)
            )

            // Clue count should respect the difficulty tier hierarchy.
            val clueCount = generated.puzzle.count { it != 0 }
            assertTrue(
                "Expected clues for $difficulty in ${difficulty.targetCluesRange}, got $clueCount",
                clueCount in difficulty.targetCluesRange.first..(difficulty.targetCluesRange.last + 3)
            )
        }
    }

    @Test
    fun difficultyLevelsHaveStrictlyDecreasingClueTargets() {
        assertTrue(Difficulty.EASY.targetCluesRange.first > Difficulty.MEDIUM.targetCluesRange.last)
        assertTrue(Difficulty.MEDIUM.targetCluesRange.first > Difficulty.HARD.targetCluesRange.last)
    }
}

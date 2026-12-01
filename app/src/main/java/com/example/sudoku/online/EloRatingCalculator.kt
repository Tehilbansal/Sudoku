package com.example.sudoku.online

import kotlin.math.pow
import kotlin.math.roundToInt

data class EloUpdate(
    val oldRating: Int,
    val newRating: Int,
    val delta: Int
)

object EloRatingCalculator {
    const val INITIAL_RATING = 1200
    const val MIN_RATING = 100
    const val MAX_RATING = 4000
    private const val K_FACTOR = 32.0

    fun computeUpdate(myRating: Int, opponentRating: Int, won: Boolean): EloUpdate {
        val expected = 1.0 / (1.0 + 10.0.pow((opponentRating - myRating) / 400.0))
        val actual = if (won) 1.0 else 0.0
        val rawDelta = (K_FACTOR * (actual - expected)).roundToInt()
        val boundedDelta = when {
            won -> rawDelta.coerceIn(1, 39)
            else -> rawDelta.coerceIn(-39, -1)
        }
        val nextRating = (myRating + boundedDelta).coerceIn(MIN_RATING, MAX_RATING)
        return EloUpdate(
            oldRating = myRating,
            newRating = nextRating,
            delta = nextRating - myRating
        )
    }

    /**
     * Progressively widens the rating window while waiting in the matchmaking lobby.
     */
    fun matchmakingWindowForElapsedSeconds(elapsedSeconds: Long): Int = when {
        elapsedSeconds < 10L -> 75
        elapsedSeconds < 25L -> 150
        elapsedSeconds < 45L -> 300
        else -> 600
    }
}

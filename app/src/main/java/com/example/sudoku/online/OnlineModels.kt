package com.example.sudoku.online

import androidx.annotation.Keep
import com.example.sudoku.engine.Difficulty
import com.example.sudoku.engine.SudokuCell
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

@Keep
@IgnoreExtraProperties
data class PlayerProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "Player",
    val easyRating: Long = EloRatingCalculator.INITIAL_RATING.toLong(),
    val easyWins: Long = 0L,
    val easyLosses: Long = 0L,
    val mediumRating: Long = EloRatingCalculator.INITIAL_RATING.toLong(),
    val mediumWins: Long = 0L,
    val mediumLosses: Long = 0L,
    val hardRating: Long = EloRatingCalculator.INITIAL_RATING.toLong(),
    val hardWins: Long = 0L,
    val hardLosses: Long = 0L,
    val lastAppliedMatchId: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun ratingFor(difficulty: Difficulty): Int = when (difficulty) {
        Difficulty.EASY -> easyRating.toInt()
        Difficulty.MEDIUM -> mediumRating.toInt()
        Difficulty.HARD -> hardRating.toInt()
    }

    fun winsFor(difficulty: Difficulty): Int = when (difficulty) {
        Difficulty.EASY -> easyWins.toInt()
        Difficulty.MEDIUM -> mediumWins.toInt()
        Difficulty.HARD -> hardWins.toInt()
    }

    fun lossesFor(difficulty: Difficulty): Int = when (difficulty) {
        Difficulty.EASY -> easyLosses.toInt()
        Difficulty.MEDIUM -> mediumLosses.toInt()
        Difficulty.HARD -> hardLosses.toInt()
    }
}

@Keep
@IgnoreExtraProperties
data class LeaderboardEntry(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "Player",
    val difficulty: String = Difficulty.EASY.id,
    val rating: Long = EloRatingCalculator.INITIAL_RATING.toLong(),
    val wins: Long = 0L,
    val losses: Long = 0L,
    val lastAppliedMatchId: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class QueueEntry(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "Player",
    val difficulty: String = Difficulty.EASY.id,
    val rating: Long = EloRatingCalculator.INITIAL_RATING.toLong(),
    val status: String = "waiting",
    val matchId: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class OnlineMatch(
    @DocumentId val id: String = "",
    val difficulty: String = Difficulty.EASY.id,
    val player1Id: String = "",
    val player2Id: String = "",
    val player1Name: String = "Player 1",
    val player2Name: String = "Player 2",
    val player1Rating: Long = EloRatingCalculator.INITIAL_RATING.toLong(),
    val player2Rating: Long = EloRatingCalculator.INITIAL_RATING.toLong(),
    val puzzleDigits: String = "",
    val solutionDigits: String = "",
    val editableCount: Long = 0L,
    val status: String = "active",
    val player1Solved: Long = 0L,
    val player2Solved: Long = 0L,
    val player1Mistakes: Long = 0L,
    val player2Mistakes: Long = 0L,
    val winnerId: String = "",
    val finishReason: String = "",
    val winnerTimeSeconds: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun difficultyEnum(): Difficulty =
        Difficulty.entries.firstOrNull { it.id == difficulty } ?: Difficulty.EASY

    fun isPlayerOne(uid: String): Boolean = player1Id == uid

    fun opponentId(uid: String): String = if (isPlayerOne(uid)) player2Id else player1Id

    fun opponentName(uid: String): String = if (isPlayerOne(uid)) player2Name else player1Name

    fun myName(uid: String): String = if (isPlayerOne(uid)) player1Name else player2Name

    fun myRating(uid: String): Int =
        (if (isPlayerOne(uid)) player1Rating else player2Rating).toInt()

    fun opponentRating(uid: String): Int =
        (if (isPlayerOne(uid)) player2Rating else player1Rating).toInt()

    fun opponentSolved(uid: String): Int =
        (if (isPlayerOne(uid)) player2Solved else player1Solved).toInt()

    fun opponentMistakes(uid: String): Int =
        (if (isPlayerOne(uid)) player2Mistakes else player1Mistakes).toInt()

    fun toInitialSudokuCells(): List<SudokuCell> {
        if (puzzleDigits.length != 81 || solutionDigits.length != 81) return emptyList()
        return List(81) { index ->
            val clue = puzzleDigits[index].digitToIntOrNull() ?: 0
            val sol = solutionDigits[index].digitToIntOrNull() ?: 1
            SudokuCell(
                row = index / 9,
                col = index % 9,
                value = clue,
                solution = sol,
                isGiven = clue != 0
            )
        }
    }
}

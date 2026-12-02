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
    val accountName: String = "",
    val displayName: String = "Zen Player",
    val username: String = "",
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
    fun effectiveAccountName(): String = accountName.ifBlank { displayName.ifBlank { "Zen Player" } }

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
data class UsernameClaim(
    @DocumentId val id: String = "",
    val username: String = "",
    val userId: String = "",
    val displayName: String = "Zen Player",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class FriendInvite(
    @DocumentId val id: String = "",
    val senderId: String = "",
    val senderDisplayName: String = "Zen Player",
    val senderUsername: String = "",
    val recipientId: String = "",
    val recipientDisplayName: String = "Zen Player",
    val recipientUsername: String = "",
    val difficulty: String = Difficulty.EASY.id,
    val status: String = STATUS_PENDING,
    val matchId: String = "",
    val expiresAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun difficultyEnum(): Difficulty =
        Difficulty.entries.firstOrNull { it.id == difficulty } ?: Difficulty.EASY

    private fun effectiveExpiresAtMillis(): Long? {
        val createdMillis = createdAt?.toDate()?.time
        if (createdMillis != null) {
            return createdMillis + INVITE_TTL_MS
        }
        return expiresAt?.toDate()?.time
    }

    fun isExpiredAt(nowMillis: Long): Boolean {
        val expMillis = effectiveExpiresAtMillis() ?: return false
        return nowMillis >= expMillis
    }

    fun remainingSecondsAt(nowMillis: Long): Long {
        val expMillis = effectiveExpiresAtMillis() ?: return 0L
        return ((expMillis - nowMillis) / 1000L).coerceAtLeast(0L)
    }

    fun effectiveStatusAt(nowMillis: Long): String {
        return if (status == STATUS_PENDING && isExpiredAt(nowMillis)) {
            STATUS_EXPIRED
        } else {
            status
        }
    }

    companion object {
        const val STATUS_PENDING = "pending"
        const val STATUS_ACCEPTED = "accepted"
        const val STATUS_DECLINED = "declined"
        const val STATUS_CANCELLED = "cancelled"
        const val STATUS_EXPIRED = "expired"
        const val INVITE_TTL_MS = 10 * 60 * 1000L // 10 minutes
    }
}

@Keep
@IgnoreExtraProperties
data class LeaderboardEntry(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "Zen Player",
    val username: String = "",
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
    val displayName: String = "Zen Player",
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
    val matchType: String = MATCH_TYPE_RANKED,
    val inviteId: String = "",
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
    fun isFriendlyMatch(): Boolean = matchType == MATCH_TYPE_FRIENDLY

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

    companion object {
        const val MATCH_TYPE_RANKED = "ranked"
        const val MATCH_TYPE_FRIENDLY = "friendly"
    }
}

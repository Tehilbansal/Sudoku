package com.example.sudoku.online

import android.content.Context
import com.example.R
import com.example.sudoku.engine.Difficulty
import com.example.sudoku.engine.SudokuGenerator
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.math.abs

class OnlineMatchRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    private fun sanitizeDisplayName(raw: String?): String {
        val cleaned = raw?.trim().orEmpty()
        return when {
            cleaned.isEmpty() -> "Zen Player"
            cleaned.length > 50 -> cleaned.take(50)
            else -> cleaned
        }
    }

    suspend fun ensurePlayerInitialized(rawAccountName: String?): Result<PlayerProfile> {
        val defaultName = sanitizeDisplayName(rawAccountName)
        var currentPath = "playerProfiles"
        return try {
            val uid = requireUserId()
            val profileRef = db.collection("playerProfiles").document(uid)
            currentPath = profileRef.path

            val profileSnap = profileRef.get().await()
            val profile = if (!profileSnap.exists()) {
                val payload = mapOf(
                    "userId" to uid,
                    "accountName" to defaultName,
                    "displayName" to defaultName,
                    "username" to "",
                    "easyRating" to EloRatingCalculator.INITIAL_RATING.toLong(),
                    "easyWins" to 0L,
                    "easyLosses" to 0L,
                    "mediumRating" to EloRatingCalculator.INITIAL_RATING.toLong(),
                    "mediumWins" to 0L,
                    "mediumLosses" to 0L,
                    "hardRating" to EloRatingCalculator.INITIAL_RATING.toLong(),
                    "hardWins" to 0L,
                    "hardLosses" to 0L,
                    "lastAppliedMatchId" to "",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                profileRef.set(payload).await()
                PlayerProfile(
                    id = uid,
                    userId = uid,
                    accountName = defaultName,
                    displayName = defaultName,
                    username = ""
                )
            } else {
                val existing = profileSnap.toObject(
                    PlayerProfile::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ) ?: PlayerProfile(
                    id = uid,
                    userId = uid,
                    accountName = defaultName,
                    displayName = defaultName,
                    username = ""
                )
                val resolvedDisplayName = sanitizeDisplayName(existing.displayName.ifBlank { defaultName })
                val resolvedAccountName = existing.accountName.trim().ifBlank { resolvedDisplayName }.take(80)
                val hasAccountNameField = profileSnap.contains("accountName") &&
                    !profileSnap.getString("accountName").isNullOrBlank()
                val hasUsernameField = profileSnap.contains("username")

                // Preserve user-customized displayName/accountName/username; only backfill missing schema fields.
                if (!hasAccountNameField || !hasUsernameField) {
                    profileRef.update(
                        mapOf(
                            "accountName" to resolvedAccountName,
                            "displayName" to resolvedDisplayName,
                            "username" to existing.username,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
                existing.copy(
                    accountName = resolvedAccountName,
                    displayName = resolvedDisplayName
                )
            }

            // Ensure separate per-difficulty ranked leaderboard entries exist for Easy, Medium, and Hard.
            val publicDisplayName = sanitizeDisplayName(profile.displayName)
            val publicUsername = profile.username
            for (difficulty in Difficulty.entries) {
                val lbRef = db.collection("leaderboards")
                    .document(difficulty.id)
                    .collection("entries")
                    .document(uid)
                currentPath = lbRef.path
                val lbSnap = lbRef.get().await()
                if (!lbSnap.exists()) {
                    val lbPayload = mapOf(
                        "userId" to uid,
                        "displayName" to publicDisplayName,
                        "username" to publicUsername,
                        "difficulty" to difficulty.id,
                        "rating" to EloRatingCalculator.INITIAL_RATING.toLong(),
                        "wins" to 0L,
                        "losses" to 0L,
                        "lastAppliedMatchId" to "",
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    lbRef.set(lbPayload).await()
                } else {
                    val existingName = lbSnap.getString("displayName")
                    val existingHandle = lbSnap.getString("username").orEmpty()
                    if (existingName != publicDisplayName || existingHandle != publicUsername) {
                        lbRef.update(
                            mapOf(
                                "displayName" to publicDisplayName,
                                "username" to publicUsername,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        ).await()
                    }
                }
            }

            Result.success(profile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, currentPath)
            Result.failure(e)
        }
    }

    fun observePlayerProfile(userId: String): Flow<PlayerProfile?> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "playerProfiles/$userId"
        emitAll(
            db.collection("playerProfiles")
                .document(userId)
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            PlayerProfile::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else {
                        null
                    }
                }
                .catch { error ->
                    logStreamErrorIfAuthenticated(error, OperationType.GET, path, userId)
                    throw error
                }
        )
    }

    fun observeLeaderboard(difficulty: Difficulty, userId: String): Flow<List<LeaderboardEntry>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "leaderboards/${difficulty.id}/entries"
        emitAll(
            db.collection("leaderboards")
                .document(difficulty.id)
                .collection("entries")
                .whereGreaterThanOrEqualTo("rating", EloRatingCalculator.MIN_RATING.toLong())
                .orderBy("rating", Query.Direction.DESCENDING)
                .limit(25)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        LeaderboardEntry::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    logStreamErrorIfAuthenticated(error, OperationType.LIST, path, userId)
                    throw error
                }
        )
    }

    suspend fun enterMatchmakingQueue(
        difficulty: Difficulty,
        rawDisplayName: String?,
        rating: Int
    ): Result<Unit> {
        val displayName = sanitizeDisplayName(rawDisplayName)
        val clampedRating = rating.coerceIn(
            EloRatingCalculator.MIN_RATING,
            EloRatingCalculator.MAX_RATING
        ).toLong()
        var docPath = "queues/${difficulty.id}/players"
        return try {
            val uid = requireUserId()
            val queueRef = db.collection("queues")
                .document(difficulty.id)
                .collection("players")
                .document(uid)
            docPath = queueRef.path

            val existingSnap = queueRef.get().await()
            if (existingSnap.exists()) {
                queueRef.update(
                    mapOf(
                        "displayName" to displayName,
                        "rating" to clampedRating,
                        "status" to "waiting",
                        "matchId" to "",
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                val payload = mapOf(
                    "userId" to uid,
                    "displayName" to displayName,
                    "difficulty" to difficulty.id,
                    "rating" to clampedRating,
                    "status" to "waiting",
                    "matchId" to "",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                queueRef.set(payload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun refreshQueueHeartbeat(difficulty: Difficulty): Result<Unit> {
        var docPath = "queues/${difficulty.id}/players"
        return try {
            val uid = requireUserId()
            val queueRef = db.collection("queues")
                .document(difficulty.id)
                .collection("players")
                .document(uid)
            docPath = queueRef.path
            queueRef.update(mapOf("updatedAt" to FieldValue.serverTimestamp())).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun leaveMatchmakingQueue(difficulty: Difficulty): Result<Unit> {
        var docPath = "queues/${difficulty.id}/players"
        return try {
            val uid = auth.currentUser?.uid ?: return Result.success(Unit)
            val queueRef = db.collection("queues")
                .document(difficulty.id)
                .collection("players")
                .document(uid)
            docPath = queueRef.path
            queueRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    fun observeMyQueueEntry(difficulty: Difficulty, userId: String): Flow<QueueEntry?> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "queues/${difficulty.id}/players/$userId"
        emitAll(
            db.collection("queues")
                .document(difficulty.id)
                .collection("players")
                .document(userId)
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            QueueEntry::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else {
                        null
                    }
                }
                .catch { error ->
                    logStreamErrorIfAuthenticated(error, OperationType.GET, path, userId)
                    throw error
                }
        )
    }

    /**
     * Searches waiting players in the selected difficulty within [maxRatingDiff] and atomically pairs
     * with the closest-rated fresh opponent on a newly generated unique-solution Sudoku board.
     */
    suspend fun tryFindAndClaimMatch(
        difficulty: Difficulty,
        rawDisplayName: String?,
        myRating: Int,
        maxRatingDiff: Int
    ): Result<String?> {
        val displayName = sanitizeDisplayName(rawDisplayName)
        val queueColPath = "queues/${difficulty.id}/players"
        return try {
            val uid = requireUserId()
            val queueCol = db.collection("queues")
                .document(difficulty.id)
                .collection("players")

            val waitingSnapshot = queueCol
                .whereEqualTo("status", "waiting")
                .limit(50)
                .get()
                .await()

            val nowMillis = System.currentTimeMillis()
            val candidates = waitingSnapshot.toObjects(
                QueueEntry::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ).filter { entry ->
                if (entry.userId.isBlank() || entry.userId == uid) return@filter false
                val updatedMillis = entry.updatedAt?.toDate()?.time ?: nowMillis
                val isFresh = (nowMillis - updatedMillis) <= 55_000L
                val ratingDiff = abs(entry.rating.toInt() - myRating)
                isFresh && ratingDiff <= maxRatingDiff
            }.sortedBy { abs(it.rating.toInt() - myRating) }

            val opponent = candidates.firstOrNull() ?: return Result.success(null)

            // Generate the shared unique-solution puzzle off the main thread before opening the transaction.
            val generated = withContext(Dispatchers.Default) {
                SudokuGenerator.generate(difficulty)
            }
            val puzzleDigits = generated.puzzle.joinToString(separator = "")
            val solutionDigits = generated.solution.joinToString(separator = "")
            val editableCount = generated.puzzle.count { it == 0 }.toLong()

            val matchId = "match_${UUID.randomUUID().toString().replace("-", "")}"
            val myQueueRef = queueCol.document(uid)
            val opponentQueueRef = queueCol.document(opponent.userId)
            val matchRef = db.collection("matches").document(matchId)

            val claimedMatchId = db.runTransaction { transaction ->
                val mySnap = transaction.get(myQueueRef)
                val oppSnap = transaction.get(opponentQueueRef)

                if (!mySnap.exists() || !oppSnap.exists()) return@runTransaction null
                val myStatus = mySnap.getString("status")
                val oppStatus = oppSnap.getString("status")
                if (myStatus != "waiting" || oppStatus != "waiting") return@runTransaction null

                val oppName = sanitizeDisplayName(oppSnap.getString("displayName"))
                val oppRating = (oppSnap.getLong("rating") ?: EloRatingCalculator.INITIAL_RATING.toLong())
                    .coerceIn(
                        EloRatingCalculator.MIN_RATING.toLong(),
                        EloRatingCalculator.MAX_RATING.toLong()
                    )
                val myClampedRating = myRating.toLong().coerceIn(
                    EloRatingCalculator.MIN_RATING.toLong(),
                    EloRatingCalculator.MAX_RATING.toLong()
                )

                val matchPayload = mapOf(
                    "matchType" to OnlineMatch.MATCH_TYPE_RANKED,
                    "inviteId" to "",
                    "difficulty" to difficulty.id,
                    "player1Id" to opponent.userId,
                    "player2Id" to uid,
                    "player1Name" to oppName,
                    "player2Name" to displayName,
                    "player1Rating" to oppRating,
                    "player2Rating" to myClampedRating,
                    "puzzleDigits" to puzzleDigits,
                    "solutionDigits" to solutionDigits,
                    "editableCount" to editableCount,
                    "status" to "active",
                    "player1Solved" to 0L,
                    "player2Solved" to 0L,
                    "player1Mistakes" to 0L,
                    "player2Mistakes" to 0L,
                    "winnerId" to "",
                    "finishReason" to "",
                    "winnerTimeSeconds" to 0L,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                transaction.set(matchRef, matchPayload)

                val claimUpdate = mapOf(
                    "status" to "matched",
                    "matchId" to matchId,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                transaction.update(opponentQueueRef, claimUpdate)
                transaction.update(myQueueRef, claimUpdate)

                matchId
            }.await()

            Result.success(claimedMatchId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, queueColPath)
            Result.failure(e)
        }
    }

    fun observeMatch(matchId: String, userId: String): Flow<OnlineMatch?> = flow {
        require(matchId.isNotBlank()) { "Match ID must not be blank" }
        val path = "matches/$matchId"
        emitAll(
            db.collection("matches")
                .document(matchId)
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            OnlineMatch::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else {
                        null
                    }
                }
                .catch { error ->
                    logStreamErrorIfAuthenticated(error, OperationType.GET, path, userId)
                    throw error
                }
        )
    }

    suspend fun updatePlayerProgress(
        matchId: String,
        isPlayerOne: Boolean,
        solvedCount: Int,
        mistakesCount: Int
    ): Result<Unit> {
        val path = "matches/$matchId"
        return try {
            requireUserId()
            val matchRef = db.collection("matches").document(matchId)
            val payload = if (isPlayerOne) {
                mapOf(
                    "player1Solved" to solvedCount.coerceIn(0, 81).toLong(),
                    "player1Mistakes" to mistakesCount.coerceIn(0, 3).toLong(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            } else {
                mapOf(
                    "player2Solved" to solvedCount.coerceIn(0, 81).toLong(),
                    "player2Mistakes" to mistakesCount.coerceIn(0, 3).toLong(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            }
            matchRef.update(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    /**
     * Atomically transitions an active match to completed so only the first finish wins.
     */
    suspend fun finishMatch(
        matchId: String,
        isPlayerOne: Boolean,
        solvedCount: Int,
        mistakesCount: Int,
        winnerId: String,
        finishReason: String,
        elapsedSeconds: Long
    ): Result<Boolean> {
        val path = "matches/$matchId"
        return try {
            requireUserId()
            val matchRef = db.collection("matches").document(matchId)
            val transitioned = db.runTransaction { transaction ->
                val snap = transaction.get(matchRef)
                if (!snap.exists()) return@runTransaction false
                if (snap.getString("status") != "active") return@runTransaction false

                val safeTime = elapsedSeconds.coerceIn(0L, 86_400L)
                val payload = if (isPlayerOne) {
                    mapOf(
                        "player1Solved" to solvedCount.coerceIn(0, 81).toLong(),
                        "player1Mistakes" to mistakesCount.coerceIn(0, 3).toLong(),
                        "status" to "completed",
                        "winnerId" to winnerId,
                        "finishReason" to finishReason,
                        "winnerTimeSeconds" to safeTime,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                } else {
                    mapOf(
                        "player2Solved" to solvedCount.coerceIn(0, 81).toLong(),
                        "player2Mistakes" to mistakesCount.coerceIn(0, 3).toLong(),
                        "status" to "completed",
                        "winnerId" to winnerId,
                        "finishReason" to finishReason,
                        "winnerTimeSeconds" to safeTime,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                }
                transaction.update(matchRef, payload)
                true
            }.await()
            Result.success(transitioned)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    /**
     * Idempotently applies the Elo rating change for a completed match to ONLY the played difficulty
     * on both `/playerProfiles/{uid}` and `/leaderboards/{difficulty}/entries/{uid}`.
     */
    suspend fun applyMatchRatingResult(
        match: OnlineMatch,
        rawDisplayName: String?
    ): Result<EloUpdate> {
        if (match.isFriendlyMatch()) {
            return Result.failure(
                IllegalStateException("Friendly matches are unranked and never modify Elo ratings.")
            )
        }
        val displayName = sanitizeDisplayName(rawDisplayName)
        var currentPath = "playerProfiles"
        return try {
            val uid = requireUserId()
            val difficulty = match.difficultyEnum()
            val won = match.winnerId == uid
            val opponentRating = match.opponentRating(uid)

            val profileRef = db.collection("playerProfiles").document(uid)
            val lbRef = db.collection("leaderboards")
                .document(difficulty.id)
                .collection("entries")
                .document(uid)
            currentPath = profileRef.path

            val updateResult = db.runTransaction { transaction ->
                val profileSnap = transaction.get(profileRef)
                val lbSnap = transaction.get(lbRef)

                val profile = profileSnap.toObject(
                    PlayerProfile::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ) ?: PlayerProfile(id = uid, userId = uid, displayName = displayName)

                val preMatchRating = match.myRating(uid)
                val eloUpdate = EloRatingCalculator.computeUpdate(
                    myRating = preMatchRating,
                    opponentRating = opponentRating,
                    won = won
                )

                if (profileSnap.exists() && profile.lastAppliedMatchId == match.id) {
                    return@runTransaction eloUpdate
                }

                val currentLevelRating = profile.ratingFor(difficulty)
                val computedFromCurrent = EloRatingCalculator.computeUpdate(
                    myRating = currentLevelRating,
                    opponentRating = opponentRating,
                    won = won
                )
                val newWins = profile.winsFor(difficulty).toLong() + if (won) 1L else 0L
                val newLosses = profile.lossesFor(difficulty).toLong() + if (won) 0L else 1L

                if (profileSnap.exists()) {
                    val profileUpdate = mutableMapOf<String, Any>(
                        "displayName" to displayName,
                        "lastAppliedMatchId" to match.id,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    when (difficulty) {
                        Difficulty.EASY -> {
                            profileUpdate["easyRating"] = computedFromCurrent.newRating.toLong()
                            profileUpdate["easyWins"] = newWins
                            profileUpdate["easyLosses"] = newLosses
                        }
                        Difficulty.MEDIUM -> {
                            profileUpdate["mediumRating"] = computedFromCurrent.newRating.toLong()
                            profileUpdate["mediumWins"] = newWins
                            profileUpdate["mediumLosses"] = newLosses
                        }
                        Difficulty.HARD -> {
                            profileUpdate["hardRating"] = computedFromCurrent.newRating.toLong()
                            profileUpdate["hardWins"] = newWins
                            profileUpdate["hardLosses"] = newLosses
                        }
                    }
                    transaction.update(profileRef, profileUpdate)
                }

                if (lbSnap.exists()) {
                    val lbLastMatch = lbSnap.getString("lastAppliedMatchId").orEmpty()
                    if (lbLastMatch != match.id) {
                        val lbWins = (lbSnap.getLong("wins") ?: 0L) + if (won) 1L else 0L
                        val lbLosses = (lbSnap.getLong("losses") ?: 0L) + if (won) 0L else 1L
                        val lbCurrentRating = (lbSnap.getLong("rating")
                            ?: EloRatingCalculator.INITIAL_RATING.toLong()).toInt()
                        val lbElo = EloRatingCalculator.computeUpdate(
                            myRating = lbCurrentRating,
                            opponentRating = opponentRating,
                            won = won
                        )
                        transaction.update(
                            lbRef,
                            mapOf(
                                "displayName" to displayName,
                                "rating" to lbElo.newRating.toLong(),
                                "wins" to lbWins,
                                "losses" to lbLosses,
                                "lastAppliedMatchId" to match.id,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                    }
                }

                computedFromCurrent
            }.await()

            Result.success(updateResult)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, currentPath)
            Result.failure(e)
        }
    }

    private fun logStreamErrorIfAuthenticated(
        error: Throwable,
        operationType: OperationType,
        path: String,
        expectedUid: String
    ) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) return
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == expectedUid) {
            handleFirestoreError(exceptionToLog, operationType, path)
        }
    }
}

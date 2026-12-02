package com.example.sudoku.online

import com.example.sudoku.engine.Difficulty
import com.example.sudoku.engine.SudokuGenerator
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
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
import java.util.Date
import java.util.UUID

sealed interface UsernameLookupOutcome {
    data class Found(
        val player: UsernameClaim,
        val existingPendingInvite: FriendInvite? = null,
        val activeFriendlyMatchId: String? = null,
        val friendship: Friendship? = null
    ) : UsernameLookupOutcome

    data class Blocked(
        val player: UsernameClaim,
        val blockedByMe: Boolean
    ) : UsernameLookupOutcome

    data class NotFound(val searchedUsername: String) : UsernameLookupOutcome
    data class SelfBlocked(val username: String) : UsernameLookupOutcome
}

class InviteConflictException(message: String) : IllegalStateException(message)
class InviteExpiredException(message: String) : IllegalStateException(message)

class FriendInviteRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("You must sign in with Google before using Play with Friends.")
    }

    /**
     * Looks up a registered player by exact normalized username via single-document get.
     * Never exposes email, sign-in credentials, or private accountName.
     */
    suspend fun lookupPlayerByExactUsername(rawQuery: String): Result<UsernameLookupOutcome> {
        val normalized = UsernameValidator.normalize(rawQuery)
        val validation = UsernameValidator.validateUsername(normalized, allowEmpty = false)
        if (validation is ValidationResult.Invalid) {
            return Result.failure(IllegalArgumentException(validation.reason))
        }

        val path = "usernames/$normalized"
        return try {
            val uid = requireUserId()
            val snap = db.collection("usernames").document(normalized).get().await()
            if (!snap.exists()) {
                return Result.success(UsernameLookupOutcome.NotFound(normalized))
            }

            val claim = snap.toObject(
                UsernameClaim::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ) ?: return Result.success(UsernameLookupOutcome.NotFound(normalized))

            if (claim.userId == uid) {
                return Result.success(UsernameLookupOutcome.SelfBlocked(normalized))
            }

            // Check directional block status before exposing invite/friend actions.
            val myBlockSnap = db.collection("blocks")
                .document(UserBlock.docId(uid, claim.userId))
                .get()
                .await()
            val theirBlockSnap = db.collection("blocks")
                .document(UserBlock.docId(claim.userId, uid))
                .get()
                .await()
            if (myBlockSnap.exists() || theirBlockSnap.exists()) {
                return Result.success(
                    UsernameLookupOutcome.Blocked(
                        player = claim,
                        blockedByMe = myBlockSnap.exists()
                    )
                )
            }

            // Check explicit friendship status and existing pair game invite.
            val pairId = UsernameValidator.invitePairId(uid, claim.userId)
            val friendshipSnap = db.collection("friendships").document(pairId).get().await()
            val friendship = if (friendshipSnap.exists()) {
                friendshipSnap.toObject(
                    Friendship::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            } else {
                null
            }

            val inviteSnap = db.collection("friendInvites").document(pairId).get().await()
            var activePending: FriendInvite? = null
            var activeMatchId: String? = null

            if (inviteSnap.exists()) {
                val existingInvite = inviteSnap.toObject(
                    FriendInvite::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
                val nowMillis = System.currentTimeMillis()
                if (existingInvite != null) {
                    if (existingInvite.status == FriendInvite.STATUS_PENDING &&
                        !existingInvite.isExpiredAt(nowMillis)
                    ) {
                        activePending = existingInvite
                    } else if (existingInvite.status == FriendInvite.STATUS_ACCEPTED &&
                        existingInvite.matchId.isNotBlank()
                    ) {
                        val matchSnap = db.collection("matches")
                            .document(existingInvite.matchId)
                            .get()
                            .await()
                        if (matchSnap.exists() && matchSnap.getString("status") == "active") {
                            activeMatchId = existingInvite.matchId
                        }
                    }
                }
            }

            Result.success(
                UsernameLookupOutcome.Found(
                    player = claim,
                    existingPendingInvite = activePending,
                    activeFriendlyMatchId = activeMatchId,
                    friendship = friendship
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    fun observeIncomingInvites(userId: String): Flow<List<FriendInvite>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "friendInvites"
        emitAll(
            db.collection("friendInvites")
                .whereEqualTo("recipientId", userId)
                .limit(30)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        FriendInvite::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.updatedAt?.toDate()?.time ?: 0L }
                }
                .catch { error ->
                    logStreamErrorIfAuthenticated(error, OperationType.LIST, path, userId)
                    throw error
                }
        )
    }

    fun observeOutgoingInvites(userId: String): Flow<List<FriendInvite>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "friendInvites"
        emitAll(
            db.collection("friendInvites")
                .whereEqualTo("senderId", userId)
                .limit(30)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        FriendInvite::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.updatedAt?.toDate()?.time ?: 0L }
                }
                .catch { error ->
                    logStreamErrorIfAuthenticated(error, OperationType.LIST, path, userId)
                    throw error
                }
        )
    }

    /**
     * Atomically creates or refreshes a private friend invite on the deterministic pair document,
     * rejecting self-invites, duplicate unexpired pending invites, and invites while a friendly match is active.
     */
    suspend fun sendInvite(
        senderProfile: PlayerProfile,
        recipient: UsernameClaim,
        difficulty: Difficulty
    ): Result<FriendInvite> {
        var docPath = "friendInvites"
        return try {
            val uid = requireUserId()
            if (uid == recipient.userId) {
                return Result.failure(
                    InviteConflictException("You cannot send a game invite to yourself.")
                )
            }

            val pairId = UsernameValidator.invitePairId(uid, recipient.userId)
            val inviteRef = db.collection("friendInvites").document(pairId)
            val myBlockRef = db.collection("blocks").document(UserBlock.docId(uid, recipient.userId))
            val theirBlockRef = db.collection("blocks").document(UserBlock.docId(recipient.userId, uid))
            docPath = inviteRef.path

            val safeSenderName = senderProfile.displayName.trim().ifBlank { "Zen Player" }.take(50)
            val safeSenderUsername = UsernameValidator.normalize(senderProfile.username)
                .takeIf { UsernameValidator.validateUsername(it, allowEmpty = true) is ValidationResult.Valid }
                .orEmpty()
            val safeRecipientName = recipient.displayName.trim().ifBlank { "Zen Player" }.take(50)
            val safeRecipientUsername = UsernameValidator.normalize(recipient.username)

            val created = db.runTransaction { transaction ->
                val myBlockSnap = transaction.get(myBlockRef)
                val theirBlockSnap = transaction.get(theirBlockRef)
                val existingSnap = transaction.get(inviteRef)
                val nowMillis = System.currentTimeMillis()

                if (myBlockSnap.exists() || theirBlockSnap.exists()) {
                    throw InviteConflictException(
                        "Invites and messages are blocked between you and @$safeRecipientUsername."
                    )
                }

                if (existingSnap.exists()) {
                    val existing = existingSnap.toObject(
                        FriendInvite::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                    if (existing != null) {
                        if (existing.status == FriendInvite.STATUS_PENDING &&
                            !existing.isExpiredAt(nowMillis)
                        ) {
                            val msg = if (existing.senderId == uid) {
                                "You already have a pending invite to @$safeRecipientUsername."
                            } else {
                                "@$safeRecipientUsername already sent you a pending invite. Check your incoming invites!"
                            }
                            throw InviteConflictException(msg)
                        }
                        if (existing.status == FriendInvite.STATUS_ACCEPTED &&
                            existing.matchId.isNotBlank()
                        ) {
                            val matchRef = db.collection("matches").document(existing.matchId)
                            val matchSnap = transaction.get(matchRef)
                            if (matchSnap.exists() && matchSnap.getString("status") == "active") {
                                throw InviteConflictException(
                                    "You already have an active friendly match with @$safeRecipientUsername."
                                )
                            }
                        }
                    }
                }

                val expiresAt = Timestamp(Date(nowMillis + FriendInvite.INVITE_TTL_MS))
                val payload = mapOf(
                    "senderId" to uid,
                    "senderDisplayName" to safeSenderName,
                    "senderUsername" to safeSenderUsername,
                    "recipientId" to recipient.userId,
                    "recipientDisplayName" to safeRecipientName,
                    "recipientUsername" to safeRecipientUsername,
                    "difficulty" to difficulty.id,
                    "status" to FriendInvite.STATUS_PENDING,
                    "matchId" to "",
                    "expiresAt" to expiresAt,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                transaction.set(inviteRef, payload)

                FriendInvite(
                    id = pairId,
                    senderId = uid,
                    senderDisplayName = safeSenderName,
                    senderUsername = safeSenderUsername,
                    recipientId = recipient.userId,
                    recipientDisplayName = safeRecipientName,
                    recipientUsername = safeRecipientUsername,
                    difficulty = difficulty.id,
                    status = FriendInvite.STATUS_PENDING,
                    matchId = "",
                    expiresAt = expiresAt
                )
            }.await()

            Result.success(created)
        } catch (e: CancellationException) {
            throw e
        } catch (e: InviteConflictException) {
            Result.failure(e)
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun cancelInvite(inviteId: String): Result<Unit> {
        val path = "friendInvites/$inviteId"
        return try {
            requireUserId()
            db.collection("friendInvites")
                .document(inviteId)
                .update(
                    mapOf(
                        "status" to FriendInvite.STATUS_CANCELLED,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun declineInvite(inviteId: String): Result<Unit> {
        val path = "friendInvites/$inviteId"
        return try {
            requireUserId()
            db.collection("friendInvites")
                .document(inviteId)
                .update(
                    mapOf(
                        "status" to FriendInvite.STATUS_DECLINED,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun markInviteExpired(inviteId: String): Result<Unit> {
        val path = "friendInvites/$inviteId"
        return try {
            requireUserId()
            db.collection("friendInvites")
                .document(inviteId)
                .update(
                    mapOf(
                        "status" to FriendInvite.STATUS_EXPIRED,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    /**
     * Atomically verifies the invite is still pending and unexpired, creates a shared-puzzle
     * Friendly 1v1 match (unranked, zero Elo impact), and transitions the invite to accepted.
     */
    suspend fun acceptInviteAndCreateMatch(invite: FriendInvite): Result<String> {
        val path = "friendInvites/${invite.id}"
        return try {
            val uid = requireUserId()
            val difficulty = invite.difficultyEnum()

            // Generate the shared unique-solution board off the main thread before opening the transaction.
            val generated = withContext(Dispatchers.Default) {
                SudokuGenerator.generate(difficulty)
            }
            val puzzleDigits = generated.puzzle.joinToString(separator = "")
            val solutionDigits = generated.solution.joinToString(separator = "")
            val editableCount = generated.puzzle.count { it == 0 }.toLong()

            val matchId = "friendly_${UUID.randomUUID().toString().replace("-", "")}"
            val inviteRef = db.collection("friendInvites").document(invite.id)
            val matchRef = db.collection("matches").document(matchId)

            val createdMatchId = db.runTransaction { transaction ->
                val snap = transaction.get(inviteRef)
                if (!snap.exists()) {
                    throw InviteConflictException("This invite is no longer available.")
                }
                val liveInvite = snap.toObject(
                    FriendInvite::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ) ?: throw InviteConflictException("This invite could not be read.")

                if (liveInvite.recipientId != uid) {
                    throw InviteConflictException("Only the invited player can accept this invite.")
                }
                if (liveInvite.status != FriendInvite.STATUS_PENDING) {
                    throw InviteConflictException("This invite was already ${liveInvite.status}.")
                }
                if (liveInvite.isExpiredAt(System.currentTimeMillis())) {
                    throw InviteExpiredException("This invite has expired. Ask your friend to send a new one.")
                }

                val matchPayload = mapOf(
                    "matchType" to OnlineMatch.MATCH_TYPE_FRIENDLY,
                    "inviteId" to invite.id,
                    "difficulty" to liveInvite.difficulty,
                    "player1Id" to liveInvite.senderId,
                    "player2Id" to uid,
                    "player1Name" to liveInvite.senderDisplayName.ifBlank { "Friend" }.take(50),
                    "player2Name" to liveInvite.recipientDisplayName.ifBlank { "Zen Player" }.take(50),
                    "player1Rating" to EloRatingCalculator.INITIAL_RATING.toLong(),
                    "player2Rating" to EloRatingCalculator.INITIAL_RATING.toLong(),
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

                transaction.update(
                    inviteRef,
                    mapOf(
                        "status" to FriendInvite.STATUS_ACCEPTED,
                        "matchId" to matchId,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )

                matchId
            }.await()

            Result.success(createdMatchId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: InviteExpiredException) {
            Result.failure(e)
        } catch (e: InviteConflictException) {
            Result.failure(e)
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun isMatchStillActive(matchId: String): Boolean {
        if (matchId.isBlank()) return false
        return try {
            requireUserId()
            val snap = db.collection("matches").document(matchId).get().await()
            snap.exists() && snap.getString("status") == "active"
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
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

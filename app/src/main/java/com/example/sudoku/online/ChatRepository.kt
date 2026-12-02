package com.example.sudoku.online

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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

class ChatBlockedException(message: String) : IllegalStateException(message)
class NotFriendsException(message: String) : IllegalStateException(message)
class RateLimitException(message: String) : IllegalStateException(message)

class ChatRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("You must sign in with Google before using Chat.")
    }

    private fun safeName(raw: String?): String =
        raw?.trim()?.takeIf { it.isNotBlank() }?.take(50) ?: "Zen Player"

    private fun safeUsername(raw: String?): String {
        val norm = UsernameValidator.normalize(raw.orEmpty())
        return if (UsernameValidator.validateUsername(norm, allowEmpty = true) is ValidationResult.Valid) {
            norm
        } else {
            ""
        }
    }

    fun observeFriendships(userId: String): Flow<List<Friendship>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "friendships"
        emitAll(
            db.collection("friendships")
                .whereArrayContains("participantIds", userId)
                .limit(100)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Friendship::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.updatedAt?.toDate()?.time ?: 0L }
                }
                .catch { error ->
                    logStreamErrorIfAuthenticated(error, OperationType.LIST, path, userId)
                    throw error
                }
        )
    }

    fun observeBlocks(userId: String): Flow<List<UserBlock>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "blocks"
        emitAll(
            db.collection("blocks")
                .whereArrayContains("participantIds", userId)
                .limit(100)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        UserBlock::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt?.toDate()?.time ?: 0L }
                }
                .catch { error ->
                    logStreamErrorIfAuthenticated(error, OperationType.LIST, path, userId)
                    throw error
                }
        )
    }

    fun observeConversations(userId: String): Flow<List<ChatConversation>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "conversations"
        emitAll(
            db.collection("conversations")
                .whereArrayContains("participantIds", userId)
                .limit(100)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ChatConversation::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.lastMessageAt?.toDate()?.time ?: it.updatedAt?.toDate()?.time ?: 0L }
                }
                .catch { error ->
                    logStreamErrorIfAuthenticated(error, OperationType.LIST, path, userId)
                    throw error
                }
        )
    }

    fun observeMessages(pairId: String, userId: String): Flow<List<ChatMessage>> = flow {
        require(pairId.isNotBlank()) { "Conversation ID must not be blank" }
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "conversations/$pairId/messages"
        emitAll(
            db.collection("conversations")
                .document(pairId)
                .collection("messages")
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .limitToLast(100)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ChatMessage::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    logStreamErrorIfAuthenticated(error, OperationType.LIST, path, userId)
                    throw error
                }
        )
    }

    /**
     * Atomically sends a friend request (or re-requests after declined/cancelled),
     * enforcing no self-requests and no blocked relationships.
     */
    suspend fun sendFriendRequest(
        myProfile: PlayerProfile,
        targetUserId: String,
        targetDisplayName: String,
        targetUsername: String
    ): Result<Friendship> {
        var docPath = "friendships"
        return try {
            val uid = requireUserId()
            if (uid == targetUserId) {
                return Result.failure(IllegalArgumentException("You cannot add yourself as a friend."))
            }

            val pairId = UsernameValidator.invitePairId(uid, targetUserId)
            val friendshipRef = db.collection("friendships").document(pairId)
            val myBlockRef = db.collection("blocks").document(UserBlock.docId(uid, targetUserId))
            val theirBlockRef = db.collection("blocks").document(UserBlock.docId(targetUserId, uid))
            docPath = friendshipRef.path

            val myName = safeName(myProfile.displayName)
            val myHandle = safeUsername(myProfile.username)
            val otherName = safeName(targetDisplayName)
            val otherHandle = safeUsername(targetUsername)

            val isMeUser1 = uid < targetUserId
            val user1Id = if (isMeUser1) uid else targetUserId
            val user2Id = if (isMeUser1) targetUserId else uid
            val u1Name = if (isMeUser1) myName else otherName
            val u1User = if (isMeUser1) myHandle else otherHandle
            val u2Name = if (isMeUser1) otherName else myName
            val u2User = if (isMeUser1) otherHandle else myHandle

            val result = db.runTransaction { transaction ->
                val myBlockSnap = transaction.get(myBlockRef)
                val theirBlockSnap = transaction.get(theirBlockRef)
                val existingSnap = transaction.get(friendshipRef)

                if (myBlockSnap.exists() || theirBlockSnap.exists()) {
                    throw ChatBlockedException("Friend requests are blocked between you and this player.")
                }

                if (existingSnap.exists()) {
                    val existing = existingSnap.toObject(
                        Friendship::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                    if (existing != null) {
                        when (existing.status) {
                            Friendship.STATUS_ACCEPTED -> {
                                throw IllegalStateException("You are already accepted friends with $otherName.")
                            }
                            Friendship.STATUS_PENDING -> {
                                val msg = if (existing.requesterId == uid) {
                                    "You already sent a friend request to $otherName."
                                } else {
                                    "$otherName already sent you a friend request. Accept it below!"
                                }
                                throw IllegalStateException(msg)
                            }
                        }
                    }
                    transaction.update(
                        friendshipRef,
                        mapOf(
                            "requesterId" to uid,
                            "user1DisplayName" to u1Name,
                            "user1Username" to u1User,
                            "user2DisplayName" to u2Name,
                            "user2Username" to u2User,
                            "status" to Friendship.STATUS_PENDING,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                } else {
                    transaction.set(
                        friendshipRef,
                        mapOf(
                            "user1Id" to user1Id,
                            "user2Id" to user2Id,
                            "participantIds" to listOf(user1Id, user2Id),
                            "requesterId" to uid,
                            "user1DisplayName" to u1Name,
                            "user1Username" to u1User,
                            "user2DisplayName" to u2Name,
                            "user2Username" to u2User,
                            "status" to Friendship.STATUS_PENDING,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }

                Friendship(
                    id = pairId,
                    user1Id = user1Id,
                    user2Id = user2Id,
                    participantIds = listOf(user1Id, user2Id),
                    requesterId = uid,
                    user1DisplayName = u1Name,
                    user1Username = u1User,
                    user2DisplayName = u2Name,
                    user2Username = u2User,
                    status = Friendship.STATUS_PENDING
                )
            }.await()

            Result.success(result)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun acceptFriendRequest(pairId: String, myProfile: PlayerProfile): Result<Unit> {
        val path = "friendships/$pairId"
        return try {
            val uid = requireUserId()
            val ref = db.collection("friendships").document(pairId)
            val myName = safeName(myProfile.displayName)
            val myHandle = safeUsername(myProfile.username)

            db.runTransaction { transaction ->
                val snap = transaction.get(ref)
                if (!snap.exists()) {
                    throw IllegalStateException("This friend request is no longer available.")
                }
                val f = snap.toObject(Friendship::class.java)
                    ?: throw IllegalStateException("Unable to read friend request.")
                if (f.status != Friendship.STATUS_PENDING) {
                    throw IllegalStateException("This friend request is already ${f.status}.")
                }
                if (f.requesterId == uid) {
                    throw IllegalStateException("Only the recipient can accept a friend request.")
                }
                val otherUid = f.otherUserId(uid)
                val myBlock = transaction.get(db.collection("blocks").document(UserBlock.docId(uid, otherUid)))
                val theirBlock = transaction.get(db.collection("blocks").document(UserBlock.docId(otherUid, uid)))
                if (myBlock.exists() || theirBlock.exists()) {
                    throw ChatBlockedException("Cannot accept friend request because one of you blocked the other.")
                }

                val update = mutableMapOf<String, Any>(
                    "status" to Friendship.STATUS_ACCEPTED,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (f.user1Id == uid) {
                    update["user1DisplayName"] = myName
                    update["user1Username"] = myHandle
                } else {
                    update["user2DisplayName"] = myName
                    update["user2Username"] = myHandle
                }
                transaction.update(ref, update)
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun declineFriendRequest(pairId: String): Result<Unit> {
        val path = "friendships/$pairId"
        return try {
            requireUserId()
            db.collection("friendships")
                .document(pairId)
                .update(
                    mapOf(
                        "status" to Friendship.STATUS_DECLINED,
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

    suspend fun cancelOrRemoveFriendship(pairId: String): Result<Unit> {
        val path = "friendships/$pairId"
        return try {
            requireUserId()
            db.collection("friendships")
                .document(pairId)
                .update(
                    mapOf(
                        "status" to Friendship.STATUS_CANCELLED,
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
     * Atomically blocks [targetUserId], revokes any active/pending friendship, and
     * cancels/declines any pending game invite between the two users.
     */
    suspend fun blockUser(
        targetUserId: String,
        targetDisplayName: String,
        targetUsername: String
    ): Result<Unit> {
        var docPath = "blocks"
        return try {
            val uid = requireUserId()
            if (uid == targetUserId) {
                return Result.failure(IllegalArgumentException("You cannot block yourself."))
            }
            val blockId = UserBlock.docId(uid, targetUserId)
            val pairId = UsernameValidator.invitePairId(uid, targetUserId)
            val blockRef = db.collection("blocks").document(blockId)
            val friendshipRef = db.collection("friendships").document(pairId)
            val inviteRef = db.collection("friendInvites").document(pairId)
            docPath = blockRef.path

            val safeTargetName = safeName(targetDisplayName)
            val safeTargetHandle = safeUsername(targetUsername)

            db.runTransaction { transaction ->
                val existingBlock = transaction.get(blockRef)
                val friendshipSnap = transaction.get(friendshipRef)
                val inviteSnap = transaction.get(inviteRef)

                if (!existingBlock.exists()) {
                    transaction.set(
                        blockRef,
                        mapOf(
                            "blockerId" to uid,
                            "blockedId" to targetUserId,
                            "participantIds" to listOf(uid, targetUserId),
                            "blockedDisplayName" to safeTargetName,
                            "blockedUsername" to safeTargetHandle,
                            "createdAt" to FieldValue.serverTimestamp()
                        )
                    )
                }

                if (friendshipSnap.exists()) {
                    val status = friendshipSnap.getString("status").orEmpty()
                    val requester = friendshipSnap.getString("requesterId").orEmpty()
                    when {
                        status == Friendship.STATUS_ACCEPTED -> {
                            transaction.update(
                                friendshipRef,
                                mapOf(
                                    "status" to Friendship.STATUS_CANCELLED,
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            )
                        }
                        status == Friendship.STATUS_PENDING && requester == uid -> {
                            transaction.update(
                                friendshipRef,
                                mapOf(
                                    "status" to Friendship.STATUS_CANCELLED,
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            )
                        }
                        status == Friendship.STATUS_PENDING && requester != uid -> {
                            transaction.update(
                                friendshipRef,
                                mapOf(
                                    "status" to Friendship.STATUS_DECLINED,
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            )
                        }
                    }
                }

                if (inviteSnap.exists()) {
                    val status = inviteSnap.getString("status").orEmpty()
                    val senderId = inviteSnap.getString("senderId").orEmpty()
                    if (status == FriendInvite.STATUS_PENDING) {
                        val nextStatus = if (senderId == uid) {
                            FriendInvite.STATUS_CANCELLED
                        } else {
                            FriendInvite.STATUS_DECLINED
                        }
                        transaction.update(
                            inviteRef,
                            mapOf(
                                "status" to nextStatus,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                    }
                }
            }.await()

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun unblockUser(targetUserId: String): Result<Unit> {
        var docPath = "blocks"
        return try {
            val uid = requireUserId()
            val blockRef = db.collection("blocks").document(UserBlock.docId(uid, targetUserId))
            docPath = blockRef.path
            blockRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun submitReport(
        target: ReportTarget,
        reason: ReportReason,
        rawDetails: String
    ): Result<Unit> {
        var docPath = "reports"
        return try {
            val uid = requireUserId()
            if (uid == target.userId) {
                return Result.failure(IllegalArgumentException("You cannot report yourself."))
            }
            val reportId = "rep_${UUID.randomUUID().toString().replace("-", "")}"
            val reportRef = db.collection("reports").document(reportId)
            docPath = reportRef.path

            val payload = mapOf(
                "reporterId" to uid,
                "reportedUserId" to target.userId,
                "reportedDisplayName" to safeName(target.displayName),
                "reportedUsername" to safeUsername(target.username),
                "conversationId" to target.conversationId.take(128),
                "messageId" to target.messageId.take(128),
                "messageExcerpt" to target.messageExcerpt.trim().take(ChatPolicy.MAX_REPORT_EXCERPT_LENGTH),
                "reason" to reason.id,
                "details" to rawDetails.trim().take(ChatPolicy.MAX_REPORT_DETAILS_LENGTH),
                "status" to "open",
                "createdAt" to FieldValue.serverTimestamp()
            )
            reportRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    /**
     * Atomically verifies accepted friendship, verifies neither user blocked the other,
     * creates or updates `/conversations/{pairId}` (incrementing recipient unread count and
     * stamping server rate-limit timestamp), and writes `/conversations/{pairId}/messages/{messageId}`.
     */
    suspend fun sendMessage(
        myProfile: PlayerProfile,
        otherUserId: String,
        otherDisplayName: String,
        otherUsername: String,
        rawText: String,
        clientMessageId: String
    ): Result<Unit> {
        val validation = ChatPolicy.validateMessageText(rawText)
        if (validation is ValidationResult.Invalid) {
            return Result.failure(IllegalArgumentException(validation.reason))
        }
        val text = rawText.trim()
        val preview = text.replace("\n", " ").take(ChatPolicy.MAX_PREVIEW_LENGTH)

        var docPath = "conversations"
        return try {
            val uid = requireUserId()
            if (uid == otherUserId) {
                return Result.failure(IllegalArgumentException("You cannot message yourself."))
            }
            val pairId = UsernameValidator.invitePairId(uid, otherUserId)
            val friendshipRef = db.collection("friendships").document(pairId)
            val myBlockRef = db.collection("blocks").document(UserBlock.docId(uid, otherUserId))
            val theirBlockRef = db.collection("blocks").document(UserBlock.docId(otherUserId, uid))
            val convRef = db.collection("conversations").document(pairId)
            val msgRef = convRef.collection("messages").document(clientMessageId)
            docPath = msgRef.path

            val myName = safeName(myProfile.displayName)
            val myHandle = safeUsername(myProfile.username)
            val friendName = safeName(otherDisplayName)
            val friendHandle = safeUsername(otherUsername)

            val isMeUser1 = uid < otherUserId
            val user1Id = if (isMeUser1) uid else otherUserId
            val user2Id = if (isMeUser1) otherUserId else uid
            val u1Name = if (isMeUser1) myName else friendName
            val u1User = if (isMeUser1) myHandle else friendHandle
            val u2Name = if (isMeUser1) friendName else myName
            val u2User = if (isMeUser1) friendHandle else myHandle

            db.runTransaction { transaction ->
                val friendshipSnap = transaction.get(friendshipRef)
                val myBlockSnap = transaction.get(myBlockRef)
                val theirBlockSnap = transaction.get(theirBlockRef)
                val convSnap = transaction.get(convRef)

                if (myBlockSnap.exists() || theirBlockSnap.exists()) {
                    throw ChatBlockedException("Messaging is blocked between you and this player.")
                }
                if (!friendshipSnap.exists() ||
                    friendshipSnap.getString("status") != Friendship.STATUS_ACCEPTED
                ) {
                    throw NotFriendsException("Only accepted friends can send direct messages.")
                }

                if (!convSnap.exists()) {
                    val convPayload = mutableMapOf<String, Any>(
                        "user1Id" to user1Id,
                        "user2Id" to user2Id,
                        "participantIds" to listOf(user1Id, user2Id),
                        "user1DisplayName" to u1Name,
                        "user1Username" to u1User,
                        "user2DisplayName" to u2Name,
                        "user2Username" to u2User,
                        "lastMessageId" to clientMessageId,
                        "lastMessageText" to preview,
                        "lastMessageSenderId" to uid,
                        "lastMessageAt" to FieldValue.serverTimestamp(),
                        "user1UnreadCount" to if (isMeUser1) 0L else 1L,
                        "user2UnreadCount" to if (isMeUser1) 1L else 0L,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    if (isMeUser1) {
                        convPayload["user1LastSentAt"] = FieldValue.serverTimestamp()
                    } else {
                        convPayload["user2LastSentAt"] = FieldValue.serverTimestamp()
                    }
                    transaction.set(convRef, convPayload)
                } else {
                    val existingU1Unread = (convSnap.getLong("user1UnreadCount") ?: 0L).coerceAtLeast(0L)
                    val existingU2Unread = (convSnap.getLong("user2UnreadCount") ?: 0L).coerceAtLeast(0L)
                    val updatePayload = mutableMapOf<String, Any>(
                        "lastMessageId" to clientMessageId,
                        "lastMessageText" to preview,
                        "lastMessageSenderId" to uid,
                        "lastMessageAt" to FieldValue.serverTimestamp(),
                        "user1UnreadCount" to if (isMeUser1) 0L else existingU1Unread + 1L,
                        "user2UnreadCount" to if (isMeUser1) existingU2Unread + 1L else 0L,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    if (isMeUser1) {
                        updatePayload["user1LastSentAt"] = FieldValue.serverTimestamp()
                        updatePayload["user1DisplayName"] = myName
                        updatePayload["user1Username"] = myHandle
                    } else {
                        updatePayload["user2LastSentAt"] = FieldValue.serverTimestamp()
                        updatePayload["user2DisplayName"] = myName
                        updatePayload["user2Username"] = myHandle
                    }
                    transaction.update(convRef, updatePayload)
                }

                transaction.set(
                    msgRef,
                    mapOf(
                        "conversationId" to pairId,
                        "senderId" to uid,
                        "recipientId" to otherUserId,
                        "text" to text,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
            }.await()

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFirestoreException) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                Result.failure(
                    RateLimitException(
                        "Message could not be sent. Make sure you are accepted friends, not blocked, and wait a moment before trying again."
                    )
                )
            } else {
                Result.failure(e)
            }
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun markConversationRead(pairId: String): Result<Unit> {
        val path = "conversations/$pairId"
        return try {
            val uid = requireUserId()
            val convRef = db.collection("conversations").document(pairId)
            db.runTransaction { transaction ->
                val snap = transaction.get(convRef)
                if (!snap.exists()) return@runTransaction
                val user1Id = snap.getString("user1Id").orEmpty()
                val user2Id = snap.getString("user2Id").orEmpty()
                when (uid) {
                    user1Id -> {
                        if ((snap.getLong("user1UnreadCount") ?: 0L) > 0L) {
                            transaction.update(
                                convRef,
                                mapOf(
                                    "user1UnreadCount" to 0L,
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            )
                        }
                    }
                    user2Id -> {
                        if ((snap.getLong("user2UnreadCount") ?: 0L) > 0L) {
                            transaction.update(
                                convRef,
                                mapOf(
                                    "user2UnreadCount" to 0L,
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            )
                        }
                    }
                }
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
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

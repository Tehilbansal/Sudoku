package com.example.sudoku.online

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class Friendship(
    @DocumentId val id: String = "",
    val user1Id: String = "",
    val user2Id: String = "",
    val participantIds: List<String> = emptyList(),
    val requesterId: String = "",
    val user1DisplayName: String = "Zen Player",
    val user1Username: String = "",
    val user2DisplayName: String = "Zen Player",
    val user2Username: String = "",
    val status: String = STATUS_PENDING,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun isAccepted(): Boolean = status == STATUS_ACCEPTED
    fun isPending(): Boolean = status == STATUS_PENDING
    fun isIncomingPending(myUid: String): Boolean = status == STATUS_PENDING && requesterId != myUid
    fun isOutgoingPending(myUid: String): Boolean = status == STATUS_PENDING && requesterId == myUid

    fun otherUserId(myUid: String): String = if (user1Id == myUid) user2Id else user1Id

    fun otherDisplayName(myUid: String): String =
        if (user1Id == myUid) user2DisplayName.ifBlank { "Friend" } else user1DisplayName.ifBlank { "Friend" }

    fun otherUsername(myUid: String): String =
        if (user1Id == myUid) user2Username else user1Username

    companion object {
        const val STATUS_PENDING = "pending"
        const val STATUS_ACCEPTED = "accepted"
        const val STATUS_DECLINED = "declined"
        const val STATUS_CANCELLED = "cancelled"
    }
}

@Keep
@IgnoreExtraProperties
data class UserBlock(
    @DocumentId val id: String = "",
    val blockerId: String = "",
    val blockedId: String = "",
    val participantIds: List<String> = emptyList(),
    val blockedDisplayName: String = "Player",
    val blockedUsername: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
) {
    fun involves(uid: String): Boolean = blockerId == uid || blockedId == uid
    fun otherUserId(myUid: String): String = if (blockerId == myUid) blockedId else blockerId

    companion object {
        fun docId(blockerId: String, blockedId: String): String = "${blockerId}__${blockedId}"
    }
}

enum class ReportReason(val id: String, val label: String) {
    HARASSMENT("harassment", "Harassment or abuse"),
    SPAM("spam", "Spam or unwanted messages"),
    INAPPROPRIATE("inappropriate", "Inappropriate content"),
    CHEATING("cheating", "Suspected cheating"),
    OTHER("other", "Other concern")
}

@Keep
@IgnoreExtraProperties
data class ChatConversation(
    @DocumentId val id: String = "",
    val user1Id: String = "",
    val user2Id: String = "",
    val participantIds: List<String> = emptyList(),
    val user1DisplayName: String = "Zen Player",
    val user1Username: String = "",
    val user2DisplayName: String = "Zen Player",
    val user2Username: String = "",
    val lastMessageId: String = "",
    val lastMessageText: String = "",
    val lastMessageSenderId: String = "",
    val lastMessageAt: Timestamp? = null,
    val user1UnreadCount: Long = 0L,
    val user2UnreadCount: Long = 0L,
    val user1LastSentAt: Timestamp? = null,
    val user2LastSentAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun otherUserId(myUid: String): String = if (user1Id == myUid) user2Id else user1Id

    fun otherDisplayName(myUid: String): String =
        if (user1Id == myUid) user2DisplayName.ifBlank { "Friend" } else user1DisplayName.ifBlank { "Friend" }

    fun otherUsername(myUid: String): String =
        if (user1Id == myUid) user2Username else user1Username

    fun unreadCountFor(myUid: String): Int =
        (if (user1Id == myUid) user1UnreadCount else user2UnreadCount).toInt().coerceAtLeast(0)
}

@Keep
@IgnoreExtraProperties
data class ChatMessage(
    @DocumentId val id: String = "",
    val conversationId: String = "",
    val senderId: String = "",
    val recipientId: String = "",
    val text: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

enum class OutgoingMessageStatus {
    SENDING,
    FAILED
}

data class PendingOutgoingMessage(
    val clientMessageId: String,
    val conversationId: String,
    val senderId: String,
    val recipientId: String,
    val text: String,
    val createdAtMillis: Long,
    val status: OutgoingMessageStatus,
    val failureReason: String? = null
)

enum class MessageDeliveryState {
    SENDING,
    SENT,
    FAILED
}

data class DisplayChatMessage(
    val id: String,
    val senderId: String,
    val text: String,
    val timestampMillis: Long,
    val isFromMe: Boolean,
    val deliveryState: MessageDeliveryState,
    val failureReason: String? = null
)

data class ChatThreadSummary(
    val pairId: String,
    val otherUserId: String,
    val otherDisplayName: String,
    val otherUsername: String,
    val lastMessageText: String?,
    val lastMessageSenderId: String?,
    val lastMessageAtMillis: Long?,
    val unreadCount: Int,
    val isAcceptedFriend: Boolean,
    val isBlockedByMe: Boolean,
    val isBlockedByOther: Boolean
) {
    val isBlocked: Boolean get() = isBlockedByMe || isBlockedByOther
}

data class ReportTarget(
    val userId: String,
    val displayName: String,
    val username: String,
    val conversationId: String = "",
    val messageId: String = "",
    val messageExcerpt: String = ""
)

data class BlockTarget(
    val userId: String,
    val displayName: String,
    val username: String
)

object ChatPolicy {
    const val MAX_MESSAGE_LENGTH = 500
    const val MAX_PREVIEW_LENGTH = 160
    const val MAX_REPORT_DETAILS_LENGTH = 500
    const val MAX_REPORT_EXCERPT_LENGTH = 200
    const val MIN_SEND_INTERVAL_MS = 1_200L
    const val RATE_WINDOW_MS = 30_000L
    const val MAX_MESSAGES_PER_WINDOW = 10

    fun validateMessageText(raw: String): ValidationResult {
        val trimmed = raw.trim()
        return when {
            trimmed.isEmpty() -> ValidationResult.Invalid("Enter a message before sending.")
            trimmed.length > MAX_MESSAGE_LENGTH ->
                ValidationResult.Invalid("Messages must be $MAX_MESSAGE_LENGTH characters or fewer.")
            else -> ValidationResult.Valid
        }
    }
}

class MessageRateLimiter(
    private val minIntervalMs: Long = ChatPolicy.MIN_SEND_INTERVAL_MS,
    private val windowMs: Long = ChatPolicy.RATE_WINDOW_MS,
    private val maxPerWindow: Int = ChatPolicy.MAX_MESSAGES_PER_WINDOW
) {
    private val recentSendTimestamps = ArrayDeque<Long>()

    /**
     * Returns 0L if sending is allowed now, or the remaining cooldown milliseconds if rate-limited.
     */
    fun checkCooldownMs(nowMillis: Long): Long {
        while (recentSendTimestamps.isNotEmpty() && nowMillis - recentSendTimestamps.first() >= windowMs) {
            recentSendTimestamps.removeFirst()
        }
        val last = recentSendTimestamps.lastOrNull()
        if (last != null) {
            val sinceLast = nowMillis - last
            if (sinceLast < minIntervalMs) {
                return (minIntervalMs - sinceLast).coerceAtLeast(1L)
            }
        }
        if (recentSendTimestamps.size >= maxPerWindow) {
            val oldest = recentSendTimestamps.first()
            return (windowMs - (nowMillis - oldest)).coerceAtLeast(1L)
        }
        return 0L
    }

    fun recordAttempt(nowMillis: Long) {
        while (recentSendTimestamps.isNotEmpty() && nowMillis - recentSendTimestamps.first() >= windowMs) {
            recentSendTimestamps.removeFirst()
        }
        recentSendTimestamps.addLast(nowMillis)
    }
}

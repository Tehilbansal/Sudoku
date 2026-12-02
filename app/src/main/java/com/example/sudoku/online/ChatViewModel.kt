package com.example.sudoku.online

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class ActiveChatTarget(
    val pairId: String,
    val otherUserId: String,
    val otherDisplayName: String,
    val otherUsername: String
)

data class ChatUiState(
    val activeChat: ActiveChatTarget? = null,
    val composerText: String = "",
    val rateLimitNotice: String? = null,
    val busyActionKey: String? = null,
    val feedbackMessage: String? = null,
    val errorMessage: String? = null,
    val pendingBlockTarget: BlockTarget? = null,
    val pendingReportTarget: ReportTarget? = null,
    val isSubmittingSafetyAction: Boolean = false
)

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModel(
    private val repository: ChatRepository,
    val currentUserId: String
) : ViewModel() {

    private val _uiState = MutableStateFlow(ChatUiState())
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    private val streamRestartTrigger = MutableStateFlow(0)
    private val activeChatFlow = MutableStateFlow<ActiveChatTarget?>(null)
    private val pendingOutgoingFlow = MutableStateFlow<Map<String, List<PendingOutgoingMessage>>>(emptyMap())
    private val rateLimiter = MessageRateLimiter()

    val friendshipsState: StateFlow<UiState<List<Friendship>>> = streamRestartTrigger
        .flatMapLatest {
            repository.observeFriendships(currentUserId)
                .map<List<Friendship>, UiState<List<Friendship>>> { UiState.Success(it) }
                .catch { error ->
                    val firestoreError = unwrapFirestoreException(error)
                    if (firestoreError == null && error is CancellationException) throw error
                    val root = firestoreError ?: error
                    Log.w(TAG, "Failed to observe friendships", root)
                    emit(UiState.Error(root.localizedMessage ?: "Unable to load friends right now."))
                }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UiState.Loading
        )

    val blocksState: StateFlow<UiState<List<UserBlock>>> = streamRestartTrigger
        .flatMapLatest {
            repository.observeBlocks(currentUserId)
                .map<List<UserBlock>, UiState<List<UserBlock>>> { UiState.Success(it) }
                .catch { error ->
                    val firestoreError = unwrapFirestoreException(error)
                    if (firestoreError == null && error is CancellationException) throw error
                    val root = firestoreError ?: error
                    Log.w(TAG, "Failed to observe blocks", root)
                    emit(UiState.Error(root.localizedMessage ?: "Unable to load block list."))
                }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UiState.Loading
        )

    val conversationsState: StateFlow<UiState<List<ChatConversation>>> = streamRestartTrigger
        .flatMapLatest {
            repository.observeConversations(currentUserId)
                .map<List<ChatConversation>, UiState<List<ChatConversation>>> { UiState.Success(it) }
                .catch { error ->
                    val firestoreError = unwrapFirestoreException(error)
                    if (firestoreError == null && error is CancellationException) throw error
                    val root = firestoreError ?: error
                    Log.w(TAG, "Failed to observe conversations", root)
                    emit(UiState.Error(root.localizedMessage ?: "Unable to load conversations."))
                }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UiState.Loading
        )

    val chatThreadsState: StateFlow<UiState<List<ChatThreadSummary>>> = combine(
        friendshipsState,
        blocksState,
        conversationsState
    ) { friendshipsUi, blocksUi, conversationsUi ->
        when {
            conversationsUi is UiState.Error -> UiState.Error(conversationsUi.message)
            friendshipsUi is UiState.Error -> UiState.Error(friendshipsUi.message)
            conversationsUi is UiState.Loading || friendshipsUi is UiState.Loading -> UiState.Loading
            else -> {
                val friendships = (friendshipsUi as? UiState.Success)?.data.orEmpty()
                val blocks = (blocksUi as? UiState.Success)?.data.orEmpty()
                val conversations = (conversationsUi as? UiState.Success)?.data.orEmpty()

                val friendshipByPair = friendships.associateBy { it.id }
                val blockedByMeIds = blocks.filter { it.blockerId == currentUserId }.map { it.blockedId }.toSet()
                val blockedByOtherIds = blocks.filter { it.blockedId == currentUserId }.map { it.blockerId }.toSet()

                val merged = LinkedHashMap<String, ChatThreadSummary>()

                // 1. Existing conversations first
                for (conv in conversations) {
                    val otherUid = conv.otherUserId(currentUserId)
                    val friendship = friendshipByPair[conv.id]
                    val isAccepted = friendship?.isAccepted() == true
                    val resolvedName = friendship?.otherDisplayName(currentUserId)
                        ?: conv.otherDisplayName(currentUserId)
                    val resolvedUsername = friendship?.otherUsername(currentUserId)
                        ?: conv.otherUsername(currentUserId)

                    merged[conv.id] = ChatThreadSummary(
                        pairId = conv.id,
                        otherUserId = otherUid,
                        otherDisplayName = resolvedName,
                        otherUsername = resolvedUsername,
                        lastMessageText = conv.lastMessageText.ifBlank { null },
                        lastMessageSenderId = conv.lastMessageSenderId.ifBlank { null },
                        lastMessageAtMillis = conv.lastMessageAt?.toDate()?.time
                            ?: conv.updatedAt?.toDate()?.time,
                        unreadCount = conv.unreadCountFor(currentUserId),
                        isAcceptedFriend = isAccepted,
                        isBlockedByMe = otherUid in blockedByMeIds,
                        isBlockedByOther = otherUid in blockedByOtherIds
                    )
                }

                // 2. Accepted friends who do not yet have a conversation (ready for new empty chat)
                for (friendship in friendships) {
                    if (!friendship.isAccepted()) continue
                    if (merged.containsKey(friendship.id)) continue
                    val otherUid = friendship.otherUserId(currentUserId)
                    if (otherUid in blockedByMeIds || otherUid in blockedByOtherIds) continue

                    merged[friendship.id] = ChatThreadSummary(
                        pairId = friendship.id,
                        otherUserId = otherUid,
                        otherDisplayName = friendship.otherDisplayName(currentUserId),
                        otherUsername = friendship.otherUsername(currentUserId),
                        lastMessageText = null,
                        lastMessageSenderId = null,
                        lastMessageAtMillis = null,
                        unreadCount = 0,
                        isAcceptedFriend = true,
                        isBlockedByMe = false,
                        isBlockedByOther = false
                    )
                }

                val sorted = merged.values.sortedWith(
                    compareByDescending<ChatThreadSummary> { it.lastMessageAtMillis ?: Long.MIN_VALUE }
                        .thenBy { it.otherDisplayName.lowercase() }
                )
                UiState.Success(sorted)
            }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = UiState.Loading
    )

    val totalUnreadCount: StateFlow<Int> = chatThreadsState
        .map { state ->
            (state as? UiState.Success)?.data?.sumOf { it.unreadCount } ?: 0
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = 0
        )

    val activeMessagesState: StateFlow<UiState<List<DisplayChatMessage>>> = combine(
        activeChatFlow,
        streamRestartTrigger
    ) { target, _ -> target }
        .flatMapLatest { target ->
            if (target == null) {
                flowOf<UiState<List<DisplayChatMessage>>>(UiState.Success(emptyList()))
            } else {
                combine(
                    repository.observeMessages(target.pairId, currentUserId)
                        .map<List<ChatMessage>, UiState<List<ChatMessage>>> { UiState.Success(it) }
                        .catch { error ->
                            val firestoreError = unwrapFirestoreException(error)
                            if (firestoreError == null && error is CancellationException) throw error
                            val root = firestoreError ?: error
                            Log.w(TAG, "Failed to observe messages for ${target.pairId}", root)
                            emit(UiState.Error(root.localizedMessage ?: "Unable to load messages."))
                        },
                    pendingOutgoingFlow.map { it[target.pairId].orEmpty() }
                ) { serverUi, pendingList ->
                    when (serverUi) {
                        is UiState.Loading -> {
                            if (pendingList.isEmpty()) {
                                UiState.Loading
                            } else {
                                UiState.Success(pendingList.map { it.toDisplayMessage() })
                            }
                        }
                        is UiState.Error -> UiState.Error(serverUi.message)
                        is UiState.Success -> {
                            val serverIds = serverUi.data.map { it.id }.toSet()
                            // Clean up pending entries that have now been confirmed by the server
                            if (pendingList.any { it.clientMessageId in serverIds }) {
                                pruneConfirmedPending(target.pairId, serverIds)
                            }
                            val confirmedMessages = serverUi.data.map { msg ->
                                DisplayChatMessage(
                                    id = msg.id,
                                    senderId = msg.senderId,
                                    text = msg.text,
                                    timestampMillis = msg.createdAt?.toDate()?.time
                                        ?: System.currentTimeMillis(),
                                    isFromMe = msg.senderId == currentUserId,
                                    deliveryState = MessageDeliveryState.SENT
                                )
                            }
                            val unresolvedPending = pendingList
                                .filter { it.clientMessageId !in serverIds }
                                .map { it.toDisplayMessage() }

                            val combined = (confirmedMessages + unresolvedPending)
                                .sortedBy { it.timestampMillis }
                            UiState.Success(combined)
                        }
                    }
                }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UiState.Loading
        )

    fun retryStreams() {
        streamRestartTrigger.update { it + 1 }
    }

    fun openConversation(
        otherUserId: String,
        otherDisplayName: String,
        otherUsername: String,
        isOnline: Boolean
    ) {
        val pairId = UsernameValidator.invitePairId(currentUserId, otherUserId)
        val target = ActiveChatTarget(
            pairId = pairId,
            otherUserId = otherUserId,
            otherDisplayName = otherDisplayName.ifBlank { "Friend" },
            otherUsername = otherUsername
        )
        activeChatFlow.value = target
        _uiState.update {
            it.copy(
                activeChat = target,
                composerText = "",
                rateLimitNotice = null,
                errorMessage = null
            )
        }
        if (isOnline) {
            markActiveConversationRead(pairId)
        }
    }

    fun closeConversation() {
        activeChatFlow.value = null
        _uiState.update {
            it.copy(
                activeChat = null,
                composerText = "",
                rateLimitNotice = null
            )
        }
    }

    fun onComposerTextChanged(value: String) {
        val capped = value.take(ChatPolicy.MAX_MESSAGE_LENGTH + 20)
        _uiState.update { it.copy(composerText = capped, errorMessage = null) }
    }

    fun markActiveConversationReadIfNeeded(isOnline: Boolean) {
        if (!isOnline) return
        val active = activeChatFlow.value ?: return
        val conversations = (conversationsState.value as? UiState.Success)?.data.orEmpty()
        val conv = conversations.firstOrNull { it.id == active.pairId } ?: return
        if (conv.unreadCountFor(currentUserId) > 0) {
            markActiveConversationRead(active.pairId)
        }
    }

    private fun markActiveConversationRead(pairId: String) {
        viewModelScope.launch {
            repository.markConversationRead(pairId)
        }
    }

    fun sendMessage(myProfile: PlayerProfile, isOnline: Boolean) {
        val target = activeChatFlow.value ?: return
        val rawText = _uiState.value.composerText
        val validation = ChatPolicy.validateMessageText(rawText)
        if (validation is ValidationResult.Invalid) {
            _uiState.update { it.copy(errorMessage = validation.reason) }
            return
        }

        val trimmed = rawText.trim()
        val now = System.currentTimeMillis()
        val cooldownMs = rateLimiter.checkCooldownMs(now)
        if (cooldownMs > 0L) {
            val seconds = ((cooldownMs + 999L) / 1000L).coerceAtLeast(1L)
            showTransientRateLimitNotice("Please wait ${seconds}s before sending another message.", cooldownMs)
            return
        }

        val clientMessageId = "msg_${UUID.randomUUID().toString().replace("-", "")}"
        _uiState.update { it.copy(composerText = "", errorMessage = null, rateLimitNotice = null) }

        dispatchMessage(
            myProfile = myProfile,
            target = target,
            text = trimmed,
            clientMessageId = clientMessageId,
            isOnline = isOnline
        )
    }

    fun retryFailedMessage(myProfile: PlayerProfile, clientMessageId: String, isOnline: Boolean) {
        val target = activeChatFlow.value ?: return
        val pending = pendingOutgoingFlow.value[target.pairId]
            ?.firstOrNull { it.clientMessageId == clientMessageId } ?: return
        if (pending.status == OutgoingMessageStatus.SENDING) return

        val now = System.currentTimeMillis()
        val cooldownMs = rateLimiter.checkCooldownMs(now)
        if (cooldownMs > 0L) {
            val seconds = ((cooldownMs + 999L) / 1000L).coerceAtLeast(1L)
            showTransientRateLimitNotice("Please wait ${seconds}s before retrying.", cooldownMs)
            return
        }

        dispatchMessage(
            myProfile = myProfile,
            target = target,
            text = pending.text,
            clientMessageId = pending.clientMessageId,
            isOnline = isOnline
        )
    }

    fun dismissFailedMessage(clientMessageId: String) {
        val pairId = activeChatFlow.value?.pairId ?: return
        pendingOutgoingFlow.update { map ->
            val updated = map[pairId].orEmpty().filterNot { it.clientMessageId == clientMessageId }
            if (updated.isEmpty()) map - pairId else map + (pairId to updated)
        }
    }

    private fun dispatchMessage(
        myProfile: PlayerProfile,
        target: ActiveChatTarget,
        text: String,
        clientMessageId: String,
        isOnline: Boolean
    ) {
        val now = System.currentTimeMillis()
        if (!isOnline) {
            upsertPendingMessage(
                PendingOutgoingMessage(
                    clientMessageId = clientMessageId,
                    conversationId = target.pairId,
                    senderId = currentUserId,
                    recipientId = target.otherUserId,
                    text = text,
                    createdAtMillis = now,
                    status = OutgoingMessageStatus.FAILED,
                    failureReason = "Offline — tap Retry once reconnected."
                )
            )
            return
        }

        rateLimiter.recordAttempt(now)
        upsertPendingMessage(
            PendingOutgoingMessage(
                clientMessageId = clientMessageId,
                conversationId = target.pairId,
                senderId = currentUserId,
                recipientId = target.otherUserId,
                text = text,
                createdAtMillis = now,
                status = OutgoingMessageStatus.SENDING
            )
        )

        viewModelScope.launch {
            val result = repository.sendMessage(
                myProfile = myProfile,
                otherUserId = target.otherUserId,
                otherDisplayName = target.otherDisplayName,
                otherUsername = target.otherUsername,
                rawText = text,
                clientMessageId = clientMessageId
            )
            result.onFailure { error ->
                upsertPendingMessage(
                    PendingOutgoingMessage(
                        clientMessageId = clientMessageId,
                        conversationId = target.pairId,
                        senderId = currentUserId,
                        recipientId = target.otherUserId,
                        text = text,
                        createdAtMillis = now,
                        status = OutgoingMessageStatus.FAILED,
                        failureReason = error.localizedMessage ?: "Failed to send. Tap Retry."
                    )
                )
            }
        }
    }

    // --- FRIENDSHIP ACTIONS ---

    fun sendFriendRequest(
        myProfile: PlayerProfile,
        targetUserId: String,
        targetDisplayName: String,
        targetUsername: String,
        isOnline: Boolean,
        onComplete: (Boolean) -> Unit = {}
    ) {
        if (!isOnline) {
            _uiState.update { it.copy(errorMessage = "You are offline. Reconnect to send friend requests.") }
            onComplete(false)
            return
        }
        val key = "req_$targetUserId"
        _uiState.update { it.copy(busyActionKey = key, errorMessage = null, feedbackMessage = null) }
        viewModelScope.launch {
            val result = repository.sendFriendRequest(
                myProfile = myProfile,
                targetUserId = targetUserId,
                targetDisplayName = targetDisplayName,
                targetUsername = targetUsername
            )
            result.onSuccess {
                _uiState.update {
                    it.copy(
                        busyActionKey = null,
                        feedbackMessage = "Friend request sent to $targetDisplayName."
                    )
                }
                onComplete(true)
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        busyActionKey = null,
                        errorMessage = error.localizedMessage ?: "Could not send friend request."
                    )
                }
                onComplete(false)
            }
        }
    }

    fun acceptFriendRequest(pairId: String, myProfile: PlayerProfile, isOnline: Boolean) {
        if (!isOnline) {
            _uiState.update { it.copy(errorMessage = "You are offline. Reconnect to accept friend requests.") }
            return
        }
        _uiState.update { it.copy(busyActionKey = pairId, errorMessage = null, feedbackMessage = null) }
        viewModelScope.launch {
            val result = repository.acceptFriendRequest(pairId, myProfile)
            result.onSuccess {
                _uiState.update {
                    it.copy(
                        busyActionKey = null,
                        feedbackMessage = "Friend request accepted! You can now chat privately."
                    )
                }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        busyActionKey = null,
                        errorMessage = error.localizedMessage ?: "Could not accept friend request."
                    )
                }
            }
        }
    }

    fun declineFriendRequest(pairId: String, isOnline: Boolean) {
        if (!isOnline) {
            _uiState.update { it.copy(errorMessage = "You are offline. Reconnect to decline friend requests.") }
            return
        }
        _uiState.update { it.copy(busyActionKey = pairId, errorMessage = null, feedbackMessage = null) }
        viewModelScope.launch {
            val result = repository.declineFriendRequest(pairId)
            result.onSuccess {
                _uiState.update { it.copy(busyActionKey = null, feedbackMessage = "Friend request declined.") }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        busyActionKey = null,
                        errorMessage = error.localizedMessage ?: "Could not decline friend request."
                    )
                }
            }
        }
    }

    fun cancelOrRemoveFriendship(pairId: String, isUnfriend: Boolean, isOnline: Boolean) {
        if (!isOnline) {
            _uiState.update { it.copy(errorMessage = "You are offline. Reconnect to update friends.") }
            return
        }
        _uiState.update { it.copy(busyActionKey = pairId, errorMessage = null, feedbackMessage = null) }
        viewModelScope.launch {
            val result = repository.cancelOrRemoveFriendship(pairId)
            result.onSuccess {
                _uiState.update {
                    it.copy(
                        busyActionKey = null,
                        feedbackMessage = if (isUnfriend) "Friend removed." else "Friend request cancelled."
                    )
                }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        busyActionKey = null,
                        errorMessage = error.localizedMessage ?: "Could not update friendship."
                    )
                }
            }
        }
    }

    // --- BLOCK & REPORT ACTIONS ---

    fun requestBlock(target: BlockTarget) {
        _uiState.update { it.copy(pendingBlockTarget = target) }
    }

    fun dismissBlockDialog() {
        _uiState.update { it.copy(pendingBlockTarget = null) }
    }

    fun confirmBlock(isOnline: Boolean, onBlocked: () -> Unit = {}) {
        val target = _uiState.value.pendingBlockTarget ?: return
        if (!isOnline) {
            _uiState.update {
                it.copy(
                    pendingBlockTarget = null,
                    errorMessage = "You are offline. Reconnect to block this user."
                )
            }
            return
        }
        _uiState.update { it.copy(isSubmittingSafetyAction = true, errorMessage = null) }
        viewModelScope.launch {
            val result = repository.blockUser(
                targetUserId = target.userId,
                targetDisplayName = target.displayName,
                targetUsername = target.username
            )
            result.onSuccess {
                _uiState.update {
                    it.copy(
                        pendingBlockTarget = null,
                        isSubmittingSafetyAction = false,
                        feedbackMessage = "Blocked ${target.displayName}. New messages and invites are stopped."
                    )
                }
                onBlocked()
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        pendingBlockTarget = null,
                        isSubmittingSafetyAction = false,
                        errorMessage = error.localizedMessage ?: "Could not block user."
                    )
                }
            }
        }
    }

    fun unblockUser(targetUserId: String, displayName: String, isOnline: Boolean, onUnblocked: () -> Unit = {}) {
        if (!isOnline) {
            _uiState.update { it.copy(errorMessage = "You are offline. Reconnect to unblock users.") }
            return
        }
        val key = "unblock_$targetUserId"
        _uiState.update { it.copy(busyActionKey = key, errorMessage = null, feedbackMessage = null) }
        viewModelScope.launch {
            val result = repository.unblockUser(targetUserId)
            result.onSuccess {
                _uiState.update {
                    it.copy(
                        busyActionKey = null,
                        feedbackMessage = "Unblocked $displayName."
                    )
                }
                onUnblocked()
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        busyActionKey = null,
                        errorMessage = error.localizedMessage ?: "Could not unblock user."
                    )
                }
            }
        }
    }

    fun requestReport(target: ReportTarget) {
        _uiState.update { it.copy(pendingReportTarget = target) }
    }

    fun dismissReportDialog() {
        _uiState.update { it.copy(pendingReportTarget = null) }
    }

    fun submitReport(reason: ReportReason, details: String, isOnline: Boolean) {
        val target = _uiState.value.pendingReportTarget ?: return
        if (!isOnline) {
            _uiState.update {
                it.copy(
                    pendingReportTarget = null,
                    errorMessage = "You are offline. Reconnect to submit a report."
                )
            }
            return
        }
        _uiState.update { it.copy(isSubmittingSafetyAction = true, errorMessage = null) }
        viewModelScope.launch {
            val result = repository.submitReport(target, reason, details)
            result.onSuccess {
                _uiState.update {
                    it.copy(
                        pendingReportTarget = null,
                        isSubmittingSafetyAction = false,
                        feedbackMessage = "Report submitted. Thank you for helping keep Zen Sudoku safe."
                    )
                }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        pendingReportTarget = null,
                        isSubmittingSafetyAction = false,
                        errorMessage = error.localizedMessage ?: "Could not submit report."
                    )
                }
            }
        }
    }

    fun clearBanners() {
        _uiState.update { it.copy(feedbackMessage = null, errorMessage = null, rateLimitNotice = null) }
    }

    private fun showTransientRateLimitNotice(message: String, durationMs: Long) {
        _uiState.update { it.copy(rateLimitNotice = message) }
        viewModelScope.launch {
            delay(durationMs.coerceIn(1_200L, 4_000L))
            _uiState.update { current ->
                if (current.rateLimitNotice == message) current.copy(rateLimitNotice = null) else current
            }
        }
    }

    private fun upsertPendingMessage(item: PendingOutgoingMessage) {
        pendingOutgoingFlow.update { map ->
            val list = map[item.conversationId].orEmpty()
                .filterNot { it.clientMessageId == item.clientMessageId } + item
            map + (item.conversationId to list)
        }
    }

    private fun pruneConfirmedPending(pairId: String, serverIds: Set<String>) {
        pendingOutgoingFlow.update { map ->
            val current = map[pairId] ?: return@update map
            val remaining = current.filterNot { it.clientMessageId in serverIds }
            if (remaining.isEmpty()) map - pairId else map + (pairId to remaining)
        }
    }

    private fun PendingOutgoingMessage.toDisplayMessage(): DisplayChatMessage = DisplayChatMessage(
        id = clientMessageId,
        senderId = senderId,
        text = text,
        timestampMillis = createdAtMillis,
        isFromMe = true,
        deliveryState = when (status) {
            OutgoingMessageStatus.SENDING -> MessageDeliveryState.SENDING
            OutgoingMessageStatus.FAILED -> MessageDeliveryState.FAILED
        },
        failureReason = failureReason
    )

    private fun unwrapFirestoreException(error: Throwable): FirebaseFirestoreException? =
        generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()

    private companion object {
        const val TAG = "ChatVM"
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

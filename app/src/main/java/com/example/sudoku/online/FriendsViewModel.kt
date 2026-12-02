package com.example.sudoku.online

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.sudoku.engine.Difficulty
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface LookupUiState {
    data object Idle : LookupUiState
    data object Searching : LookupUiState
    data class Found(
        val player: UsernameClaim,
        val existingPendingInvite: FriendInvite? = null,
        val activeFriendlyMatchId: String? = null,
        val friendship: Friendship? = null
    ) : LookupUiState
    data class Blocked(
        val player: UsernameClaim,
        val blockedByMe: Boolean
    ) : LookupUiState
    data class NotFound(val searchedUsername: String) : LookupUiState
    data class SelfBlocked(val username: String) : LookupUiState
    data class Error(val message: String) : LookupUiState
}

data class FriendsUiState(
    val searchQuery: String = "",
    val selectedDifficulty: Difficulty = Difficulty.EASY,
    val lookupState: LookupUiState = LookupUiState.Idle,
    val isSendingInvite: Boolean = false,
    val busyInviteId: String? = null,
    val feedbackMessage: String? = null,
    val errorMessage: String? = null,
    val pendingAutoJoinMatchId: String? = null
) {
    val normalizedSearchPreview: String
        get() = UsernameValidator.normalize(searchQuery)
}

class FriendsViewModel(
    private val inviteRepository: FriendInviteRepository,
    val currentUserId: String
) : ViewModel() {

    private val _uiState = MutableStateFlow(FriendsUiState())
    val uiState: StateFlow<FriendsUiState> = _uiState.asStateFlow()

    private val _nowMillis = MutableStateFlow(System.currentTimeMillis())
    val nowMillis: StateFlow<Long> = _nowMillis.asStateFlow()

    // Tracks pending outgoing invites seen during this session so only live transitions trigger auto-join.
    private val observedPendingOutgoingIds = mutableSetOf<String>()
    private val autoTriggeredMatchIds = mutableSetOf<String>()

    val incomingInvitesState: StateFlow<UiState<List<FriendInvite>>> =
        inviteRepository.observeIncomingInvites(currentUserId)
            .map<List<FriendInvite>, UiState<List<FriendInvite>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = unwrapFirestoreException(error)
                if (firestoreError == null && error is CancellationException) throw error
                val root = firestoreError ?: error
                Log.w(TAG, "Failed to observe incoming invites", root)
                emit(UiState.Error(root.localizedMessage ?: "Unable to load incoming invites."))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Loading
            )

    val outgoingInvitesState: StateFlow<UiState<List<FriendInvite>>> =
        inviteRepository.observeOutgoingInvites(currentUserId)
            .map<List<FriendInvite>, UiState<List<FriendInvite>>> { invites ->
                val now = System.currentTimeMillis()
                invites.forEach { invite ->
                    if (invite.status == FriendInvite.STATUS_PENDING && !invite.isExpiredAt(now)) {
                        observedPendingOutgoingIds.add(invite.id)
                    } else if (invite.status == FriendInvite.STATUS_ACCEPTED &&
                        invite.matchId.isNotBlank() &&
                        observedPendingOutgoingIds.remove(invite.id) &&
                        autoTriggeredMatchIds.add(invite.matchId)
                    ) {
                        _uiState.update { it.copy(pendingAutoJoinMatchId = invite.matchId) }
                    }
                }
                UiState.Success(invites)
            }
            .catch { error ->
                val firestoreError = unwrapFirestoreException(error)
                if (firestoreError == null && error is CancellationException) throw error
                val root = firestoreError ?: error
                Log.w(TAG, "Failed to observe outgoing invites", root)
                emit(UiState.Error(root.localizedMessage ?: "Unable to load sent invites."))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Loading
            )

    init {
        viewModelScope.launch {
            while (true) {
                delay(1_000L)
                _nowMillis.value = System.currentTimeMillis()
            }
        }
    }

    fun onSearchQueryChanged(value: String) {
        _uiState.update {
            it.copy(
                searchQuery = value.take(UsernameValidator.MAX_USERNAME_LENGTH + 4),
                lookupState = if (value.isBlank()) LookupUiState.Idle else it.lookupState,
                errorMessage = null
            )
        }
    }

    fun onSelectDifficulty(difficulty: Difficulty) {
        _uiState.update { it.copy(selectedDifficulty = difficulty) }
    }

    fun clearMessages() {
        _uiState.update { it.copy(feedbackMessage = null, errorMessage = null) }
    }

    fun consumeAutoJoinMatchId() {
        _uiState.update { it.copy(pendingAutoJoinMatchId = null) }
    }

    fun searchByExactUsername(isOnline: Boolean) {
        val raw = _uiState.value.searchQuery
        val normalized = UsernameValidator.normalize(raw)
        if (!isOnline) {
            _uiState.update {
                it.copy(
                    lookupState = LookupUiState.Error(
                        "You are offline. Reconnect to look up players by username."
                    )
                )
            }
            return
        }

        val validation = UsernameValidator.validateUsername(normalized, allowEmpty = false)
        if (validation is ValidationResult.Invalid) {
            _uiState.update {
                it.copy(lookupState = LookupUiState.Error(validation.reason))
            }
            return
        }

        _uiState.update {
            it.copy(
                lookupState = LookupUiState.Searching,
                feedbackMessage = null,
                errorMessage = null
            )
        }

        viewModelScope.launch {
            val result = inviteRepository.lookupPlayerByExactUsername(normalized)
            result.onSuccess { outcome ->
                val nextLookup = when (outcome) {
                    is UsernameLookupOutcome.Found -> LookupUiState.Found(
                        player = outcome.player,
                        existingPendingInvite = outcome.existingPendingInvite,
                        activeFriendlyMatchId = outcome.activeFriendlyMatchId,
                        friendship = outcome.friendship
                    )
                    is UsernameLookupOutcome.Blocked -> LookupUiState.Blocked(
                        player = outcome.player,
                        blockedByMe = outcome.blockedByMe
                    )
                    is UsernameLookupOutcome.NotFound -> LookupUiState.NotFound(outcome.searchedUsername)
                    is UsernameLookupOutcome.SelfBlocked -> LookupUiState.SelfBlocked(outcome.username)
                }
                _uiState.update { it.copy(lookupState = nextLookup) }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        lookupState = LookupUiState.Error(
                            error.localizedMessage ?: "Unable to search for @$normalized right now."
                        )
                    )
                }
            }
        }
    }

    fun sendInvite(senderProfile: PlayerProfile, isOnline: Boolean) {
        val state = _uiState.value
        val found = state.lookupState as? LookupUiState.Found ?: return
        if (state.isSendingInvite) return

        if (!isOnline) {
            _uiState.update {
                it.copy(errorMessage = "You are offline. Reconnect to send a friend invite.")
            }
            return
        }

        _uiState.update {
            it.copy(isSendingInvite = true, feedbackMessage = null, errorMessage = null)
        }

        viewModelScope.launch {
            val result = inviteRepository.sendInvite(
                senderProfile = senderProfile,
                recipient = found.player,
                difficulty = state.selectedDifficulty
            )
            result.onSuccess { createdInvite ->
                observedPendingOutgoingIds.add(createdInvite.id)
                _uiState.update {
                    it.copy(
                        isSendingInvite = false,
                        lookupState = found.copy(existingPendingInvite = createdInvite),
                        feedbackMessage = "Friendly ${state.selectedDifficulty.name.lowercase().replaceFirstChar(Char::uppercase)} invite sent to @${found.player.username}.",
                        errorMessage = null
                    )
                }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        isSendingInvite = false,
                        errorMessage = error.localizedMessage ?: "Unable to send invite."
                    )
                }
            }
        }
    }

    fun cancelInvite(inviteId: String, isOnline: Boolean) {
        if (!isOnline) {
            _uiState.update { it.copy(errorMessage = "You are offline. Reconnect to cancel invites.") }
            return
        }
        _uiState.update { it.copy(busyInviteId = inviteId, errorMessage = null, feedbackMessage = null) }
        viewModelScope.launch {
            val result = inviteRepository.cancelInvite(inviteId)
            result.onSuccess {
                observedPendingOutgoingIds.remove(inviteId)
                _uiState.update { state ->
                    val updatedLookup = (state.lookupState as? LookupUiState.Found)?.let { found ->
                        if (found.existingPendingInvite?.id == inviteId) {
                            found.copy(existingPendingInvite = null)
                        } else {
                            found
                        }
                    } ?: state.lookupState
                    state.copy(
                        busyInviteId = null,
                        lookupState = updatedLookup,
                        feedbackMessage = "Invite cancelled."
                    )
                }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        busyInviteId = null,
                        errorMessage = error.localizedMessage ?: "Could not cancel invite."
                    )
                }
            }
        }
    }

    fun declineInvite(inviteId: String, isOnline: Boolean) {
        if (!isOnline) {
            _uiState.update { it.copy(errorMessage = "You are offline. Reconnect to decline invites.") }
            return
        }
        _uiState.update { it.copy(busyInviteId = inviteId, errorMessage = null, feedbackMessage = null) }
        viewModelScope.launch {
            val result = inviteRepository.declineInvite(inviteId)
            result.onSuccess {
                _uiState.update {
                    it.copy(busyInviteId = null, feedbackMessage = "Invite declined.")
                }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        busyInviteId = null,
                        errorMessage = error.localizedMessage ?: "Could not decline invite."
                    )
                }
            }
        }
    }

    fun markInviteExpired(inviteId: String, isOnline: Boolean) {
        if (!isOnline) return
        _uiState.update { it.copy(busyInviteId = inviteId, errorMessage = null) }
        viewModelScope.launch {
            inviteRepository.markInviteExpired(inviteId)
            _uiState.update { it.copy(busyInviteId = null) }
        }
    }

    fun acceptInvite(
        invite: FriendInvite,
        isOnline: Boolean,
        onFriendlyMatchCreated: (String) -> Unit
    ) {
        if (!isOnline) {
            _uiState.update { it.copy(errorMessage = "You are offline. Reconnect to accept invites.") }
            return
        }
        if (invite.isExpiredAt(System.currentTimeMillis())) {
            _uiState.update {
                it.copy(errorMessage = "This invite has expired. Ask your friend to send a new one.")
            }
            markInviteExpired(invite.id, isOnline = true)
            return
        }

        _uiState.update { it.copy(busyInviteId = invite.id, errorMessage = null, feedbackMessage = null) }
        viewModelScope.launch {
            val result = inviteRepository.acceptInviteAndCreateMatch(invite)
            result.onSuccess { matchId ->
                autoTriggeredMatchIds.add(matchId)
                _uiState.update { it.copy(busyInviteId = null) }
                onFriendlyMatchCreated(matchId)
            }.onFailure { error ->
                if (error is InviteExpiredException) {
                    inviteRepository.markInviteExpired(invite.id)
                }
                _uiState.update {
                    it.copy(
                        busyInviteId = null,
                        errorMessage = error.localizedMessage ?: "Could not accept invite."
                    )
                }
            }
        }
    }

    fun rejoinAcceptedMatch(
        matchId: String,
        isOnline: Boolean,
        onJoinMatch: (String) -> Unit
    ) {
        if (!isOnline) {
            _uiState.update { it.copy(errorMessage = "You are offline. Reconnect to join the friendly match.") }
            return
        }
        viewModelScope.launch {
            val active = inviteRepository.isMatchStillActive(matchId)
            if (active) {
                onJoinMatch(matchId)
            } else {
                _uiState.update {
                    it.copy(feedbackMessage = "That friendly match has already finished.")
                }
            }
        }
    }

    private fun unwrapFirestoreException(error: Throwable): FirebaseFirestoreException? =
        generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()

    private companion object {
        const val TAG = "FriendsVM"
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

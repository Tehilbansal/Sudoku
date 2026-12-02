package com.example.sudoku.online

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ProfileUiState(
    val isLoading: Boolean = true,
    val profile: PlayerProfile? = null,
    val loadError: String? = null,
    val accountNameInput: String = "",
    val displayNameInput: String = "",
    val usernameInput: String = "",
    val accountNameError: String? = null,
    val displayNameError: String? = null,
    val usernameError: String? = null,
    val isSaving: Boolean = false,
    val saveSuccessMessage: String? = null,
    val saveErrorMessage: String? = null,
    val hasInitializedDraft: Boolean = false
) {
    val normalizedUsernamePreview: String
        get() = UsernameValidator.normalize(usernameInput)

    val hasUnsavedChanges: Boolean
        get() {
            val saved = profile ?: return false
            return accountNameInput.trim() != saved.effectiveAccountName().trim() ||
                displayNameInput.trim() != saved.displayName.trim() ||
                UsernameValidator.normalize(usernameInput) != UsernameValidator.normalize(saved.username)
        }

    val isFormValid: Boolean
        get() = accountNameError == null &&
            displayNameError == null &&
            usernameError == null &&
            accountNameInput.trim().isNotEmpty() &&
            displayNameInput.trim().isNotEmpty()
}

class ProfileViewModel(
    private val matchRepository: OnlineMatchRepository,
    private val profileRepository: ProfileRepository,
    val currentUserId: String,
    private val fallbackName: String
) : ViewModel() {

    private val _uiState = MutableStateFlow(ProfileUiState())
    val uiState: StateFlow<ProfileUiState> = _uiState.asStateFlow()

    init {
        observeProfile()
    }

    fun retryLoad() {
        _uiState.update { it.copy(isLoading = true, loadError = null) }
        viewModelScope.launch {
            matchRepository.ensurePlayerInitialized(fallbackName)
        }
        observeProfile()
    }

    private fun observeProfile() {
        viewModelScope.launch {
            matchRepository.observePlayerProfile(currentUserId)
                .catch { error ->
                    val firestoreError = unwrapFirestoreException(error)
                    if (firestoreError == null && error is CancellationException) throw error
                    val root = firestoreError ?: error
                    Log.w(TAG, "Failed to observe profile", root)
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            loadError = root.localizedMessage ?: "Unable to load your profile."
                        )
                    }
                }
                .collect { loadedProfile ->
                    val resolved = loadedProfile ?: PlayerProfile(
                        id = currentUserId,
                        userId = currentUserId,
                        accountName = fallbackName,
                        displayName = fallbackName,
                        username = ""
                    )
                    _uiState.update { state ->
                        val shouldSyncDraft = !state.hasInitializedDraft || !state.hasUnsavedChanges
                        if (shouldSyncDraft) {
                            state.copy(
                                isLoading = false,
                                profile = resolved,
                                loadError = null,
                                accountNameInput = resolved.effectiveAccountName(),
                                displayNameInput = resolved.displayName,
                                usernameInput = resolved.username,
                                accountNameError = null,
                                displayNameError = null,
                                usernameError = null,
                                hasInitializedDraft = true
                            )
                        } else {
                            state.copy(
                                isLoading = false,
                                profile = resolved,
                                loadError = null
                            )
                        }
                    }
                }
        }
    }

    fun onAccountNameChanged(value: String) {
        val clipped = value.take(UsernameValidator.MAX_ACCOUNT_NAME_LENGTH + 5)
        val validation = UsernameValidator.validateAccountName(clipped)
        _uiState.update {
            it.copy(
                accountNameInput = clipped,
                accountNameError = (validation as? ValidationResult.Invalid)?.reason,
                saveSuccessMessage = null,
                saveErrorMessage = null
            )
        }
    }

    fun onDisplayNameChanged(value: String) {
        val clipped = value.take(UsernameValidator.MAX_DISPLAY_NAME_LENGTH + 5)
        val validation = UsernameValidator.validateDisplayName(clipped)
        _uiState.update {
            it.copy(
                displayNameInput = clipped,
                displayNameError = (validation as? ValidationResult.Invalid)?.reason,
                saveSuccessMessage = null,
                saveErrorMessage = null
            )
        }
    }

    fun onUsernameChanged(value: String) {
        val clipped = value.take(UsernameValidator.MAX_USERNAME_LENGTH + 5)
        val validation = UsernameValidator.validateUsername(clipped, allowEmpty = true)
        _uiState.update {
            it.copy(
                usernameInput = clipped,
                usernameError = (validation as? ValidationResult.Invalid)?.reason,
                saveSuccessMessage = null,
                saveErrorMessage = null
            )
        }
    }

    fun onCancel() {
        val saved = _uiState.value.profile ?: return
        _uiState.update {
            it.copy(
                accountNameInput = saved.effectiveAccountName(),
                displayNameInput = saved.displayName,
                usernameInput = saved.username,
                accountNameError = null,
                displayNameError = null,
                usernameError = null,
                saveSuccessMessage = null,
                saveErrorMessage = null
            )
        }
    }

    fun clearBanners() {
        _uiState.update { it.copy(saveSuccessMessage = null, saveErrorMessage = null) }
    }

    fun onSave(isOnline: Boolean) {
        val state = _uiState.value
        if (state.isSaving) return
        if (!isOnline) {
            _uiState.update {
                it.copy(
                    saveSuccessMessage = null,
                    saveErrorMessage = "You appear to be offline. Reconnect to save profile changes and verify username availability."
                )
            }
            return
        }

        val accountValidation = UsernameValidator.validateAccountName(state.accountNameInput)
        val displayValidation = UsernameValidator.validateDisplayName(state.displayNameInput)
        val usernameValidation = UsernameValidator.validateUsername(state.usernameInput, allowEmpty = true)

        val accountErr = (accountValidation as? ValidationResult.Invalid)?.reason
        val displayErr = (displayValidation as? ValidationResult.Invalid)?.reason
        val userErr = (usernameValidation as? ValidationResult.Invalid)?.reason

        if (accountErr != null || displayErr != null || userErr != null) {
            _uiState.update {
                it.copy(
                    accountNameError = accountErr,
                    displayNameError = displayErr,
                    usernameError = userErr,
                    saveErrorMessage = "Please fix the highlighted fields before saving.",
                    saveSuccessMessage = null
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                isSaving = true,
                saveSuccessMessage = null,
                saveErrorMessage = null
            )
        }

        viewModelScope.launch {
            val result = profileRepository.saveProfile(
                rawAccountName = state.accountNameInput,
                rawDisplayName = state.displayNameInput,
                rawUsername = state.usernameInput
            )
            result.onSuccess { updated ->
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        profile = updated,
                        accountNameInput = updated.effectiveAccountName(),
                        displayNameInput = updated.displayName,
                        usernameInput = updated.username,
                        accountNameError = null,
                        displayNameError = null,
                        usernameError = null,
                        saveSuccessMessage = if (updated.username.isNotEmpty()) {
                            "Profile saved. Friends can now find you as @${updated.username}."
                        } else {
                            "Profile saved."
                        },
                        saveErrorMessage = null
                    )
                }
            }.onFailure { error ->
                val isTaken = error is UsernameTakenException
                val message = when {
                    isTaken -> error.message ?: "That username is already taken."
                    error is FirebaseFirestoreException &&
                        error.code == FirebaseFirestoreException.Code.UNAVAILABLE ->
                        "Network unavailable. Please try saving again once you're back online."
                    else -> error.localizedMessage ?: "Unable to save your profile right now."
                }
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        usernameError = if (isTaken) message else it.usernameError,
                        saveSuccessMessage = null,
                        saveErrorMessage = message
                    )
                }
            }
        }
    }

    private fun unwrapFirestoreException(error: Throwable): FirebaseFirestoreException? =
        generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()

    private companion object {
        const val TAG = "ProfileVM"
    }
}

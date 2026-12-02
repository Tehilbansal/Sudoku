package com.example.sudoku.online

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.sudoku.engine.Difficulty
import com.example.sudoku.engine.SudokuCell
import com.example.sudoku.engine.SudokuGenerator
import com.example.sudoku.ui.BoardSnapshot
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class OnlinePhase {
    HUB,
    MATCHMAKING,
    RACING
}

data class OnlineFlowState(
    val phase: OnlinePhase = OnlinePhase.HUB,
    val selectedLeaderboardDifficulty: Difficulty = Difficulty.EASY,
    val matchmakingDifficulty: Difficulty = Difficulty.EASY,
    val matchmakingRating: Int = EloRatingCalculator.INITIAL_RATING,
    val matchmakingElapsedSeconds: Long = 0L,
    val matchmakingWindow: Int = 75,
    val activeMatchId: String? = null,
    val liveMatch: OnlineMatch? = null,
    val raceCells: List<SudokuCell> = emptyList(),
    val selectedCellIndex: Int? = null,
    val isNotesMode: Boolean = false,
    val mySolvedCount: Int = 0,
    val myMistakes: Int = 0,
    val raceElapsedSeconds: Long = 0L,
    val canUndo: Boolean = false,
    val showResignDialog: Boolean = false,
    val appliedEloUpdate: EloUpdate? = null,
    val errorMessage: String? = null
) {
    val conflictIndices: Set<Int>
        get() = if (raceCells.size == 81) SudokuGenerator.findConflictIndices(raceCells) else emptySet()

    val remainingCountsByDigit: Map<Int, Int>
        get() {
            if (raceCells.size != 81) return (1..9).associateWith { 9 }
            val validCounts = IntArray(10)
            for (cell in raceCells) {
                if (cell.value in 1..9 && cell.value == cell.solution) {
                    validCounts[cell.value]++
                }
            }
            return (1..9).associateWith { d -> (9 - validCounts[d]).coerceAtLeast(0) }
        }
}

@OptIn(ExperimentalCoroutinesApi::class)
class OnlineSudokuViewModel(
    private val repository: OnlineMatchRepository,
    val currentUserId: String,
    val displayName: String
) : ViewModel() {

    private val _flowState = MutableStateFlow(OnlineFlowState())
    val flowState: StateFlow<OnlineFlowState> = _flowState.asStateFlow()

    private val leaderboardDifficulty = MutableStateFlow(Difficulty.EASY)

    val profileState: StateFlow<UiState<PlayerProfile>> = repository.observePlayerProfile(currentUserId)
        .map<PlayerProfile?, UiState<PlayerProfile>> { profile ->
            if (profile != null) {
                UiState.Success(profile)
            } else {
                UiState.Success(
                    PlayerProfile(
                        id = currentUserId,
                        userId = currentUserId,
                        displayName = displayName
                    )
                )
            }
        }
        .catch { error ->
            val firestoreError = unwrapFirestoreException(error)
            if (firestoreError == null && error is CancellationException) throw error
            val root = firestoreError ?: error
            Log.w(TAG, "Failed to observe player profile", root)
            emit(UiState.Error(root.message ?: "Unable to load your online profile"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UiState.Loading
        )

    val leaderboardState: StateFlow<UiState<List<LeaderboardEntry>>> = leaderboardDifficulty
        .flatMapLatest { difficulty ->
            repository.observeLeaderboard(difficulty, currentUserId)
                .map<List<LeaderboardEntry>, UiState<List<LeaderboardEntry>>> { UiState.Success(it) }
                .catch { error ->
                    val firestoreError = unwrapFirestoreException(error)
                    if (firestoreError == null && error is CancellationException) throw error
                    val root = firestoreError ?: error
                    Log.w(TAG, "Failed to observe leaderboard", root)
                    emit(UiState.Error(root.message ?: "Unable to load leaderboard"))
                }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UiState.Loading
        )

    private val undoStack = ArrayDeque<BoardSnapshot>()
    private var queueObserverJob: Job? = null
    private var matchmakingLoopJob: Job? = null
    private var matchmakingClockJob: Job? = null
    private var matchObserverJob: Job? = null
    private var raceClockJob: Job? = null
    private var initializedBoardMatchId: String? = null
    private var eloAppliedMatchId: String? = null

    init {
        initializePlayerAccount()
    }

    fun initializePlayerAccount() {
        viewModelScope.launch {
            val result = repository.ensurePlayerInitialized(displayName)
            result.onFailure { error ->
                _flowState.update {
                    it.copy(errorMessage = error.localizedMessage ?: "Failed to sync player profile")
                }
            }
        }
    }

    fun selectLeaderboardDifficulty(difficulty: Difficulty) {
        leaderboardDifficulty.value = difficulty
        _flowState.update { it.copy(selectedLeaderboardDifficulty = difficulty) }
    }

    fun clearError() {
        _flowState.update { it.copy(errorMessage = null) }
    }

    fun startMatchmaking(difficulty: Difficulty) {
        stopMatchmakingJobs()
        stopRaceJobs()
        undoStack.clear()
        initializedBoardMatchId = null
        eloAppliedMatchId = null

        val currentProfile = (profileState.value as? UiState.Success)?.data
        val activeDisplayName = currentProfile?.displayName?.takeIf { it.isNotBlank() } ?: displayName
        val levelRating = currentProfile?.ratingFor(difficulty) ?: EloRatingCalculator.INITIAL_RATING

        _flowState.update {
            it.copy(
                phase = OnlinePhase.MATCHMAKING,
                matchmakingDifficulty = difficulty,
                matchmakingRating = levelRating,
                matchmakingElapsedSeconds = 0L,
                matchmakingWindow = EloRatingCalculator.matchmakingWindowForElapsedSeconds(0L),
                activeMatchId = null,
                liveMatch = null,
                raceCells = emptyList(),
                selectedCellIndex = null,
                isNotesMode = false,
                mySolvedCount = 0,
                myMistakes = 0,
                raceElapsedSeconds = 0L,
                canUndo = false,
                showResignDialog = false,
                appliedEloUpdate = null,
                errorMessage = null
            )
        }

        viewModelScope.launch {
            val enterResult = repository.enterMatchmakingQueue(
                difficulty = difficulty,
                rawDisplayName = activeDisplayName,
                rating = levelRating
            )
            if (enterResult.isFailure) {
                _flowState.update {
                    it.copy(
                        phase = OnlinePhase.HUB,
                        errorMessage = enterResult.exceptionOrNull()?.localizedMessage
                            ?: "Unable to join matchmaking queue."
                    )
                }
                return@launch
            }

            // 1. Observe own queue document so if another player pairs with us, we launch immediately.
            queueObserverJob = viewModelScope.launch {
                repository.observeMyQueueEntry(difficulty, currentUserId)
                    .catch { error ->
                        val firestoreError = unwrapFirestoreException(error)
                        if (firestoreError == null && error is CancellationException) throw error
                        Log.w(TAG, "Queue listener error", firestoreError ?: error)
                    }
                    .collect { entry ->
                        if (entry != null &&
                            entry.status == "matched" &&
                            entry.matchId.isNotBlank() &&
                            _flowState.value.phase == OnlinePhase.MATCHMAKING
                        ) {
                            enterLiveMatch(entry.matchId, difficulty)
                        }
                    }
            }

            // 2. 1-second wait timer + gradual rating window widening + 15s heartbeat.
            matchmakingClockJob = viewModelScope.launch {
                var elapsed = 0L
                while (_flowState.value.phase == OnlinePhase.MATCHMAKING) {
                    delay(1_000L)
                    elapsed++
                    val window = EloRatingCalculator.matchmakingWindowForElapsedSeconds(elapsed)
                    _flowState.update {
                        it.copy(
                            matchmakingElapsedSeconds = elapsed,
                            matchmakingWindow = window
                        )
                    }
                    if (elapsed % 15L == 0L) {
                        repository.refreshQueueHeartbeat(difficulty)
                    }
                }
            }

            // 3. Active matchmaking polling loop trying to claim closest opponent inside current rating window.
            matchmakingLoopJob = viewModelScope.launch {
                while (_flowState.value.phase == OnlinePhase.MATCHMAKING) {
                    val currentWindow = _flowState.value.matchmakingWindow
                    val claimResult = repository.tryFindAndClaimMatch(
                        difficulty = difficulty,
                        rawDisplayName = activeDisplayName,
                        myRating = levelRating,
                        maxRatingDiff = currentWindow
                    )
                    val matchedId = claimResult.getOrNull()
                    if (!matchedId.isNullOrBlank() && _flowState.value.phase == OnlinePhase.MATCHMAKING) {
                        enterLiveMatch(matchedId, difficulty)
                        break
                    }
                    delay(2_500L)
                }
            }
        }
    }

    fun cancelMatchmaking() {
        val diff = _flowState.value.matchmakingDifficulty
        stopMatchmakingJobs()
        _flowState.update { it.copy(phase = OnlinePhase.HUB) }
        viewModelScope.launch {
            withContext(NonCancellable) {
                repository.leaveMatchmakingQueue(diff)
            }
        }
    }

    fun joinFriendlyMatch(matchId: String) {
        if (matchId.isBlank()) return
        enterLiveMatch(matchId = matchId, queueDifficultyToLeave = null)
    }

    private fun enterLiveMatch(matchId: String, queueDifficultyToLeave: Difficulty?) {
        stopMatchmakingJobs()
        stopRaceJobs()
        undoStack.clear()
        initializedBoardMatchId = null
        eloAppliedMatchId = null

        _flowState.update {
            it.copy(
                phase = OnlinePhase.RACING,
                activeMatchId = matchId,
                liveMatch = null,
                raceCells = emptyList(),
                selectedCellIndex = null,
                isNotesMode = false,
                mySolvedCount = 0,
                myMistakes = 0,
                raceElapsedSeconds = 0L,
                canUndo = false,
                showResignDialog = false,
                appliedEloUpdate = null,
                errorMessage = null
            )
        }

        // Remove our matched ranked queue entry cleanly in the background so queue stays tidy.
        if (queueDifficultyToLeave != null) {
            viewModelScope.launch {
                repository.leaveMatchmakingQueue(queueDifficultyToLeave)
            }
        }

        raceClockJob = viewModelScope.launch {
            while (_flowState.value.phase == OnlinePhase.RACING) {
                delay(1_000L)
                val match = _flowState.value.liveMatch
                if (match != null && match.status == "active") {
                    _flowState.update { it.copy(raceElapsedSeconds = it.raceElapsedSeconds + 1L) }
                }
            }
        }

        matchObserverJob = viewModelScope.launch {
            repository.observeMatch(matchId, currentUserId)
                .catch { error ->
                    val firestoreError = unwrapFirestoreException(error)
                    if (firestoreError == null && error is CancellationException) throw error
                    _flowState.update {
                        it.copy(
                            errorMessage = (firestoreError ?: error).localizedMessage
                                ?: "Lost connection to match."
                        )
                    }
                }
                .collect { match ->
                    if (match == null) return@collect

                    if (initializedBoardMatchId != match.id) {
                        val initialCells = match.toInitialSudokuCells()
                        val firstEmpty = initialCells.indexOfFirst { !it.isGiven }.takeIf { it >= 0 }
                        initializedBoardMatchId = match.id
                        _flowState.update {
                            it.copy(
                                liveMatch = match,
                                raceCells = initialCells,
                                selectedCellIndex = firstEmpty
                            )
                        }
                    } else {
                        _flowState.update { it.copy(liveMatch = match) }
                    }

                    if (match.status == "completed") {
                        raceClockJob?.cancel()
                        _flowState.update { it.copy(showResignDialog = false) }
                        applyRatingOnce(match)
                    }
                }
        }
    }

    private fun applyRatingOnce(match: OnlineMatch) {
        // Friendly matches are strictly unranked and never modify Elo ratings or leaderboards.
        if (match.isFriendlyMatch()) return
        if (eloAppliedMatchId == match.id) return
        eloAppliedMatchId = match.id

        val currentProfile = (profileState.value as? UiState.Success)?.data
        val activeDisplayName = currentProfile?.displayName?.takeIf { it.isNotBlank() } ?: displayName

        viewModelScope.launch {
            val result = repository.applyMatchRatingResult(match, activeDisplayName)
            result.onSuccess { update ->
                _flowState.update { it.copy(appliedEloUpdate = update) }
            }.onFailure {
                // Still show deterministic Elo preview in UI even if already applied on a retry.
                val fallback = EloRatingCalculator.computeUpdate(
                    myRating = match.myRating(currentUserId),
                    opponentRating = match.opponentRating(currentUserId),
                    won = match.winnerId == currentUserId
                )
                _flowState.update { it.copy(appliedEloUpdate = fallback) }
            }
        }
    }

    fun selectRaceCell(index: Int) {
        val state = _flowState.value
        val match = state.liveMatch ?: return
        if (match.status != "active") return
        if (index !in 0 until 81) return
        _flowState.update { it.copy(selectedCellIndex = index) }
    }

    fun enterRaceDigit(digit: Int) {
        if (digit !in 1..9) return
        val state = _flowState.value
        val match = state.liveMatch ?: return
        if (match.status != "active") return
        val index = state.selectedCellIndex ?: return
        val target = state.raceCells.getOrNull(index) ?: return
        if (target.isGiven) return

        if (state.isNotesMode) {
            if (target.value != 0) return
            pushUndoSnapshot(state)
            val updatedNotes = if (digit in target.notes) target.notes - digit else target.notes + digit
            val updatedCells = state.raceCells.toMutableList()
            updatedCells[index] = target.copy(notes = updatedNotes)
            _flowState.update {
                it.copy(raceCells = updatedCells, canUndo = undoStack.isNotEmpty())
            }
            return
        }

        if (target.value == digit) return
        pushUndoSnapshot(state)

        val updatedCells = state.raceCells.toMutableList()
        updatedCells[index] = target.copy(value = digit, notes = emptySet())

        val isMistake = digit != target.solution
        val nextMistakes = (if (isMistake) state.myMistakes + 1 else state.myMistakes).coerceAtMost(3)

        if (!isMistake) {
            for (i in updatedCells.indices) {
                val cell = updatedCells[i]
                if (cell.notes.contains(digit) && SudokuGenerator.isPeer(target, cell)) {
                    updatedCells[i] = cell.copy(notes = cell.notes - digit)
                }
            }
        }

        val solvedEditable = updatedCells.count { !it.isGiven && it.value == it.solution }
        val editableTotal = match.editableCount.toInt().coerceAtLeast(1)
        val solvedNow = solvedEditable >= editableTotal
        val lostByMistakes = nextMistakes >= 3

        _flowState.update {
            it.copy(
                raceCells = updatedCells,
                mySolvedCount = solvedEditable,
                myMistakes = nextMistakes,
                canUndo = undoStack.isNotEmpty()
            )
        }

        val isPlayerOne = match.isPlayerOne(currentUserId)
        val opponentId = match.opponentId(currentUserId)
        val elapsed = state.raceElapsedSeconds

        viewModelScope.launch {
            when {
                solvedNow -> {
                    repository.finishMatch(
                        matchId = match.id,
                        isPlayerOne = isPlayerOne,
                        solvedCount = editableTotal,
                        mistakesCount = nextMistakes,
                        winnerId = currentUserId,
                        finishReason = "solved",
                        elapsedSeconds = elapsed
                    )
                }
                lostByMistakes -> {
                    repository.finishMatch(
                        matchId = match.id,
                        isPlayerOne = isPlayerOne,
                        solvedCount = solvedEditable,
                        mistakesCount = 3,
                        winnerId = opponentId,
                        finishReason = "mistakes",
                        elapsedSeconds = elapsed
                    )
                }
                else -> {
                    repository.updatePlayerProgress(
                        matchId = match.id,
                        isPlayerOne = isPlayerOne,
                        solvedCount = solvedEditable,
                        mistakesCount = nextMistakes
                    )
                }
            }
        }
    }

    fun eraseRaceCell() {
        val state = _flowState.value
        val match = state.liveMatch ?: return
        if (match.status != "active") return
        val index = state.selectedCellIndex ?: return
        val target = state.raceCells.getOrNull(index) ?: return
        if (target.isGiven || (target.value == 0 && target.notes.isEmpty())) return

        pushUndoSnapshot(state)
        val updatedCells = state.raceCells.toMutableList()
        updatedCells[index] = target.copy(value = 0, notes = emptySet())
        val solvedEditable = updatedCells.count { !it.isGiven && it.value == it.solution }

        _flowState.update {
            it.copy(
                raceCells = updatedCells,
                mySolvedCount = solvedEditable,
                canUndo = undoStack.isNotEmpty()
            )
        }

        viewModelScope.launch {
            repository.updatePlayerProgress(
                matchId = match.id,
                isPlayerOne = match.isPlayerOne(currentUserId),
                solvedCount = solvedEditable,
                mistakesCount = state.myMistakes
            )
        }
    }

    fun undoRaceMove() {
        val state = _flowState.value
        val match = state.liveMatch ?: return
        if (match.status != "active") return
        val previous = undoStack.removeLastOrNull() ?: return
        val solvedEditable = previous.cells.count { !it.isGiven && it.value == it.solution }

        _flowState.update {
            it.copy(
                raceCells = previous.cells,
                selectedCellIndex = previous.selectedIndex,
                mySolvedCount = solvedEditable,
                canUndo = undoStack.isNotEmpty()
            )
        }

        viewModelScope.launch {
            repository.updatePlayerProgress(
                matchId = match.id,
                isPlayerOne = match.isPlayerOne(currentUserId),
                solvedCount = solvedEditable,
                mistakesCount = state.myMistakes
            )
        }
    }

    fun toggleRaceNotesMode() {
        val state = _flowState.value
        if (state.liveMatch?.status != "active") return
        _flowState.update { it.copy(isNotesMode = !it.isNotesMode) }
    }

    fun requestResignDialog() {
        if (_flowState.value.liveMatch?.status == "active") {
            _flowState.update { it.copy(showResignDialog = true) }
        }
    }

    fun dismissResignDialog() {
        _flowState.update { it.copy(showResignDialog = false) }
    }

    fun confirmResignMatch() {
        val state = _flowState.value
        val match = state.liveMatch ?: return
        _flowState.update { it.copy(showResignDialog = false) }
        if (match.status != "active") return

        viewModelScope.launch {
            repository.finishMatch(
                matchId = match.id,
                isPlayerOne = match.isPlayerOne(currentUserId),
                solvedCount = state.mySolvedCount,
                mistakesCount = state.myMistakes,
                winnerId = match.opponentId(currentUserId),
                finishReason = "forfeit",
                elapsedSeconds = state.raceElapsedSeconds
            )
        }
    }

    fun returnToOnlineHub() {
        stopMatchmakingJobs()
        stopRaceJobs()
        undoStack.clear()
        _flowState.update {
            it.copy(
                phase = OnlinePhase.HUB,
                activeMatchId = null,
                liveMatch = null,
                raceCells = emptyList(),
                showResignDialog = false,
                appliedEloUpdate = null
            )
        }
    }

    fun queueAgainAfterMatch() {
        val diff = _flowState.value.liveMatch?.difficultyEnum() ?: _flowState.value.matchmakingDifficulty
        startMatchmaking(diff)
    }

    suspend fun cleanupBeforeSignOut() {
        val phase = _flowState.value.phase
        val diff = _flowState.value.matchmakingDifficulty
        stopMatchmakingJobs()
        stopRaceJobs()
        if (phase == OnlinePhase.MATCHMAKING) {
            repository.leaveMatchmakingQueue(diff)
        }
    }

    private fun pushUndoSnapshot(state: OnlineFlowState) {
        if (undoStack.size >= 80) undoStack.removeFirst()
        undoStack.addLast(BoardSnapshot(cells = state.raceCells, selectedIndex = state.selectedCellIndex))
    }

    private fun stopMatchmakingJobs() {
        queueObserverJob?.cancel()
        queueObserverJob = null
        matchmakingLoopJob?.cancel()
        matchmakingLoopJob = null
        matchmakingClockJob?.cancel()
        matchmakingClockJob = null
    }

    private fun stopRaceJobs() {
        matchObserverJob?.cancel()
        matchObserverJob = null
        raceClockJob?.cancel()
        raceClockJob = null
    }

    override fun onCleared() {
        super.onCleared()
        stopMatchmakingJobs()
        stopRaceJobs()
    }

    private fun unwrapFirestoreException(error: Throwable): FirebaseFirestoreException? =
        generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()

    private companion object {
        const val TAG = "OnlineSudokuVM"
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

package com.example.sudoku.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.sudoku.data.SudokuPreferencesRepository
import com.example.sudoku.engine.Difficulty
import com.example.sudoku.engine.SudokuCell
import com.example.sudoku.engine.SudokuGenerator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SudokuViewModel(
    private val preferencesRepository: SudokuPreferencesRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(SudokuUiState())
    val uiState: StateFlow<SudokuUiState> = _uiState.asStateFlow()

    private val undoStack = ArrayDeque<BoardSnapshot>()
    private var timerJob: Job? = null
    private var generationJob: Job? = null

    init {
        viewModelScope.launch {
            preferencesRepository.preferencesFlow.collect { prefs ->
                _uiState.update { state ->
                    state.copy(
                        darkThemeOverride = prefs.darkThemeOverride,
                        statsByDifficulty = prefs.statsByDifficulty
                    )
                }
            }
        }
    }

    fun startNewGame(difficulty: Difficulty) {
        generationJob?.cancel()
        stopTimer()
        undoStack.clear()

        _uiState.update {
            it.copy(
                screen = AppScreen.GAME,
                difficulty = difficulty,
                isGenerating = true,
                isPaused = false,
                isVictory = false,
                isNewBestTime = false,
                showMistakeLimitDialog = false,
                allowUnlimitedMistakes = false,
                showNewGameDialog = false,
                mistakes = 0,
                hintsRemaining = difficulty.maxHints,
                elapsedSeconds = 0L,
                isNotesMode = false,
                selectedIndex = null,
                canUndo = false
            )
        }

        generationJob = viewModelScope.launch {
            val generated = withContext(Dispatchers.Default) {
                SudokuGenerator.generate(difficulty)
            }
            val boardCells = List(81) { index ->
                val givenValue = generated.puzzle[index]
                SudokuCell(
                    row = index / 9,
                    col = index % 9,
                    value = givenValue,
                    solution = generated.solution[index],
                    isGiven = givenValue != 0
                )
            }
            val firstEmpty = boardCells.indexOfFirst { !it.isGiven }.takeIf { it >= 0 }

            _uiState.update {
                it.copy(
                    cells = boardCells,
                    selectedIndex = firstEmpty,
                    isGenerating = false
                )
            }
            startTimer()
        }
    }

    fun resumeActiveGame() {
        val state = _uiState.value
        if (!state.hasActiveGame) return
        _uiState.update {
            it.copy(
                screen = AppScreen.GAME,
                isPaused = false
            )
        }
        startTimer()
    }

    fun navigateHome() {
        stopTimer()
        _uiState.update {
            it.copy(
                screen = AppScreen.HOME,
                isPaused = false,
                showNewGameDialog = false
            )
        }
    }

    fun selectCell(index: Int) {
        val state = _uiState.value
        if (state.isPaused || state.isVictory || state.isGenerating) return
        if (index !in 0 until 81) return
        _uiState.update { it.copy(selectedIndex = index) }
    }

    fun enterDigit(digit: Int) {
        if (digit !in 1..9) return
        val state = _uiState.value
        if (state.isPaused || state.isVictory || state.isGenerating || state.showMistakeLimitDialog) return
        val index = state.selectedIndex ?: return
        val target = state.cells.getOrNull(index) ?: return
        if (target.isGiven) return

        if (state.isNotesMode) {
            if (target.value != 0) return
            pushUndoSnapshot(state)
            val updatedNotes = if (digit in target.notes) {
                target.notes - digit
            } else {
                target.notes + digit
            }
            val updatedCells = state.cells.toMutableList()
            updatedCells[index] = target.copy(notes = updatedNotes)
            _uiState.update {
                it.copy(
                    cells = updatedCells,
                    canUndo = undoStack.isNotEmpty()
                )
            }
            return
        }

        // Entering a confirmed digit
        if (target.value == digit) return
        pushUndoSnapshot(state)

        val updatedCells = state.cells.toMutableList()
        updatedCells[index] = target.copy(
            value = digit,
            notes = emptySet(),
            isHinted = false
        )

        val isMistake = digit != target.solution
        val nextMistakes = if (isMistake) state.mistakes + 1 else state.mistakes

        // Auto-clear conflicting pencil notes in peer row, column, and 3x3 box when placing a valid digit.
        if (!isMistake) {
            for (i in updatedCells.indices) {
                val cell = updatedCells[i]
                if (cell.notes.contains(digit) && SudokuGenerator.isPeer(target, cell)) {
                    updatedCells[i] = cell.copy(notes = cell.notes - digit)
                }
            }
        }

        val solvedNow = updatedCells.all { it.value == it.solution }
        val reachedMistakeLimit = isMistake &&
            !state.allowUnlimitedMistakes &&
            nextMistakes >= state.maxMistakes

        if (solvedNow || reachedMistakeLimit) {
            stopTimer()
        }

        _uiState.update {
            it.copy(
                cells = updatedCells,
                mistakes = nextMistakes,
                isVictory = solvedNow,
                showMistakeLimitDialog = reachedMistakeLimit,
                canUndo = undoStack.isNotEmpty()
            )
        }

        if (solvedNow) {
            handleVictory(state.difficulty, state.elapsedSeconds)
        }
    }

    fun eraseSelectedCell() {
        val state = _uiState.value
        if (state.isPaused || state.isVictory || state.isGenerating) return
        val index = state.selectedIndex ?: return
        val target = state.cells.getOrNull(index) ?: return
        if (target.isGiven) return
        if (target.value == 0 && target.notes.isEmpty()) return

        pushUndoSnapshot(state)
        val updatedCells = state.cells.toMutableList()
        updatedCells[index] = target.copy(value = 0, notes = emptySet(), isHinted = false)

        _uiState.update {
            it.copy(
                cells = updatedCells,
                canUndo = undoStack.isNotEmpty()
            )
        }
    }

    fun undo() {
        val state = _uiState.value
        if (state.isPaused || state.isVictory || state.isGenerating) return
        val previous = undoStack.removeLastOrNull() ?: return
        _uiState.update {
            it.copy(
                cells = previous.cells,
                selectedIndex = previous.selectedIndex,
                canUndo = undoStack.isNotEmpty()
            )
        }
    }

    fun toggleNotesMode() {
        val state = _uiState.value
        if (state.isPaused || state.isVictory || state.isGenerating) return
        _uiState.update { it.copy(isNotesMode = !it.isNotesMode) }
    }

    fun useHint() {
        val state = _uiState.value
        if (state.isPaused || state.isVictory || state.isGenerating || state.hintsRemaining <= 0) return

        // Prefer currently selected empty/incorrect cell; otherwise pick the first empty or incorrect cell.
        val targetIndex = state.selectedIndex?.takeIf { idx ->
            val cell = state.cells.getOrNull(idx)
            cell != null && !cell.isGiven && cell.value != cell.solution
        } ?: state.cells.indexOfFirst { !it.isGiven && it.value != it.solution }
            .takeIf { it >= 0 }
            ?: return

        val target = state.cells[targetIndex]
        val correctDigit = target.solution

        pushUndoSnapshot(state)
        val updatedCells = state.cells.toMutableList()
        updatedCells[targetIndex] = target.copy(
            value = correctDigit,
            notes = emptySet(),
            isHinted = true
        )

        // Remove hinted digit from peer pencil notes.
        for (i in updatedCells.indices) {
            val cell = updatedCells[i]
            if (cell.notes.contains(correctDigit) && SudokuGenerator.isPeer(target, cell)) {
                updatedCells[i] = cell.copy(notes = cell.notes - correctDigit)
            }
        }

        val solvedNow = updatedCells.all { it.value == it.solution }
        if (solvedNow) {
            stopTimer()
        }

        _uiState.update {
            it.copy(
                cells = updatedCells,
                selectedIndex = targetIndex,
                hintsRemaining = (it.hintsRemaining - 1).coerceAtLeast(0),
                isVictory = solvedNow,
                canUndo = undoStack.isNotEmpty()
            )
        }

        if (solvedNow) {
            handleVictory(state.difficulty, state.elapsedSeconds)
        }
    }

    fun togglePause() {
        val state = _uiState.value
        if (state.screen != AppScreen.GAME || state.isVictory || state.isGenerating) return
        val nextPaused = !state.isPaused
        _uiState.update { it.copy(isPaused = nextPaused) }
        if (nextPaused) {
            stopTimer()
        } else {
            startTimer()
        }
    }

    fun onAppBackgrounded() {
        val state = _uiState.value
        if (state.screen == AppScreen.GAME && !state.isVictory && !state.isPaused && !state.isGenerating) {
            stopTimer()
            _uiState.update { it.copy(isPaused = true) }
        }
    }

    fun continueAfterMistakeLimit() {
        _uiState.update {
            it.copy(
                showMistakeLimitDialog = false,
                allowUnlimitedMistakes = true
            )
        }
        startTimer()
    }

    fun openNewGameDialog() {
        _uiState.update { it.copy(showNewGameDialog = true) }
    }

    fun dismissNewGameDialog() {
        _uiState.update { it.copy(showNewGameDialog = false) }
    }

    fun toggleTheme(currentlyDark: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setDarkTheme(!currentlyDark)
        }
    }

    private fun handleVictory(difficulty: Difficulty, elapsedSeconds: Long) {
        viewModelScope.launch {
            val isNewBest = preferencesRepository.recordVictory(difficulty, elapsedSeconds)
            _uiState.update { it.copy(isNewBestTime = isNewBest) }
        }
    }

    private fun pushUndoSnapshot(state: SudokuUiState) {
        if (undoStack.size >= 80) {
            undoStack.removeFirst()
        }
        undoStack.addLast(BoardSnapshot(cells = state.cells, selectedIndex = state.selectedIndex))
    }

    private fun startTimer() {
        stopTimer()
        timerJob = viewModelScope.launch {
            while (true) {
                delay(1_000L)
                val current = _uiState.value
                if (current.screen == AppScreen.GAME &&
                    !current.isPaused &&
                    !current.isVictory &&
                    !current.isGenerating &&
                    !current.showMistakeLimitDialog
                ) {
                    _uiState.update { it.copy(elapsedSeconds = it.elapsedSeconds + 1L) }
                }
            }
        }
    }

    private fun stopTimer() {
        timerJob?.cancel()
        timerJob = null
    }

    class Factory(private val context: Context) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SudokuViewModel(
                preferencesRepository = SudokuPreferencesRepository(context.applicationContext)
            ) as T
        }
    }
}

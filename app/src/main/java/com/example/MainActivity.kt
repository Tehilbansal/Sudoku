package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.sudoku.ui.AppScreen
import com.example.sudoku.ui.SudokuViewModel
import com.example.sudoku.ui.screens.GameScreen
import com.example.sudoku.ui.screens.HomeScreen
import com.example.ui.theme.ZenSudokuTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ZenSudokuApp()
        }
    }
}

@Composable
fun ZenSudokuApp() {
    val context = LocalContext.current
    val viewModel: SudokuViewModel = viewModel(
        factory = SudokuViewModel.Factory(context.applicationContext)
    )
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val systemDark = isSystemInDarkTheme()
    val isDarkTheme = uiState.darkThemeOverride ?: systemDark

    // Auto-pause active timer if app moves to background.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                viewModel.onAppBackgrounded()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    ZenSudokuTheme(darkTheme = isDarkTheme) {
        AnimatedContent(
            targetState = uiState.screen,
            transitionSpec = {
                fadeIn(animationSpec = tween(220)) togetherWith fadeOut(animationSpec = tween(180))
            },
            label = "screen_transition"
        ) { currentScreen ->
            when (currentScreen) {
                AppScreen.HOME -> HomeScreen(
                    uiState = uiState,
                    isDarkTheme = isDarkTheme,
                    onSelectDifficulty = viewModel::startNewGame,
                    onResumeGame = viewModel::resumeActiveGame,
                    onToggleTheme = { viewModel.toggleTheme(isDarkTheme) }
                )

                AppScreen.GAME -> GameScreen(
                    uiState = uiState,
                    isDarkTheme = isDarkTheme,
                    onBackHome = viewModel::navigateHome,
                    onCellClick = viewModel::selectCell,
                    onDigitClick = viewModel::enterDigit,
                    onUndo = viewModel::undo,
                    onErase = viewModel::eraseSelectedCell,
                    onToggleNotes = viewModel::toggleNotesMode,
                    onHint = viewModel::useHint,
                    onTogglePause = viewModel::togglePause,
                    onOpenNewGameDialog = viewModel::openNewGameDialog,
                    onDismissNewGameDialog = viewModel::dismissNewGameDialog,
                    onStartNewGame = viewModel::startNewGame,
                    onContinueAfterMistakeLimit = viewModel::continueAfterMistakeLimit,
                    onToggleTheme = { viewModel.toggleTheme(isDarkTheme) }
                )
            }
        }
    }
}

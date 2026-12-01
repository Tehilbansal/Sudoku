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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.sudoku.auth.AuthScreen
import com.example.sudoku.auth.authStateFlow
import com.example.sudoku.auth.signOutUser
import com.example.sudoku.online.OnlineMatchRepository
import com.example.sudoku.online.OnlinePhase
import com.example.sudoku.online.OnlineSudokuViewModel
import com.example.sudoku.ui.AppScreen
import com.example.sudoku.ui.SudokuViewModel
import com.example.sudoku.ui.screens.GameScreen
import com.example.sudoku.ui.screens.HomeScreen
import com.example.sudoku.ui.screens.MatchmakingScreen
import com.example.sudoku.ui.screens.OnlineHubScreen
import com.example.sudoku.ui.screens.OnlineRaceScreen
import com.example.ui.theme.ZenSudokuTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

private enum class HubTab {
    SOLO,
    ONLINE
}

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
    val soloViewModel: SudokuViewModel = viewModel(
        factory = SudokuViewModel.Factory(context.applicationContext)
    )
    val soloUiState by soloViewModel.uiState.collectAsStateWithLifecycle()
    val systemDark = isSystemInDarkTheme()
    val isDarkTheme = soloUiState.darkThemeOverride ?: systemDark

    val currentUser by remember { Firebase.auth.authStateFlow() }
        .collectAsStateWithLifecycle(initialValue = Firebase.auth.currentUser)

    // Auto-pause solo timer if app moves to background.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                soloViewModel.onAppBackgrounded()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    ZenSudokuTheme(darkTheme = isDarkTheme) {
        val user = currentUser
        if (user == null) {
            AuthScreen(onAuthSuccess = {})
        } else {
            key(user.uid) {
                AuthenticatedZenSudokuApp(
                    currentUserId = user.uid,
                    displayName = user.displayName?.takeIf { it.isNotBlank() }
                        ?: user.email?.substringBefore("@")
                        ?: "Zen Player",
                    soloViewModel = soloViewModel,
                    isDarkTheme = isDarkTheme
                )
            }
        }
    }
}

@Composable
private fun AuthenticatedZenSudokuApp(
    currentUserId: String,
    displayName: String,
    soloViewModel: SudokuViewModel,
    isDarkTheme: Boolean
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val onlineViewModel: OnlineSudokuViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                OnlineSudokuViewModel(
                    repository = OnlineMatchRepository(db),
                    currentUserId = currentUserId,
                    displayName = displayName
                )
            }
        }
    )

    val soloUiState by soloViewModel.uiState.collectAsStateWithLifecycle()
    val onlineFlowState by onlineViewModel.flowState.collectAsStateWithLifecycle()
    val profileState by onlineViewModel.profileState.collectAsStateWithLifecycle()
    val leaderboardState by onlineViewModel.leaderboardState.collectAsStateWithLifecycle()

    var selectedTab by rememberSaveable { mutableStateOf(HubTab.SOLO) }

    val isFullScreenSession = when {
        onlineFlowState.phase != OnlinePhase.HUB -> true
        soloUiState.screen == AppScreen.GAME -> true
        else -> false
    }

    if (isFullScreenSession) {
        AnimatedContent(
            targetState = when {
                onlineFlowState.phase == OnlinePhase.MATCHMAKING -> "matchmaking"
                onlineFlowState.phase == OnlinePhase.RACING -> "racing"
                else -> "solo_game"
            },
            transitionSpec = {
                fadeIn(animationSpec = tween(220)) togetherWith fadeOut(animationSpec = tween(180))
            },
            label = "fullscreen_mode_transition"
        ) { mode ->
            when (mode) {
                "matchmaking" -> MatchmakingScreen(
                    difficulty = onlineFlowState.matchmakingDifficulty,
                    myRating = onlineFlowState.matchmakingRating,
                    ratingWindow = onlineFlowState.matchmakingWindow,
                    elapsedSeconds = onlineFlowState.matchmakingElapsedSeconds,
                    onCancel = onlineViewModel::cancelMatchmaking
                )

                "racing" -> OnlineRaceScreen(
                    flowState = onlineFlowState,
                    currentUserId = currentUserId,
                    isDarkTheme = isDarkTheme,
                    onCellClick = onlineViewModel::selectRaceCell,
                    onDigitClick = onlineViewModel::enterRaceDigit,
                    onUndo = onlineViewModel::undoRaceMove,
                    onErase = onlineViewModel::eraseRaceCell,
                    onToggleNotes = onlineViewModel::toggleRaceNotesMode,
                    onRequestResign = onlineViewModel::requestResignDialog,
                    onDismissResign = onlineViewModel::dismissResignDialog,
                    onConfirmResign = onlineViewModel::confirmResignMatch,
                    onPlayAgain = onlineViewModel::queueAgainAfterMatch,
                    onBackToHub = onlineViewModel::returnToOnlineHub,
                    onToggleTheme = { soloViewModel.toggleTheme(isDarkTheme) }
                )

                else -> GameScreen(
                    uiState = soloUiState,
                    isDarkTheme = isDarkTheme,
                    onBackHome = soloViewModel::navigateHome,
                    onCellClick = soloViewModel::selectCell,
                    onDigitClick = soloViewModel::enterDigit,
                    onUndo = soloViewModel::undo,
                    onErase = soloViewModel::eraseSelectedCell,
                    onToggleNotes = soloViewModel::toggleNotesMode,
                    onHint = soloViewModel::useHint,
                    onTogglePause = soloViewModel::togglePause,
                    onOpenNewGameDialog = soloViewModel::openNewGameDialog,
                    onDismissNewGameDialog = soloViewModel::dismissNewGameDialog,
                    onStartNewGame = soloViewModel::startNewGame,
                    onContinueAfterMistakeLimit = soloViewModel::continueAfterMistakeLimit,
                    onToggleTheme = { soloViewModel.toggleTheme(isDarkTheme) }
                )
            }
        }
    } else {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavigationRail = maxWidth >= 660.dp

            if (useNavigationRail) {
                Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    contentWindowInsets = WindowInsets.safeDrawing
                ) { innerPadding ->
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            NavigationRailItem(
                                selected = selectedTab == HubTab.SOLO,
                                onClick = { selectedTab = HubTab.SOLO },
                                icon = {
                                    Icon(
                                        imageVector = if (selectedTab == HubTab.SOLO) {
                                            Icons.Filled.GridOn
                                        } else {
                                            Icons.Outlined.GridOn
                                        },
                                        contentDescription = stringResource(R.string.nav_solo)
                                    )
                                },
                                label = { Text(stringResource(R.string.nav_solo)) },
                                modifier = Modifier.testTag("nav_tab_solo")
                            )
                            NavigationRailItem(
                                selected = selectedTab == HubTab.ONLINE,
                                onClick = { selectedTab = HubTab.ONLINE },
                                icon = {
                                    Icon(
                                        imageVector = if (selectedTab == HubTab.ONLINE) {
                                            Icons.Filled.Public
                                        } else {
                                            Icons.Outlined.Public
                                        },
                                        contentDescription = stringResource(R.string.nav_online)
                                    )
                                },
                                label = { Text(stringResource(R.string.nav_online)) },
                                modifier = Modifier.testTag("nav_tab_online")
                            )
                        }

                        Box(modifier = Modifier.weight(1f)) {
                            HubContent(
                                selectedTab = selectedTab,
                                soloUiState = soloUiState,
                                profileState = profileState,
                                leaderboardState = leaderboardState,
                                onlineFlowState = onlineFlowState,
                                currentUserId = currentUserId,
                                displayName = displayName,
                                isDarkTheme = isDarkTheme,
                                soloViewModel = soloViewModel,
                                onlineViewModel = onlineViewModel,
                                onSignOutConfirmed = {
                                    signOutUser(
                                        credentialManager = credentialManager,
                                        scope = scope,
                                        beforeSignOut = { onlineViewModel.cleanupBeforeSignOut() }
                                    )
                                }
                            )
                        }
                    }
                }
            } else {
                Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    contentWindowInsets = WindowInsets.safeDrawing,
                    bottomBar = {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            NavigationBarItem(
                                selected = selectedTab == HubTab.SOLO,
                                onClick = { selectedTab = HubTab.SOLO },
                                icon = {
                                    Icon(
                                        imageVector = if (selectedTab == HubTab.SOLO) {
                                            Icons.Filled.GridOn
                                        } else {
                                            Icons.Outlined.GridOn
                                        },
                                        contentDescription = stringResource(R.string.nav_solo)
                                    )
                                },
                                label = { Text(stringResource(R.string.nav_solo)) },
                                modifier = Modifier.testTag("nav_tab_solo")
                            )
                            NavigationBarItem(
                                selected = selectedTab == HubTab.ONLINE,
                                onClick = { selectedTab = HubTab.ONLINE },
                                icon = {
                                    Icon(
                                        imageVector = if (selectedTab == HubTab.ONLINE) {
                                            Icons.Filled.Public
                                        } else {
                                            Icons.Outlined.Public
                                        },
                                        contentDescription = stringResource(R.string.nav_online)
                                    )
                                },
                                label = { Text(stringResource(R.string.nav_online)) },
                                modifier = Modifier.testTag("nav_tab_online")
                            )
                        }
                    }
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        HubContent(
                            selectedTab = selectedTab,
                            soloUiState = soloUiState,
                            profileState = profileState,
                            leaderboardState = leaderboardState,
                            onlineFlowState = onlineFlowState,
                            currentUserId = currentUserId,
                            displayName = displayName,
                            isDarkTheme = isDarkTheme,
                            soloViewModel = soloViewModel,
                            onlineViewModel = onlineViewModel,
                            onSignOutConfirmed = {
                                signOutUser(
                                    credentialManager = credentialManager,
                                    scope = scope,
                                    beforeSignOut = { onlineViewModel.cleanupBeforeSignOut() }
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HubContent(
    selectedTab: HubTab,
    soloUiState: com.example.sudoku.ui.SudokuUiState,
    profileState: com.example.sudoku.online.UiState<com.example.sudoku.online.PlayerProfile>,
    leaderboardState: com.example.sudoku.online.UiState<List<com.example.sudoku.online.LeaderboardEntry>>,
    onlineFlowState: com.example.sudoku.online.OnlineFlowState,
    currentUserId: String,
    displayName: String,
    isDarkTheme: Boolean,
    soloViewModel: SudokuViewModel,
    onlineViewModel: OnlineSudokuViewModel,
    onSignOutConfirmed: () -> Unit
) {
    AnimatedContent(
        targetState = selectedTab,
        transitionSpec = {
            fadeIn(animationSpec = tween(180)) togetherWith fadeOut(animationSpec = tween(150))
        },
        label = "hub_tab_transition"
    ) { tab ->
        when (tab) {
            HubTab.SOLO -> HomeScreen(
                uiState = soloUiState,
                isDarkTheme = isDarkTheme,
                onSelectDifficulty = soloViewModel::startNewGame,
                onResumeGame = soloViewModel::resumeActiveGame,
                onToggleTheme = { soloViewModel.toggleTheme(isDarkTheme) }
            )

            HubTab.ONLINE -> OnlineHubScreen(
                profileState = profileState,
                leaderboardState = leaderboardState,
                selectedLeaderboardDifficulty = onlineFlowState.selectedLeaderboardDifficulty,
                currentUserId = currentUserId,
                displayName = displayName,
                isDarkTheme = isDarkTheme,
                errorMessage = onlineFlowState.errorMessage,
                onFindMatch = onlineViewModel::startMatchmaking,
                onSelectLeaderboardDifficulty = onlineViewModel::selectLeaderboardDifficulty,
                onRetry = onlineViewModel::initializePlayerAccount,
                onToggleTheme = { soloViewModel.toggleTheme(isDarkTheme) },
                onSignOutConfirmed = onSignOutConfirmed,
                onDismissError = onlineViewModel::clearError
            )
        }
    }
}

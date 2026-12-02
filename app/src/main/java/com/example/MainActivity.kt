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
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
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
import androidx.compose.runtime.LaunchedEffect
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
import com.example.sudoku.online.FriendInvite
import com.example.sudoku.online.FriendInviteRepository
import com.example.sudoku.online.FriendsViewModel
import com.example.sudoku.online.NetworkStatusMonitor
import com.example.sudoku.online.OnlineMatchRepository
import com.example.sudoku.online.OnlinePhase
import com.example.sudoku.online.OnlineSudokuViewModel
import com.example.sudoku.online.PlayerProfile
import com.example.sudoku.online.ProfileRepository
import com.example.sudoku.online.ProfileViewModel
import com.example.sudoku.online.UiState
import com.example.sudoku.ui.AppScreen
import com.example.sudoku.ui.SudokuViewModel
import com.example.sudoku.ui.screens.FriendsScreen
import com.example.sudoku.ui.screens.GameScreen
import com.example.sudoku.ui.screens.HomeScreen
import com.example.sudoku.ui.screens.MatchmakingScreen
import com.example.sudoku.ui.screens.OnlineHubScreen
import com.example.sudoku.ui.screens.OnlineRaceScreen
import com.example.sudoku.ui.screens.ProfileScreen
import com.example.ui.theme.ZenSudokuTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

private enum class HubTab {
    SOLO,
    ONLINE,
    FRIENDS,
    PROFILE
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
            // Never derive public display names from email addresses or sign-in credentials.
            val safeInitialName = user.displayName?.takeIf { it.isNotBlank() } ?: "Zen Player"
            key(user.uid) {
                AuthenticatedZenSudokuApp(
                    currentUserId = user.uid,
                    initialDisplayName = safeInitialName,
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
    initialDisplayName: String,
    soloViewModel: SudokuViewModel,
    isDarkTheme: Boolean
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val networkMonitor = remember(context) { NetworkStatusMonitor(context) }
    val isOnline by remember(networkMonitor) { networkMonitor.observeIsOnline() }
        .collectAsStateWithLifecycle(initialValue = networkMonitor.isCurrentlyOnline())

    val onlineViewModel: OnlineSudokuViewModel = viewModel(
        key = "online_$currentUserId",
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
                    displayName = initialDisplayName
                )
            }
        }
    )

    val profileViewModel: ProfileViewModel = viewModel(
        key = "profile_$currentUserId",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                ProfileViewModel(
                    matchRepository = OnlineMatchRepository(db),
                    profileRepository = ProfileRepository(db),
                    currentUserId = currentUserId,
                    fallbackName = initialDisplayName
                )
            }
        }
    )

    val friendsViewModel: FriendsViewModel = viewModel(
        key = "friends_$currentUserId",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                FriendsViewModel(
                    inviteRepository = FriendInviteRepository(db),
                    currentUserId = currentUserId
                )
            }
        }
    )

    val soloUiState by soloViewModel.uiState.collectAsStateWithLifecycle()
    val onlineFlowState by onlineViewModel.flowState.collectAsStateWithLifecycle()
    val profileState by onlineViewModel.profileState.collectAsStateWithLifecycle()
    val leaderboardState by onlineViewModel.leaderboardState.collectAsStateWithLifecycle()
    val profileUiState by profileViewModel.uiState.collectAsStateWithLifecycle()
    val friendsUiState by friendsViewModel.uiState.collectAsStateWithLifecycle()
    val incomingInvitesState by friendsViewModel.incomingInvitesState.collectAsStateWithLifecycle()
    val outgoingInvitesState by friendsViewModel.outgoingInvitesState.collectAsStateWithLifecycle()
    val nowMillis by friendsViewModel.nowMillis.collectAsStateWithLifecycle()

    var selectedTab by rememberSaveable { mutableStateOf(HubTab.SOLO) }

    // Auto-enter live friendly match when an outgoing pending invite is accepted by the friend.
    LaunchedEffect(friendsUiState.pendingAutoJoinMatchId, onlineFlowState.phase) {
        val autoMatchId = friendsUiState.pendingAutoJoinMatchId
        if (!autoMatchId.isNullOrBlank() && onlineFlowState.phase == OnlinePhase.HUB) {
            friendsViewModel.consumeAutoJoinMatchId()
            selectedTab = HubTab.FRIENDS
            onlineViewModel.joinFriendlyMatch(autoMatchId)
        }
    }

    val pendingIncomingCount = remember(incomingInvitesState, nowMillis) {
        val list = (incomingInvitesState as? UiState.Success)?.data.orEmpty()
        list.count { it.effectiveStatusAt(nowMillis) == FriendInvite.STATUS_PENDING }
    }

    val resolvedProfile = (profileState as? UiState.Success)?.data
        ?: profileUiState.profile
        ?: PlayerProfile(
            id = currentUserId,
            userId = currentUserId,
            accountName = initialDisplayName,
            displayName = initialDisplayName
        )

    val isFullScreenSession = when {
        onlineFlowState.phase != OnlinePhase.HUB -> true
        soloUiState.screen == AppScreen.GAME -> true
        else -> false
    }

    val performSignOut: () -> Unit = {
        signOutUser(
            credentialManager = credentialManager,
            scope = scope,
            beforeSignOut = { onlineViewModel.cleanupBeforeSignOut() }
        )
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
                    onBackToHub = {
                        val wasFriendly = onlineFlowState.liveMatch?.isFriendlyMatch() == true
                        onlineViewModel.returnToOnlineHub()
                        selectedTab = if (wasFriendly) HubTab.FRIENDS else HubTab.ONLINE
                    },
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
                            HubTab.entries.forEach { tab ->
                                NavigationRailItem(
                                    selected = selectedTab == tab,
                                    onClick = { selectedTab = tab },
                                    icon = {
                                        HubTabIcon(
                                            tab = tab,
                                            selected = selectedTab == tab,
                                            pendingIncomingCount = pendingIncomingCount
                                        )
                                    },
                                    label = { Text(stringResource(tabLabelRes(tab))) },
                                    modifier = Modifier.testTag(tabTestTag(tab))
                                )
                            }
                        }

                        Box(modifier = Modifier.weight(1f)) {
                            HubContent(
                                selectedTab = selectedTab,
                                soloUiState = soloUiState,
                                profileState = profileState,
                                leaderboardState = leaderboardState,
                                onlineFlowState = onlineFlowState,
                                profileUiState = profileUiState,
                                friendsUiState = friendsUiState,
                                incomingInvitesState = incomingInvitesState,
                                outgoingInvitesState = outgoingInvitesState,
                                resolvedProfile = resolvedProfile,
                                nowMillis = nowMillis,
                                isOnline = isOnline,
                                currentUserId = currentUserId,
                                isDarkTheme = isDarkTheme,
                                soloViewModel = soloViewModel,
                                onlineViewModel = onlineViewModel,
                                profileViewModel = profileViewModel,
                                friendsViewModel = friendsViewModel,
                                onSwitchTab = { selectedTab = it },
                                onSignOutConfirmed = performSignOut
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
                            HubTab.entries.forEach { tab ->
                                NavigationBarItem(
                                    selected = selectedTab == tab,
                                    onClick = { selectedTab = tab },
                                    icon = {
                                        HubTabIcon(
                                            tab = tab,
                                            selected = selectedTab == tab,
                                            pendingIncomingCount = pendingIncomingCount
                                        )
                                    },
                                    label = { Text(stringResource(tabLabelRes(tab))) },
                                    modifier = Modifier.testTag(tabTestTag(tab))
                                )
                            }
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
                            profileUiState = profileUiState,
                            friendsUiState = friendsUiState,
                            incomingInvitesState = incomingInvitesState,
                            outgoingInvitesState = outgoingInvitesState,
                            resolvedProfile = resolvedProfile,
                            nowMillis = nowMillis,
                            isOnline = isOnline,
                            currentUserId = currentUserId,
                            isDarkTheme = isDarkTheme,
                            soloViewModel = soloViewModel,
                            onlineViewModel = onlineViewModel,
                            profileViewModel = profileViewModel,
                            friendsViewModel = friendsViewModel,
                            onSwitchTab = { selectedTab = it },
                            onSignOutConfirmed = performSignOut
                        )
                    }
                }
            }
        }
    }
}

private fun tabLabelRes(tab: HubTab): Int = when (tab) {
    HubTab.SOLO -> R.string.nav_solo
    HubTab.ONLINE -> R.string.nav_online
    HubTab.FRIENDS -> R.string.nav_friends
    HubTab.PROFILE -> R.string.nav_profile
}

private fun tabTestTag(tab: HubTab): String = when (tab) {
    HubTab.SOLO -> "nav_tab_solo"
    HubTab.ONLINE -> "nav_tab_online"
    HubTab.FRIENDS -> "nav_tab_friends"
    HubTab.PROFILE -> "nav_tab_profile"
}

@Composable
private fun HubTabIcon(
    tab: HubTab,
    selected: Boolean,
    pendingIncomingCount: Int
) {
    val icon = when (tab) {
        HubTab.SOLO -> if (selected) Icons.Filled.GridOn else Icons.Outlined.GridOn
        HubTab.ONLINE -> if (selected) Icons.Filled.Public else Icons.Outlined.Public
        HubTab.FRIENDS -> if (selected) Icons.Filled.Group else Icons.Outlined.Group
        HubTab.PROFILE -> if (selected) Icons.Filled.Person else Icons.Outlined.Person
    }
    val cd = stringResource(tabLabelRes(tab))

    if (tab == HubTab.FRIENDS && pendingIncomingCount > 0) {
        BadgedBox(
            badge = {
                Badge { Text(pendingIncomingCount.coerceAtMost(9).toString()) }
            }
        ) {
            Icon(imageVector = icon, contentDescription = cd)
        }
    } else {
        Icon(imageVector = icon, contentDescription = cd)
    }
}

@Composable
private fun HubContent(
    selectedTab: HubTab,
    soloUiState: com.example.sudoku.ui.SudokuUiState,
    profileState: UiState<PlayerProfile>,
    leaderboardState: UiState<List<com.example.sudoku.online.LeaderboardEntry>>,
    onlineFlowState: com.example.sudoku.online.OnlineFlowState,
    profileUiState: com.example.sudoku.online.ProfileUiState,
    friendsUiState: com.example.sudoku.online.FriendsUiState,
    incomingInvitesState: UiState<List<FriendInvite>>,
    outgoingInvitesState: UiState<List<FriendInvite>>,
    resolvedProfile: PlayerProfile,
    nowMillis: Long,
    isOnline: Boolean,
    currentUserId: String,
    isDarkTheme: Boolean,
    soloViewModel: SudokuViewModel,
    onlineViewModel: OnlineSudokuViewModel,
    profileViewModel: ProfileViewModel,
    friendsViewModel: FriendsViewModel,
    onSwitchTab: (HubTab) -> Unit,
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
                displayName = resolvedProfile.displayName,
                isOnline = isOnline,
                isDarkTheme = isDarkTheme,
                errorMessage = onlineFlowState.errorMessage,
                onFindMatch = onlineViewModel::startMatchmaking,
                onSelectLeaderboardDifficulty = onlineViewModel::selectLeaderboardDifficulty,
                onRetry = onlineViewModel::initializePlayerAccount,
                onToggleTheme = { soloViewModel.toggleTheme(isDarkTheme) },
                onSignOutConfirmed = onSignOutConfirmed,
                onDismissError = onlineViewModel::clearError
            )

            HubTab.FRIENDS -> FriendsScreen(
                friendsUiState = friendsUiState,
                incomingInvitesState = incomingInvitesState,
                outgoingInvitesState = outgoingInvitesState,
                currentProfile = resolvedProfile,
                nowMillis = nowMillis,
                isOnline = isOnline,
                isDarkTheme = isDarkTheme,
                onSearchQueryChanged = friendsViewModel::onSearchQueryChanged,
                onSearchClick = { friendsViewModel.searchByExactUsername(isOnline) },
                onSelectDifficulty = friendsViewModel::onSelectDifficulty,
                onSendInvite = { friendsViewModel.sendInvite(resolvedProfile, isOnline) },
                onAcceptInvite = { invite ->
                    friendsViewModel.acceptInvite(
                        invite = invite,
                        isOnline = isOnline,
                        onFriendlyMatchCreated = { matchId ->
                            onlineViewModel.joinFriendlyMatch(matchId)
                        }
                    )
                },
                onDeclineInvite = { inviteId ->
                    friendsViewModel.declineInvite(inviteId, isOnline)
                },
                onCancelInvite = { inviteId ->
                    friendsViewModel.cancelInvite(inviteId, isOnline)
                },
                onMarkExpired = { inviteId ->
                    friendsViewModel.markInviteExpired(inviteId, isOnline)
                },
                onJoinActiveMatch = { matchId ->
                    friendsViewModel.rejoinAcceptedMatch(
                        matchId = matchId,
                        isOnline = isOnline,
                        onJoinMatch = { onlineViewModel.joinFriendlyMatch(it) }
                    )
                },
                onOpenProfileTab = { onSwitchTab(HubTab.PROFILE) },
                onDismissMessages = friendsViewModel::clearMessages,
                onToggleTheme = { soloViewModel.toggleTheme(isDarkTheme) }
            )

            HubTab.PROFILE -> ProfileScreen(
                uiState = profileUiState,
                isOnline = isOnline,
                isDarkTheme = isDarkTheme,
                onAccountNameChanged = profileViewModel::onAccountNameChanged,
                onDisplayNameChanged = profileViewModel::onDisplayNameChanged,
                onUsernameChanged = profileViewModel::onUsernameChanged,
                onSave = { profileViewModel.onSave(isOnline) },
                onCancel = profileViewModel::onCancel,
                onRetryLoad = profileViewModel::retryLoad,
                onDismissBanners = profileViewModel::clearBanners,
                onToggleTheme = { soloViewModel.toggleTheme(isDarkTheme) },
                onSignOutConfirmed = onSignOutConfirmed
            )
        }
    }
}

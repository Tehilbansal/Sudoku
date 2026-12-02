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
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.outlined.ChatBubbleOutline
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
import com.example.sudoku.online.ChatRepository
import com.example.sudoku.online.ChatThreadSummary
import com.example.sudoku.online.ChatUiState
import com.example.sudoku.online.ChatViewModel
import com.example.sudoku.online.FriendInvite
import com.example.sudoku.online.FriendInviteRepository
import com.example.sudoku.online.FriendsViewModel
import com.example.sudoku.online.Friendship
import com.example.sudoku.online.NetworkStatusMonitor
import com.example.sudoku.online.OnlineMatchRepository
import com.example.sudoku.online.OnlinePhase
import com.example.sudoku.online.OnlineSudokuViewModel
import com.example.sudoku.online.PlayerProfile
import com.example.sudoku.online.ProfileRepository
import com.example.sudoku.online.ProfileViewModel
import com.example.sudoku.online.UiState
import com.example.sudoku.online.UserBlock
import com.example.sudoku.ui.AppScreen
import com.example.sudoku.ui.SudokuViewModel
import com.example.sudoku.ui.screens.BlockConfirmDialog
import com.example.sudoku.ui.screens.ChatConversationScreen
import com.example.sudoku.ui.screens.ChatListScreen
import com.example.sudoku.ui.screens.FriendsScreen
import com.example.sudoku.ui.screens.GameScreen
import com.example.sudoku.ui.screens.HomeScreen
import com.example.sudoku.ui.screens.MatchmakingScreen
import com.example.sudoku.ui.screens.OnlineHubScreen
import com.example.sudoku.ui.screens.OnlineRaceScreen
import com.example.sudoku.ui.screens.ProfileScreen
import com.example.sudoku.ui.screens.ReportUserDialog
import com.example.ui.theme.ZenSudokuTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

private enum class HubTab {
    SOLO,
    ONLINE,
    FRIENDS,
    CHAT,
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

    val chatViewModel: ChatViewModel = viewModel(
        key = "chat_$currentUserId",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                ChatViewModel(
                    repository = ChatRepository(db),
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
    val chatUiState by chatViewModel.uiState.collectAsStateWithLifecycle()
    val friendshipsState by chatViewModel.friendshipsState.collectAsStateWithLifecycle()
    val blocksState by chatViewModel.blocksState.collectAsStateWithLifecycle()
    val chatThreadsState by chatViewModel.chatThreadsState.collectAsStateWithLifecycle()
    val totalUnreadCount by chatViewModel.totalUnreadCount.collectAsStateWithLifecycle()
    val activeMessagesState by chatViewModel.activeMessagesState.collectAsStateWithLifecycle()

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

    val pendingIncomingCount = remember(incomingInvitesState, friendshipsState, nowMillis, currentUserId) {
        val invites = (incomingInvitesState as? UiState.Success)?.data.orEmpty()
        val liveInvites = invites.count { it.effectiveStatusAt(nowMillis) == FriendInvite.STATUS_PENDING }
        val friendships = (friendshipsState as? UiState.Success)?.data.orEmpty()
        val incomingRequests = friendships.count { it.isIncomingPending(currentUserId) }
        liveInvites + incomingRequests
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
        chatUiState.activeChat != null -> true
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
                soloUiState.screen == AppScreen.GAME -> "solo_game"
                else -> "chat_conversation"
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

                "solo_game" -> GameScreen(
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

                else -> {
                    val activeTarget = chatUiState.activeChat
                    if (activeTarget != null) {
                        val allFriendships = (friendshipsState as? UiState.Success)?.data.orEmpty()
                        val allBlocks = (blocksState as? UiState.Success)?.data.orEmpty()
                        val isAcceptedFriend = allFriendships.any {
                            it.id == activeTarget.pairId && it.isAccepted()
                        }
                        val isBlockedByMe = allBlocks.any {
                            it.blockerId == currentUserId && it.blockedId == activeTarget.otherUserId
                        }
                        val isBlockedByOther = allBlocks.any {
                            it.blockerId == activeTarget.otherUserId && it.blockedId == currentUserId
                        }

                        ChatConversationScreen(
                            target = activeTarget,
                            messagesState = activeMessagesState,
                            chatUiState = chatUiState,
                            isAcceptedFriend = isAcceptedFriend,
                            isBlockedByMe = isBlockedByMe,
                            isBlockedByOther = isBlockedByOther,
                            isOnline = isOnline,
                            onBack = chatViewModel::closeConversation,
                            onComposerChanged = chatViewModel::onComposerTextChanged,
                            onSendMessage = { chatViewModel.sendMessage(resolvedProfile, isOnline) },
                            onRetryMessage = { msgId ->
                                chatViewModel.retryFailedMessage(resolvedProfile, msgId, isOnline)
                            },
                            onDismissFailedMessage = chatViewModel::dismissFailedMessage,
                            onRetryStream = chatViewModel::retryStreams,
                            onRequestBlock = chatViewModel::requestBlock,
                            onUnblock = {
                                chatViewModel.unblockUser(
                                    targetUserId = activeTarget.otherUserId,
                                    displayName = activeTarget.otherDisplayName,
                                    isOnline = isOnline
                                )
                            },
                            onRequestReport = chatViewModel::requestReport,
                            onDismissBanners = chatViewModel::clearBanners,
                            onMarkReadIfNeeded = {
                                chatViewModel.markActiveConversationReadIfNeeded(isOnline)
                            }
                        )
                    }
                }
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
                                            pendingIncomingCount = pendingIncomingCount,
                                            unreadChatCount = totalUnreadCount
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
                                friendshipsState = friendshipsState,
                                blocksState = blocksState,
                                chatThreadsState = chatThreadsState,
                                chatUiState = chatUiState,
                                resolvedProfile = resolvedProfile,
                                nowMillis = nowMillis,
                                isOnline = isOnline,
                                currentUserId = currentUserId,
                                isDarkTheme = isDarkTheme,
                                soloViewModel = soloViewModel,
                                onlineViewModel = onlineViewModel,
                                profileViewModel = profileViewModel,
                                friendsViewModel = friendsViewModel,
                                chatViewModel = chatViewModel,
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
                                            pendingIncomingCount = pendingIncomingCount,
                                            unreadChatCount = totalUnreadCount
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
                            friendshipsState = friendshipsState,
                            blocksState = blocksState,
                            chatThreadsState = chatThreadsState,
                            chatUiState = chatUiState,
                            resolvedProfile = resolvedProfile,
                            nowMillis = nowMillis,
                            isOnline = isOnline,
                            currentUserId = currentUserId,
                            isDarkTheme = isDarkTheme,
                            soloViewModel = soloViewModel,
                            onlineViewModel = onlineViewModel,
                            profileViewModel = profileViewModel,
                            friendsViewModel = friendsViewModel,
                            chatViewModel = chatViewModel,
                            onSwitchTab = { selectedTab = it },
                            onSignOutConfirmed = performSignOut
                        )
                    }
                }
            }
        }
    }

    // Shared Block & Report confirmation dialogs accessible from Friends and Chat screens.
    chatUiState.pendingBlockTarget?.let { blockTarget ->
        BlockConfirmDialog(
            target = blockTarget,
            isSubmitting = chatUiState.isSubmittingSafetyAction,
            onConfirm = { chatViewModel.confirmBlock(isOnline) },
            onDismiss = chatViewModel::dismissBlockDialog
        )
    }

    chatUiState.pendingReportTarget?.let { reportTarget ->
        ReportUserDialog(
            target = reportTarget,
            isSubmitting = chatUiState.isSubmittingSafetyAction,
            onSubmit = { reason, details ->
                chatViewModel.submitReport(reason, details, isOnline)
            },
            onDismiss = chatViewModel::dismissReportDialog
        )
    }
}

private fun tabLabelRes(tab: HubTab): Int = when (tab) {
    HubTab.SOLO -> R.string.nav_solo
    HubTab.ONLINE -> R.string.nav_online
    HubTab.FRIENDS -> R.string.nav_friends
    HubTab.CHAT -> R.string.nav_chat
    HubTab.PROFILE -> R.string.nav_profile
}

private fun tabTestTag(tab: HubTab): String = when (tab) {
    HubTab.SOLO -> "nav_tab_solo"
    HubTab.ONLINE -> "nav_tab_online"
    HubTab.FRIENDS -> "nav_tab_friends"
    HubTab.CHAT -> "nav_tab_chat"
    HubTab.PROFILE -> "nav_tab_profile"
}

@Composable
private fun HubTabIcon(
    tab: HubTab,
    selected: Boolean,
    pendingIncomingCount: Int,
    unreadChatCount: Int
) {
    val icon = when (tab) {
        HubTab.SOLO -> if (selected) Icons.Filled.GridOn else Icons.Outlined.GridOn
        HubTab.ONLINE -> if (selected) Icons.Filled.Public else Icons.Outlined.Public
        HubTab.FRIENDS -> if (selected) Icons.Filled.Group else Icons.Outlined.Group
        HubTab.CHAT -> if (selected) Icons.Filled.ChatBubble else Icons.Outlined.ChatBubbleOutline
        HubTab.PROFILE -> if (selected) Icons.Filled.Person else Icons.Outlined.Person
    }
    val cd = stringResource(tabLabelRes(tab))

    when {
        tab == HubTab.FRIENDS && pendingIncomingCount > 0 -> {
            BadgedBox(
                badge = {
                    Badge { Text(if (pendingIncomingCount > 9) "9+" else pendingIncomingCount.toString()) }
                }
            ) {
                Icon(imageVector = icon, contentDescription = cd)
            }
        }
        tab == HubTab.CHAT && unreadChatCount > 0 -> {
            BadgedBox(
                badge = {
                    Badge { Text(if (unreadChatCount > 99) "99+" else unreadChatCount.toString()) }
                }
            ) {
                Icon(imageVector = icon, contentDescription = cd)
            }
        }
        else -> {
            Icon(imageVector = icon, contentDescription = cd)
        }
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
    friendshipsState: UiState<List<Friendship>>,
    blocksState: UiState<List<UserBlock>>,
    chatThreadsState: UiState<List<ChatThreadSummary>>,
    chatUiState: ChatUiState,
    resolvedProfile: PlayerProfile,
    nowMillis: Long,
    isOnline: Boolean,
    currentUserId: String,
    isDarkTheme: Boolean,
    soloViewModel: SudokuViewModel,
    onlineViewModel: OnlineSudokuViewModel,
    profileViewModel: ProfileViewModel,
    friendsViewModel: FriendsViewModel,
    chatViewModel: ChatViewModel,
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
                friendshipsState = friendshipsState,
                blocksState = blocksState,
                chatUiState = chatUiState,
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
                onSendFriendRequest = { uid, displayName, username ->
                    chatViewModel.sendFriendRequest(
                        myProfile = resolvedProfile,
                        targetUserId = uid,
                        targetDisplayName = displayName,
                        targetUsername = username,
                        isOnline = isOnline
                    )
                },
                onAcceptFriendRequest = { pairId ->
                    chatViewModel.acceptFriendRequest(pairId, resolvedProfile, isOnline)
                },
                onDeclineFriendRequest = { pairId ->
                    chatViewModel.declineFriendRequest(pairId, isOnline)
                },
                onCancelOrRemoveFriendship = { pairId, isUnfriend ->
                    chatViewModel.cancelOrRemoveFriendship(pairId, isUnfriend, isOnline)
                },
                onOpenChat = { uid, displayName, username ->
                    chatViewModel.openConversation(
                        otherUserId = uid,
                        otherDisplayName = displayName,
                        otherUsername = username,
                        isOnline = isOnline
                    )
                },
                onRequestBlock = chatViewModel::requestBlock,
                onUnblockUser = { uid, displayName ->
                    chatViewModel.unblockUser(uid, displayName, isOnline)
                },
                onRequestReport = chatViewModel::requestReport,
                onOpenProfileTab = { onSwitchTab(HubTab.PROFILE) },
                onDismissMessages = friendsViewModel::clearMessages,
                onDismissChatBanners = chatViewModel::clearBanners,
                onToggleTheme = { soloViewModel.toggleTheme(isDarkTheme) }
            )

            HubTab.CHAT -> ChatListScreen(
                threadsState = chatThreadsState,
                blocksState = blocksState,
                chatUiState = chatUiState,
                currentUserId = currentUserId,
                isOnline = isOnline,
                isDarkTheme = isDarkTheme,
                onOpenThread = { thread ->
                    chatViewModel.openConversation(
                        otherUserId = thread.otherUserId,
                        otherDisplayName = thread.otherDisplayName,
                        otherUsername = thread.otherUsername,
                        isOnline = isOnline
                    )
                },
                onGoToFriends = { onSwitchTab(HubTab.FRIENDS) },
                onUnblockUser = { block ->
                    chatViewModel.unblockUser(
                        targetUserId = block.blockedId,
                        displayName = block.blockedDisplayName,
                        isOnline = isOnline
                    )
                },
                onRetry = chatViewModel::retryStreams,
                onDismissBanners = chatViewModel::clearBanners,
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

package com.example.sudoku.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AlternateEmail
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.MailOutline
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.PersonSearch
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.sudoku.engine.Difficulty
import com.example.sudoku.online.BlockTarget
import com.example.sudoku.online.ChatUiState
import com.example.sudoku.online.FriendInvite
import com.example.sudoku.online.FriendsUiState
import com.example.sudoku.online.Friendship
import com.example.sudoku.online.LookupUiState
import com.example.sudoku.online.PlayerProfile
import com.example.sudoku.online.ReportTarget
import com.example.sudoku.online.UiState
import com.example.sudoku.online.UserBlock
import com.example.sudoku.online.UsernameValidator
import com.example.sudoku.ui.components.ToughnessPips
import com.example.sudoku.ui.components.accentColor
import com.example.sudoku.ui.components.containerColor
import com.example.sudoku.ui.formatDuration
import com.example.ui.theme.JetBrainsMonoFamily

@Composable
fun FriendsScreen(
    friendsUiState: FriendsUiState,
    incomingInvitesState: UiState<List<FriendInvite>>,
    outgoingInvitesState: UiState<List<FriendInvite>>,
    friendshipsState: UiState<List<Friendship>>,
    blocksState: UiState<List<UserBlock>>,
    chatUiState: ChatUiState,
    currentProfile: PlayerProfile,
    nowMillis: Long,
    isOnline: Boolean,
    isDarkTheme: Boolean,
    onSearchQueryChanged: (String) -> Unit,
    onSearchClick: () -> Unit,
    onSelectDifficulty: (Difficulty) -> Unit,
    onSendInvite: () -> Unit,
    onAcceptInvite: (FriendInvite) -> Unit,
    onDeclineInvite: (String) -> Unit,
    onCancelInvite: (String) -> Unit,
    onMarkExpired: (String) -> Unit,
    onJoinActiveMatch: (String) -> Unit,
    onSendFriendRequest: (userId: String, displayName: String, username: String) -> Unit,
    onAcceptFriendRequest: (pairId: String) -> Unit,
    onDeclineFriendRequest: (pairId: String) -> Unit,
    onCancelOrRemoveFriendship: (pairId: String, isUnfriend: Boolean) -> Unit,
    onOpenChat: (userId: String, displayName: String, username: String) -> Unit,
    onRequestBlock: (BlockTarget) -> Unit,
    onUnblockUser: (userId: String, displayName: String) -> Unit,
    onRequestReport: (ReportTarget) -> Unit,
    onOpenProfileTab: () -> Unit,
    onDismissMessages: () -> Unit,
    onDismissChatBanners: () -> Unit,
    onToggleTheme: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showBlockedDialog by remember { mutableStateOf(false) }

    val allFriendships = remember(friendshipsState) {
        (friendshipsState as? UiState.Success)?.data.orEmpty()
    }
    val allBlocks = remember(blocksState) {
        (blocksState as? UiState.Success)?.data.orEmpty()
    }
    val blockedByMe = remember(allBlocks, currentProfile.userId) {
        allBlocks.filter { it.blockerId == currentProfile.userId }
    }
    val blockedUserIds = remember(allBlocks, currentProfile.userId) {
        allBlocks.map { it.otherUserId(currentProfile.userId) }.toSet()
    }
    val pendingFriendRequests = remember(allFriendships, blockedUserIds, currentProfile.userId) {
        allFriendships
            .filter { it.isPending() && it.otherUserId(currentProfile.userId) !in blockedUserIds }
            .sortedByDescending { it.isIncomingPending(currentProfile.userId) }
    }
    val acceptedFriends = remember(allFriendships, blockedUserIds, currentProfile.userId) {
        allFriendships
            .filter { it.isAccepted() && it.otherUserId(currentProfile.userId) !in blockedUserIds }
            .sortedBy { it.otherDisplayName(currentProfile.userId).lowercase() }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item(key = "friends_header") {
                FriendsHeaderBar(
                    myUsername = currentProfile.username,
                    blockedCount = blockedByMe.size,
                    isDarkTheme = isDarkTheme,
                    onOpenBlockedDialog = { showBlockedDialog = true },
                    onToggleTheme = onToggleTheme
                )
            }

            if (!isOnline) {
                item(key = "friends_offline_banner") {
                    OfflineNoticeBanner(testTag = "friends_offline_banner")
                }
            }

            if (currentProfile.username.isBlank()) {
                item(key = "friends_username_prompt") {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("friends_set_username_banner"),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.AlternateEmail,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                            Text(
                                text = stringResource(R.string.friends_set_username_prompt),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = onOpenProfileTab,
                                modifier = Modifier.testTag("friends_go_to_profile_button")
                            ) {
                                Text(stringResource(R.string.friends_set_username_cta))
                            }
                        }
                    }
                }
            }

            item(key = "friends_feedback_banners") {
                val activeFeedback = friendsUiState.feedbackMessage ?: chatUiState.feedbackMessage
                val activeError = friendsUiState.errorMessage ?: chatUiState.errorMessage
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    AnimatedVisibility(visible = activeFeedback != null) {
                        activeFeedback?.let { msg ->
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("friends_feedback_banner"),
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.CheckCircle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = msg,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(
                                        onClick = {
                                            onDismissMessages()
                                            onDismissChatBanners()
                                        }
                                    ) {
                                        Text(stringResource(R.string.action_dismiss))
                                    }
                                }
                            }
                        }
                    }

                    AnimatedVisibility(visible = activeError != null) {
                        activeError?.let { err ->
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("friends_error_banner"),
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.errorContainer
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.ErrorOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = err,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(
                                        onClick = {
                                            onDismissMessages()
                                            onDismissChatBanners()
                                        }
                                    ) {
                                        Text(stringResource(R.string.action_dismiss))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item(key = "invite_lookup_card") {
                InviteFriendLookupCard(
                    friendsUiState = friendsUiState,
                    friendships = allFriendships,
                    blocks = allBlocks,
                    currentUserId = currentProfile.userId,
                    busyActionKey = chatUiState.busyActionKey,
                    nowMillis = nowMillis,
                    isOnline = isOnline,
                    onSearchQueryChanged = onSearchQueryChanged,
                    onSearchClick = onSearchClick,
                    onSelectDifficulty = onSelectDifficulty,
                    onSendInvite = onSendInvite,
                    onJoinActiveMatch = onJoinActiveMatch,
                    onSendFriendRequest = onSendFriendRequest,
                    onAcceptFriendRequest = onAcceptFriendRequest,
                    onDeclineFriendRequest = onDeclineFriendRequest,
                    onCancelOrRemoveFriendship = onCancelOrRemoveFriendship,
                    onOpenChat = onOpenChat,
                    onRequestBlock = onRequestBlock,
                    onUnblockUser = onUnblockUser,
                    onRequestReport = onRequestReport
                )
            }

            // --- FRIEND REQUESTS ---
            if (pendingFriendRequests.isNotEmpty()) {
                item(key = "friend_requests_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PersonAdd,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = stringResource(R.string.friendship_requests_section),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }

                items(
                    items = pendingFriendRequests,
                    key = { "freq_${it.id}" }
                ) { req ->
                    FriendRequestCard(
                        friendship = req,
                        currentUserId = currentProfile.userId,
                        isOnline = isOnline,
                        isBusy = chatUiState.busyActionKey == req.id,
                        onAccept = { onAcceptFriendRequest(req.id) },
                        onDecline = { onDeclineFriendRequest(req.id) },
                        onCancel = { onCancelOrRemoveFriendship(req.id, false) },
                        onRequestBlock = onRequestBlock,
                        onRequestReport = onRequestReport
                    )
                }
            }

            // --- ACCEPTED FRIENDS ---
            item(key = "accepted_friends_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Group,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = stringResource(R.string.friendship_accepted_section),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
            }

            when (friendshipsState) {
                is UiState.Loading -> {
                    item(key = "accepted_friends_loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(strokeWidth = 2.5.dp)
                        }
                    }
                }

                is UiState.Error -> {
                    item(key = "accepted_friends_error") {
                        InviteSectionMessageCard(
                            text = friendshipsState.message,
                            isError = true,
                            testTag = "accepted_friends_error"
                        )
                    }
                }

                is UiState.Success -> {
                    if (acceptedFriends.isEmpty()) {
                        item(key = "accepted_friends_empty") {
                            InviteSectionMessageCard(
                                text = stringResource(R.string.friendship_accepted_empty),
                                isError = false,
                                testTag = "accepted_friends_empty"
                            )
                        }
                    } else {
                        items(
                            items = acceptedFriends,
                            key = { "acc_${it.id}" }
                        ) { friend ->
                            val otherUid = friend.otherUserId(currentProfile.userId)
                            val otherName = friend.otherDisplayName(currentProfile.userId)
                            val otherUsername = friend.otherUsername(currentProfile.userId)
                            AcceptedFriendCard(
                                friendship = friend,
                                currentUserId = currentProfile.userId,
                                isOnline = isOnline,
                                isBusy = chatUiState.busyActionKey == friend.id,
                                onOpenChat = { onOpenChat(otherUid, otherName, otherUsername) },
                                onUnfriend = { onCancelOrRemoveFriendship(friend.id, true) },
                                onRequestBlock = onRequestBlock,
                                onRequestReport = onRequestReport
                            )
                        }
                    }
                }
            }

            // --- INCOMING INVITES ---
            item(key = "incoming_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.MailOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = stringResource(R.string.friends_incoming_section),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
            }

            when (incomingInvitesState) {
                is UiState.Loading -> {
                    item(key = "incoming_loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 20.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(strokeWidth = 2.5.dp)
                        }
                    }
                }

                is UiState.Error -> {
                    item(key = "incoming_error") {
                        InviteSectionMessageCard(
                            text = incomingInvitesState.message,
                            isError = true,
                            testTag = "incoming_invites_error"
                        )
                    }
                }

                is UiState.Success -> {
                    val incoming = incomingInvitesState.data
                    if (incoming.isEmpty()) {
                        item(key = "incoming_empty") {
                            InviteSectionMessageCard(
                                text = stringResource(R.string.friends_incoming_empty),
                                isError = false,
                                testTag = "incoming_invites_empty"
                            )
                        }
                    } else {
                        items(
                            items = incoming,
                            key = { "in_${it.id}" }
                        ) { invite ->
                            IncomingInviteCard(
                                invite = invite,
                                nowMillis = nowMillis,
                                isOnline = isOnline,
                                isBusy = friendsUiState.busyInviteId == invite.id,
                                onAccept = { onAcceptInvite(invite) },
                                onDecline = { onDeclineInvite(invite.id) },
                                onMarkExpired = { onMarkExpired(invite.id) },
                                onJoinMatch = { onJoinActiveMatch(invite.matchId) },
                                onRequestBlock = {
                                    onRequestBlock(
                                        BlockTarget(
                                            userId = invite.senderId,
                                            displayName = invite.senderDisplayName,
                                            username = invite.senderUsername
                                        )
                                    )
                                },
                                onRequestReport = {
                                    onRequestReport(
                                        ReportTarget(
                                            userId = invite.senderId,
                                            displayName = invite.senderDisplayName,
                                            username = invite.senderUsername
                                        )
                                    )
                                }
                            )
                        }
                    }
                }
            }

            // --- SENT INVITES ---
            item(key = "outgoing_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Send,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = stringResource(R.string.friends_outgoing_section),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
            }

            when (outgoingInvitesState) {
                is UiState.Loading -> {
                    item(key = "outgoing_loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 20.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(strokeWidth = 2.5.dp)
                        }
                    }
                }

                is UiState.Error -> {
                    item(key = "outgoing_error") {
                        InviteSectionMessageCard(
                            text = outgoingInvitesState.message,
                            isError = true,
                            testTag = "outgoing_invites_error"
                        )
                    }
                }

                is UiState.Success -> {
                    val outgoing = outgoingInvitesState.data
                    if (outgoing.isEmpty()) {
                        item(key = "outgoing_empty") {
                            InviteSectionMessageCard(
                                text = stringResource(R.string.friends_outgoing_empty),
                                isError = false,
                                testTag = "outgoing_invites_empty"
                            )
                        }
                    } else {
                        items(
                            items = outgoing,
                            key = { "out_${it.id}" }
                        ) { invite ->
                            OutgoingInviteCard(
                                invite = invite,
                                nowMillis = nowMillis,
                                isOnline = isOnline,
                                isBusy = friendsUiState.busyInviteId == invite.id,
                                onCancel = { onCancelInvite(invite.id) },
                                onMarkExpired = { onMarkExpired(invite.id) },
                                onJoinMatch = { onJoinActiveMatch(invite.matchId) }
                            )
                        }
                    }
                }
            }

            item(key = "friends_bottom_spacer") {
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    if (showBlockedDialog) {
        BlockedUsersDialog(
            blockedByMe = blockedByMe,
            isOnline = isOnline,
            busyActionKey = chatUiState.busyActionKey,
            onUnblock = { block -> onUnblockUser(block.blockedId, block.blockedDisplayName) },
            onDismiss = { showBlockedDialog = false }
        )
    }
}

@Composable
private fun FriendsHeaderBar(
    myUsername: String,
    blockedCount: Int,
    isDarkTheme: Boolean,
    onOpenBlockedDialog: () -> Unit,
    onToggleTheme: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.friends_title),
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.friends_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (myUsername.isNotBlank()) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Text(
                            text = "@$myUsername",
                            fontFamily = JetBrainsMonoFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            if (blockedCount > 0) {
                TextButton(
                    onClick = onOpenBlockedDialog,
                    modifier = Modifier.testTag("friends_blocked_users_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Block,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.chat_blocked_users_button, blockedCount))
                }
            }
            IconButton(
                onClick = onToggleTheme,
                modifier = Modifier.testTag("friends_theme_toggle_button")
            ) {
                Icon(
                    imageVector = if (isDarkTheme) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                    contentDescription = stringResource(R.string.cd_toggle_theme),
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }
        }
    }
}

@Composable
private fun InviteFriendLookupCard(
    friendsUiState: FriendsUiState,
    friendships: List<Friendship>,
    blocks: List<UserBlock>,
    currentUserId: String,
    busyActionKey: String?,
    nowMillis: Long,
    isOnline: Boolean,
    onSearchQueryChanged: (String) -> Unit,
    onSearchClick: () -> Unit,
    onSelectDifficulty: (Difficulty) -> Unit,
    onSendInvite: () -> Unit,
    onJoinActiveMatch: (String) -> Unit,
    onSendFriendRequest: (userId: String, displayName: String, username: String) -> Unit,
    onAcceptFriendRequest: (pairId: String) -> Unit,
    onDeclineFriendRequest: (pairId: String) -> Unit,
    onCancelOrRemoveFriendship: (pairId: String, isUnfriend: Boolean) -> Unit,
    onOpenChat: (userId: String, displayName: String, username: String) -> Unit,
    onRequestBlock: (BlockTarget) -> Unit,
    onUnblockUser: (userId: String, displayName: String) -> Unit,
    onRequestReport: (ReportTarget) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 1.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.PersonSearch,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = stringResource(R.string.friends_find_section),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = friendsUiState.searchQuery,
                    onValueChange = onSearchQueryChanged,
                    singleLine = true,
                    label = { Text(stringResource(R.string.friends_search_label)) },
                    placeholder = { Text(stringResource(R.string.friends_search_placeholder)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.AlternateEmail,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        imeAction = ImeAction.Search
                    ),
                    keyboardActions = KeyboardActions(onSearch = { onSearchClick() }),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("friends_username_search_input")
                )

                Button(
                    onClick = onSearchClick,
                    enabled = isOnline &&
                        friendsUiState.normalizedSearchPreview.isNotEmpty() &&
                        friendsUiState.lookupState !is LookupUiState.Searching,
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    modifier = Modifier
                        .height(54.dp)
                        .testTag("friends_username_search_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.friends_search_button))
                }
            }

            // Lookup result area
            when (val lookup = friendsUiState.lookupState) {
                is LookupUiState.Idle -> Unit

                is LookupUiState.Searching -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                        Text(
                            text = stringResource(R.string.friends_searching),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                is LookupUiState.NotFound -> {
                    LookupInfoBanner(
                        text = stringResource(R.string.friends_not_found, lookup.searchedUsername),
                        isBlocked = false,
                        isError = false,
                        testTag = "lookup_not_found_state"
                    )
                }

                is LookupUiState.SelfBlocked -> {
                    LookupInfoBanner(
                        text = stringResource(R.string.friends_self_blocked, lookup.username),
                        isBlocked = true,
                        isError = false,
                        testTag = "lookup_self_blocked_state"
                    )
                }

                is LookupUiState.Error -> {
                    LookupInfoBanner(
                        text = lookup.message,
                        isBlocked = false,
                        isError = true,
                        testTag = "lookup_error_state"
                    )
                }

                is LookupUiState.Blocked -> {
                    val liveBlockedByMe = blocks.any {
                        it.blockerId == currentUserId && it.blockedId == lookup.player.userId
                    }
                    val liveBlockedByOther = blocks.any {
                        it.blockerId == lookup.player.userId && it.blockedId == currentUserId
                    }
                    val effectivelyBlockedByMe = liveBlockedByMe || (lookup.blockedByMe && !liveBlockedByOther)
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        LookupInfoBanner(
                            text = stringResource(
                                if (effectivelyBlockedByMe) R.string.lookup_blocked_by_me
                                else R.string.lookup_blocked_by_other,
                                lookup.player.username
                            ),
                            isBlocked = true,
                            isError = false,
                            testTag = "lookup_user_blocked_state"
                        )
                        if (effectivelyBlockedByMe) {
                            OutlinedButton(
                                onClick = {
                                    onUnblockUser(lookup.player.userId, lookup.player.displayName)
                                },
                                enabled = isOnline && busyActionKey != "unblock_${lookup.player.userId}",
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("lookup_unblock_user_button")
                            ) {
                                Text(stringResource(R.string.safety_action_unblock))
                            }
                        }
                    }
                }

                is LookupUiState.Found -> {
                    val liveBlockedByMe = blocks.any {
                        it.blockerId == currentUserId && it.blockedId == lookup.player.userId
                    }
                    val liveBlockedByOther = blocks.any {
                        it.blockerId == lookup.player.userId && it.blockedId == currentUserId
                    }
                    val pairId = UsernameValidator.invitePairId(currentUserId, lookup.player.userId)
                    val liveFriendship = friendships.firstOrNull { it.id == pairId } ?: lookup.friendship
                    val hasActivePending = lookup.existingPendingInvite != null &&
                        !lookup.existingPendingInvite.isExpiredAt(nowMillis) &&
                        lookup.existingPendingInvite.status == FriendInvite.STATUS_PENDING
                    val activeMatchId = lookup.activeFriendlyMatchId

                    if (liveBlockedByMe || liveBlockedByOther) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            LookupInfoBanner(
                                text = stringResource(
                                    if (liveBlockedByMe) R.string.lookup_blocked_by_me
                                    else R.string.lookup_blocked_by_other,
                                    lookup.player.username
                                ),
                                isBlocked = true,
                                isError = false,
                                testTag = "lookup_live_blocked_state"
                            )
                            if (liveBlockedByMe) {
                                OutlinedButton(
                                    onClick = {
                                        onUnblockUser(lookup.player.userId, lookup.player.displayName)
                                    },
                                    enabled = isOnline && busyActionKey != "unblock_${lookup.player.userId}",
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("lookup_unblock_user_button")
                                ) {
                                    Text(stringResource(R.string.safety_action_unblock))
                                }
                            }
                        }
                    } else {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("lookup_found_player_card"),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(42.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primaryContainer),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = lookup.player.displayName.firstOrNull()?.uppercase() ?: "P",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = lookup.player.displayName,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "@${lookup.player.username}",
                                            fontFamily = JetBrainsMonoFamily,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.secondaryContainer
                                    ) {
                                        Text(
                                            text = stringResource(R.string.friends_unranked_badge),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }

                                LookupFriendshipControls(
                                    player = lookup.player,
                                    friendship = liveFriendship,
                                    currentUserId = currentUserId,
                                    isOnline = isOnline,
                                    busyActionKey = busyActionKey,
                                    onSendFriendRequest = {
                                        onSendFriendRequest(
                                            lookup.player.userId,
                                            lookup.player.displayName,
                                            lookup.player.username
                                        )
                                    },
                                    onAcceptFriendRequest = onAcceptFriendRequest,
                                    onDeclineFriendRequest = onDeclineFriendRequest,
                                    onCancelOrRemoveFriendship = onCancelOrRemoveFriendship,
                                    onOpenChat = {
                                        onOpenChat(
                                            lookup.player.userId,
                                            lookup.player.displayName,
                                            lookup.player.username
                                        )
                                    },
                                    onRequestBlock = {
                                        onRequestBlock(
                                            BlockTarget(
                                                userId = lookup.player.userId,
                                                displayName = lookup.player.displayName,
                                                username = lookup.player.username
                                            )
                                        )
                                    },
                                    onRequestReport = {
                                        onRequestReport(
                                            ReportTarget(
                                                userId = lookup.player.userId,
                                                displayName = lookup.player.displayName,
                                                username = lookup.player.username
                                            )
                                        )
                                    }
                                )

                                when {
                                    activeMatchId != null -> {
                                        LookupInfoBanner(
                                            text = stringResource(
                                                R.string.friends_active_match_blocked,
                                                lookup.player.username
                                            ),
                                            isBlocked = true,
                                            isError = false,
                                            testTag = "lookup_active_match_blocked"
                                        )
                                        Button(
                                            onClick = { onJoinActiveMatch(activeMatchId) },
                                            enabled = isOnline,
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(48.dp)
                                                .testTag("lookup_join_active_match_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.PlayArrow,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(stringResource(R.string.friends_join_active_match))
                                        }
                                    }

                                    hasActivePending -> {
                                        LookupInfoBanner(
                                            text = stringResource(
                                                R.string.friends_duplicate_blocked,
                                                lookup.player.username
                                            ),
                                            isBlocked = true,
                                            isError = false,
                                            testTag = "lookup_duplicate_blocked"
                                        )
                                    }

                                    else -> {
                                        Text(
                                            text = stringResource(R.string.friends_select_difficulty),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )

                                        FriendDifficultySelector(
                                            selected = friendsUiState.selectedDifficulty,
                                            onSelect = onSelectDifficulty
                                        )

                                        Button(
                                            onClick = onSendInvite,
                                            enabled = isOnline && !friendsUiState.isSendingInvite,
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(48.dp)
                                                .testTag("send_friend_invite_button")
                                        ) {
                                            if (friendsUiState.isSendingInvite) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(18.dp),
                                                    strokeWidth = 2.dp,
                                                    color = MaterialTheme.colorScheme.onPrimary
                                                )
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text(stringResource(R.string.friends_sending_invite))
                                            } else {
                                                Icon(
                                                    imageVector = Icons.Outlined.Send,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text(stringResource(R.string.friends_send_invite_button))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FriendDifficultySelector(
    selected: Difficulty,
    onSelect: (Difficulty) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Difficulty.entries.forEach { level ->
            val isSelected = level == selected
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onSelect(level) }
                    .testTag("friend_diff_${level.id}"),
                shape = RoundedCornerShape(12.dp),
                color = if (isSelected) level.containerColor() else MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    width = if (isSelected) 1.5.dp else 1.dp,
                    color = if (isSelected) level.accentColor() else MaterialTheme.colorScheme.outlineVariant
                )
            ) {
                Column(
                    modifier = Modifier.padding(vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ToughnessPips(difficulty = level)
                    Text(
                        text = stringResource(level.labelRes),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isSelected) level.accentColor() else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun IncomingInviteCard(
    invite: FriendInvite,
    nowMillis: Long,
    isOnline: Boolean,
    isBusy: Boolean,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    onMarkExpired: () -> Unit,
    onJoinMatch: () -> Unit,
    onRequestBlock: () -> Unit,
    onRequestReport: () -> Unit
) {
    val difficulty = invite.difficultyEnum()
    val effectiveStatus = invite.effectiveStatusAt(nowMillis)
    val isPendingAndLive = effectiveStatus == FriendInvite.STATUS_PENDING
    val isLocallyExpired = invite.status == FriendInvite.STATUS_PENDING &&
        effectiveStatus == FriendInvite.STATUS_EXPIRED
    val remaining = invite.remainingSecondsAt(nowMillis)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("incoming_invite_${invite.id}"),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (isPendingAndLive) 1.5.dp else 1.dp,
            color = if (isPendingAndLive) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = invite.senderDisplayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (invite.senderUsername.isNotBlank()) {
                        Text(
                            text = "@${invite.senderUsername}",
                            fontFamily = JetBrainsMonoFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    InviteStatusBadge(status = effectiveStatus)
                    IconButton(
                        onClick = onRequestReport,
                        modifier = Modifier.testTag("report_invite_sender_${invite.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Flag,
                            contentDescription = stringResource(R.string.safety_action_report),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = onRequestBlock,
                        modifier = Modifier.testTag("block_invite_sender_${invite.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Block,
                            contentDescription = stringResource(R.string.safety_action_block),
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DifficultyPill(difficulty = difficulty)
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Text(
                        text = stringResource(R.string.friends_unranked_badge),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                if (isPendingAndLive) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Schedule,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = stringResource(R.string.friends_expires_in, formatDuration(remaining)),
                            fontFamily = JetBrainsMonoFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (effectiveStatus == FriendInvite.STATUS_EXPIRED) {
                Text(
                    text = stringResource(R.string.friends_expired_caption),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            when {
                isPendingAndLive -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onDecline,
                            enabled = isOnline && !isBusy,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("decline_invite_${invite.id}")
                        ) {
                            Text(stringResource(R.string.friends_action_decline))
                        }
                        Button(
                            onClick = onAccept,
                            enabled = isOnline && !isBusy,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("accept_invite_${invite.id}")
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Text(stringResource(R.string.friends_action_accept))
                            }
                        }
                    }
                }

                isLocallyExpired -> {
                    OutlinedButton(
                        onClick = onMarkExpired,
                        enabled = isOnline && !isBusy,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Text(stringResource(R.string.friends_action_mark_expired))
                    }
                }

                effectiveStatus == FriendInvite.STATUS_ACCEPTED && invite.matchId.isNotBlank() -> {
                    OutlinedButton(
                        onClick = onJoinMatch,
                        enabled = isOnline,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("rejoin_incoming_match_${invite.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.friends_join_active_match))
                    }
                }
            }
        }
    }
}

@Composable
private fun OutgoingInviteCard(
    invite: FriendInvite,
    nowMillis: Long,
    isOnline: Boolean,
    isBusy: Boolean,
    onCancel: () -> Unit,
    onMarkExpired: () -> Unit,
    onJoinMatch: () -> Unit
) {
    val difficulty = invite.difficultyEnum()
    val effectiveStatus = invite.effectiveStatusAt(nowMillis)
    val isPendingAndLive = effectiveStatus == FriendInvite.STATUS_PENDING
    val isLocallyExpired = invite.status == FriendInvite.STATUS_PENDING &&
        effectiveStatus == FriendInvite.STATUS_EXPIRED
    val remaining = invite.remainingSecondsAt(nowMillis)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("outgoing_invite_${invite.id}"),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = invite.recipientDisplayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "@${invite.recipientUsername}",
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                InviteStatusBadge(status = effectiveStatus)
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DifficultyPill(difficulty = difficulty)
                if (isPendingAndLive) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Schedule,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = stringResource(R.string.friends_expires_in, formatDuration(remaining)),
                            fontFamily = JetBrainsMonoFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (effectiveStatus == FriendInvite.STATUS_EXPIRED) {
                Text(
                    text = stringResource(R.string.friends_expired_caption),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            when {
                isPendingAndLive -> {
                    OutlinedButton(
                        onClick = onCancel,
                        enabled = isOnline && !isBusy,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("cancel_invite_${invite.id}")
                    ) {
                        if (isBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Text(stringResource(R.string.friends_action_cancel))
                        }
                    }
                }

                isLocallyExpired -> {
                    OutlinedButton(
                        onClick = onMarkExpired,
                        enabled = isOnline && !isBusy,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Text(stringResource(R.string.friends_action_mark_expired))
                    }
                }

                effectiveStatus == FriendInvite.STATUS_ACCEPTED && invite.matchId.isNotBlank() -> {
                    Button(
                        onClick = onJoinMatch,
                        enabled = isOnline,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("join_accepted_match_${invite.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.friends_join_active_match))
                    }
                }
            }
        }
    }
}

@Composable
private fun DifficultyPill(difficulty: Difficulty) {
    Surface(
        shape = CircleShape,
        color = difficulty.containerColor()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            ToughnessPips(difficulty = difficulty)
            Text(
                text = stringResource(difficulty.labelRes),
                style = MaterialTheme.typography.labelSmall,
                color = difficulty.accentColor(),
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun InviteStatusBadge(status: String) {
    val (labelRes, bg, fg) = when (status) {
        FriendInvite.STATUS_PENDING -> Triple(
            R.string.friends_status_pending,
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.primary
        )
        FriendInvite.STATUS_ACCEPTED -> Triple(
            R.string.friends_status_accepted,
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.secondary
        )
        FriendInvite.STATUS_DECLINED -> Triple(
            R.string.friends_status_declined,
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.error
        )
        FriendInvite.STATUS_CANCELLED -> Triple(
            R.string.friends_status_cancelled,
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
        else -> Triple(
            R.string.friends_status_expired,
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    Surface(shape = CircleShape, color = bg) {
        Text(
            text = stringResource(labelRes),
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun LookupInfoBanner(
    text: String,
    isBlocked: Boolean,
    isError: Boolean,
    testTag: String
) {
    val bg = when {
        isError || isBlocked -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.75f)
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
    }
    val fg = when {
        isError || isBlocked -> MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val icon = when {
        isBlocked -> Icons.Outlined.Block
        isError -> Icons.Outlined.ErrorOutline
        else -> Icons.Outlined.PersonSearch
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
        shape = RoundedCornerShape(12.dp),
        color = bg
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = fg
            )
        }
    }
}

@Composable
private fun InviteSectionMessageCard(
    text: String,
    isError: Boolean,
    testTag: String
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
        shape = RoundedCornerShape(16.dp),
        color = if (isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (isError) MaterialTheme.colorScheme.error.copy(alpha = 0.4f) else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(18.dp)
        )
    }
}

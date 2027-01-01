package com.example

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.PeopleOutline
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.example.auth.signOutUser
import com.example.data.AppUpdateCheckState
import com.example.data.MessagingRepository
import com.example.data.UiState
import com.example.data.openSafeUpdateUrl
import com.example.notifications.NotificationHelper
import com.example.ui.AppNotificationEvent
import com.example.ui.KothaViewModel
import com.example.ui.components.AppUpdateDialog
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.CallOverlayScreen
import com.example.ui.screens.CallsTab
import com.example.ui.screens.ChatDetailScreen
import com.example.ui.screens.ChatsTab
import com.example.ui.screens.ContactsTab
import com.example.ui.screens.ProfileTab
import com.example.ui.theme.KothaTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessaging

private enum class KothaTab(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String,
) {
    CHATS(R.string.tab_chats, Icons.Rounded.ChatBubble, Icons.Outlined.ChatBubbleOutline, "nav_chats"),
    CALLS(R.string.tab_calls, Icons.Rounded.Call, Icons.Outlined.Call, "nav_calls"),
    CONTACTS(R.string.tab_contacts, Icons.Rounded.People, Icons.Outlined.PeopleOutline, "nav_contacts"),
    PROFILE(R.string.tab_profile, Icons.Rounded.Person, Icons.Outlined.PersonOutline, "nav_profile"),
}

class MainActivity : ComponentActivity() {
    private val pendingConversationId = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NotificationHelper.ensureChannels(this)
        pendingConversationId.value = intent?.getStringExtra(NotificationHelper.EXTRA_CONVERSATION_ID)
        enableEdgeToEdge()
        setContent {
            KothaTheme {
                AppRoot(
                    pendingConversationId = pendingConversationId.value,
                    onConsumePendingConversation = { pendingConversationId.value = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(NotificationHelper.EXTRA_CONVERSATION_ID)?.let { convId ->
            if (convId.isNotBlank()) {
                pendingConversationId.value = convId
            }
        }
    }
}

@Composable
private fun AppRoot(
    pendingConversationId: String?,
    onConsumePendingConversation: () -> Unit,
) {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = { currentUser = Firebase.auth.currentUser })
    } else {
        key(user.uid) {
            AuthenticatedApp(
                currentUser = user,
                pendingConversationId = pendingConversationId,
                onConsumePendingConversation = onConsumePendingConversation,
                onSignedOut = { currentUser = null },
            )
        }
    }
}

@Composable
private fun AuthenticatedApp(
    currentUser: FirebaseUser,
    pendingConversationId: String?,
    onConsumePendingConversation: () -> Unit,
    onSignedOut: () -> Unit,
) {
    val uid = currentUser.uid
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val kothaViewModel: KothaViewModel = viewModel(
        key = uid,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                KothaViewModel(
                    repository = MessagingRepository(db),
                    currentUserId = uid,
                    firebaseUserSnapshot = currentUser,
                )
            }
        },
    )

    val profileState by kothaViewModel.profileState.collectAsStateWithLifecycle()
    val conversationsState by kothaViewModel.conversationsState.collectAsStateWithLifecycle()
    val contactsState by kothaViewModel.contactsState.collectAsStateWithLifecycle()
    val callLogsState by kothaViewModel.callLogsState.collectAsStateWithLifecycle()
    val activeCall by kothaViewModel.activeCall.collectAsStateWithLifecycle()
    val activeConversationId by kothaViewModel.activeConversationId.collectAsStateWithLifecycle()
    val activeMessagesState by kothaViewModel.activeMessagesState.collectAsStateWithLifecycle()
    val searchState by kothaViewModel.contactSearchState.collectAsStateWithLifecycle()
    val isBusy by kothaViewModel.isBusy.collectAsStateWithLifecycle()
    val fcmTokenSaved by kothaViewModel.fcmTokenSaved.collectAsStateWithLifecycle()
    val updateState by kothaViewModel.updateState.collectAsStateWithLifecycle()

    val lifecycleOwner = LocalLifecycleOwner.current
    var notificationsEnabled by remember {
        mutableStateOf(NotificationHelper.hasNotificationPermission(context))
    }
    var permissionRequestedOnce by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notificationsEnabled = NotificationHelper.hasNotificationPermission(context)
                kothaViewModel.checkForAppUpdate(manual = false)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        notificationsEnabled = granted || NotificationHelper.hasNotificationPermission(context)
    }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !NotificationHelper.hasNotificationPermission(context)
        ) {
            permissionRequestedOnce = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        try {
            FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
                if (!token.isNullOrBlank()) {
                    kothaViewModel.registerFcmToken(token)
                }
            }
        } catch (_: Exception) {
        }
    }

    LaunchedEffect(pendingConversationId) {
        if (!pendingConversationId.isNullOrBlank()) {
            kothaViewModel.openConversation(pendingConversationId)
            onConsumePendingConversation()
        }
    }

    LaunchedEffect(kothaViewModel, context) {
        kothaViewModel.notificationEvents.collect { event ->
            when (event) {
                is AppNotificationEvent.NewMessage -> {
                    NotificationHelper.showMessageNotification(
                        context = context,
                        conversationId = event.conversationId,
                        senderName = event.senderName,
                        messageText = event.text,
                    )
                }
                is AppNotificationEvent.IncomingCall -> {
                    NotificationHelper.showIncomingCallNotification(
                        context = context,
                        signalId = event.signalId,
                        conversationId = event.conversationId,
                        callerName = event.callerName,
                        isVideo = event.isVideo,
                    )
                }
                is AppNotificationEvent.CancelCall -> {
                    NotificationHelper.cancelCallNotification(context, event.signalId)
                }
            }
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(kothaViewModel) {
        kothaViewModel.events.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    var selectedTab by remember { mutableStateOf(KothaTab.CHATS) }
    val profile = (profileState as? UiState.Success)?.data
    val conversations = (conversationsState as? UiState.Success)?.data.orEmpty()
    val unreadCount = conversations.count { it.hasUnreadFor(uid) }
    val activeConversation = activeConversationId?.let { id ->
        conversations.firstOrNull { it.id == id }
    }

    val currentCall = activeCall
    if (currentCall != null) {
        CallOverlayScreen(
            session = currentCall,
            onAnswer = { kothaViewModel.answerIncomingCall() },
            onDecline = { kothaViewModel.declineIncomingCall() },
            onEnd = { kothaViewModel.endActiveCall() },
            onDialerLaunched = { phone ->
                kothaViewModel.recordDialerCall(
                    peerName = currentCall.peerName,
                    phoneNumber = phone,
                    peerUid = currentCall.peerUid,
                    peerHandle = currentCall.peerHandle,
                    conversationId = currentCall.conversationId,
                )
            },
            onSavePeerPhone = { contactUid, phone ->
                if (contactUid.isNotBlank()) {
                    kothaViewModel.saveContactPhone(contactUid, phone)
                }
            },
        )
    } else if (activeConversation != null) {
        ChatDetailScreen(
            conversation = activeConversation,
            currentUserId = uid,
            messagesState = activeMessagesState,
            onBack = { kothaViewModel.closeConversation() },
            onSendMessage = { text, reply -> kothaViewModel.sendMessage(activeConversation, text, reply) },
            onEditMessage = { msgId, newText -> kothaViewModel.editMessage(activeConversation.id, msgId, newText) },
            onToggleReaction = { msg, emoji -> kothaViewModel.toggleReaction(activeConversation.id, msg, emoji) },
            onDeleteMessage = { msgId -> kothaViewModel.deleteMessage(activeConversation.id, msgId) },
            onTogglePin = { kothaViewModel.togglePin(activeConversation) },
            onToggleMute = { kothaViewModel.toggleMute(activeConversation) },
            onDeleteSavedConversation = { kothaViewModel.deleteSavedConversation(activeConversation.id) },
            onMarkRead = { kothaViewModel.markActiveRead(activeConversation) },
            onStartVoiceCall = { kothaViewModel.startVoiceCall(activeConversation) },
            onStartVideoCall = { kothaViewModel.startVideoCall(activeConversation) },
        )
    } else {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 600.dp

            Scaffold(
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = {
                    if (!useRail) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            tonalElevation = 3.dp,
                        ) {
                            KothaTab.entries.forEach { tab ->
                                val selected = selectedTab == tab
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { selectedTab = tab },
                                    icon = {
                                        TabIconWithBadge(
                                            icon = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            label = stringResource(tab.labelRes),
                                            badgeCount = if (tab == KothaTab.CHATS) unreadCount else 0,
                                        )
                                    },
                                    label = { Text(stringResource(tab.labelRes)) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                    ),
                                    modifier = Modifier.testTag(tab.tag),
                                )
                            }
                        }
                    }
                },
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    if (useRail) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surface,
                        ) {
                            KothaTab.entries.forEach { tab ->
                                val selected = selectedTab == tab
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { selectedTab = tab },
                                    icon = {
                                        TabIconWithBadge(
                                            icon = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            label = stringResource(tab.labelRes),
                                            badgeCount = if (tab == KothaTab.CHATS) unreadCount else 0,
                                        )
                                    },
                                    label = { Text(stringResource(tab.labelRes)) },
                                    modifier = Modifier.testTag(tab.tag),
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                        when (selectedTab) {
                            KothaTab.CHATS -> ChatsTab(
                                currentUserId = uid,
                                profile = profile,
                                conversationsState = conversationsState,
                                searchState = searchState,
                                onOpenConversation = { kothaViewModel.openConversation(it.id) },
                                onOpenSavedNotes = { kothaViewModel.openSavedNotes() },
                                onSearchHandle = { kothaViewModel.searchUserByHandle(it) },
                                onClearSearch = { kothaViewModel.clearContactSearch() },
                                onStartChatWithUser = { target ->
                                    kothaViewModel.startChatWithPublicUser(target)
                                },
                                onOpenProfileTab = { selectedTab = KothaTab.PROFILE },
                            )
                            KothaTab.CALLS -> CallsTab(
                                callLogsState = callLogsState,
                                conversations = conversations,
                                onDialNumber = { name, phone, peerUid, peerHandle, convId ->
                                    kothaViewModel.recordDialerCall(
                                        peerName = name,
                                        phoneNumber = phone,
                                        peerUid = peerUid,
                                        peerHandle = peerHandle,
                                        conversationId = convId,
                                    )
                                },
                                onInAppVoiceCall = { conv -> kothaViewModel.startVoiceCall(conv) },
                                onInAppVideoCall = { conv -> kothaViewModel.startVideoCall(conv) },
                                onDeleteCallLog = { logId -> kothaViewModel.deleteCallLog(logId) },
                            )
                            KothaTab.CONTACTS -> ContactsTab(
                                profile = profile,
                                contactsState = contactsState,
                                searchState = searchState,
                                onSearchHandle = { kothaViewModel.searchUserByHandle(it) },
                                onStartChatWithUser = { target ->
                                    kothaViewModel.startChatWithPublicUser(target) {
                                        selectedTab = KothaTab.CHATS
                                    }
                                },
                                onSaveContact = { kothaViewModel.saveContact(it) },
                                onStartChatWithContact = { contact ->
                                    kothaViewModel.startChatWithContact(contact) {
                                        selectedTab = KothaTab.CHATS
                                    }
                                },
                                onRemoveContact = { kothaViewModel.removeContact(it) },
                                onDialContact = { contact, phone ->
                                    kothaViewModel.recordDialerCall(
                                        peerName = contact.nickname.ifBlank { contact.displayName },
                                        phoneNumber = phone,
                                        peerUid = contact.contactUid,
                                        peerHandle = contact.handle,
                                    )
                                },
                                onSaveContactPhone = { contactUid, phone ->
                                    kothaViewModel.saveContactPhone(contactUid, phone)
                                },
                            )
                            KothaTab.PROFILE -> ProfileTab(
                                profileState = profileState,
                                isBusy = isBusy,
                                notificationsEnabled = notificationsEnabled,
                                fcmTokenSaved = fcmTokenSaved,
                                updateState = updateState,
                                onCheckForUpdate = { kothaViewModel.checkForAppUpdate(manual = true) },
                                onOpenUpdate = { info -> openSafeUpdateUrl(context, info.downloadUrl) },
                                onEnableNotifications = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                        !NotificationHelper.hasNotificationPermission(context) &&
                                        !permissionRequestedOnce
                                    ) {
                                        permissionRequestedOnce = true
                                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        NotificationHelper.openAppNotificationSettings(context)
                                    }
                                },
                                onUpdateProfile = { name, handle, bio, phone, onSuccess ->
                                    kothaViewModel.updateProfile(name, handle, bio, phone, onSuccess)
                                },
                                onOpenSavedNotes = { kothaViewModel.openSavedNotes() },
                                onSignOut = {
                                    signOutUser(
                                        credentialManager = credentialManager,
                                        scope = scope,
                                        onSignOutComplete = onSignedOut,
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    val availableUpdate = updateState as? AppUpdateCheckState.UpdateAvailable
    if (availableUpdate != null && (!availableUpdate.dismissed || availableUpdate.info.isForceUpdate)) {
        AppUpdateDialog(
            updateInfo = availableUpdate.info,
            onUpdateNow = { openSafeUpdateUrl(context, availableUpdate.info.downloadUrl) },
            onDismiss = { kothaViewModel.dismissUpdateDialog() },
        )
    }
}

@Composable
private fun TabIconWithBadge(
    icon: ImageVector,
    label: String,
    badgeCount: Int,
) {
    if (badgeCount > 0) {
        BadgedBox(
            badge = {
                Badge(
                    containerColor = MaterialTheme.colorScheme.tertiary,
                    contentColor = MaterialTheme.colorScheme.onTertiary,
                ) {
                    Text(if (badgeCount > 9) "9+" else "$badgeCount")
                }
            },
        ) {
            Icon(imageVector = icon, contentDescription = label)
        }
    } else {
        Icon(imageVector = icon, contentDescription = label)
    }
}

package com.example.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppUpdateCheckState
import com.example.data.CallDirection
import com.example.data.CallLogStatus
import com.example.data.CallSignal
import com.example.data.CallSignalStatus
import com.example.data.CallType
import com.example.data.Contact
import com.example.data.Conversation
import com.example.data.ConversationKind
import com.example.data.HandleTakenException
import com.example.data.HandleUtils
import com.example.data.Message
import com.example.data.MessagingRepository
import com.example.data.PhoneUtils
import com.example.data.PrivateUser
import com.example.data.PublicUser
import com.example.data.UiState
import com.example.data.UserCallLog
import com.example.data.extractRootFirestoreError
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface ContactSearchState {
    data object Idle : ContactSearchState
    data object Searching : ContactSearchState
    data class Found(val user: PublicUser) : ContactSearchState
    data object NotFound : ContactSearchState
    data class Error(val message: String) : ContactSearchState
}

sealed interface AppNotificationEvent {
    data class NewMessage(
        val conversationId: String,
        val senderName: String,
        val text: String,
    ) : AppNotificationEvent

    data class IncomingCall(
        val signalId: String,
        val conversationId: String,
        val callerName: String,
        val isVideo: Boolean,
    ) : AppNotificationEvent

    data class CancelCall(val signalId: String) : AppNotificationEvent
}

data class CallSession(
    val signalId: String,
    val conversationId: String,
    val peerUid: String,
    val peerName: String,
    val peerHandle: String,
    val peerAvatar: String,
    val peerPhoneNumber: String,
    val callType: CallType,
    val direction: CallDirection,
    val status: CallSignalStatus,
    val logId: String? = null,
    val answeredAtMillis: Long? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class KothaViewModel(
    private val repository: MessagingRepository,
    val currentUserId: String,
    private val firebaseUserSnapshot: FirebaseUser?,
) : ViewModel() {

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private val _notificationEvents = MutableSharedFlow<AppNotificationEvent>(extraBufferCapacity = 16)
    val notificationEvents: SharedFlow<AppNotificationEvent> = _notificationEvents.asSharedFlow()

    private val _fcmTokenSaved = MutableStateFlow(false)
    val fcmTokenSaved: StateFlow<Boolean> = _fcmTokenSaved.asStateFlow()

    private val _updateState = MutableStateFlow<AppUpdateCheckState>(AppUpdateCheckState.Idle)
    val updateState: StateFlow<AppUpdateCheckState> = _updateState.asStateFlow()

    private var lastUpdateCheckMillis: Long = 0L

    private val _activeConversationId = MutableStateFlow<String?>(null)
    val activeConversationId: StateFlow<String?> = _activeConversationId.asStateFlow()

    private val _contactSearchState = MutableStateFlow<ContactSearchState>(ContactSearchState.Idle)
    val contactSearchState: StateFlow<ContactSearchState> = _contactSearchState.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _activeCall = MutableStateFlow<CallSession?>(null)
    val activeCall: StateFlow<CallSession?> = _activeCall.asStateFlow()

    private val handledSignalIds = mutableSetOf<String>()
    private val lastSeenMessageTimestamps = mutableMapOf<String, Long>()
    private var initialConversationsSeen = false
    private var signalWatchJob: Job? = null
    private var ringTimeoutJob: Job? = null

    val profileState: StateFlow<UiState<PrivateUser?>> = repository.observeMyProfile(currentUserId)
        .map<PrivateUser?, UiState<PrivateUser?>> { UiState.Success(it) }
        .catch { error ->
            val root = extractRootFirestoreError(error) ?: throw (error as CancellationException)
            Log.w(TAG, "Error observing profile", root)
            emit(UiState.Error(root.localizedMessage ?: "প্রোফাইল লোড করা যায়নি।"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UiState.Loading,
        )

    val conversationsState: StateFlow<UiState<List<Conversation>>> = repository.observeConversations(currentUserId)
        .map<List<Conversation>, UiState<List<Conversation>>> { UiState.Success(it) }
        .catch { error ->
            val root = extractRootFirestoreError(error) ?: throw (error as CancellationException)
            Log.w(TAG, "Error observing conversations", root)
            emit(UiState.Error(root.localizedMessage ?: "কথোপকথন লোড করা যায়নি।"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UiState.Loading,
        )

    val contactsState: StateFlow<UiState<List<Contact>>> = repository.observeContacts(currentUserId)
        .map<List<Contact>, UiState<List<Contact>>> { UiState.Success(it) }
        .catch { error ->
            val root = extractRootFirestoreError(error) ?: throw (error as CancellationException)
            Log.w(TAG, "Error observing contacts", root)
            emit(UiState.Error(root.localizedMessage ?: "পরিচিতজন লোড করা যায়নি।"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UiState.Loading,
        )

    val callLogsState: StateFlow<UiState<List<UserCallLog>>> = repository.observeCallLogs(currentUserId)
        .map<List<UserCallLog>, UiState<List<UserCallLog>>> { UiState.Success(it) }
        .catch { error ->
            val root = extractRootFirestoreError(error) ?: throw (error as CancellationException)
            Log.w(TAG, "Error observing call logs", root)
            emit(UiState.Error(root.localizedMessage ?: "কল ইতিহাস লোড করা যায়নি।"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UiState.Loading,
        )

    val activeMessagesState: StateFlow<UiState<List<Message>>> = _activeConversationId
        .flatMapLatest { convId ->
            if (convId.isNullOrBlank()) {
                flowOf<UiState<List<Message>>>(UiState.Success(emptyList()))
            } else {
                repository.observeMessages(convId, currentUserId)
                    .map<List<Message>, UiState<List<Message>>> { UiState.Success(it) }
                    .catch { error ->
                        val root = extractRootFirestoreError(error) ?: throw (error as CancellationException)
                        Log.w(TAG, "Error observing messages for $convId", root)
                        emit(UiState.Error(root.localizedMessage ?: "বার্তা লোড করা যায়নি।"))
                    }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UiState.Loading,
        )

    init {
        ensureProfileInitialized()
        observeIncomingCalls()
        observeIncomingMessageNotifications()
        checkForAppUpdate(manual = false)
    }

    fun checkForAppUpdate(manual: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!manual && lastUpdateCheckMillis > 0L && (now - lastUpdateCheckMillis) < UPDATE_CHECK_THROTTLE_MS) {
            return
        }
        if (_updateState.value is AppUpdateCheckState.Checking) return
        lastUpdateCheckMillis = now
        if (manual) {
            _updateState.value = AppUpdateCheckState.Checking
        }
        viewModelScope.launch {
            repository.fetchAppUpdateConfig()
                .onSuccess { info ->
                    if (info != null && info.isUpdateAvailable) {
                        _updateState.value = AppUpdateCheckState.UpdateAvailable(
                            info = info,
                            dismissed = false,
                        )
                    } else {
                        _updateState.value = AppUpdateCheckState.UpToDate
                        if (manual) {
                            _events.tryEmit("আপনি সর্বশেষ ভার্সন ব্যবহার করছেন।")
                        }
                    }
                }
                .onFailure { err ->
                    Log.w(TAG, "App update check failed", err)
                    if (manual) {
                        _updateState.value = AppUpdateCheckState.Error(
                            err.localizedMessage ?: "আপডেট যাচাই করা যায়নি।"
                        )
                    } else if (_updateState.value is AppUpdateCheckState.Checking) {
                        _updateState.value = AppUpdateCheckState.Idle
                    }
                }
        }
    }

    fun dismissUpdateDialog() {
        val current = _updateState.value
        if (current is AppUpdateCheckState.UpdateAvailable && !current.info.isForceUpdate) {
            _updateState.value = current.copy(dismissed = true)
        }
    }

    fun registerFcmToken(token: String) {
        viewModelScope.launch {
            repository.saveDeviceToken(token)
                .onSuccess { _fcmTokenSaved.value = true }
                .onFailure { Log.w(TAG, "Failed persisting FCM token", it) }
        }
    }

    private fun observeIncomingMessageNotifications() {
        viewModelScope.launch {
            conversationsState.collect { state ->
                val list = (state as? UiState.Success)?.data ?: return@collect
                if (!initialConversationsSeen) {
                    list.forEach { conv ->
                        val ts = conv.lastMessageAt?.toDate()?.time ?: 0L
                        lastSeenMessageTimestamps[conv.id] = ts
                    }
                    initialConversationsSeen = true
                    return@collect
                }
                list.forEach { conv ->
                    val ts = conv.lastMessageAt?.toDate()?.time ?: 0L
                    val prev = lastSeenMessageTimestamps[conv.id] ?: 0L
                    lastSeenMessageTimestamps[conv.id] = maxOf(prev, ts)
                    val isNew = ts > prev && conv.lastMessageText.isNotBlank()
                    val fromOther = conv.lastMessageSenderId.isNotBlank() &&
                        conv.lastMessageSenderId != currentUserId
                    val isMuted = conv.mutedFor(currentUserId)
                    val isOpenNow = _activeConversationId.value == conv.id
                    if (isNew && fromOther && !isMuted && !isOpenNow) {
                        _notificationEvents.tryEmit(
                            AppNotificationEvent.NewMessage(
                                conversationId = conv.id,
                                senderName = conv.displayTitle(currentUserId, "সংরক্ষিত নোট"),
                                text = conv.lastMessageText,
                            )
                        )
                    }
                }
            }
        }
    }

    private fun ensureProfileInitialized() {
        val user = firebaseUserSnapshot ?: return
        viewModelScope.launch {
            repository.ensureUserProfile(user).onFailure { error ->
                Log.w(TAG, "Failed ensuring user profile", error)
                _events.tryEmit("প্রোফাইল তৈরি করতে সমস্যা হয়েছে।")
            }
        }
    }

    private fun observeIncomingCalls() {
        viewModelScope.launch {
            conversationsState
                .map { state ->
                    (state as? UiState.Success)?.data
                        .orEmpty()
                        .filter { it.resolvedKind() == ConversationKind.DIRECT }
                        .take(MAX_WATCHED_CALL_CONVERSATIONS)
                        .map { it.id }
                }
                .flatMapLatest { convIds ->
                    if (convIds.isEmpty()) {
                        flowOf(emptyList<CallSignal>())
                    } else {
                        val flows = convIds.map { convId ->
                            repository.observeConversationCalls(convId, currentUserId)
                                .catch { error ->
                                    val root = extractRootFirestoreError(error)
                                        ?: throw (error as CancellationException)
                                    Log.w(TAG, "Error observing calls in $convId", root)
                                    emit(emptyList())
                                }
                        }
                        combine(flows) { lists -> lists.flatMap { it } }
                    }
                }
                .collect { signals ->
                    val now = System.currentTimeMillis()
                    val incoming = signals
                        .filter { signal ->
                            val createdMillis = signal.createdAt?.toDate()?.time ?: now
                            signal.calleeId == currentUserId &&
                                signal.resolvedStatus() == CallSignalStatus.RINGING &&
                                !handledSignalIds.contains(signal.id) &&
                                (now - createdMillis) <= INCOMING_STALE_WINDOW_MS
                        }
                        .maxByOrNull { it.createdAt?.toDate()?.time ?: 0L }

                    if (incoming != null && _activeCall.value == null) {
                        val conv = (conversationsState.value as? UiState.Success)?.data
                            ?.firstOrNull { it.id == incoming.conversationId }
                        val peerPhone = lookupContactPhone(incoming.callerId)
                        val session = CallSession(
                            signalId = incoming.id,
                            conversationId = incoming.conversationId,
                            peerUid = incoming.callerId,
                            peerName = incoming.callerName.ifBlank {
                                conv?.memberNames?.get(incoming.callerId).orEmpty().ifBlank { "অজানা" }
                            },
                            peerHandle = conv?.memberHandles?.get(incoming.callerId).orEmpty(),
                            peerAvatar = incoming.callerAvatar.ifBlank {
                                conv?.memberAvatars?.get(incoming.callerId).orEmpty()
                            },
                            peerPhoneNumber = peerPhone,
                            callType = incoming.resolvedCallType(),
                            direction = CallDirection.INCOMING,
                            status = CallSignalStatus.RINGING,
                        )
                        _activeCall.value = session
                        _notificationEvents.tryEmit(
                            AppNotificationEvent.IncomingCall(
                                signalId = session.signalId,
                                conversationId = session.conversationId,
                                callerName = session.peerName,
                                isVideo = session.callType == CallType.VIDEO,
                            )
                        )
                        watchActiveCallSignal(session.conversationId, session.signalId)
                    }
                }
        }
    }

    private fun watchActiveCallSignal(conversationId: String, signalId: String) {
        signalWatchJob?.cancel()
        signalWatchJob = viewModelScope.launch {
            repository.observeCallSignal(conversationId, signalId, currentUserId)
                .catch { error ->
                    val root = extractRootFirestoreError(error)
                        ?: throw (error as CancellationException)
                    Log.w(TAG, "Error watching call signal $signalId", root)
                }
                .collect { remote ->
                    val current = _activeCall.value ?: return@collect
                    if (current.signalId != signalId) return@collect
                    if (remote == null) {
                        clearActiveCallWithDelay(signalId)
                        return@collect
                    }
                    val remoteStatus = remote.resolvedStatus()
                    if (remoteStatus == current.status) return@collect

                    val updated = current.copy(
                        status = remoteStatus,
                        answeredAtMillis = if (remoteStatus == CallSignalStatus.ANSWERED && current.answeredAtMillis == null) {
                            System.currentTimeMillis()
                        } else {
                            current.answeredAtMillis
                        },
                    )
                    _activeCall.value = updated

                    if (remoteStatus == CallSignalStatus.ANSWERED) {
                        ringTimeoutJob?.cancel()
                    }

                    if (remoteStatus in setOf(
                            CallSignalStatus.DECLINED,
                            CallSignalStatus.ENDED,
                            CallSignalStatus.MISSED,
                        )
                    ) {
                        ringTimeoutJob?.cancel()
                        val duration = updated.answeredAtMillis?.let {
                            ((System.currentTimeMillis() - it) / 1000L).toInt().coerceAtLeast(0)
                        } ?: 0
                        val finalLogStatus = when (remoteStatus) {
                            CallSignalStatus.DECLINED -> CallLogStatus.DECLINED
                            CallSignalStatus.MISSED -> CallLogStatus.MISSED
                            else -> if (duration > 0 || updated.answeredAtMillis != null) {
                                CallLogStatus.COMPLETED
                            } else {
                                CallLogStatus.MISSED
                            }
                        }
                        current.logId?.let { logId ->
                            repository.updateCallLog(logId, finalLogStatus, duration)
                        }
                        handledSignalIds.add(signalId)
                        clearActiveCallWithDelay(signalId)
                    }
                }
        }
    }

    private fun clearActiveCallWithDelay(signalId: String) {
        viewModelScope.launch {
            delay(900L)
            if (_activeCall.value?.signalId == signalId) {
                _activeCall.value = null
            }
        }
    }

    private fun currentProfileOrNull(): PrivateUser? =
        (profileState.value as? UiState.Success)?.data

    private fun lookupContactPhone(peerUid: String): String =
        (contactsState.value as? UiState.Success)?.data
            ?.firstOrNull { it.contactUid == peerUid }
            ?.phoneNumber.orEmpty()

    fun openConversation(conversationId: String) {
        _activeConversationId.value = conversationId
        val conv = (conversationsState.value as? UiState.Success)?.data
            ?.firstOrNull { it.id == conversationId }
        if (conv != null && conv.hasUnreadFor(currentUserId)) {
            viewModelScope.launch {
                repository.markConversationRead(conv)
            }
        }
    }

    fun closeConversation() {
        _activeConversationId.value = null
    }

    fun markActiveRead(conversation: Conversation) {
        if (conversation.hasUnreadFor(currentUserId)) {
            viewModelScope.launch {
                repository.markConversationRead(conversation)
            }
        }
    }

    fun openSavedNotes() {
        val profile = currentProfileOrNull()
        if (profile == null) {
            _events.tryEmit("প্রোফাইল তৈরি হচ্ছে, একটু অপেক্ষা করুন…")
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            repository.openOrCreateSavedConversation(profile)
                .onSuccess { convId -> _activeConversationId.value = convId }
                .onFailure { _events.tryEmit("সংরক্ষিত নোট খোলা যায়নি।") }
            _isBusy.value = false
        }
    }

    fun startChatWithPublicUser(target: PublicUser, onOpened: () -> Unit = {}) {
        val profile = currentProfileOrNull()
        if (profile == null) {
            _events.tryEmit("প্রোফাইল তৈরি হচ্ছে, একটু অপেক্ষা করুন…")
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            repository.openOrCreateDirectConversation(profile, target)
                .onSuccess { convId ->
                    _activeConversationId.value = convId
                    _contactSearchState.value = ContactSearchState.Idle
                    onOpened()
                }
                .onFailure { _events.tryEmit("চ্যাট শুরু করা যায়নি।") }
            _isBusy.value = false
        }
    }

    fun startChatWithContact(contact: Contact, onOpened: () -> Unit = {}) {
        val target = PublicUser(
            id = contact.contactUid,
            uid = contact.contactUid,
            displayName = contact.nickname.ifBlank { contact.displayName },
            handle = contact.handle,
            avatarUrl = contact.avatarUrl,
        )
        startChatWithPublicUser(target, onOpened)
    }

    fun startVoiceCall(conversation: Conversation) {
        startCall(conversation, CallType.AUDIO)
    }

    fun startVideoCall(conversation: Conversation) {
        startCall(conversation, CallType.VIDEO)
    }

    private fun startCall(conversation: Conversation, callType: CallType) {
        if (conversation.resolvedKind() == ConversationKind.SAVED) {
            _events.tryEmit("নিজের সংরক্ষিত নোটে কল করা যাবে না।")
            return
        }
        val profile = currentProfileOrNull()
        if (profile == null) {
            _events.tryEmit("প্রোফাইল লোড হচ্ছে, একটু অপেক্ষা করুন…")
            return
        }
        val peerUid = conversation.otherMemberUid(currentUserId)
        val peerName = conversation.displayTitle(currentUserId, "")
        val peerHandle = conversation.displayHandle(currentUserId)
        val peerAvatar = conversation.displayAvatar(currentUserId)
        val peerPhone = lookupContactPhone(peerUid)

        viewModelScope.launch {
            repository.startCallSignal(conversation, profile, callType, peerPhone)
                .onSuccess { (signal, logId) ->
                    val session = CallSession(
                        signalId = signal.id,
                        conversationId = conversation.id,
                        peerUid = peerUid,
                        peerName = peerName,
                        peerHandle = peerHandle,
                        peerAvatar = peerAvatar,
                        peerPhoneNumber = peerPhone,
                        callType = callType,
                        direction = CallDirection.OUTGOING,
                        status = CallSignalStatus.RINGING,
                        logId = logId,
                    )
                    _activeCall.value = session
                    watchActiveCallSignal(conversation.id, signal.id)
                    startRingTimeout(signal.id)
                }
                .onFailure {
                    _events.tryEmit("কল শুরু করা যায়নি।")
                }
        }
    }

    private fun startRingTimeout(signalId: String) {
        ringTimeoutJob?.cancel()
        ringTimeoutJob = viewModelScope.launch {
            delay(RING_TIMEOUT_MS)
            val current = _activeCall.value ?: return@launch
            if (current.signalId == signalId &&
                current.direction == CallDirection.OUTGOING &&
                current.status == CallSignalStatus.RINGING
            ) {
                _events.tryEmit("কোনো উত্তর পাওয়া যায়নি (মিসড কল)।")
                endActiveCall()
            }
        }
    }

    fun answerIncomingCall() {
        val current = _activeCall.value ?: return
        _notificationEvents.tryEmit(AppNotificationEvent.CancelCall(current.signalId))
        val now = System.currentTimeMillis()
        viewModelScope.launch {
            repository.updateCallSignalStatus(
                current.conversationId,
                current.signalId,
                CallSignalStatus.ANSWERED,
            ).onSuccess {
                val logId = repository.recordCallLog(
                    peerUid = current.peerUid,
                    peerName = current.peerName,
                    peerHandle = current.peerHandle,
                    phoneNumber = current.peerPhoneNumber,
                    conversationId = current.conversationId,
                    callType = current.callType,
                    direction = CallDirection.INCOMING,
                    status = CallLogStatus.COMPLETED,
                    durationSeconds = 0,
                ).getOrNull()
                _activeCall.value = current.copy(
                    status = CallSignalStatus.ANSWERED,
                    logId = logId,
                    answeredAtMillis = now,
                )
            }.onFailure {
                _events.tryEmit("কল গ্রহণ করা যায়নি।")
            }
        }
    }

    fun declineIncomingCall() {
        val current = _activeCall.value ?: return
        _notificationEvents.tryEmit(AppNotificationEvent.CancelCall(current.signalId))
        handledSignalIds.add(current.signalId)
        ringTimeoutJob?.cancel()
        signalWatchJob?.cancel()
        _activeCall.value = null
        viewModelScope.launch {
            repository.updateCallSignalStatus(
                current.conversationId,
                current.signalId,
                CallSignalStatus.DECLINED,
            )
            repository.recordCallLog(
                peerUid = current.peerUid,
                peerName = current.peerName,
                peerHandle = current.peerHandle,
                phoneNumber = current.peerPhoneNumber,
                conversationId = current.conversationId,
                callType = current.callType,
                direction = CallDirection.MISSED,
                status = CallLogStatus.DECLINED,
                durationSeconds = 0,
            )
        }
    }

    fun endActiveCall() {
        val current = _activeCall.value ?: return
        _notificationEvents.tryEmit(AppNotificationEvent.CancelCall(current.signalId))
        handledSignalIds.add(current.signalId)
        ringTimeoutJob?.cancel()
        signalWatchJob?.cancel()
        _activeCall.value = null

        val duration = current.answeredAtMillis?.let {
            ((System.currentTimeMillis() - it) / 1000L).toInt().coerceAtLeast(0)
        } ?: 0
        val nextSignalStatus = if (current.answeredAtMillis != null) {
            CallSignalStatus.ENDED
        } else {
            CallSignalStatus.MISSED
        }
        val nextLogStatus = if (current.answeredAtMillis != null) {
            CallLogStatus.COMPLETED
        } else {
            CallLogStatus.MISSED
        }
        viewModelScope.launch {
            repository.updateCallSignalStatus(
                current.conversationId,
                current.signalId,
                nextSignalStatus,
            )
            val logId = current.logId
            if (logId != null) {
                repository.updateCallLog(logId, nextLogStatus, duration)
            } else {
                repository.recordCallLog(
                    peerUid = current.peerUid,
                    peerName = current.peerName,
                    peerHandle = current.peerHandle,
                    phoneNumber = current.peerPhoneNumber,
                    conversationId = current.conversationId,
                    callType = current.callType,
                    direction = current.direction,
                    status = nextLogStatus,
                    durationSeconds = duration,
                )
            }
        }
    }

    fun recordDialerCall(
        peerName: String,
        phoneNumber: String,
        peerUid: String = "",
        peerHandle: String = "",
        conversationId: String = "",
    ) {
        val normalized = PhoneUtils.normalize(phoneNumber)
        if (!PhoneUtils.isValid(normalized)) return
        viewModelScope.launch {
            repository.recordCallLog(
                peerUid = peerUid,
                peerName = peerName.ifBlank { normalized },
                peerHandle = peerHandle,
                phoneNumber = normalized,
                conversationId = conversationId,
                callType = CallType.DIALER,
                direction = CallDirection.OUTGOING,
                status = CallLogStatus.DIALED,
                durationSeconds = 0,
            )
        }
    }

    fun saveContactPhone(contactUid: String, phoneRaw: String, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            repository.updateContactPhone(contactUid, phoneRaw)
                .onSuccess {
                    _events.tryEmit("মোবাইল নম্বর সংরক্ষিত হয়েছে।")
                    onSuccess()
                }
                .onFailure { error ->
                    val msg = if (error is IllegalArgumentException) {
                        error.message ?: "সঠিক মোবাইল নম্বর লিখুন।"
                    } else {
                        "নম্বর সংরক্ষণ করা যায়নি।"
                    }
                    _events.tryEmit(msg)
                }
        }
    }

    fun deleteCallLog(logId: String) {
        viewModelScope.launch {
            repository.deleteCallLog(logId)
                .onSuccess { _events.tryEmit("কল লগ মুছে ফেলা হয়েছে।") }
                .onFailure { _events.tryEmit("কল লগ মুছে ফেলা যায়নি।") }
        }
    }

    fun searchUserByHandle(rawHandle: String) {
        val normalized = HandleUtils.normalize(rawHandle)
        if (!HandleUtils.isValid(normalized)) {
            _contactSearchState.value = ContactSearchState.Error(
                "সঠিক হ্যান্ডেল লিখুন (৩–৩২টি ছোট ইংরেজি অক্ষর/সংখ্যা)।"
            )
            return
        }
        viewModelScope.launch {
            _contactSearchState.value = ContactSearchState.Searching
            repository.findUserByHandle(normalized)
                .onSuccess { user ->
                    _contactSearchState.value = if (user != null) {
                        ContactSearchState.Found(user)
                    } else {
                        ContactSearchState.NotFound
                    }
                }
                .onFailure {
                    _contactSearchState.value = ContactSearchState.Error("খুঁজতে সমস্যা হয়েছে।")
                }
        }
    }

    fun clearContactSearch() {
        _contactSearchState.value = ContactSearchState.Idle
    }

    fun saveContact(target: PublicUser) {
        if (target.uid == currentUserId) {
            _events.tryEmit("নিজের অ্যাকাউন্ট পরিচিতজনে যোগ করা যায় না।")
            return
        }
        viewModelScope.launch {
            repository.saveContact(target)
                .onSuccess { _events.tryEmit("${target.displayName} পরিচিতজনে সংরক্ষিত হয়েছে।") }
                .onFailure { _events.tryEmit("সংরক্ষণ করা যায়নি।") }
        }
    }

    fun removeContact(contactUid: String) {
        viewModelScope.launch {
            repository.removeContact(contactUid)
                .onSuccess { _events.tryEmit("পরিচিতজন বাদ দেওয়া হয়েছে।") }
                .onFailure { _events.tryEmit("বাদ দেওয়া যায়নি।") }
        }
    }

    fun updateProfile(
        newName: String,
        newHandle: String,
        newBio: String,
        newPhoneNumber: String = "",
        onSuccess: () -> Unit,
    ) {
        val current = currentProfileOrNull() ?: return
        viewModelScope.launch {
            _isBusy.value = true
            repository.updateProfile(current, newName, newHandle, newBio, newPhoneNumber)
                .onSuccess {
                    _events.tryEmit("প্রোফাইল হালনাগাদ হয়েছে।")
                    onSuccess()
                }
                .onFailure { error ->
                    val msg = when (error) {
                        is HandleTakenException -> "এই হ্যান্ডেলটি অন্য কেউ ব্যবহার করছেন।"
                        is IllegalArgumentException -> error.message ?: "তথ্য সঠিক নয়।"
                        else -> "প্রোফাইল হালনাগাদ করা যায়নি।"
                    }
                    _events.tryEmit(msg)
                }
            _isBusy.value = false
        }
    }

    fun sendMessage(conversation: Conversation, text: String, replyTo: Message? = null) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val myName = currentProfileOrNull()?.displayName.orEmpty()
        viewModelScope.launch {
            repository.sendMessage(conversation, clean, replyTo, myName)
                .onFailure { _events.tryEmit("বার্তা পাঠানো যায়নি।") }
        }
    }

    fun editMessage(conversationId: String, messageId: String, newText: String) {
        val clean = newText.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            repository.editMessage(conversationId, messageId, clean)
                .onFailure { _events.tryEmit("বার্তা সম্পাদনা করা যায়নি।") }
        }
    }

    fun toggleReaction(conversationId: String, message: Message, emoji: String) {
        viewModelScope.launch {
            repository.toggleReaction(conversationId, message, emoji)
                .onFailure { _events.tryEmit("রিঅ্যাকশন দেওয়া যায়নি।") }
        }
    }

    fun deleteMessage(conversationId: String, messageId: String) {
        viewModelScope.launch {
            repository.deleteMessage(conversationId, messageId)
                .onFailure { _events.tryEmit("বার্তা মুছে ফেলা যায়নি।") }
        }
    }

    fun togglePin(conversation: Conversation) {
        viewModelScope.launch {
            repository.togglePin(conversation)
                .onFailure { _events.tryEmit("পরিবর্তন সংরক্ষণ করা যায়নি।") }
        }
    }

    fun toggleMute(conversation: Conversation) {
        viewModelScope.launch {
            repository.toggleMute(conversation)
                .onFailure { _events.tryEmit("পরিবর্তন সংরক্ষণ করা যায়নি।") }
        }
    }

    fun deleteSavedConversation(conversationId: String) {
        viewModelScope.launch {
            repository.deleteSavedConversation(conversationId)
                .onSuccess {
                    if (_activeConversationId.value == conversationId) {
                        _activeConversationId.value = null
                    }
                    _events.tryEmit("সংরক্ষিত নোট মুছে ফেলা হয়েছে।")
                }
                .onFailure { _events.tryEmit("মুছে ফেলা যায়নি।") }
        }
    }

    override fun onCleared() {
        ringTimeoutJob?.cancel()
        signalWatchJob?.cancel()
        super.onCleared()
    }

    private companion object {
        const val TAG = "KothaVM"
        const val STOP_TIMEOUT_MS = 5000L
        const val MAX_WATCHED_CALL_CONVERSATIONS = 10
        const val INCOMING_STALE_WINDOW_MS = 120_000L
        const val RING_TIMEOUT_MS = 35_000L
        const val UPDATE_CHECK_THROTTLE_MS = 10 * 60 * 1000L
    }
}

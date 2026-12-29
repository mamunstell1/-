package com.example.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.Contact
import com.example.data.Conversation
import com.example.data.HandleTakenException
import com.example.data.HandleUtils
import com.example.data.Message
import com.example.data.MessagingRepository
import com.example.data.PrivateUser
import com.example.data.PublicUser
import com.example.data.UiState
import com.example.data.extractRootFirestoreError
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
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

@OptIn(ExperimentalCoroutinesApi::class)
class KothaViewModel(
    private val repository: MessagingRepository,
    val currentUserId: String,
    private val firebaseUserSnapshot: FirebaseUser?,
) : ViewModel() {

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private val _activeConversationId = MutableStateFlow<String?>(null)
    val activeConversationId: StateFlow<String?> = _activeConversationId.asStateFlow()

    private val _contactSearchState = MutableStateFlow<ContactSearchState>(ContactSearchState.Idle)
    val contactSearchState: StateFlow<ContactSearchState> = _contactSearchState.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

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

    private fun currentProfileOrNull(): PrivateUser? =
        (profileState.value as? UiState.Success)?.data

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
        onSuccess: () -> Unit,
    ) {
        val current = currentProfileOrNull() ?: return
        viewModelScope.launch {
            _isBusy.value = true
            repository.updateProfile(current, newName, newHandle, newBio)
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

    private companion object {
        const val TAG = "KothaVM"
        const val STOP_TIMEOUT_MS = 5000L
    }
}

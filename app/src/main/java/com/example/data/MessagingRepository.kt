package com.example.data

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class HandleTakenException : Exception("Handle is already taken")

class MessagingRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")

    private fun <T> Flow<T>.logFirestoreErrors(
        uid: String,
        operation: OperationType,
        path: String,
    ): Flow<T> = catch { error ->
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, operation, path)
        }
        throw error
    }

    // --- Profile & Handle ---

    fun observeMyProfile(userId: String): Flow<PrivateUser?> = flow {
        val path = "users/$userId"
        emitAll(
            db.collection("users").document(userId)
                .snapshots()
                .map { snapshot ->
                    if (!snapshot.exists()) null
                    else snapshot.toObject(
                        PrivateUser::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .logFirestoreErrors(userId, OperationType.GET, path)
        )
    }

    suspend fun ensureUserProfile(user: FirebaseUser): Result<PrivateUser> {
        val uid = user.uid
        val userPath = "users/$uid"
        return try {
            val activeUid = requireUserId()
            check(activeUid == uid) { "Signed-in user changed." }

            val userRef = db.collection("users").document(uid)
            val existingSnap = userRef.get().await()
            if (existingSnap.exists()) {
                val existing = existingSnap.toObject(
                    PrivateUser::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
                if (existing != null) {
                    return Result.success(existing)
                }
            }

            val cleanName = (user.displayName?.trim()?.take(60)).orEmpty()
                .ifBlank { user.email?.substringBefore('@')?.take(60).orEmpty() }
                .ifBlank { "মামুন ব্যবহারকারী" }
            val cleanAvatar = user.photoUrl?.toString()?.take(500).orEmpty()
            val cleanEmail = user.email?.take(120).orEmpty()

            val derivedPrivatePhone = if (uid.startsWith("phone_")) {
                val candidate = "+${uid.removePrefix("phone_")}"
                if (PhoneUtils.isValid(candidate)) candidate else ""
            } else {
                ""
            }

            var chosenHandle = HandleUtils.generateDefaultHandle(user.email, user.displayName, uid)
            val handleRef = db.collection("handles").document(chosenHandle)
            val handleSnap = handleRef.get().await()
            if (handleSnap.exists() && handleSnap.getString("uid") != uid) {
                val shortHash = java.security.MessageDigest.getInstance("SHA-256")
                    .digest("$uid:${System.currentTimeMillis()}".toByteArray(Charsets.UTF_8))
                    .take(5)
                    .joinToString("") { "%02x".format(it) }
                chosenHandle = "m.$shortHash"
            }

            val batch = db.batch()
            val privatePayload = mapOf(
                "uid" to uid,
                "displayName" to cleanName,
                "email" to cleanEmail.ifBlank { null },
                "phoneNumber" to derivedPrivatePhone.ifBlank { null },
                "handle" to chosenHandle,
                "avatarUrl" to cleanAvatar.ifBlank { null },
                "bio" to "",
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            ).filterValues { it != null } as Map<String, Any>

            val publicPayload = mapOf(
                "uid" to uid,
                "displayName" to cleanName,
                "handle" to chosenHandle,
                "avatarUrl" to cleanAvatar.ifBlank { null },
                "bio" to "",
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            ).filterValues { it != null } as Map<String, Any>

            val handlePayload = mapOf(
                "uid" to uid,
                "displayName" to cleanName,
                "avatarUrl" to cleanAvatar.ifBlank { null },
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            ).filterValues { it != null } as Map<String, Any>

            batch.set(userRef, privatePayload)
            batch.set(db.collection("publicUsers").document(uid), publicPayload)
            batch.set(db.collection("handles").document(chosenHandle), handlePayload)
            batch.commit().await()

            Result.success(
                PrivateUser(
                    id = uid,
                    uid = uid,
                    displayName = cleanName,
                    email = cleanEmail,
                    handle = chosenHandle,
                    avatarUrl = cleanAvatar,
                    bio = "",
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, userPath)
            Result.failure(e)
        }
    }

    suspend fun updateProfile(
        currentProfile: PrivateUser,
        newDisplayName: String,
        newHandleRaw: String,
        newBio: String,
        newPhoneNumberRaw: String = currentProfile.phoneNumber,
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: "unauthenticated"
        val userPath = "users/$uid"
        return try {
            val activeUid = requireUserId()
            check(activeUid == currentProfile.uid) { "Cross-user profile update denied." }
            val cleanName = newDisplayName.trim().take(60)
            require(cleanName.isNotEmpty()) { "নাম খালি রাখা যাবে না।" }
            val cleanHandle = HandleUtils.normalize(newHandleRaw)
            require(HandleUtils.isValid(cleanHandle)) {
                "হ্যান্ডেল ৩–৩২ অক্ষরের ছোট ইংরেজি অক্ষর, সংখ্যা বা ._ হতে হবে।"
            }
            val cleanBio = newBio.trim().take(140)
            val cleanPhone = if (newPhoneNumberRaw.isBlank()) {
                ""
            } else {
                val normalized = PhoneUtils.normalize(newPhoneNumberRaw)
                require(PhoneUtils.isValid(normalized)) {
                    "সঠিক মোবাইল নম্বর লিখুন (কমপক্ষে ৬টি সংখ্যা)।"
                }
                normalized
            }
            val oldHandle = currentProfile.handle

            if (cleanHandle != oldHandle) {
                val targetHandleSnap = db.collection("handles").document(cleanHandle).get().await()
                if (targetHandleSnap.exists() && targetHandleSnap.getString("uid") != activeUid) {
                    return Result.failure(HandleTakenException())
                }
            }

            val batch = db.batch()
            val privateUpdates = mapOf(
                "displayName" to cleanName,
                "handle" to cleanHandle,
                "bio" to cleanBio,
                "phoneNumber" to cleanPhone,
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            val publicUpdates = mapOf(
                "displayName" to cleanName,
                "handle" to cleanHandle,
                "bio" to cleanBio,
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            batch.update(db.collection("users").document(activeUid), privateUpdates)
            batch.update(db.collection("publicUsers").document(activeUid), publicUpdates)

            val newHandleRef = db.collection("handles").document(cleanHandle)
            if (cleanHandle != oldHandle) {
                val handleCreate = mapOf(
                    "uid" to activeUid,
                    "displayName" to cleanName,
                    "avatarUrl" to currentProfile.avatarUrl.ifBlank { null },
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                ).filterValues { it != null } as Map<String, Any>
                batch.set(newHandleRef, handleCreate)
                if (HandleUtils.isValid(oldHandle)) {
                    batch.delete(db.collection("handles").document(oldHandle))
                }
            } else {
                batch.update(
                    newHandleRef,
                    mapOf(
                        "displayName" to cleanName,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                )
            }

            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, userPath)
            Result.failure(e)
        }
    }

    // --- Contacts & Exact Handle Lookup ---

    fun observeContacts(userId: String): Flow<List<Contact>> = flow {
        val path = "users/$userId/contacts"
        emitAll(
            db.collection("users").document(userId).collection("contacts")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Contact::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.displayName.lowercase() }
                }
                .logFirestoreErrors(userId, OperationType.LIST, path)
        )
    }

    suspend fun findUserByHandle(rawHandle: String): Result<PublicUser?> {
        val cleanHandle = HandleUtils.normalize(rawHandle)
        if (!HandleUtils.isValid(cleanHandle)) {
            return Result.success(null)
        }
        val handlePath = "handles/$cleanHandle"
        return try {
            requireUserId()
            val handleSnap = db.collection("handles").document(cleanHandle).get().await()
            if (!handleSnap.exists()) return Result.success(null)
            val targetUid = handleSnap.getString("uid") ?: return Result.success(null)
            val publicSnap = db.collection("publicUsers").document(targetUid).get().await()
            val publicUser = publicSnap.toObject(
                PublicUser::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )
            Result.success(publicUser)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, handlePath)
            Result.failure(e)
        }
    }

    suspend fun saveContact(target: PublicUser): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/contacts/${target.uid}"
        return try {
            val uid = requireUserId()
            require(target.uid.isNotBlank() && target.uid != uid) { "অবৈধ পরিচিতজন।" }
            val ref = db.collection("users").document(uid).collection("contacts").document(target.uid)
            path = ref.path
            val existing = ref.get().await()
            if (existing.exists()) {
                ref.update(
                    mapOf(
                        "displayName" to target.displayName.take(60),
                        "handle" to target.handle.take(32),
                        "avatarUrl" to target.avatarUrl.take(500),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            } else {
                val payload = mapOf(
                    "contactUid" to target.uid,
                    "displayName" to target.displayName.take(60).ifBlank { target.handle },
                    "handle" to target.handle.take(32),
                    "avatarUrl" to target.avatarUrl.take(500).ifBlank { null },
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                ).filterValues { it != null } as Map<String, Any>
                ref.set(payload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun updateContactPhone(contactUid: String, phoneRaw: String): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/contacts/$contactUid"
        return try {
            val uid = requireUserId()
            val cleanPhone = if (phoneRaw.isBlank()) {
                ""
            } else {
                val normalized = PhoneUtils.normalize(phoneRaw)
                require(PhoneUtils.isValid(normalized)) {
                    "সঠিক মোবাইল নম্বর লিখুন (কমপক্ষে ৬টি সংখ্যা)।"
                }
                normalized
            }
            val ref = db.collection("users").document(uid).collection("contacts").document(contactUid)
            path = ref.path
            ref.update(
                mapOf(
                    "phoneNumber" to cleanPhone,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun removeContact(contactUid: String): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/contacts/$contactUid"
        return try {
            val uid = requireUserId()
            val ref = db.collection("users").document(uid).collection("contacts").document(contactUid)
            path = ref.path
            ref.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- Conversations ---

    fun observeConversations(userId: String): Flow<List<Conversation>> = flow {
        val path = "conversations"
        emitAll(
            db.collection("conversations")
                .whereArrayContains("memberUids", userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Conversation::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedWith(
                        compareByDescending<Conversation> { it.pinnedFor(userId) }
                            .thenByDescending { it.lastMessageAt ?: it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                    )
                }
                .logFirestoreErrors(userId, OperationType.LIST, path)
        )
    }

    suspend fun openOrCreateSavedConversation(myProfile: PrivateUser): Result<String> {
        val uid = myProfile.uid.ifBlank { auth.currentUser?.uid ?: "unauthenticated" }
        val convId = HandleUtils.savedConversationId(uid)
        val path = "conversations/$convId"
        return try {
            val activeUid = requireUserId()
            check(activeUid == uid) { "Signed-in user mismatch." }
            val ref = db.collection("conversations").document(convId)
            val snap = ref.get().await()
            if (!snap.exists()) {
                val avatars = if (myProfile.avatarUrl.isNotBlank()) {
                    mapOf(activeUid to myProfile.avatarUrl.take(500))
                } else null
                val payload = mapOf(
                    "memberUids" to listOf(activeUid),
                    "memberNames" to mapOf(activeUid to "সংরক্ষিত নোট"),
                    "memberHandles" to mapOf(activeUid to myProfile.handle),
                    "memberAvatars" to avatars,
                    "kind" to ConversationKind.SAVED.wireValue,
                    "lastMessageText" to "",
                    "lastMessageSenderId" to "",
                    "lastMessageAt" to FieldValue.serverTimestamp(),
                    "createdBy" to activeUid,
                    "unreadBy" to emptyList<String>(),
                    "pinnedBy" to listOf(activeUid),
                    "mutedBy" to emptyList<String>(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                ).filterValues { it != null } as Map<String, Any>
                ref.set(payload).await()
            }
            Result.success(convId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun openOrCreateDirectConversation(
        myProfile: PrivateUser,
        target: PublicUser,
    ): Result<String> {
        if (target.uid == myProfile.uid) {
            return openOrCreateSavedConversation(myProfile)
        }
        val convId = HandleUtils.directConversationId(myProfile.uid, target.uid)
        val path = "conversations/$convId"
        return try {
            val activeUid = requireUserId()
            check(activeUid == myProfile.uid) { "Signed-in user mismatch." }
            val ref = db.collection("conversations").document(convId)
            val snap = ref.get().await()
            if (!snap.exists()) {
                val avatars = buildMap {
                    if (myProfile.avatarUrl.isNotBlank()) put(activeUid, myProfile.avatarUrl.take(500))
                    if (target.avatarUrl.isNotBlank()) put(target.uid, target.avatarUrl.take(500))
                }.takeIf { it.isNotEmpty() }

                val payload = mapOf(
                    "memberUids" to listOf(activeUid, target.uid).sorted(),
                    "memberNames" to mapOf(
                        activeUid to myProfile.displayName.take(60),
                        target.uid to target.displayName.take(60),
                    ),
                    "memberHandles" to mapOf(
                        activeUid to myProfile.handle.take(32),
                        target.uid to target.handle.take(32),
                    ),
                    "memberAvatars" to avatars,
                    "kind" to ConversationKind.DIRECT.wireValue,
                    "lastMessageText" to "",
                    "lastMessageSenderId" to "",
                    "lastMessageAt" to FieldValue.serverTimestamp(),
                    "createdBy" to activeUid,
                    "unreadBy" to emptyList<String>(),
                    "pinnedBy" to emptyList<String>(),
                    "mutedBy" to emptyList<String>(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                ).filterValues { it != null } as Map<String, Any>
                ref.set(payload).await()
            }
            // Save target into personal contacts automatically if new
            saveContact(target)
            Result.success(convId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun markConversationRead(conversation: Conversation): Result<Unit> {
        val path = "conversations/${conversation.id}"
        return try {
            val uid = requireUserId()
            if (!conversation.unreadBy.contains(uid)) return Result.success(Unit)
            val updatedUnread = conversation.unreadBy.filterNot { it == uid }
            db.collection("conversations").document(conversation.id)
                .update(
                    mapOf(
                        "unreadBy" to updatedUnread,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun togglePin(conversation: Conversation): Result<Unit> {
        val path = "conversations/${conversation.id}"
        return try {
            val uid = requireUserId()
            val updated = if (conversation.pinnedBy.contains(uid)) {
                conversation.pinnedBy.filterNot { it == uid }
            } else {
                (conversation.pinnedBy + uid).distinct().take(2)
            }
            db.collection("conversations").document(conversation.id)
                .update(
                    mapOf(
                        "pinnedBy" to updated,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun toggleMute(conversation: Conversation): Result<Unit> {
        val path = "conversations/${conversation.id}"
        return try {
            val uid = requireUserId()
            val updated = if (conversation.mutedBy.contains(uid)) {
                conversation.mutedBy.filterNot { it == uid }
            } else {
                (conversation.mutedBy + uid).distinct().take(2)
            }
            db.collection("conversations").document(conversation.id)
                .update(
                    mapOf(
                        "mutedBy" to updated,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteSavedConversation(conversationId: String): Result<Unit> {
        val path = "conversations/$conversationId"
        return try {
            requireUserId()
            db.collection("conversations").document(conversationId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- Messages ---

    fun observeMessages(conversationId: String, userId: String): Flow<List<Message>> = flow {
        val path = "conversations/$conversationId/messages"
        emitAll(
            db.collection("conversations").document(conversationId)
                .collection("messages")
                .whereArrayContains("memberUids", userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Message::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.createdAt ?: Timestamp(0, 0) }
                }
                .logFirestoreErrors(userId, OperationType.LIST, path)
        )
    }

    suspend fun sendMessage(
        conversation: Conversation,
        text: String,
        replyTo: Message? = null,
        myDisplayName: String = "",
    ): Result<Unit> {
        val convId = conversation.id
        val path = "conversations/$convId/messages"
        return try {
            val uid = requireUserId()
            val cleanText = text.trim()
            require(cleanText.isNotEmpty() && cleanText.length <= 2000) {
                "বার্তা ১ থেকে ২০০০ অক্ষরের মধ্যে হতে হবে।"
            }
            val msgType = if (conversation.resolvedKind() == ConversationKind.SAVED) {
                MessageType.NOTE.wireValue
            } else {
                MessageType.TEXT.wireValue
            }

            val replySenderName = replyTo?.let { msg ->
                if (msg.senderId == uid) myDisplayName.ifBlank { "আপনি" }
                else conversation.memberNames[msg.senderId].orEmpty().ifBlank { "সদস্য" }
            }

            val msgRef = db.collection("conversations").document(convId)
                .collection("messages").document()
            val msgPayload = mapOf(
                "conversationId" to convId,
                "senderId" to uid,
                "memberUids" to conversation.memberUids,
                "text" to cleanText,
                "replyToText" to replyTo?.text?.take(200)?.ifBlank { null },
                "replyToSenderName" to replySenderName?.take(60)?.ifBlank { null },
                "messageType" to msgType,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            ).filterValues { it != null } as Map<String, Any>

            val otherMembers = conversation.memberUids.filterNot { it == uid }
            val convUpdates = mapOf(
                "lastMessageText" to cleanText.take(300),
                "lastMessageSenderId" to uid,
                "lastMessageAt" to FieldValue.serverTimestamp(),
                "unreadBy" to otherMembers,
                "updatedAt" to FieldValue.serverTimestamp(),
            )

            val batch = db.batch()
            batch.set(msgRef, msgPayload)
            batch.update(db.collection("conversations").document(convId), convUpdates)
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun editMessage(conversationId: String, messageId: String, newText: String): Result<Unit> {
        val path = "conversations/$conversationId/messages/$messageId"
        return try {
            requireUserId()
            val cleanText = newText.trim()
            require(cleanText.isNotEmpty() && cleanText.length <= 2000) {
                "বার্তা ১ থেকে ২০০০ অক্ষরের মধ্যে হতে হবে।"
            }
            db.collection("conversations").document(conversationId)
                .collection("messages").document(messageId)
                .update(
                    mapOf(
                        "text" to cleanText,
                        "edited" to true,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun toggleReaction(conversationId: String, message: Message, emoji: String): Result<Unit> {
        val path = "conversations/$conversationId/messages/${message.id}"
        return try {
            requireUserId()
            val nextReaction = if (message.reaction == emoji) "" else emoji.take(16)
            db.collection("conversations").document(conversationId)
                .collection("messages").document(message.id)
                .update(
                    mapOf(
                        "reaction" to nextReaction,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteMessage(conversationId: String, messageId: String): Result<Unit> {
        val path = "conversations/$conversationId/messages/$messageId"
        return try {
            requireUserId()
            db.collection("conversations").document(conversationId)
                .collection("messages").document(messageId)
                .delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- Calls & Signaling ---

    fun observeCallLogs(userId: String): Flow<List<UserCallLog>> = flow {
        val path = "users/$userId/calls"
        emitAll(
            db.collection("users").document(userId).collection("calls")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        UserCallLog::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .logFirestoreErrors(userId, OperationType.LIST, path)
        )
    }

    suspend fun recordCallLog(
        peerUid: String = "",
        peerName: String,
        peerHandle: String = "",
        phoneNumber: String = "",
        conversationId: String = "",
        callType: CallType,
        direction: CallDirection,
        status: CallLogStatus,
        durationSeconds: Int = 0,
    ): Result<String> {
        val uid = auth.currentUser?.uid ?: "unauthenticated"
        val path = "users/$uid/calls"
        return try {
            val activeUid = requireUserId()
            val ref = db.collection("users").document(activeUid).collection("calls").document()
            val cleanName = peerName.trim().take(60).ifBlank { phoneNumber.ifBlank { "অজানা" } }
            val payload = mapOf(
                "peerUid" to peerUid.take(128).ifBlank { null },
                "peerName" to cleanName,
                "peerHandle" to peerHandle.take(32).ifBlank { null },
                "phoneNumber" to PhoneUtils.normalize(phoneNumber).ifBlank { null },
                "conversationId" to conversationId.take(128).ifBlank { null },
                "callType" to callType.wireValue,
                "direction" to direction.wireValue,
                "status" to status.wireValue,
                "durationSeconds" to durationSeconds.coerceIn(0, 86400),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            ).filterValues { it != null } as Map<String, Any>
            ref.set(payload).await()
            Result.success(ref.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateCallLog(
        logId: String,
        status: CallLogStatus,
        durationSeconds: Int,
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: "unauthenticated"
        val path = "users/$uid/calls/$logId"
        return try {
            val activeUid = requireUserId()
            db.collection("users").document(activeUid).collection("calls").document(logId)
                .update(
                    mapOf(
                        "status" to status.wireValue,
                        "durationSeconds" to durationSeconds.coerceIn(0, 86400),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteCallLog(logId: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: "unauthenticated"
        val path = "users/$uid/calls/$logId"
        return try {
            val activeUid = requireUserId()
            db.collection("users").document(activeUid).collection("calls").document(logId)
                .delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun startCallSignal(
        conversation: Conversation,
        myProfile: PrivateUser,
        callType: CallType,
        peerPhoneNumber: String = "",
    ): Result<Pair<CallSignal, String>> {
        val convId = conversation.id
        val path = "conversations/$convId/calls"
        return try {
            val activeUid = requireUserId()
            val calleeId = conversation.otherMemberUid(activeUid)
            require(calleeId != activeUid && conversation.memberUids.contains(calleeId)) {
                "এই চ্যাটে কল করা যাবে না।"
            }
            val safeCallType = if (callType == CallType.VIDEO) CallType.VIDEO else CallType.AUDIO
            val signalRef = db.collection("conversations").document(convId)
                .collection("calls").document()
            val callerName = myProfile.displayName.trim().take(60).ifBlank { "মামুন ব্যবহারকারী" }

            val signalPayload = mapOf(
                "conversationId" to convId,
                "memberUids" to conversation.memberUids,
                "callerId" to activeUid,
                "callerName" to callerName,
                "callerAvatar" to myProfile.avatarUrl.take(500).ifBlank { null },
                "calleeId" to calleeId,
                "callType" to safeCallType.wireValue,
                "status" to CallSignalStatus.RINGING.wireValue,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            ).filterValues { it != null } as Map<String, Any>

            val callEventText = if (safeCallType == CallType.VIDEO) {
                "ভিডিও কল শুরু হয়েছে"
            } else {
                "ভয়েস কল শুরু হয়েছে"
            }
            val msgRef = db.collection("conversations").document(convId)
                .collection("messages").document()
            val msgPayload = mapOf(
                "conversationId" to convId,
                "senderId" to activeUid,
                "memberUids" to conversation.memberUids,
                "text" to callEventText,
                "messageType" to MessageType.CALL.wireValue,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )

            val otherMembers = conversation.memberUids.filterNot { it == activeUid }
            val convUpdates = mapOf(
                "lastMessageText" to callEventText,
                "lastMessageSenderId" to activeUid,
                "lastMessageAt" to FieldValue.serverTimestamp(),
                "unreadBy" to otherMembers,
                "updatedAt" to FieldValue.serverTimestamp(),
            )

            val peerName = conversation.memberNames[calleeId].orEmpty()
                .ifBlank { conversation.memberHandles[calleeId].orEmpty() }
                .ifBlank { "অজানা" }
            val logRef = db.collection("users").document(activeUid).collection("calls").document()
            val logPayload = mapOf(
                "peerUid" to calleeId,
                "peerName" to peerName.take(60),
                "peerHandle" to conversation.memberHandles[calleeId].orEmpty().take(32).ifBlank { null },
                "phoneNumber" to PhoneUtils.normalize(peerPhoneNumber).ifBlank { null },
                "conversationId" to convId,
                "callType" to safeCallType.wireValue,
                "direction" to CallDirection.OUTGOING.wireValue,
                "status" to CallLogStatus.RINGING.wireValue,
                "durationSeconds" to 0,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            ).filterValues { it != null } as Map<String, Any>

            val batch = db.batch()
            batch.set(signalRef, signalPayload)
            batch.set(msgRef, msgPayload)
            batch.update(db.collection("conversations").document(convId), convUpdates)
            batch.set(logRef, logPayload)
            batch.commit().await()

            val createdSignal = CallSignal(
                id = signalRef.id,
                conversationId = convId,
                memberUids = conversation.memberUids,
                callerId = activeUid,
                callerName = callerName,
                callerAvatar = myProfile.avatarUrl.take(500),
                calleeId = calleeId,
                callType = safeCallType.wireValue,
                status = CallSignalStatus.RINGING.wireValue,
            )
            Result.success(createdSignal to logRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    fun observeConversationCalls(conversationId: String, userId: String): Flow<List<CallSignal>> = flow {
        val path = "conversations/$conversationId/calls"
        emitAll(
            db.collection("conversations").document(conversationId)
                .collection("calls")
                .whereArrayContains("memberUids", userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        CallSignal::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .logFirestoreErrors(userId, OperationType.LIST, path)
        )
    }

    fun observeCallSignal(
        conversationId: String,
        signalId: String,
        userId: String,
    ): Flow<CallSignal?> = flow {
        val path = "conversations/$conversationId/calls/$signalId"
        emitAll(
            db.collection("conversations").document(conversationId)
                .collection("calls").document(signalId)
                .snapshots()
                .map { snapshot ->
                    if (!snapshot.exists()) null
                    else snapshot.toObject(
                        CallSignal::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .logFirestoreErrors(userId, OperationType.GET, path)
        )
    }

    suspend fun updateCallSignalStatus(
        conversationId: String,
        signalId: String,
        newStatus: CallSignalStatus,
    ): Result<Unit> {
        val path = "conversations/$conversationId/calls/$signalId"
        return try {
            requireUserId()
            db.collection("conversations").document(conversationId)
                .collection("calls").document(signalId)
                .update(
                    mapOf(
                        "status" to newStatus.wireValue,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // --- FCM Device Tokens ---

    suspend fun saveDeviceToken(fcmToken: String, deviceId: String = DEFAULT_DEVICE_ID): Result<Unit> {
        val cleanToken = fcmToken.trim()
        if (cleanToken.length !in 10..512) {
            return Result.failure(IllegalArgumentException("Invalid FCM token length"))
        }
        val uid = auth.currentUser?.uid ?: "unauthenticated"
        val path = "users/$uid/devices/$deviceId"
        return try {
            val activeUid = requireUserId()
            val ref = db.collection("users").document(activeUid)
                .collection("devices").document(deviceId)
            val snap = ref.get().await()
            if (snap.exists()) {
                ref.update(
                    mapOf(
                        "fcmToken" to cleanToken,
                        "platform" to "android",
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            } else {
                ref.set(
                    mapOf(
                        "fcmToken" to cleanToken,
                        "platform" to "android",
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    // --- App Update Config (Read-only from /appConfig/latest) ---

    suspend fun fetchAppUpdateConfig(): Result<AppUpdateInfo?> {
        val path = "$COLLECTION_APP_CONFIG/$DOC_APP_CONFIG_LATEST"
        return try {
            requireUserId()
            val snap = db.collection(COLLECTION_APP_CONFIG)
                .document(DOC_APP_CONFIG_LATEST)
                .get()
                .await()
            if (!snap.exists()) {
                return Result.success(null)
            }
            val latestCode = (snap.getLong("latestVersionCode") ?: 0L).toInt()
            val latestName = snap.getString("latestVersionName")?.trim().orEmpty()
            if (latestCode <= 0 || latestName.isBlank()) {
                return Result.success(null)
            }
            val minCode = (snap.getLong("minSupportedVersionCode") ?: 0L).toInt().coerceAtLeast(0)
            val downloadUrl = snap.getString("downloadUrl")?.trim().orEmpty()
            val releaseNotes = snap.getString("releaseNotes")?.trim().orEmpty()
            Result.success(
                AppUpdateInfo(
                    latestVersionCode = latestCode,
                    latestVersionName = latestName,
                    minSupportedVersionCode = minCode,
                    downloadUrl = downloadUrl,
                    releaseNotes = releaseNotes,
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    private companion object {
        const val DEFAULT_DEVICE_ID = "android_primary"
        const val COLLECTION_APP_CONFIG = "appConfig"
        const val DOC_APP_CONFIG_LATEST = "latest"
    }
}

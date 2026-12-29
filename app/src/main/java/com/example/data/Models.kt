package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class PrivateUser(
    @DocumentId val id: String = "",
    val uid: String = "",
    val displayName: String = "",
    val email: String = "",
    val handle: String = "",
    val avatarUrl: String = "",
    val bio: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class PublicUser(
    @DocumentId val id: String = "",
    val uid: String = "",
    val displayName: String = "",
    val handle: String = "",
    val avatarUrl: String = "",
    val bio: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class UserHandle(
    @DocumentId val id: String = "",
    val uid: String = "",
    val displayName: String = "",
    val avatarUrl: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class Contact(
    @DocumentId val id: String = "",
    val contactUid: String = "",
    val displayName: String = "",
    val handle: String = "",
    val avatarUrl: String = "",
    val nickname: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

enum class ConversationKind(val wireValue: String) {
    DIRECT("direct"),
    SAVED("saved");

    companion object {
        fun fromWire(raw: String?): ConversationKind =
            entries.firstOrNull { it.wireValue == raw } ?: DIRECT
    }
}

@Keep
@IgnoreExtraProperties
data class Conversation(
    @DocumentId val id: String = "",
    val memberUids: List<String> = emptyList(),
    val memberNames: Map<String, String> = emptyMap(),
    val memberHandles: Map<String, String> = emptyMap(),
    val memberAvatars: Map<String, String> = emptyMap(),
    val kind: String = ConversationKind.DIRECT.wireValue,
    val lastMessageText: String = "",
    val lastMessageSenderId: String = "",
    @ServerTimestamp val lastMessageAt: Timestamp? = null,
    val createdBy: String = "",
    val unreadBy: List<String> = emptyList(),
    val pinnedBy: List<String> = emptyList(),
    val mutedBy: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    fun resolvedKind(): ConversationKind = ConversationKind.fromWire(kind)

    fun otherMemberUid(currentUserId: String): String =
        memberUids.firstOrNull { it != currentUserId } ?: currentUserId

    fun displayTitle(currentUserId: String, savedNotesLabel: String): String {
        if (resolvedKind() == ConversationKind.SAVED) return savedNotesLabel
        val otherUid = otherMemberUid(currentUserId)
        return memberNames[otherUid].orEmpty().ifBlank { memberHandles[otherUid].orEmpty() }.ifBlank { "অজানা" }
    }

    fun displayHandle(currentUserId: String): String {
        if (resolvedKind() == ConversationKind.SAVED) return memberHandles[currentUserId].orEmpty()
        val otherUid = otherMemberUid(currentUserId)
        return memberHandles[otherUid].orEmpty()
    }

    fun displayAvatar(currentUserId: String): String {
        val otherUid = otherMemberUid(currentUserId)
        return memberAvatars[otherUid].orEmpty()
    }

    fun hasUnreadFor(currentUserId: String): Boolean = unreadBy.contains(currentUserId)
    fun pinnedFor(currentUserId: String): Boolean = pinnedBy.contains(currentUserId)
    fun mutedFor(currentUserId: String): Boolean = mutedBy.contains(currentUserId)
}

enum class MessageType(val wireValue: String) {
    TEXT("text"),
    NOTE("note");

    companion object {
        fun fromWire(raw: String?): MessageType =
            entries.firstOrNull { it.wireValue == raw } ?: TEXT
    }
}

@Keep
@IgnoreExtraProperties
data class Message(
    @DocumentId val id: String = "",
    val conversationId: String = "",
    val senderId: String = "",
    val memberUids: List<String> = emptyList(),
    val text: String = "",
    val replyToText: String = "",
    val replyToSenderName: String = "",
    val reaction: String = "",
    val messageType: String = MessageType.TEXT.wireValue,
    val edited: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

object HandleUtils {
    private val handleRegex = Regex("^[a-z0-9._-]{3,32}$")
    private val stripRegex = Regex("[^a-z0-9._-]")

    fun normalize(raw: String): String =
        raw.trim().removePrefix("@").lowercase().replace(stripRegex, "").take(32)

    fun isValid(raw: String): Boolean = handleRegex.matches(raw)

    fun generateDefaultHandle(email: String?, displayName: String?, uid: String): String {
        val suffix = uid.lowercase().replace(Regex("[^a-z0-9]"), "").take(4).padEnd(4, 'x')
        val baseCandidate = (email?.substringBefore('@') ?: displayName ?: "user")
            .lowercase()
            .replace(stripRegex, "")
            .take(18)
        val prefix = if (baseCandidate.length >= 2) baseCandidate else "kotha"
        return "$prefix.$suffix".take(32)
    }

    fun directConversationId(uidA: String, uidB: String): String =
        listOf(uidA, uidB).sorted().joinToString("_")

    fun savedConversationId(uid: String): String = "saved_$uid"
}

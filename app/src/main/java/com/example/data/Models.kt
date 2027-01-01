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
    val phoneNumber: String = "",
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
    val phoneNumber: String = "",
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
    NOTE("note"),
    CALL("call");

    companion object {
        fun fromWire(raw: String?): MessageType =
            entries.firstOrNull { it.wireValue == raw } ?: TEXT
    }
}

enum class CallType(val wireValue: String) {
    AUDIO("audio"),
    VIDEO("video"),
    DIALER("dialer");

    companion object {
        fun fromWire(raw: String?): CallType =
            entries.firstOrNull { it.wireValue == raw } ?: AUDIO
    }
}

enum class CallDirection(val wireValue: String) {
    OUTGOING("outgoing"),
    INCOMING("incoming"),
    MISSED("missed");

    companion object {
        fun fromWire(raw: String?): CallDirection =
            entries.firstOrNull { it.wireValue == raw } ?: OUTGOING
    }
}

enum class CallLogStatus(val wireValue: String) {
    COMPLETED("completed"),
    MISSED("missed"),
    DECLINED("declined"),
    DIALED("dialed"),
    RINGING("ringing");

    companion object {
        fun fromWire(raw: String?): CallLogStatus =
            entries.firstOrNull { it.wireValue == raw } ?: COMPLETED
    }
}

enum class CallSignalStatus(val wireValue: String) {
    RINGING("ringing"),
    ANSWERED("answered"),
    DECLINED("declined"),
    ENDED("ended"),
    MISSED("missed");

    companion object {
        fun fromWire(raw: String?): CallSignalStatus =
            entries.firstOrNull { it.wireValue == raw } ?: ENDED
    }
}

@Keep
@IgnoreExtraProperties
data class UserCallLog(
    @DocumentId val id: String = "",
    val peerUid: String = "",
    val peerName: String = "",
    val peerHandle: String = "",
    val phoneNumber: String = "",
    val conversationId: String = "",
    val callType: String = CallType.AUDIO.wireValue,
    val direction: String = CallDirection.OUTGOING.wireValue,
    val status: String = CallLogStatus.COMPLETED.wireValue,
    val durationSeconds: Int = 0,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    fun resolvedCallType(): CallType = CallType.fromWire(callType)
    fun resolvedDirection(): CallDirection = CallDirection.fromWire(direction)
    fun resolvedStatus(): CallLogStatus = CallLogStatus.fromWire(status)
}

@Keep
@IgnoreExtraProperties
data class CallSignal(
    @DocumentId val id: String = "",
    val conversationId: String = "",
    val memberUids: List<String> = emptyList(),
    val callerId: String = "",
    val callerName: String = "",
    val callerAvatar: String = "",
    val calleeId: String = "",
    val callType: String = CallType.AUDIO.wireValue,
    val status: String = CallSignalStatus.RINGING.wireValue,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    fun resolvedCallType(): CallType = CallType.fromWire(callType)
    fun resolvedStatus(): CallSignalStatus = CallSignalStatus.fromWire(status)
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
        val suffix = if (uid.startsWith("phone_")) {
            val hash = java.security.MessageDigest.getInstance("SHA-256")
                .digest(uid.toByteArray(Charsets.UTF_8))
                .take(3)
                .joinToString("") { "%02x".format(it) }
            hash
        } else {
            uid.lowercase().replace(Regex("[^a-z0-9]"), "").take(4).padEnd(4, 'x')
        }
        val baseCandidate = (email?.substringBefore('@') ?: displayName ?: "mamun")
            .lowercase()
            .replace(stripRegex, "")
            .take(18)
        val prefix = if (baseCandidate.length >= 2) baseCandidate else "mamun"
        return "$prefix.$suffix".take(32)
    }

    fun directConversationId(uidA: String, uidB: String): String =
        listOf(uidA, uidB).sorted().joinToString("_")

    fun savedConversationId(uid: String): String = "saved_$uid"
}

object PhoneUtils {
    private val allowedCharsRegex = Regex("[^0-9+]")

    fun normalize(raw: String): String {
        val trimmed = raw.trim()
        val hasLeadingPlus = trimmed.startsWith("+")
        val digitsOnly = trimmed.replace(allowedCharsRegex, "").replace("+", "")
        val result = if (hasLeadingPlus) "+$digitsOnly" else digitsOnly
        return result.take(20)
    }

    fun isValid(raw: String): Boolean {
        val normalized = normalize(raw)
        val digits = normalized.replace("+", "")
        return digits.length in 6..19 && normalized.length <= 20
    }
}

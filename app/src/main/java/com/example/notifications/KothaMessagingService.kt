package com.example.notifications

import android.util.Log
import com.example.R
import com.example.data.MessagingRepository
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class KothaMessagingService : FirebaseMessagingService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        Log.d(TAG, "FCM token refreshed")
        val currentUser = Firebase.auth.currentUser ?: return
        serviceScope.launch {
            try {
                val databaseId = applicationContext.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                val repository = MessagingRepository(db)
                repository.saveDeviceToken(token)
                    .onFailure { Log.w(TAG, "Failed saving refreshed FCM token for ${currentUser.uid}", it) }
            } catch (e: Exception) {
                Log.w(TAG, "Error handling refreshed FCM token", e)
            }
        }
    }

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        super.onMessageReceived(remoteMessage)
        val data = remoteMessage.data
        val type = data["type"].orEmpty()
        val conversationId = data["conversationId"].orEmpty()

        when (type) {
            "call" -> {
                val signalId = data["signalId"].orEmpty().ifBlank { remoteMessage.messageId ?: "call" }
                val callerName = data["callerName"].orEmpty()
                    .ifBlank { remoteMessage.notification?.title.orEmpty() }
                val isVideo = data["callType"] == "video"
                NotificationHelper.showIncomingCallNotification(
                    context = applicationContext,
                    signalId = signalId,
                    conversationId = conversationId,
                    callerName = callerName,
                    isVideo = isVideo,
                )
            }
            else -> {
                val senderName = data["senderName"].orEmpty()
                    .ifBlank { remoteMessage.notification?.title.orEmpty() }
                    .ifBlank { applicationContext.getString(R.string.app_name) }
                val body = data["body"].orEmpty()
                    .ifBlank { data["text"].orEmpty() }
                    .ifBlank { remoteMessage.notification?.body.orEmpty() }
                if (body.isNotBlank()) {
                    NotificationHelper.showMessageNotification(
                        context = applicationContext,
                        conversationId = conversationId,
                        senderName = senderName,
                        messageText = body,
                    )
                }
            }
        }
    }

    private companion object {
        const val TAG = "KothaFCM"
    }
}

package com.example.rtc

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.TextureView
import com.example.BuildConfig
import io.agora.rtc2.ChannelMediaOptions
import io.agora.rtc2.Constants
import io.agora.rtc2.IRtcEngineEventHandler
import io.agora.rtc2.RtcEngine
import io.agora.rtc2.RtcEngineConfig
import io.agora.rtc2.video.VideoCanvas
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AgoraRtcState(
    val isConfigured: Boolean = AgoraCallManager.isAppIdConfigured(),
    val isJoined: Boolean = false,
    val remoteUid: Int? = null,
    val isMicMuted: Boolean = false,
    val isSpeakerOn: Boolean = false,
    val isCameraEnabled: Boolean = false,
    val errorCode: Int? = null,
    val errorMessage: String? = null,
    val remoteLeft: Boolean = false,
)

class AgoraCallManager(private val appContext: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var rtcEngine: RtcEngine? = null
    private var activeChannel: String? = null

    private val _state = MutableStateFlow(AgoraRtcState())
    val state: StateFlow<AgoraRtcState> = _state.asStateFlow()

    private val eventHandler = object : IRtcEngineEventHandler() {
        override fun onJoinChannelSuccess(channel: String?, uid: Int, elapsed: Int) {
            Log.d(TAG, "Joined Agora channel=$channel uid=$uid")
            mainHandler.post {
                _state.value = _state.value.copy(
                    isJoined = true,
                    errorCode = null,
                    errorMessage = null,
                )
            }
        }

        override fun onUserJoined(uid: Int, elapsed: Int) {
            Log.d(TAG, "Remote user joined uid=$uid")
            mainHandler.post {
                _state.value = _state.value.copy(
                    remoteUid = uid,
                    remoteLeft = false,
                )
            }
        }

        override fun onUserOffline(uid: Int, reason: Int) {
            Log.d(TAG, "Remote user offline uid=$uid reason=$reason")
            mainHandler.post {
                if (_state.value.remoteUid == uid) {
                    _state.value = _state.value.copy(
                        remoteUid = null,
                        remoteLeft = true,
                    )
                }
            }
        }

        override fun onError(err: Int) {
            val description = RtcEngine.getErrorDescription(err).orEmpty()
            Log.w(TAG, "Agora error=$err ($description)")
            mainHandler.post {
                _state.value = _state.value.copy(
                    errorCode = err,
                    errorMessage = description.ifBlank { "Error $err" },
                )
            }
        }
    }

    fun joinCall(conversationId: String, isVideoCall: Boolean) {
        val appId = BuildConfig.AGORA_APP_ID.trim()
        if (!isAppIdConfigured(appId)) {
            _state.value = AgoraRtcState(isConfigured = false)
            return
        }

        val channelName = channelNameForConversation(conversationId)
        if (activeChannel == channelName && rtcEngine != null) {
            return
        }

        leaveAndDestroy()

        try {
            val config = RtcEngineConfig().apply {
                mContext = appContext.applicationContext
                mAppId = appId
                mEventHandler = eventHandler
            }
            val engine = RtcEngine.create(config)
            rtcEngine = engine
            activeChannel = channelName

            engine.setChannelProfile(Constants.CHANNEL_PROFILE_COMMUNICATION)
            engine.enableAudio()
            if (isVideoCall) {
                engine.enableVideo()
                engine.startPreview()
            } else {
                engine.disableVideo()
            }
            engine.setEnableSpeakerphone(isVideoCall)

            _state.value = AgoraRtcState(
                isConfigured = true,
                isJoined = false,
                remoteUid = null,
                isMicMuted = false,
                isSpeakerOn = isVideoCall,
                isCameraEnabled = isVideoCall,
            )

            val options = ChannelMediaOptions().apply {
                channelProfile = Constants.CHANNEL_PROFILE_COMMUNICATION
                clientRoleType = Constants.CLIENT_ROLE_BROADCASTER
                autoSubscribeAudio = true
                autoSubscribeVideo = isVideoCall
                publishMicrophoneTrack = true
                publishCameraTrack = isVideoCall
            }

            val result = engine.joinChannel(null, channelName, 0, options)
            if (result != 0) {
                val desc = RtcEngine.getErrorDescription(kotlin.math.abs(result)).orEmpty()
                _state.value = _state.value.copy(
                    errorCode = result,
                    errorMessage = desc.ifBlank { "Error $result" },
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize Agora RtcEngine", e)
            _state.value = _state.value.copy(
                errorMessage = e.localizedMessage ?: "Agora initialization failed",
            )
        }
    }

    fun attachLocalVideo(view: TextureView) {
        val engine = rtcEngine ?: return
        try {
            engine.setupLocalVideo(VideoCanvas(view, VideoCanvas.RENDER_MODE_HIDDEN, 0))
            engine.startPreview()
        } catch (e: Exception) {
            Log.w(TAG, "Failed attaching local video", e)
        }
    }

    fun attachRemoteVideo(view: TextureView, remoteUid: Int) {
        val engine = rtcEngine ?: return
        try {
            engine.setupRemoteVideo(VideoCanvas(view, VideoCanvas.RENDER_MODE_HIDDEN, remoteUid))
        } catch (e: Exception) {
            Log.w(TAG, "Failed attaching remote video uid=$remoteUid", e)
        }
    }

    fun toggleMuteMic() {
        val engine = rtcEngine ?: return
        val nextMuted = !_state.value.isMicMuted
        engine.muteLocalAudioStream(nextMuted)
        _state.value = _state.value.copy(isMicMuted = nextMuted)
    }

    fun toggleSpeakerphone() {
        val engine = rtcEngine ?: return
        val nextSpeaker = !_state.value.isSpeakerOn
        engine.setEnableSpeakerphone(nextSpeaker)
        _state.value = _state.value.copy(isSpeakerOn = nextSpeaker)
    }

    fun toggleCamera() {
        val engine = rtcEngine ?: return
        val nextEnabled = !_state.value.isCameraEnabled
        engine.muteLocalVideoStream(!nextEnabled)
        engine.enableLocalVideo(nextEnabled)
        if (nextEnabled) {
            engine.startPreview()
        } else {
            engine.stopPreview()
        }
        _state.value = _state.value.copy(isCameraEnabled = nextEnabled)
    }

    fun switchCamera() {
        rtcEngine?.switchCamera()
    }

    fun leaveAndDestroy() {
        val engine = rtcEngine
        rtcEngine = null
        activeChannel = null
        if (engine != null) {
            try {
                engine.stopPreview()
                engine.leaveChannel()
                RtcEngine.destroy()
            } catch (e: Exception) {
                Log.w(TAG, "Error tearing down Agora RtcEngine", e)
            }
        }
        _state.value = AgoraRtcState(isConfigured = isAppIdConfigured())
    }

    companion object {
        private const val TAG = "AgoraCallMgr"
        private const val PLACEHOLDER_APP_ID = "YOUR_AGORA_APP_ID_HERE"

        fun isAppIdConfigured(appId: String = BuildConfig.AGORA_APP_ID.trim()): Boolean =
            appId.isNotBlank() && appId != PLACEHOLDER_APP_ID

        fun channelNameForConversation(conversationId: String): String =
            "mamun_${conversationId.replace(Regex("[^a-zA-Z0-9_-]"), "_")}".take(64)
    }
}

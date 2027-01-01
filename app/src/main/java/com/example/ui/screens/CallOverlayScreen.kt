package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.CallDirection
import com.example.data.CallSignalStatus
import com.example.data.CallType
import com.example.data.PhoneUtils
import com.example.rtc.AgoraCallManager
import com.example.ui.CallSession
import com.example.ui.components.UserAvatar
import com.example.ui.components.launchSystemDialer
import kotlinx.coroutines.delay

@Composable
fun CallOverlayScreen(
    session: CallSession,
    onAnswer: () -> Unit,
    onDecline: () -> Unit,
    onEnd: () -> Unit,
    onDialerLaunched: (phoneNumber: String) -> Unit,
    onSavePeerPhone: (contactUid: String, phoneNumber: String) -> Unit,
) {
    val context = LocalContext.current
    val isVideoCall = session.callType == CallType.VIDEO
    val isIncomingRinging = session.direction == CallDirection.INCOMING &&
        session.status == CallSignalStatus.RINGING
    val isAnswered = session.status == CallSignalStatus.ANSWERED

    val agoraManager = remember(context.applicationContext) {
        AgoraCallManager(context.applicationContext)
    }
    val rtcState by agoraManager.state.collectAsStateWithLifecycle()

    val requiredPermissions = remember(isVideoCall) {
        if (isVideoCall) {
            arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
        } else {
            arrayOf(Manifest.permission.RECORD_AUDIO)
        }
    }

    var permissionsGranted by remember(requiredPermissions) {
        mutableStateOf(
            requiredPermissions.all { perm ->
                ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
            }
        )
    }
    var permissionDeniedExplicitly by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val allGranted = requiredPermissions.all { grants[it] == true }
        permissionsGranted = allGranted
        permissionDeniedExplicitly = !allGranted
    }

    // Request permissions when call is answered (or outgoing call starts) if Agora is configured
    LaunchedEffect(isAnswered, rtcState.isConfigured, permissionsGranted) {
        if (isAnswered && rtcState.isConfigured && !permissionsGranted && !permissionDeniedExplicitly) {
            permissionLauncher.launch(requiredPermissions)
        }
    }

    // Join Agora channel once call is answered and permissions are granted
    LaunchedEffect(isAnswered, permissionsGranted, session.conversationId, isVideoCall) {
        if (isAnswered && permissionsGranted && rtcState.isConfigured) {
            agoraManager.joinCall(session.conversationId, isVideoCall)
        }
    }

    DisposableEffect(agoraManager, session.signalId) {
        onDispose {
            agoraManager.leaveAndDestroy()
        }
    }

    BackHandler {
        agoraManager.leaveAndDestroy()
        if (isIncomingRinging) onDecline() else onEnd()
    }

    var elapsedSeconds by remember(session.answeredAtMillis) { mutableLongStateOf(0L) }
    LaunchedEffect(session.status, session.answeredAtMillis) {
        val start = session.answeredAtMillis
        if (session.status == CallSignalStatus.ANSWERED && start != null) {
            while (true) {
                elapsedSeconds = ((System.currentTimeMillis() - start) / 1000L).coerceAtLeast(0L)
                delay(1000L)
            }
        }
    }

    var showPhonePrompt by remember { mutableStateOf(false) }

    val pulse = rememberInfiniteTransition(label = "call_pulse")
    val ringScale by pulse.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.32f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "ring_scale",
    )

    val statusText = when (session.status) {
        CallSignalStatus.RINGING -> if (session.direction == CallDirection.INCOMING) {
            stringResource(R.string.incoming_call)
        } else {
            stringResource(R.string.call_ringing)
        }
        CallSignalStatus.ANSWERED -> {
            val mins = elapsedSeconds / 60
            val secs = elapsedSeconds % 60
            val timer = "$mins:${secs.toString().padStart(2, '0')}"
            when {
                !rtcState.isConfigured -> "${stringResource(R.string.call_answered)} • $timer"
                rtcState.remoteLeft -> stringResource(R.string.rtc_peer_left)
                rtcState.remoteUid != null -> "${stringResource(R.string.rtc_connected)} • $timer"
                rtcState.isJoined -> "${stringResource(R.string.rtc_waiting_peer)} • $timer"
                else -> stringResource(R.string.rtc_connecting)
            }
        }
        CallSignalStatus.DECLINED -> stringResource(R.string.call_declined)
        CallSignalStatus.MISSED -> stringResource(R.string.call_missed)
        CallSignalStatus.ENDED -> stringResource(R.string.call_ended)
    }

    val callTypeLabel = stringResource(
        if (isVideoCall) R.string.video_call else R.string.voice_call
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF072B29),
                        Color(0xFF0C3E3A),
                        Color(0xFF061E1D),
                    )
                )
            ),
    ) {
        // Full-screen remote video canvas during active video call
        val remoteUid = rtcState.remoteUid
        if (isVideoCall && isAnswered && rtcState.isJoined && remoteUid != null) {
            AndroidView(
                factory = { ctx ->
                    TextureView(ctx).also { view ->
                        agoraManager.attachRemoteVideo(view, remoteUid)
                    }
                },
                update = { view ->
                    agoraManager.attachRemoteVideo(view, remoteUid)
                },
                modifier = Modifier.fillMaxSize(),
            )
            // Subtle dark scrim so controls stay legible over video
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.45f),
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.55f),
                            )
                        )
                    )
            )
        }

        // Foreground UI controls
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 24.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Top badge + optional local video PiP
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Surface(
                    color = Color.Black.copy(alpha = 0.32f),
                    shape = RoundedCornerShape(20.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = if (isVideoCall) Icons.Rounded.Videocam else Icons.Rounded.Call,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = callTypeLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White,
                        )
                    }
                }

                if (isVideoCall && isAnswered && rtcState.isJoined && rtcState.isCameraEnabled && permissionsGranted) {
                    Box(
                        modifier = Modifier
                            .size(width = 96.dp, height = 132.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .border(1.5.dp, Color.White.copy(alpha = 0.6f), RoundedCornerShape(16.dp)),
                    ) {
                        AndroidView(
                            factory = { ctx ->
                                TextureView(ctx).also { view ->
                                    agoraManager.attachLocalVideo(view)
                                }
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }

            // Center peer avatar & status (hidden behind full remote video when connected)
            val showingRemoteVideo = isVideoCall && isAnswered && rtcState.isJoined && remoteUid != null
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (!showingRemoteVideo) {
                    Box(contentAlignment = Alignment.Center) {
                        if (session.status == CallSignalStatus.RINGING) {
                            Box(
                                modifier = Modifier
                                    .size(144.dp)
                                    .scale(ringScale)
                                    .background(Color(0xFF2AA198).copy(alpha = 0.24f), CircleShape),
                            )
                        }
                        UserAvatar(
                            name = session.peerName,
                            avatarUrl = session.peerAvatar,
                            size = 118.dp,
                            showBorder = true,
                        )
                    }
                    Spacer(Modifier.height(24.dp))
                }
                Text(
                    text = session.peerName,
                    style = MaterialTheme.typography.headlineMedium,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
                if (session.peerHandle.isNotBlank() && !showingRemoteVideo) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "@${session.peerHandle}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.72f),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color(0xFF8BE2D8),
                    textAlign = TextAlign.Center,
                )

                // Honest diagnostic / permission notices
                if (!rtcState.isConfigured) {
                    Spacer(Modifier.height(16.dp))
                    Surface(
                        color = Color.White.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(R.string.rtc_missing_app_id),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.9f),
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                } else if (isAnswered && !permissionsGranted) {
                    Spacer(Modifier.height(16.dp))
                    Surface(
                        color = Color(0xFF7A2E1D).copy(alpha = 0.85f),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.rtc_permission_denied),
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White,
                                textAlign = TextAlign.Center,
                            )
                            Button(
                                onClick = {
                                    permissionDeniedExplicitly = false
                                    permissionLauncher.launch(requiredPermissions)
                                },
                                modifier = Modifier.testTag("call_grant_permission_button"),
                            ) {
                                Text(stringResource(R.string.rtc_grant_permission))
                            }
                        }
                    }
                } else if (!rtcState.errorMessage.isNullOrBlank()) {
                    Spacer(Modifier.height(14.dp))
                    Surface(
                        color = Color(0xFF7A2E1D).copy(alpha = 0.85f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "${stringResource(R.string.rtc_error_prefix)}${rtcState.errorMessage}",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        )
                    }
                }
            }

            // Bottom action controls
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Live Agora media controls when connected
                if (isAnswered && rtcState.isJoined) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RtcControlButton(
                            icon = if (rtcState.isMicMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                            label = stringResource(if (rtcState.isMicMuted) R.string.unmute_mic else R.string.mute_mic),
                            active = rtcState.isMicMuted,
                            tag = "rtc_mute_button",
                            onClick = { agoraManager.toggleMuteMic() },
                        )
                        RtcControlButton(
                            icon = if (rtcState.isSpeakerOn) Icons.AutoMirrored.Rounded.VolumeUp else Icons.Rounded.Hearing,
                            label = stringResource(if (rtcState.isSpeakerOn) R.string.speaker_on else R.string.speaker_off),
                            active = rtcState.isSpeakerOn,
                            tag = "rtc_speaker_button",
                            onClick = { agoraManager.toggleSpeakerphone() },
                        )
                        if (isVideoCall) {
                            RtcControlButton(
                                icon = if (rtcState.isCameraEnabled) Icons.Rounded.Videocam else Icons.Rounded.VideocamOff,
                                label = stringResource(if (rtcState.isCameraEnabled) R.string.camera_on else R.string.camera_off),
                                active = !rtcState.isCameraEnabled,
                                tag = "rtc_camera_button",
                                onClick = { agoraManager.toggleCamera() },
                            )
                            RtcControlButton(
                                icon = Icons.Rounded.Cameraswitch,
                                label = stringResource(R.string.switch_camera),
                                active = false,
                                tag = "rtc_switch_camera_button",
                                onClick = { agoraManager.switchCamera() },
                            )
                        }
                    }
                } else {
                    // Phone dialer fallback button while ringing or when Agora App ID isn't configured
                    OutlinedButton(
                        onClick = {
                            if (session.peerPhoneNumber.isNotBlank()) {
                                if (launchSystemDialer(context, session.peerPhoneNumber)) {
                                    onDialerLaunched(session.peerPhoneNumber)
                                }
                            } else {
                                showPhonePrompt = true
                            }
                        },
                        shape = RoundedCornerShape(18.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = Color.White.copy(alpha = 0.12f),
                            contentColor = Color.White,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("call_overlay_dialer_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Phone,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.dialer_call))
                    }
                }

                if (isIncomingRinging) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Surface(
                                onClick = {
                                    agoraManager.leaveAndDestroy()
                                    onDecline()
                                },
                                shape = CircleShape,
                                color = Color(0xFFD32F2F),
                                modifier = Modifier
                                    .size(68.dp)
                                    .testTag("decline_call_button"),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.CallEnd,
                                        contentDescription = stringResource(R.string.decline_call),
                                        tint = Color.White,
                                        modifier = Modifier.size(30.dp),
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = stringResource(R.string.decline_call),
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                            )
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Surface(
                                onClick = onAnswer,
                                shape = CircleShape,
                                color = Color(0xFF1F9D55),
                                modifier = Modifier
                                    .size(68.dp)
                                    .testTag("answer_call_button"),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Call,
                                        contentDescription = stringResource(R.string.answer_call),
                                        tint = Color.White,
                                        modifier = Modifier.size(30.dp),
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = stringResource(R.string.answer_call),
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                            )
                        }
                    }
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Surface(
                            onClick = {
                                agoraManager.leaveAndDestroy()
                                onEnd()
                            },
                            shape = CircleShape,
                            color = Color(0xFFD32F2F),
                            modifier = Modifier
                                .size(68.dp)
                                .testTag("end_call_button"),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.CallEnd,
                                    contentDescription = stringResource(R.string.end_call),
                                    tint = Color.White,
                                    modifier = Modifier.size(30.dp),
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.end_call),
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                        )
                    }
                }
            }
        }
    }

    if (showPhonePrompt) {
        PhoneNumberPromptDialog(
            title = session.peerName,
            initialPhone = session.peerPhoneNumber,
            onDismiss = { showPhonePrompt = false },
            onConfirmDial = { phone ->
                showPhonePrompt = false
                if (launchSystemDialer(context, phone)) {
                    onSavePeerPhone(session.peerUid, phone)
                    onDialerLaunched(phone)
                }
            },
        )
    }
}

@Composable
private fun RtcControlButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    tag: String,
    onClick: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = if (active) Color.White else Color.White.copy(alpha = 0.16f),
            modifier = Modifier
                .size(54.dp)
                .testTag(tag),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = if (active) Color(0xFF072B29) else Color.White,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.88f),
        )
    }
}

@Composable
fun PhoneNumberPromptDialog(
    title: String,
    initialPhone: String,
    onDismiss: () -> Unit,
    onConfirmDial: (String) -> Unit,
) {
    var phone by remember(initialPhone) { mutableStateOf(initialPhone) }
    var error by remember { mutableStateOf<String?>(null) }
    val invalidMsg = stringResource(R.string.invalid_phone_error)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.enter_phone_to_dial),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = {
                        if (it.length <= 20) {
                            phone = it
                            error = null
                        }
                    },
                    placeholder = { Text(stringResource(R.string.phone_number_hint)) },
                    singleLine = true,
                    isError = error != null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dialog_phone_input"),
                )
                if (error != null) {
                    Text(
                        text = error.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val normalized = PhoneUtils.normalize(phone)
                    if (!PhoneUtils.isValid(normalized)) {
                        error = invalidMsg
                    } else {
                        onConfirmDial(normalized)
                    }
                },
                modifier = Modifier.testTag("dialog_phone_confirm_button"),
            ) {
                Text(stringResource(R.string.quick_dial_button))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Videocam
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.CallDirection
import com.example.data.CallSignalStatus
import com.example.data.CallType
import com.example.data.PhoneUtils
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
    val isIncomingRinging = session.direction == CallDirection.INCOMING &&
        session.status == CallSignalStatus.RINGING

    BackHandler {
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
            "${stringResource(R.string.call_answered)} • $mins:${secs.toString().padStart(2, '0')}"
        }
        CallSignalStatus.DECLINED -> stringResource(R.string.call_declined)
        CallSignalStatus.MISSED -> stringResource(R.string.call_missed)
        CallSignalStatus.ENDED -> stringResource(R.string.call_ended)
    }

    val callTypeLabel = stringResource(
        if (session.callType == CallType.VIDEO) R.string.video_call else R.string.voice_call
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
            )
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 24.dp, vertical = 28.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Top call type badge
            Surface(
                color = Color.White.copy(alpha = 0.14f),
                shape = RoundedCornerShape(20.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = if (session.callType == CallType.VIDEO) Icons.Rounded.Videocam else Icons.Rounded.Call,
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

            // Center pulsing avatar & peer details
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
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
                Spacer(Modifier.height(28.dp))
                Text(
                    text = session.peerName,
                    style = MaterialTheme.typography.headlineMedium,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
                if (session.peerHandle.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "@${session.peerHandle}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.72f),
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color(0xFF8BE2D8),
                )
                Spacer(Modifier.height(20.dp))
                Surface(
                    color = Color.White.copy(alpha = 0.1f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.call_streaming_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.85f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            }

            // Bottom action controls
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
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
                        .height(52.dp)
                        .testTag("call_overlay_dialer_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Phone,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.dialer_call))
                }

                if (isIncomingRinging) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Surface(
                                onClick = onDecline,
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
                            onClick = onEnd,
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

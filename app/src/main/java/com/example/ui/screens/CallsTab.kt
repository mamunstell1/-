package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallMade
import androidx.compose.material.icons.automirrored.rounded.CallMissed
import androidx.compose.material.icons.automirrored.rounded.CallReceived
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.CallDirection
import com.example.data.CallLogStatus
import com.example.data.CallType
import com.example.data.Conversation
import com.example.data.PhoneUtils
import com.example.data.UiState
import com.example.data.UserCallLog
import com.example.ui.components.EmptyInboxArtwork
import com.example.ui.components.TimeFormatter
import com.example.ui.components.UserAvatar
import com.example.ui.components.launchSystemDialer

@Composable
fun CallsTab(
    callLogsState: UiState<List<UserCallLog>>,
    conversations: List<Conversation>,
    onDialNumber: (peerName: String, phoneNumber: String, peerUid: String, peerHandle: String, conversationId: String) -> Unit,
    onInAppVoiceCall: (Conversation) -> Unit,
    onInAppVideoCall: (Conversation) -> Unit,
    onDeleteCallLog: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val todayLabel = stringResource(R.string.today_label)
    val yesterdayLabel = stringResource(R.string.yesterday_label)
    var phoneInput by remember { mutableStateOf("") }
    var inputError by remember { mutableStateOf<String?>(null) }
    val invalidPhoneMsg = stringResource(R.string.invalid_phone_error)

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "header") {
            Text(
                text = stringResource(R.string.tab_calls),
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }

        // Quick Dialer Card
        item(key = "quick_dialer") {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(24.dp),
                tonalElevation = 1.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.size(36.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Dialpad,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = stringResource(R.string.quick_dial_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = phoneInput,
                            onValueChange = {
                                if (it.length <= 20) {
                                    phoneInput = it
                                    inputError = null
                                }
                            },
                            placeholder = { Text(stringResource(R.string.phone_number_hint)) },
                            leadingIcon = {
                                Icon(Icons.Rounded.Phone, contentDescription = null)
                            },
                            singleLine = true,
                            isError = inputError != null,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            shape = RoundedCornerShape(16.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("quick_dial_phone_input"),
                        )
                        Button(
                            onClick = {
                                val normalized = PhoneUtils.normalize(phoneInput)
                                if (!PhoneUtils.isValid(normalized)) {
                                    inputError = invalidPhoneMsg
                                } else {
                                    if (launchSystemDialer(context, normalized)) {
                                        onDialNumber(normalized, normalized, "", "", "")
                                        phoneInput = ""
                                    }
                                }
                            },
                            shape = RoundedCornerShape(16.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            modifier = Modifier
                                .height(54.dp)
                                .testTag("quick_dial_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Call,
                                contentDescription = stringResource(R.string.quick_dial_button),
                            )
                        }
                    }
                    if (inputError != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = inputError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.call_streaming_note),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item(key = "history_header") {
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.call_history_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        when (callLogsState) {
            is UiState.Loading -> {
                item(key = "loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }
            }
            is UiState.Error -> {
                item(key = "error") {
                    Text(
                        text = callLogsState.message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            is UiState.Success -> {
                if (callLogsState.data.isEmpty()) {
                    item(key = "empty_calls") {
                        EmptyInboxArtwork(
                            title = stringResource(R.string.empty_calls_title),
                            subtitle = stringResource(R.string.empty_calls_subtitle),
                        )
                    }
                } else {
                    items(items = callLogsState.data, key = { it.id }) { log ->
                        CallLogRow(
                            log = log,
                            todayLabel = todayLabel,
                            yesterdayLabel = yesterdayLabel,
                            onCallAgain = {
                                val matchingConv = conversations.firstOrNull { it.id == log.conversationId }
                                when {
                                    log.resolvedCallType() == CallType.DIALER && log.phoneNumber.isNotBlank() -> {
                                        if (launchSystemDialer(context, log.phoneNumber)) {
                                            onDialNumber(
                                                log.peerName,
                                                log.phoneNumber,
                                                log.peerUid,
                                                log.peerHandle,
                                                log.conversationId,
                                            )
                                        }
                                    }
                                    matchingConv != null && log.resolvedCallType() == CallType.VIDEO -> {
                                        onInAppVideoCall(matchingConv)
                                    }
                                    matchingConv != null -> {
                                        onInAppVoiceCall(matchingConv)
                                    }
                                    log.phoneNumber.isNotBlank() -> {
                                        if (launchSystemDialer(context, log.phoneNumber)) {
                                            onDialNumber(
                                                log.peerName,
                                                log.phoneNumber,
                                                log.peerUid,
                                                log.peerHandle,
                                                log.conversationId,
                                            )
                                        }
                                    }
                                }
                            },
                            onDelete = { onDeleteCallLog(log.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CallLogRow(
    log: UserCallLog,
    todayLabel: String,
    yesterdayLabel: String,
    onCallAgain: () -> Unit,
    onDelete: () -> Unit,
) {
    val direction = log.resolvedDirection()
    val status = log.resolvedStatus()
    val callType = log.resolvedCallType()
    val isMissedOrDeclined = direction == CallDirection.MISSED ||
        status == CallLogStatus.MISSED ||
        status == CallLogStatus.DECLINED

    val directionIcon = when {
        isMissedOrDeclined -> Icons.AutoMirrored.Rounded.CallMissed
        direction == CallDirection.INCOMING -> Icons.AutoMirrored.Rounded.CallReceived
        else -> Icons.AutoMirrored.Rounded.CallMade
    }
    val directionTint = if (isMissedOrDeclined) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.primary
    }

    val statusText = when {
        status == CallLogStatus.DIALED || callType == CallType.DIALER -> stringResource(R.string.call_dialed)
        status == CallLogStatus.DECLINED -> stringResource(R.string.call_declined)
        status == CallLogStatus.MISSED -> stringResource(R.string.call_missed)
        status == CallLogStatus.RINGING -> stringResource(R.string.call_ringing)
        log.durationSeconds > 0 -> formatDuration(log.durationSeconds)
        else -> stringResource(R.string.call_ended)
    }

    val timeLabel = TimeFormatter.formatConversationTime(log.createdAt, todayLabel, yesterdayLabel)
    val subtitle = listOf(statusText, timeLabel).filter { it.isNotBlank() }.joinToString(" • ")

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(20.dp),
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("call_log_row_${log.id}"),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            UserAvatar(
                name = log.peerName,
                size = 46.dp,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = log.peerName,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (isMissedOrDeclined) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = directionIcon,
                        contentDescription = null,
                        tint = directionTint,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(
                onClick = onCallAgain,
                modifier = Modifier.testTag("call_again_${log.id}"),
            ) {
                Icon(
                    imageVector = if (callType == CallType.VIDEO) Icons.Rounded.Videocam else Icons.Rounded.Call,
                    contentDescription = stringResource(R.string.call_again),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier.testTag("delete_call_log_${log.id}"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = stringResource(R.string.delete_call_log),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun formatDuration(totalSeconds: Int): String {
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}

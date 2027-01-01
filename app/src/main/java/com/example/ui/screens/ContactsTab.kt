package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.Contact
import com.example.data.PrivateUser
import com.example.data.PublicUser
import com.example.data.UiState
import com.example.ui.ContactSearchState
import com.example.ui.components.EmptyInboxArtwork
import com.example.ui.components.UserAvatar
import com.example.ui.components.launchSystemDialer

@Composable
fun ContactsTab(
    profile: PrivateUser?,
    contactsState: UiState<List<Contact>>,
    searchState: ContactSearchState,
    onSearchHandle: (String) -> Unit,
    onStartChatWithUser: (PublicUser) -> Unit,
    onSaveContact: (PublicUser) -> Unit,
    onStartChatWithContact: (Contact) -> Unit,
    onRemoveContact: (String) -> Unit,
    onDialContact: (Contact, String) -> Unit = { _, _ -> },
    onSaveContactPhone: (String, String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var handleInput by remember { mutableStateOf("") }
    var phonePromptContact by remember { mutableStateOf<Contact?>(null) }
    val copiedMsg = stringResource(R.string.handle_copied)

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "header") {
            Text(
                text = stringResource(R.string.tab_contacts),
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }

        // My shareable handle card
        if (profile != null && profile.handle.isNotBlank()) {
            item(key = "my_handle_card") {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.my_handle_label),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                            )
                            Text(
                                text = "@${profile.handle}",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                        IconButton(
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("handle", "@${profile.handle}"))
                                Toast.makeText(context, copiedMsg, Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.testTag("copy_my_handle_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = stringResource(R.string.copy_handle),
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }
            }
        }

        // Exact @handle finder card
        item(key = "finder_card") {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(24.dp),
                tonalElevation = 1.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        text = stringResource(R.string.find_by_handle_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = handleInput,
                            onValueChange = { handleInput = it },
                            placeholder = { Text(stringResource(R.string.find_by_handle_hint)) },
                            leadingIcon = {
                                Icon(Icons.Rounded.AlternateEmail, contentDescription = null)
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("contacts_handle_search_input"),
                        )
                        Button(
                            onClick = { onSearchHandle(handleInput) },
                            shape = RoundedCornerShape(16.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            modifier = Modifier
                                .height(54.dp)
                                .testTag("contacts_handle_search_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = stringResource(R.string.search_action),
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    when (searchState) {
                        is ContactSearchState.Idle -> Unit
                        is ContactSearchState.Searching -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp))
                            }
                        }
                        is ContactSearchState.NotFound -> {
                            Text(
                                text = stringResource(R.string.user_not_found),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        is ContactSearchState.Error -> {
                            Text(
                                text = searchState.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        is ContactSearchState.Found -> {
                            val user = searchState.user
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        UserAvatar(
                                            name = user.displayName,
                                            avatarUrl = user.avatarUrl,
                                            size = 44.dp,
                                        )
                                        Spacer(Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = user.displayName,
                                                style = MaterialTheme.typography.titleMedium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = "@${user.handle}",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(12.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Button(
                                            onClick = { onStartChatWithUser(user) },
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .testTag("contact_found_chat_button"),
                                        ) {
                                            Text(stringResource(R.string.start_chat_action))
                                        }
                                        if (user.uid != profile?.uid) {
                                            OutlinedButton(
                                                onClick = { onSaveContact(user) },
                                                shape = RoundedCornerShape(14.dp),
                                                modifier = Modifier
                                                    .height(48.dp)
                                                    .testTag("contact_found_save_button"),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.PersonAdd,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                                Spacer(Modifier.width(6.dp))
                                                Text(stringResource(R.string.save_contact))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        item(key = "saved_header") {
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.saved_contacts_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        when (contactsState) {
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
                        text = contactsState.message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            is UiState.Success -> {
                if (contactsState.data.isEmpty()) {
                    item(key = "empty_contacts") {
                        EmptyInboxArtwork(
                            title = stringResource(R.string.empty_contacts_title),
                            subtitle = stringResource(R.string.empty_contacts_subtitle),
                        )
                    }
                } else {
                    items(items = contactsState.data, key = { it.contactUid }) { contact ->
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(20.dp),
                            tonalElevation = 1.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onStartChatWithContact(contact) }
                                .testTag("contact_row_${contact.contactUid}"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                UserAvatar(
                                    name = contact.nickname.ifBlank { contact.displayName },
                                    avatarUrl = contact.avatarUrl,
                                    size = 46.dp,
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = contact.nickname.ifBlank { contact.displayName },
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "@${contact.handle}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (contact.phoneNumber.isNotBlank()) {
                                        Text(
                                            text = contact.phoneNumber,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        if (contact.phoneNumber.isNotBlank()) {
                                            if (launchSystemDialer(context, contact.phoneNumber)) {
                                                onDialContact(contact, contact.phoneNumber)
                                            }
                                        } else {
                                            phonePromptContact = contact
                                        }
                                    },
                                    modifier = Modifier.testTag("call_contact_${contact.contactUid}"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Call,
                                        contentDescription = stringResource(R.string.voice_call),
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                IconButton(
                                    onClick = { onStartChatWithContact(contact) },
                                    modifier = Modifier.testTag("message_contact_${contact.contactUid}"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.ChatBubbleOutline,
                                        contentDescription = stringResource(R.string.start_chat_action),
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                IconButton(
                                    onClick = { onRemoveContact(contact.contactUid) },
                                    modifier = Modifier.testTag("remove_contact_${contact.contactUid}"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = stringResource(R.string.remove_contact),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0f),
                            modifier = Modifier.height(0.dp),
                        )
                    }
                }
            }
        }
    }

    phonePromptContact?.let { target ->
        PhoneNumberPromptDialog(
            title = target.nickname.ifBlank { target.displayName },
            initialPhone = target.phoneNumber,
            onDismiss = { phonePromptContact = null },
            onConfirmDial = { phone ->
                phonePromptContact = null
                onSaveContactPhone(target.contactUid, phone)
                if (launchSystemDialer(context, phone)) {
                    onDialContact(target, phone)
                }
            },
        )
    }
}

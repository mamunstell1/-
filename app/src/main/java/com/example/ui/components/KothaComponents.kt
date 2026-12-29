package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.google.firebase.Timestamp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs

@Composable
fun UserAvatar(
    name: String,
    avatarUrl: String = "",
    size: Dp = 50.dp,
    isSavedNotes: Boolean = false,
    showBorder: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val palette = listOf(
        Pair(Color(0xFF0D4F4B), Color(0xFF1F7A73)),
        Pair(Color(0xFF285C57), Color(0xFF428E85)),
        Pair(Color(0xFF9E4E36), Color(0xFFC86446)),
        Pair(Color(0xFF2D5566), Color(0xFF4A7F94)),
        Pair(Color(0xFF535E42), Color(0xFF7B8964)),
    )
    val chosen = palette[abs(name.hashCode()) % palette.size]
    val initials = name.trim()
        .split(Regex("\\s+"))
        .filter { it.isNotEmpty() }
        .take(2)
        .joinToString("") { it.first().toString().uppercase() }
        .ifBlank { "ক" }

    val borderMod = if (showBorder) {
        Modifier.border(1.5.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .then(borderMod)
            .background(Brush.linearGradient(listOf(chosen.first, chosen.second))),
        contentAlignment = Alignment.Center,
    ) {
        when {
            isSavedNotes -> {
                Icon(
                    imageVector = Icons.Rounded.Bookmark,
                    contentDescription = "সংরক্ষিত নোট",
                    tint = Color.White,
                    modifier = Modifier.size(size * 0.48f),
                )
            }
            avatarUrl.isNotBlank() -> {
                AsyncImage(
                    model = avatarUrl,
                    contentDescription = "$name এর ছবি",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(size)
                        .clip(CircleShape),
                )
            }
            else -> {
                Text(
                    text = initials,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = (size.value * 0.36f).sp,
                )
            }
        }
    }
}

@Composable
fun EmptyInboxArtwork(
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_empty_chats_1798562828841)
    } else {
        null
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 28.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        AsyncImage(
            model = R.drawable.img_empty_chats_1798562828841,
            contentDescription = title,
            placeholder = previewPainter,
            error = previewPainter,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .widthIn(max = 220.dp)
                .fillMaxWidth(0.7f)
                .aspectRatio(1f)
                .clip(RoundedCornerShape(28.dp)),
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = onAction,
                shape = RoundedCornerShape(16.dp),
            ) {
                Text(actionLabel)
            }
        }
    }
}

object TimeFormatter {
    private val timeFormat = SimpleDateFormat("h:mm a", Locale.getDefault())
    private val dayFormat = SimpleDateFormat("dd MMM", Locale.getDefault())

    fun formatMessageTime(timestamp: Timestamp?): String {
        val date = timestamp?.toDate() ?: return "…"
        return timeFormat.format(date)
    }

    fun formatConversationTime(timestamp: Timestamp?, todayLabel: String, yesterdayLabel: String): String {
        val date = timestamp?.toDate() ?: return ""
        val now = Calendar.getInstance()
        val msg = Calendar.getInstance().apply { time = date }
        return when {
            isSameDay(now, msg) -> timeFormat.format(date)
            isYesterday(now, msg) -> yesterdayLabel
            else -> dayFormat.format(date)
        }
    }

    fun formatDateDivider(timestamp: Timestamp?, todayLabel: String, yesterdayLabel: String): String {
        val date = timestamp?.toDate() ?: return todayLabel
        val now = Calendar.getInstance()
        val msg = Calendar.getInstance().apply { time = date }
        return when {
            isSameDay(now, msg) -> todayLabel
            isYesterday(now, msg) -> yesterdayLabel
            else -> dayFormat.format(date)
        }
    }

    fun dayKey(timestamp: Timestamp?): String {
        val date = timestamp?.toDate() ?: Date()
        val cal = Calendar.getInstance().apply { time = date }
        return "${cal.get(Calendar.YEAR)}-${cal.get(Calendar.DAY_OF_YEAR)}"
    }

    private fun isSameDay(a: Calendar, b: Calendar): Boolean =
        a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
            a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)

    private fun isYesterday(now: Calendar, target: Calendar): Boolean {
        val clone = now.clone() as Calendar
        clone.add(Calendar.DAY_OF_YEAR, -1)
        return isSameDay(clone, target)
    }
}

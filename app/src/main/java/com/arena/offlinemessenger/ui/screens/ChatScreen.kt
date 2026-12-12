package com.arena.offlinemessenger.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.arena.offlinemessenger.core.util.TimeUtils
import com.arena.offlinemessenger.domain.model.ChatMessage
import com.arena.offlinemessenger.domain.model.MessageDirection
import com.arena.offlinemessenger.domain.model.MessageStatus
import com.arena.offlinemessenger.ui.components.AppTopBar
import com.arena.offlinemessenger.ui.theme.OnlineGreen
import com.arena.offlinemessenger.ui.theme.PendingAmber
import com.arena.offlinemessenger.ui.theme.SentBlue
import com.arena.offlinemessenger.ui.viewmodel.ChatViewModel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ChatScreen(
    peerId: String,
    peerNameArg: String,
    viewModel: ChatViewModel,
    onBack: () -> Unit
) {
    LaunchedEffect(peerId) { viewModel.open(peerId, peerNameArg) }

    val messages by viewModel.messages.collectAsState()
    val peerName by viewModel.peerName.collectAsState()
    val isOnline by viewModel.isPeerOnline.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()

    var input by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }
    var showDeleteChatDialog by remember { mutableStateOf(false) }
    var menuMessageId by remember { mutableStateOf<String?>(null) }

    val listState = rememberLazyListState()
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) viewModel.sendFile(peerId, uri)
    }

    val filtered = remember(messages, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) messages else messages.filter { it.body.contains(q, ignoreCase = true) }
    }

    LaunchedEffect(filtered.size) {
        if (filtered.isNotEmpty()) {
            listState.animateScrollToItem(filtered.lastIndex)
        }
    }

    Scaffold(
        topBar = {
            Column {
                AppTopBar(
                    title = peerName.ifBlank { peerNameArg },
                    subtitle = if (isOnline) "آنلاین" else "آفلاین / آخرین وضعیت نامشخص",
                    onBack = onBack,
                    actions = {
                        IconButton(onClick = { showSearch = !showSearch }) {
                            Icon(Icons.Default.Search, contentDescription = "جست‌وجو")
                        }
                        IconButton(onClick = { showDeleteChatDialog = true }) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "پاک‌کردن گفت‌وگو")
                        }
                    }
                )
                if (showSearch) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { viewModel.setSearchQuery(it) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        placeholder = { Text("جست‌وجو در پیام‌ها...") },
                        singleLine = true
                    )
                }
            }
        },
        bottomBar = {
            Surface(shadowElevation = 8.dp, color = MaterialTheme.colorScheme.surface) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                        .imePadding(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { filePicker.launch(arrayOf("*/*")) }) {
                        Icon(Icons.Default.AttachFile, contentDescription = "ارسال فایل")
                    }
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("پیام خود را بنویسید...") },
                        shape = RoundedCornerShape(24.dp),
                        maxLines = 5,
                        colors = TextFieldDefaults.colors(
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                            disabledIndicatorColor = Color.Transparent
                        )
                    )
                    Spacer(Modifier.width(8.dp))
                    FilledIconButton(
                        onClick = {
                            val text = input
                            input = ""
                            viewModel.sendMessage(peerId, text)
                        },
                        enabled = input.isNotBlank()
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "ارسال")
                    }
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 12.dp),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            item { Spacer(Modifier.height(8.dp)) }
            items(filtered, key = { it.id }) { msg ->
                val isOutgoing = msg.direction == MessageDirection.OUTGOING
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = if (isOutgoing) Alignment.End else Alignment.Start
                ) {
                    Box {
                        MessageBubble(
                            message = msg,
                            isOutgoing = isOutgoing,
                            onLongClick = { menuMessageId = msg.id }
                        )
                        DropdownMenu(
                            expanded = menuMessageId == msg.id,
                            onDismissRequest = { menuMessageId = null }
                        ) {
                            DropdownMenuItem(
                                text = { Text("حذف پیام") },
                                onClick = {
                                    viewModel.deleteMessage(msg.id)
                                    menuMessageId = null
                                },
                                leadingIcon = { Icon(Icons.Default.DeleteOutline, null) }
                            )
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }
    }

    if (showDeleteChatDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteChatDialog = false },
            title = { Text("پاک‌کردن گفت‌وگو") },
            text = { Text("همه پیام‌های این گفت‌وگو حذف شوند؟") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteConversation(peerId)
                    showDeleteChatDialog = false
                    onBack()
                }) { Text("حذف") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteChatDialog = false }) { Text("انصراف") }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(
    message: ChatMessage,
    isOutgoing: Boolean,
    onLongClick: () -> Unit
) {
    val bg = if (isOutgoing) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
    val fg = if (isOutgoing) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    val shape = RoundedCornerShape(
        topStart = 18.dp,
        topEnd = 18.dp,
        bottomStart = if (isOutgoing) 18.dp else 4.dp,
        bottomEnd = if (isOutgoing) 4.dp else 18.dp
    )

    Column(
        modifier = Modifier
            .widthIn(max = 320.dp)
            .clip(shape)
            .background(bg)
            .combinedClickable(onClick = {}, onLongClick = onLongClick)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        if (message.isFile) {
            Text("📎 فایل", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(2.dp))
        }
        Text(
            text = message.body,
            style = MaterialTheme.typography.bodyLarge,
            color = fg
        )
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = TimeUtils.formatTime(message.timestamp),
                style = MaterialTheme.typography.labelMedium,
                color = fg.copy(alpha = 0.7f)
            )
            if (isOutgoing) {
                Spacer(Modifier.width(6.dp))
                MessageStatusIcon(message.status)
            }
        }
    }
}

@Composable
private fun MessageStatusIcon(status: MessageStatus) {
    when (status) {
        MessageStatus.PENDING -> Icon(Icons.Default.Schedule, contentDescription = "در صف", modifier = Modifier.size(14.dp), tint = PendingAmber)
        MessageStatus.SENT -> Icon(Icons.Default.Done, contentDescription = "ارسال‌شده", modifier = Modifier.size(14.dp), tint = SentBlue)
        MessageStatus.DELIVERED -> Icon(Icons.Default.DoneAll, contentDescription = "تحویل‌شده", modifier = Modifier.size(14.dp), tint = SentBlue)
        MessageStatus.READ -> Icon(Icons.Default.DoneAll, contentDescription = "خوانده‌شده", modifier = Modifier.size(14.dp), tint = OnlineGreen)
        MessageStatus.FAILED -> Icon(Icons.Default.ErrorOutline, contentDescription = "ناموفق", modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.error)
    }
}

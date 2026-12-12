package com.arena.offlinemessenger.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.arena.offlinemessenger.core.util.TimeUtils
import com.arena.offlinemessenger.domain.model.FileTransfer
import com.arena.offlinemessenger.domain.model.FileTransferDirection
import com.arena.offlinemessenger.domain.model.FileTransferStatus
import com.arena.offlinemessenger.ui.components.AppTopBar
import com.arena.offlinemessenger.ui.components.EmptyState
import com.arena.offlinemessenger.ui.viewmodel.MainViewModel

@Composable
fun FilesScreen(
    viewModel: MainViewModel,
    onBack: () -> Unit
) {
    val transfers by viewModel.recentFileTransfers.collectAsState()
    val devices by viewModel.discoveredDevices.collectAsState()
    val connected = devices.filter { it.connectionState == com.arena.offlinemessenger.domain.model.ConnectionState.CONNECTED }

    var pendingUri by remember { mutableStateOf<Uri?>(null) }
    var showPeerPicker by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            pendingUri = uri
            showPeerPicker = true
        }
    }

    Scaffold(
        topBar = { AppTopBar(title = "ارسال و دریافت فایل", onBack = onBack) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item { Spacer(Modifier.height(4.dp)) }
            item {
                Button(onClick = { picker.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) {
                    Text("انتخاب فایل برای ارسال")
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "فایل به یکی از دستگاه‌های متصل ارسال می‌شود. برای دریافت، طرف مقابل باید متصل باشد.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            item {
                Text("انتقال‌های اخیر", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }

            if (transfers.isEmpty()) {
                item { EmptyState(title = "هنوز انتقال فایلی ندارید", subtitle = "فایل‌های ارسال/دریافت‌شده اینجا نمایش داده می‌شوند.") }
            } else {
                items(transfers, key = { it.id }) { t ->
                    TransferCard(t)
                }
            }

            item { Spacer(Modifier.height(100.dp)) }
        }
    }

    if (showPeerPicker && pendingUri != null) {
        AlertDialog(
            onDismissRequest = { showPeerPicker = false; pendingUri = null },
            title = { Text("ارسال به کدام دستگاه؟") },
            text = {
                Column {
                    if (connected.isEmpty()) {
                        Text("هیچ دستگاه متصلی وجود ندارد. ابتدا از صفحه دستگاه‌های اطراف وصل شوید.")
                    } else {
                        connected.forEach { d ->
                            OutlinedButton(
                                onClick = {
                                    val uri = pendingUri
                                    showPeerPicker = false
                                    pendingUri = null
                                    if (uri != null) {
                                        // ارسال از طریق ConnectionManager
                                        // از طریق ChatViewModel نیستیم؛ مستقیم از container استفاده می‌کنیم.
                                        viewModelSendFile(viewModel, d.deviceId, d.displayName, uri)
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                            ) {
                                Text(d.displayName)
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showPeerPicker = false; pendingUri = null }) { Text("انصراف") }
            }
        )
    }
}

private fun viewModelSendFile(viewModel: MainViewModel, peerId: String, peerName: String, uri: Uri) {
    // دسترسی ساده از طریق reflection-free route: از MainViewModel یک متد عمومی می‌خواهیم.
    // برای سادگی اینجا یک coroutine در scope داخلی ViewModel داریم.
    viewModel.sendFileToPeer(peerId, peerName, uri)
}

@Composable
private fun TransferCard(t: FileTransfer) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(t.fileName, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(
                "${if (t.direction == FileTransferDirection.OUTGOING) "ارسال به" else "دریافت از"} ${t.peerName} • ${TimeUtils.formatFileSize(t.sizeBytes)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            val statusText = when (t.status) {
                FileTransferStatus.PENDING -> "در انتظار"
                FileTransferStatus.IN_PROGRESS -> "در حال انتقال"
                FileTransferStatus.COMPLETED -> "تکمیل شد"
                FileTransferStatus.FAILED -> "ناموفق: ${t.errorMessage ?: ""}"
                FileTransferStatus.CANCELED -> "لغو شد"
            }
            Text(statusText, style = MaterialTheme.typography.bodySmall, color = when (t.status) {
                FileTransferStatus.COMPLETED -> MaterialTheme.colorScheme.primary
                FileTransferStatus.FAILED -> MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            })
            if (t.status == FileTransferStatus.IN_PROGRESS || t.status == FileTransferStatus.PENDING) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(progress = { t.progress }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(4.dp))
                Text("${(t.progress * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
            }
            if (t.localPath != null && t.status == FileTransferStatus.COMPLETED) {
                Spacer(Modifier.height(4.dp))
                Text("مسیر: ${t.localPath}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

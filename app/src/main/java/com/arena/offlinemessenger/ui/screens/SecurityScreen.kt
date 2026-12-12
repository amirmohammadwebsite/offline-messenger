package com.arena.offlinemessenger.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.arena.offlinemessenger.ui.components.AppTopBar
import com.arena.offlinemessenger.ui.components.SectionCard
import com.arena.offlinemessenger.ui.viewmodel.MainViewModel

@Composable
fun SecurityScreen(
    viewModel: MainViewModel,
    onBack: () -> Unit
) {
    val profile by viewModel.localProfile.collectAsState()
    val relayEnabled by viewModel.relayEnabled.collectAsState()
    val notificationsEnabled by viewModel.notificationsEnabled.collectAsState()
    var showDeleteConfirm by remember { mutableStateOf(false) }

    Scaffold(
        topBar = { AppTopBar(title = "امنیت و حریم خصوصی", onBack = onBack) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SectionCard(title = "هویت دستگاه شما") {
                Text("نام نمایشی: ${profile?.displayName ?: "—"}")
                Spacer(Modifier.height(6.dp))
                Text("شناسه دستگاه: ${profile?.deviceId ?: "—"}", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(6.dp))
                Text("اثر انگشت کلید عمومی:", fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(
                    profile?.fingerprint ?: "—",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "این اثر انگشت را می‌توانید با طرف مقابل مقایسه کنید تا مطمئن شوید به دستگاه درست وصل شده‌اید.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            SectionCard(title = "رمزنگاری") {
                Text("• پیام‌ها با ECDH (P-256) + AES-256-GCM رمزنگاری می‌شوند.")
                Spacer(Modifier.height(4.dp))
                Text("• کلید خصوصی هویت در Android Keystore نگه داشته می‌شود.")
                Spacer(Modifier.height(4.dp))
                Text("• ارتباط بدون سرور مرکزی و بدون اینترنت انجام می‌شود.")
                Spacer(Modifier.height(4.dp))
                Text("• برای امنیت بیشتر، در نسخه‌های بعدی می‌توان Handshake Ephemeral (PFS) اضافه کرد.")
            }

            SectionCard(title = "رفتار شبکه") {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("بازپخش پیام برای دستگاه‌های مورد اعتماد (مش)", fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "اگر فعال باشد، این دستگاه می‌تواند پیام‌های رمزنگاری‌شده را بین دستگاه‌های دیگر منتقل کند. محتوا قابل خواندن نیست.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = relayEnabled, onCheckedChange = { viewModel.setRelayEnabled(it) })
                }
                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("اعلان دریافت پیام", fontWeight = FontWeight.Medium)
                        Text(
                            "نمایش اعلان هنگام دریافت پیام جدید (در صورت داشتن مجوز).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = notificationsEnabled, onCheckedChange = { viewModel.setNotificationsEnabled(it) })
                }
            }

            SectionCard(title = "داده‌های محلی") {
                Text(
                    "پیام‌ها، فایل‌ها، کلیدها و فهرست دستگاه‌های مورد اعتماد فقط روی این دستگاه ذخیره می‌شوند.",
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = { showDeleteConfirm = true },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("حذف همه داده‌های محلی")
                }
            }

            Spacer(Modifier.height(40.dp))
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("حذف همه داده‌ها") },
            text = { Text("همه پیام‌ها، گفت‌وگوها، دستگاه‌های مورد اعتماد و فایل‌های دریافتی حذف می‌شوند. این عمل قابل بازگشت نیست.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteAllData()
                    showDeleteConfirm = false
                }) { Text("حذف کن") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("انصراف") }
            }
        )
    }
}

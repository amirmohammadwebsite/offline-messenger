package com.arena.offlinemessenger.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.arena.offlinemessenger.domain.model.ConnectionState
import com.arena.offlinemessenger.ui.components.AppTopBar
import com.arena.offlinemessenger.ui.components.ConnectionStateLabel
import com.arena.offlinemessenger.ui.components.SectionCard
import com.arena.offlinemessenger.ui.viewmodel.MainViewModel

@Composable
fun ConnectionsScreen(
    viewModel: MainViewModel,
    onStartService: () -> Unit,
    onStopService: () -> Unit
) {
    val devices by viewModel.discoveredDevices.collectAsState()
    val localPort by viewModel.localPort.collectAsState()
    val isRunning by viewModel.isRunning.collectAsState()
    val isLanDiscovering by viewModel.isLanDiscovering.collectAsState()
    val profile by viewModel.localProfile.collectAsState()

    val connected = devices.filter { it.connectionState == ConnectionState.CONNECTED }

    Scaffold(
        topBar = { AppTopBar(title = "مدیریت اتصال‌ها", subtitle = if (isRunning) "سرویس فعال" else "سرویس متوقف") }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { Spacer(Modifier.height(4.dp)) }

            item {
                SectionCard(title = "وضعیت سرویس") {
                    Text("وضعیت: ${if (isRunning) "فعال و آماده دریافت" else "متوقف"}")
                    Spacer(Modifier.height(4.dp))
                    Text("پورت محلی TCP: ${if (localPort > 0) localPort.toString() else "—"}")
                    Spacer(Modifier.height(4.dp))
                    Text("شناسه دستگاه: ${profile?.deviceId?.take(8) ?: "..."}")
                    Spacer(Modifier.height(4.dp))
                    Text("جست‌وجوی LAN: ${if (isLanDiscovering) "فعال" else "غیرفعال"}")
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onStartService, enabled = !isRunning) { Text("شروع سرویس") }
                        OutlinedButton(onClick = onStopService, enabled = isRunning) { Text("توقف") }
                    }
                }
            }

            item {
                SectionCard(title = "روش‌های اتصال") {
                    Text("• وای‌فای محلی / هات‌اسپات: از طریق NSD و TCP روی شبکه مشترک. (پایدارترین روش)")
                    Spacer(Modifier.height(6.dp))
                    Text("• Wi-Fi Direct: اتصال مستقیم P2P بین دو دستگاه (نیاز به پشتیبانی سخت‌افزار).")
                    Spacer(Modifier.height(6.dp))
                    Text("• بلوتوث: برای فاصله نزدیک؛ سرعت کمتر اما بدون نیاز به شبکه.")
                    Spacer(Modifier.height(6.dp))
                    Text("• مش (آزمایشی/قابل گسترش): اگر دستگاهی به چند دستگاه متصل باشد می‌تواند پیام رمزنگاری‌شده را بازپخش کند.")
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { viewModel.startLanDiscovery() }) { Text("جست‌وجوی LAN") }
                        FilledTonalButton(onClick = { viewModel.startBluetoothDiscovery() }) { Text("جست‌وجوی BT") }
                    }
                    Spacer(Modifier.height(8.dp))
                    FilledTonalButton(onClick = { viewModel.startWifiDirectDiscovery() }) { Text("جست‌وجوی Wi-Fi Direct") }
                }
            }

            item {
                SectionCard(title = "دستگاه‌های متصل (${connected.size})") {
                    if (connected.isEmpty()) {
                        Text("هیچ دستگاهی متصل نیست.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            items(connected, key = { "c-${it.transportType}-${it.deviceId}" }) { d ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(d.displayName, fontWeight = FontWeight.SemiBold)
                        Text("${d.transportType.labelFa} • ${d.endpoint}", style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(4.dp))
                        ConnectionStateLabel(d.connectionState)
                    }
                }
            }

            item {
                SectionCard(title = "نکته برای هات‌اسپات") {
                    Text("اگر یکی از گوشی‌ها هات‌اسپات روشن کرده است: گوشی دیگر به هات‌اسپات وصل شود، سپس در هر دو برنامه «جست‌وجوی LAN» را بزنید. اگر پیدا نشد، از «اتصال دستی» در صفحه دستگاه‌های اطراف استفاده کنید. معمولاً IP هات‌اسپات 192.168.43.1 است و پورت را از این صفحه بردارید.")
                }
            }

            item { Spacer(Modifier.height(100.dp)) }
        }
    }
}

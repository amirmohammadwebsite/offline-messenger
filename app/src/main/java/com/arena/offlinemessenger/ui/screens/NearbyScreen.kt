package com.arena.offlinemessenger.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothSearching
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiFind
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import com.arena.offlinemessenger.core.util.TimeUtils
import com.arena.offlinemessenger.domain.model.ConnectionState
import com.arena.offlinemessenger.domain.model.NearbyDevice
import com.arena.offlinemessenger.domain.model.TransportType
import com.arena.offlinemessenger.ui.components.AppTopBar
import com.arena.offlinemessenger.ui.components.ConnectionStateLabel
import com.arena.offlinemessenger.ui.components.EmptyState
import com.arena.offlinemessenger.ui.components.TransportIcon
import com.arena.offlinemessenger.ui.viewmodel.MainViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NearbyScreen(
    viewModel: MainViewModel,
    onOpenChat: (peerId: String, peerName: String) -> Unit
) {
    val devices by viewModel.discoveredDevices.collectAsState()
    val localProfile by viewModel.localProfile.collectAsState()
    var showManualDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            AppTopBar(
                title = "دستگاه‌های اطراف",
                subtitle = "هویت شما: ${localProfile?.displayName ?: "..." }"
            )
        }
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
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            "جست‌وجو و اتصال",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "برای اتصال بدون اینترنت، هر دو دستگاه باید پیام‌رسان را باز کرده باشند. می‌توانید از وای‌فای مشترک/هات‌اسپات، وای‌فای دایرکت یا بلوتوث استفاده کنید.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(onClick = { viewModel.startLanDiscovery() }, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Default.WifiFind, null)
                                Spacer(Modifier.width(6.dp))
                                Text("وای‌فای")
                            }
                            FilledTonalButton(onClick = { viewModel.startBluetoothDiscovery() }, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Default.BluetoothSearching, null)
                                Spacer(Modifier.width(6.dp))
                                Text("بلوتوث")
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { viewModel.startWifiDirectDiscovery() }, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Default.Wifi, null)
                                Spacer(Modifier.width(6.dp))
                                Text("Wi-Fi Direct")
                            }
                            OutlinedButton(onClick = { showManualDialog = true }, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Default.Link, null)
                                Spacer(Modifier.width(6.dp))
                                Text("اتصال دستی")
                            }
                        }
                    }
                }
            }

            item {
                Text(
                    "دستگاه‌های پیدا شده (${devices.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }

            if (devices.isEmpty()) {
                item {
                    EmptyState(
                        title = "دستگاهی پیدا نشد",
                        subtitle = "دکمه جست‌وجو را بزنید. اگر از هات‌اسپات استفاده می‌کنید، ابتدا گوشی دیگر را به هات‌اسپات وصل کنید. همچنین می‌توانید از «اتصال دستی» با IP استفاده کنید.",
                        icon = { Icon(Icons.Default.Radar, null, modifier = Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary) }
                    )
                }
            } else {
                items(devices, key = { "${it.transportType}-${it.deviceId}-${it.endpoint}" }) { device ->
                    DeviceCard(
                        device = device,
                        onConnect = { connectToDevice(device, viewModel) },
                        onOpenChat = { onOpenChat(device.deviceId, device.displayName) }
                    )
                }
            }

            item { Spacer(Modifier.height(100.dp)) }
        }
    }

    if (showManualDialog) {
        ManualConnectDialog(
            onDismiss = { showManualDialog = false },
            onConnect = { host, port ->
                viewModel.connectLan(host, port)
                showManualDialog = false
            }
        )
    }
}

private fun connectToDevice(device: NearbyDevice, viewModel: MainViewModel) {
    when (device.transportType) {
        TransportType.BLUETOOTH -> viewModel.connectBluetooth(device.endpoint)
        TransportType.WIFI_DIRECT -> viewModel.connectWifiDirect(device.endpoint)
        TransportType.WIFI_LAN, TransportType.HOTSPOT, TransportType.UNKNOWN -> {
            // endpoint به صورت host:port
            val parts = device.endpoint.split(":")
            if (parts.size >= 2) {
                val host = parts.dropLast(1).joinToString(":") // IPv6-safe-ish
                val port = parts.last().toIntOrNull() ?: return
                viewModel.connectLan(host, port)
            }
        }
    }
}

private fun canOpenChat(device: NearbyDevice): Boolean {
    // برای بلوتوث/Wi-Fi Direct تا قبل از هندشیک، شناسه واقعی نداریم
    return device.connectionState == ConnectionState.CONNECTED ||
        !(device.deviceId.startsWith("bt:") || device.deviceId.startsWith("p2p:"))
}

@Composable
private fun DeviceCard(
    device: NearbyDevice,
    onConnect: () -> Unit,
    onOpenChat: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TransportIcon(device.transportType, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(device.displayName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(device.endpoint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                ConnectionStateLabel(device.connectionState)
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    device.transportType.labelFa,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "آخرین مشاهده: ${TimeUtils.relative(device.lastSeen)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (device.note != null) {
                    Spacer(Modifier.width(8.dp))
                    Text(device.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (device.connectionState == ConnectionState.CONNECTED) {
                    Button(onClick = onOpenChat) { Text("باز کردن گفت‌وگو") }
                } else {
                    FilledTonalButton(onClick = onConnect) { Text("اتصال") }
                    if (canOpenChat(device)) {
                        OutlinedButton(onClick = onOpenChat) { Text("گفت‌وگو") }
                    }
                }
            }
        }
    }
}

@Composable
private fun ManualConnectDialog(
    onDismiss: () -> Unit,
    onConnect: (host: String, port: Int) -> Unit
) {
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("اتصال دستی (IP)") },
        text = {
            Column {
                Text(
                    "اگر دستگاه دیگر هات‌اسپات است یا NSD کار نکرد، IP و پورت دستگاه مقصد را وارد کنید.",
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it },
                    label = { Text("آدرس IP") },
                    placeholder = { Text("مثلاً 192.168.43.1") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = port,
                    onValueChange = { port = it.filter { c -> c.isDigit() } },
                    label = { Text("پورت") },
                    placeholder = { Text("مثلاً 45678") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (error != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val p = port.toIntOrNull()
                if (host.isBlank() || p == null || p <= 0) {
                    error = "IP و پورت معتبر وارد کنید"
                } else {
                    onConnect(host.trim(), p)
                }
            }) { Text("اتصال") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        }
    )
}

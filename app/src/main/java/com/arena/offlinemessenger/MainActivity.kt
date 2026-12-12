package com.arena.offlinemessenger

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.Surface
import androidx.core.content.ContextCompat
import com.arena.offlinemessenger.service.ConnectionService
import com.arena.offlinemessenger.ui.navigation.AppRoot
import com.arena.offlinemessenger.ui.theme.OfflineMessengerTheme
import com.arena.offlinemessenger.ui.viewmodel.AppViewModelFactory
import com.arena.offlinemessenger.ui.viewmodel.ChatViewModel
import com.arena.offlinemessenger.ui.viewmodel.MainViewModel

class MainActivity : ComponentActivity() {

    private val container by lazy { (application as OfflineMessengerApp).container }
    private val factory by lazy { AppViewModelFactory(container) }

    private val mainViewModel: MainViewModel by viewModels { factory }
    private val chatViewModel: ChatViewModel by viewModels { factory }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        // پس از نتیجه مجوزها، سرویس را شروع می‌کنیم (حتی اگر بعضی رد شده باشند)
        startConnectionService()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        mainViewModel.ensureIdentity()
        requestNeededPermissionsAndStart()

        setContent {
            OfflineMessengerTheme {
                Surface {
                    AppRoot(
                        mainViewModel = mainViewModel,
                        chatViewModel = chatViewModel,
                        onStartService = { startConnectionService() },
                        onStopService = { stopConnectionService() }
                    )
                }
            }
        }
    }

    private fun requestNeededPermissionsAndStart() {
        val needed = requiredPermissions().filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (needed.isEmpty()) {
            startConnectionService()
        } else {
            permissionLauncher.launch(needed.toTypedArray())
        }
    }

    private fun startConnectionService() {
        mainViewModel.ensureIdentity()
        ConnectionService.start(this)
    }

    private fun stopConnectionService() {
        ConnectionService.stop(this)
        mainViewModel.stopServices()
    }

    private fun requiredPermissions(): List<String> {
        val list = mutableListOf<String>()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Android 13+
            list += Manifest.permission.NEARBY_WIFI_DEVICES
            list += Manifest.permission.BLUETOOTH_SCAN
            list += Manifest.permission.BLUETOOTH_CONNECT
            list += Manifest.permission.BLUETOOTH_ADVERTISE
            list += Manifest.permission.POST_NOTIFICATIONS
            // LOCATION در برخی دستگاه‌ها برای اسکن BT/WiFi همچنان لازم می‌شود؛ اگر کاربر رد کرد برنامه همچنان کار می‌کند.
            list += Manifest.permission.ACCESS_FINE_LOCATION
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Android 12
            list += Manifest.permission.BLUETOOTH_SCAN
            list += Manifest.permission.BLUETOOTH_CONNECT
            list += Manifest.permission.BLUETOOTH_ADVERTISE
            list += Manifest.permission.ACCESS_FINE_LOCATION
            list += Manifest.permission.ACCESS_COARSE_LOCATION
        } else {
            // Android 11 and below
            list += Manifest.permission.ACCESS_FINE_LOCATION
            list += Manifest.permission.ACCESS_COARSE_LOCATION
        }

        return list.distinct()
    }
}

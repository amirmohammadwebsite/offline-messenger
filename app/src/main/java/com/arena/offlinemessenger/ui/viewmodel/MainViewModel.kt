package com.arena.offlinemessenger.ui.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arena.offlinemessenger.AppContainer
import com.arena.offlinemessenger.core.util.TimeUtils
import com.arena.offlinemessenger.domain.model.Conversation
import com.arena.offlinemessenger.domain.model.LocalProfile
import com.arena.offlinemessenger.domain.model.NearbyDevice
import com.arena.offlinemessenger.domain.model.TransportType
import com.arena.offlinemessenger.domain.model.TrustedDevice
import com.arena.offlinemessenger.transport.ConnectionManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class UiMessage(val text: String, val isError: Boolean = false)

class MainViewModel(private val container: AppContainer) : ViewModel() {

    private val chatRepo = container.chatRepository
    private val peerRepo = container.peerRepository
    private val settingsRepo = container.settingsRepository
    private val crypto = container.cryptoManager
    val connectionManager: ConnectionManager = container.connectionManager

    val conversations: StateFlow<List<Conversation>> = chatRepo.observeConversations()
        .combine(connectionManager.activePeerIds) { convs, activeIds ->
            convs.map { c -> c.copy(isOnline = activeIds.contains(c.peerId)) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val discoveredDevices: StateFlow<List<NearbyDevice>> = connectionManager.discoveredDevices
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val localPort: StateFlow<Int> = connectionManager.lanTransport.localPort
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val isRunning: StateFlow<Boolean> = connectionManager.isRunning
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val isLanDiscovering: StateFlow<Boolean> = connectionManager.lanTransport.isDiscovering
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val trustedDevices: StateFlow<List<TrustedDevice>> = peerRepo.observeTrustedDevices()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val relayEnabled: StateFlow<Boolean> = settingsRepo.relayEnabledFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val notificationsEnabled: StateFlow<Boolean> = settingsRepo.notificationsEnabledFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val recentFileTransfers = container.fileRepository.observeRecent()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val displayName: StateFlow<String?> = settingsRepo.displayNameFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _uiMessage = MutableStateFlow<UiMessage?>(null)
    val uiMessage: StateFlow<UiMessage?> = _uiMessage

    private val _approvalRequest = MutableStateFlow<ConnectionManager.ConnectionEvent.ApprovalNeeded?>(null)
    val approvalRequest: StateFlow<ConnectionManager.ConnectionEvent.ApprovalNeeded?> = _approvalRequest

    private val _localProfile = MutableStateFlow(loadProfile())
    val localProfile: StateFlow<LocalProfile?> = _localProfile

    private fun loadProfile(): LocalProfile? {
        val id = crypto.getIdentity() ?: return null
        return LocalProfile(
            deviceId = id.deviceId,
            displayName = id.displayName,
            publicKeyBase64 = id.publicKeyBase64,
            fingerprint = id.fingerprint
        )
    }

    fun refreshProfile() { _localProfile.value = loadProfile() }

    init {
        viewModelScope.launch {
            connectionManager.connectionEvents.collect { event ->
                when (event) {
                    is ConnectionManager.ConnectionEvent.ApprovalNeeded -> {
                        _approvalRequest.value = event
                    }
                    is ConnectionManager.ConnectionEvent.Error -> {
                        _uiMessage.value = UiMessage(event.message, isError = true)
                    }
                    is ConnectionManager.ConnectionEvent.Info -> {
                        _uiMessage.value = UiMessage(event.message)
                    }
                    is ConnectionManager.ConnectionEvent.PeerConnected -> {
                        // اگر دیالوگ تأیید برای همین دستگاه باز است، ببند
                        if (_approvalRequest.value?.deviceId == event.deviceId) {
                            _approvalRequest.value = null
                        }
                        _uiMessage.value = UiMessage("به ${event.displayName} متصل شد (${event.transport.labelFa})")
                    }
                    is ConnectionManager.ConnectionEvent.PeerDisconnected -> {
                        _uiMessage.value = UiMessage("اتصال ${event.displayName ?: "دستگاه"} قطع شد")
                    }
                    else -> {}
                }
            }
        }
    }

    fun consumeUiMessage() { _uiMessage.value = null }
    fun dismissApproval() { _approvalRequest.value = null }

    fun ensureIdentity() {
        val identity = crypto.ensureIdentity(defaultName())
        if (settingsRepoFlowName() == null) {
            viewModelScope.launch { settingsRepo.setDisplayName(identity.displayName) }
        }
    }

    private fun settingsRepoFlowName(): String? = displayName.value

    private fun defaultName(): String = "کاربر ${android.os.Build.MODEL?.take(16) ?: "اندروید"}"

    fun updateDisplayName(name: String) {
        viewModelScope.launch {
            val trimmed = name.trim().ifBlank { defaultName() }
            settingsRepo.setDisplayName(trimmed)
            crypto.updateDisplayName(trimmed)
            refreshProfile()
            _uiMessage.value = UiMessage("نام نمایشی ذخیره شد")
        }
    }

    fun startServices() {
        ensureIdentity()
        connectionManager.start()
    }

    fun stopServices() {
        connectionManager.stop()
    }

    fun startLanDiscovery() {
        connectionManager.startLanDiscovery()
    }

    fun stopLanDiscovery() {
        connectionManager.stopLanDiscovery()
    }

    fun startBluetoothDiscovery() {
        connectionManager.startBluetoothDiscovery()
    }

    fun stopBluetoothDiscovery() {
        connectionManager.stopBluetoothDiscovery()
    }

    fun startWifiDirectDiscovery() {
        connectionManager.startWifiDirectDiscovery()
    }

    fun connectLan(host: String, port: Int) {
        viewModelScope.launch { connectionManager.connectLanEndpoint(host, port) }
    }

    fun connectDiscoveredLan(serviceName: String) {
        viewModelScope.launch { connectionManager.connectDiscoveredLan(serviceName) }
    }

    fun connectBluetooth(address: String) {
        viewModelScope.launch { connectionManager.connectBluetooth(address) }
    }

    fun connectWifiDirect(address: String) {
        connectionManager.connectWifiDirect(address)
    }

    fun approveConnection(linkId: String, trust: Boolean) {
        viewModelScope.launch {
            connectionManager.approvePending(linkId, trust)
            _approvalRequest.value = null
        }
    }

    fun rejectConnection(linkId: String) {
        viewModelScope.launch {
            connectionManager.rejectPending(linkId)
            _approvalRequest.value = null
        }
    }

    fun setRelayEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setRelayEnabled(enabled) }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setNotificationsEnabled(enabled) }
    }

    fun untrustDevice(deviceId: String) {
        viewModelScope.launch { peerRepo.setTrusted(deviceId, false) }
    }

    fun trustDevice(deviceId: String) {
        viewModelScope.launch { peerRepo.setTrusted(deviceId, true) }
    }

    fun deleteTrustedDevice(deviceId: String) {
        viewModelScope.launch { peerRepo.deletePeer(deviceId) }
    }

    fun deleteAllData() {
        viewModelScope.launch {
            chatRepo.clearAll()
            peerRepo.clearAll()
            container.fileRepository.clearAll()
            _uiMessage.value = UiMessage("داده‌های محلی حذف شد")
        }
    }

    fun openConversation(peerId: String, peerName: String) {
        viewModelScope.launch {
            chatRepo.ensureConversation(peerId, peerName)
        }
    }

    fun sendFileToPeer(peerId: String, peerName: String, uri: android.net.Uri) {
        viewModelScope.launch {
            connectionManager.sendFile(peerId, peerName, uri)
        }
    }
}

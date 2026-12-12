package com.arena.offlinemessenger.ui.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arena.offlinemessenger.AppContainer
import com.arena.offlinemessenger.domain.model.ChatMessage
import com.arena.offlinemessenger.domain.model.MessageDirection
import com.arena.offlinemessenger.domain.model.MessageStatus
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class ChatViewModel(private val container: AppContainer) : ViewModel() {

    private val chatRepo = container.chatRepository
    private val peerRepo = container.peerRepository
    private val connectionManager = container.connectionManager
    private val crypto = container.cryptoManager

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages

    private val _peerName = MutableStateFlow("")
    val peerName: StateFlow<String> = _peerName

    private val _isPeerOnline = MutableStateFlow(false)
    val isPeerOnline: StateFlow<Boolean> = _isPeerOnline

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery

    private var observeJob: Job? = null
    private var currentPeerId: String? = null

    fun open(peerId: String, initialName: String) {
        if (currentPeerId == peerId) return
        currentPeerId = peerId
        _peerName.value = initialName
        observeJob?.cancel()
        observeJob = viewModelScope.launch {
            launch {
                chatRepo.observeMessages(peerId).collectLatest { list ->
                    _messages.value = list
                    // پیام‌های دریافتی که هنوز READ نشده‌اند -> ارسال رسید خوانده شدن
                    val unreadIncoming = list.filter {
                        it.direction == MessageDirection.INCOMING && it.status == MessageStatus.DELIVERED
                    }
                    chatRepo.markConversationRead(peerId)
                    if (unreadIncoming.isNotEmpty()) {
                        // ابتدا وضعیت محلی را READ می‌کنیم تا حلقه تکرار نشود
                        unreadIncoming.forEach { chatRepo.updateMessageStatus(it.id, MessageStatus.READ) }
                        connectionManager.markReadAndNotify(peerId, unreadIncoming.map { it.id })
                    }
                }
            }
            launch {
                peerRepo.observeById(peerId).collectLatest { peer ->
                    if (peer != null) _peerName.value = peer.displayName
                }
            }
            launch {
                connectionManager.activePeerIds.collectLatest { ids ->
                    _isPeerOnline.value = ids.contains(peerId)
                }
            }
        }
    }

    fun sendMessage(peerId: String, text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val name = _peerName.value.ifBlank { peerId.take(8) }
            connectionManager.sendChatMessage(peerId, name, trimmed)
        }
    }

    fun sendFile(peerId: String, uri: Uri) {
        viewModelScope.launch {
            val name = _peerName.value.ifBlank { peerId.take(8) }
            connectionManager.sendFile(peerId, name, uri)
        }
    }

    fun retryPending(peerId: String) {
        viewModelScope.launch {
            connectionManager.retryPendingForPeer(peerId)
        }
    }

    fun deleteMessage(messageId: String) {
        viewModelScope.launch { chatRepo.deleteMessage(messageId) }
    }

    fun deleteConversation(peerId: String) {
        viewModelScope.launch { chatRepo.deleteConversation(peerId) }
    }

    fun setSearchQuery(q: String) { _searchQuery.value = q }

    fun filteredMessages(): List<ChatMessage> {
        val q = _searchQuery.value.trim()
        val list = _messages.value
        return if (q.isEmpty()) list else list.filter { it.body.contains(q, ignoreCase = true) }
    }
}

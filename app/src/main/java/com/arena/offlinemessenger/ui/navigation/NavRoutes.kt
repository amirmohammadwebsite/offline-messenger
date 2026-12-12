package com.arena.offlinemessenger.ui.navigation

import android.net.Uri

object NavRoutes {
    const val CHATS = "chats"
    const val NEARBY = "nearby"
    const val CONNECTIONS = "connections"
    const val SETTINGS = "settings"
    const val TRUSTED_DEVICES = "trusted_devices"
    const val SECURITY = "security"
    const val GUIDE = "guide"
    const val CHAT = "chat/{peerId}/{peerName}"

    fun chat(peerId: String, peerName: String): String {
        return "chat/${Uri.encode(peerId)}/${Uri.encode(peerName)}"
    }
}

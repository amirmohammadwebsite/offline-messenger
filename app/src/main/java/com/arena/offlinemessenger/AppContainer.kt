package com.arena.offlinemessenger

import android.content.Context
import com.arena.offlinemessenger.core.crypto.CryptoManager
import com.arena.offlinemessenger.data.db.AppDatabase
import com.arena.offlinemessenger.data.repository.ChatRepository
import com.arena.offlinemessenger.data.repository.FileRepository
import com.arena.offlinemessenger.data.repository.PeerRepository
import com.arena.offlinemessenger.data.repository.SettingsRepository
import com.arena.offlinemessenger.transport.ConnectionManager

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: AppDatabase = AppDatabase.get(appContext)
    val cryptoManager: CryptoManager = CryptoManager(appContext)
    val settingsRepository: SettingsRepository = SettingsRepository(appContext)
    val chatRepository: ChatRepository = ChatRepository(database)
    val peerRepository: PeerRepository = PeerRepository(database)
    val fileRepository: FileRepository = FileRepository(appContext, database)

    val connectionManager: ConnectionManager = ConnectionManager(
        context = appContext,
        cryptoManager = cryptoManager,
        chatRepository = chatRepository,
        peerRepository = peerRepository,
        fileRepository = fileRepository,
        settingsRepository = settingsRepository
    )
}

package com.arena.offlinemessenger.data.repository

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.arena.offlinemessenger.core.crypto.CryptoUtils
import com.arena.offlinemessenger.core.util.Ids
import com.arena.offlinemessenger.core.util.TimeUtils
import com.arena.offlinemessenger.data.db.AppDatabase
import com.arena.offlinemessenger.data.db.FileTransferEntity
import com.arena.offlinemessenger.domain.model.FileTransfer
import com.arena.offlinemessenger.domain.model.FileTransferDirection
import com.arena.offlinemessenger.domain.model.FileTransferStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

class FileRepository(
    private val context: Context,
    private val db: AppDatabase
) {
    private val dao = db.fileTransferDao()

    fun observeByPeer(peerId: String): Flow<List<FileTransfer>> =
        dao.observeByPeer(peerId).map { list -> list.map { it.toDomain() } }

    fun observeRecent(): Flow<List<FileTransfer>> =
        dao.observeRecent().map { list -> list.map { it.toDomain() } }

    fun observeTransfer(id: String): Flow<FileTransfer?> =
        dao.observeById(id).map { it?.toDomain() }

    suspend fun getById(id: String): FileTransferEntity? = dao.getById(id)

    suspend fun createOutgoingOffer(
        peerId: String,
        peerName: String,
        uri: Uri
    ): FileTransferEntity = withContext(Dispatchers.IO) {
        val doc = DocumentFile.fromSingleUri(context, uri)
        val name = doc?.name ?: "file_${System.currentTimeMillis()}"
        val size = doc?.length() ?: context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: 0L
        val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
        val sha = computeSha256(uri)
        val localCopy = copyToLocalOutgoing(uri, name)
        val entity = FileTransferEntity(
            id = Ids.newId(),
            peerId = peerId,
            peerName = peerName,
            fileName = name,
            mimeType = mime,
            sizeBytes = size,
            localPath = localCopy.absolutePath,
            sha256 = sha,
            direction = FileTransferDirection.OUTGOING.name,
            status = FileTransferStatus.PENDING.name,
            createdAt = TimeUtils.now()
        )
        dao.upsert(entity)
        entity
    }

    suspend fun createIncomingOffer(
        transferId: String,
        peerId: String,
        peerName: String,
        fileName: String,
        mimeType: String,
        sizeBytes: Long,
        sha256: String
    ): FileTransferEntity {
        val dir = File(context.filesDir, "received").apply { mkdirs() }
        val safeName = sanitizeFileName(fileName)
        val target = uniqueFile(dir, safeName)
        val entity = FileTransferEntity(
            id = transferId,
            peerId = peerId,
            peerName = peerName,
            fileName = safeName,
            mimeType = mimeType,
            sizeBytes = sizeBytes,
            localPath = target.absolutePath,
            sha256 = sha256,
            direction = FileTransferDirection.INCOMING.name,
            status = FileTransferStatus.PENDING.name,
            createdAt = TimeUtils.now()
        )
        dao.upsert(entity)
        return entity
    }

    suspend fun updateProgress(id: String, status: FileTransferStatus, bytes: Long, lastChunk: Int) {
        dao.updateProgress(id, status.name, bytes, lastChunk, if (status == FileTransferStatus.COMPLETED) TimeUtils.now() else null, null)
    }

    suspend fun markFailed(id: String, error: String) {
        dao.updateStatus(id, FileTransferStatus.FAILED.name, error, TimeUtils.now())
    }

    suspend fun markCanceled(id: String) {
        dao.updateStatus(id, FileTransferStatus.CANCELED.name, "لغو شد", TimeUtils.now())
    }

    suspend fun markCompleted(id: String) {
        dao.updateStatus(id, FileTransferStatus.COMPLETED.name, null, TimeUtils.now())
    }

    suspend fun clearAll() = dao.deleteAll()

    fun getLocalFile(entity: FileTransferEntity): File {
        return File(entity.localPath ?: File(context.filesDir, "received/${entity.fileName}").absolutePath)
    }

    suspend fun writeChunk(entity: FileTransferEntity, offset: Long, data: ByteArray) = withContext(Dispatchers.IO) {
        val file = getLocalFile(entity)
        file.parentFile?.mkdirs()
        // RandomAccess for resume support
        java.io.RandomAccessFile(file, "rw").use { raf ->
            raf.seek(offset)
            raf.write(data)
        }
    }

    suspend fun readChunk(entity: FileTransferEntity, offset: Long, size: Int): ByteArray = withContext(Dispatchers.IO) {
        val file = getLocalFile(entity)
        java.io.RandomAccessFile(file, "r").use { raf ->
            raf.seek(offset)
            val buffer = ByteArray(size)
            val read = raf.read(buffer)
            if (read <= 0) ByteArray(0)
            else if (read == size) buffer else buffer.copyOf(read)
        }
    }

    suspend fun verifySha256(entity: FileTransferEntity): Boolean = withContext(Dispatchers.IO) {
        val expected = entity.sha256 ?: return@withContext true
        val file = getLocalFile(entity)
        if (!file.exists()) return@withContext false
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { fis ->
            val buf = ByteArray(8192)
            while (true) {
                val r = fis.read(buf)
                if (r == -1) break
                digest.update(buf, 0, r)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        actual.equals(expected, ignoreCase = true)
    }

    private fun computeSha256(uri: Uri): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        context.contentResolver.openInputStream(uri)?.use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val r = input.read(buf)
                if (r == -1) break
                digest.update(buf, 0, r)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun copyToLocalOutgoing(uri: Uri, name: String): File {
        val dir = File(context.filesDir, "outgoing").apply { mkdirs() }
        val safeName = sanitizeFileName(name)
        val target = uniqueFile(dir, safeName)
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(target).use { output -> input.copyTo(output) }
        }
        return target
    }

    private fun sanitizeFileName(name: String): String {
        val cleaned = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifBlank { "file" }
        return cleaned.take(120)
    }

    private fun uniqueFile(dir: File, name: String): File {
        var candidate = File(dir, name)
        if (!candidate.exists()) return candidate
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 1
        while (candidate.exists()) {
            candidate = File(dir, "${base}_$i$ext")
            i++
        }
        return candidate
    }
}

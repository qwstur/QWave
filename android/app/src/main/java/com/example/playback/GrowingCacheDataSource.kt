package com.example.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import com.example.data.repository.MusicRepository
import com.example.data.repository.ProgressiveStreamSession
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import kotlin.math.min

/**
 * Media3 DataSource reading from a concurrently downloading cache file (`qwsturs-cache://<key>`).
 * Playback begins as soon as the initial ~64 KB lands on disk while the single upstream HTTP GET
 * continues writing sequentially to completion, enabling instant local seeks without CDN 403/416 errors.
 */
@UnstableApi
class GrowingCacheDataSource(
    private val repository: MusicRepository
) : BaseDataSource(/* isNetwork = */ false) {

    class Factory(private val repository: MusicRepository) : DataSource.Factory {
        override fun createDataSource(): DataSource = GrowingCacheDataSource(repository)
    }

    private var currentUri: Uri? = null
    private var session: ProgressiveStreamSession? = null
    private var openedFile: File? = null
    private var raf: RandomAccessFile? = null
    private var readPosition: Long = 0L
    private var bytesRemaining: Long = C.LENGTH_UNSET.toLong()
    private var opened: Boolean = false

    override fun open(dataSpec: DataSpec): Long {
        val uri = dataSpec.uri
        val key = uri.host?.takeIf { it.isNotBlank() }
            ?: uri.path?.trimStart('/')
            ?: throw IOException("Missing progressive cache key")
        val targetSession = repository.getProgressiveStreamSession(key)
            ?: throw IOException("Progressive stream session expired")

        transferInitializing(dataSpec)
        currentUri = uri
        session = targetSession
        readPosition = dataSpec.position.coerceAtLeast(0L)

        val totalKnown = synchronized(targetSession.lock) {
            targetSession.failure?.let { throw IOException("Stream download failed: ${it.message}", it) }
            val doneFile = targetSession.completedFile?.takeIf { it.exists() }
            when {
                doneFile != null -> doneFile.length()
                targetSession.isFinished -> targetSession.bytesWritten
                else -> targetSession.expectedTotalBytes
            }
        }

        bytesRemaining = when {
            dataSpec.length != C.LENGTH_UNSET.toLong() -> dataSpec.length
            totalKnown > 0L -> (totalKnown - readPosition).coerceAtLeast(0L)
            else -> C.LENGTH_UNSET.toLong()
        }

        ensureRandomAccessFile(targetSession)
        opened = true
        transferStarted(dataSpec)
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        val activeSession = session ?: return C.RESULT_END_OF_INPUT

        val waitDeadline = System.currentTimeMillis() + 20_000L
        while (true) {
            var toRead = 0
            var readCount = -1
            synchronized(activeSession.lock) {
                activeSession.failure?.let { throw IOException("Stream download failed: ${it.message}", it) }
                val doneFile = activeSession.completedFile?.takeIf { it.exists() }
                val knownWritten = doneFile?.length() ?: activeSession.bytesWritten
                val availableBytes = knownWritten - readPosition

                if (availableBytes > 0L) {
                    ensureRandomAccessFileLocked(activeSession)
                    toRead = buildReadSize(length, availableBytes, bytesRemaining)
                    if (toRead <= 0) {
                        return C.RESULT_END_OF_INPUT
                    }
                    val fileHandle = raf
                    if (fileHandle != null) {
                        fileHandle.seek(readPosition)
                        readCount = fileHandle.read(buffer, offset, toRead)
                    }
                    if (readCount > 0) {
                        readPosition += readCount
                        if (bytesRemaining != C.LENGTH_UNSET.toLong()) {
                            bytesRemaining = (bytesRemaining - readCount).coerceAtLeast(0L)
                        }
                    }
                } else if (activeSession.isFinished) {
                    return C.RESULT_END_OF_INPUT
                }

                if (readCount <= 0) {
                    if (activeSession.isFinished && doneFile != null && readPosition >= doneFile.length()) {
                        return C.RESULT_END_OF_INPUT
                    }
                    val remWait = waitDeadline - System.currentTimeMillis()
                    if (remWait <= 0L) {
                        throw IOException("Timed out waiting for stream cache bytes at $readPosition")
                    }
                    runCatching { activeSession.lock.wait(min(remWait, 30L)) }
                }
            }

            if (readCount > 0) {
                bytesTransferred(readCount)
                return readCount
            }
        }
    }

    private fun buildReadSize(requested: Int, available: Long, remaining: Long): Int {
        var cap = min(requested.toLong(), available)
        if (remaining != C.LENGTH_UNSET.toLong()) {
            cap = min(cap, remaining)
        }
        return cap.toInt().coerceAtLeast(0)
    }

    private fun ensureRandomAccessFile(targetSession: ProgressiveStreamSession) {
        synchronized(targetSession.lock) {
            ensureRandomAccessFileLocked(targetSession)
        }
    }

    private fun ensureRandomAccessFileLocked(targetSession: ProgressiveStreamSession) {
        val done = targetSession.completedFile?.takeIf { it.exists() }
        val candidate = done ?: targetSession.partFile
        if (!candidate.exists()) {
            // Preserve existing open fd during brief partFile -> completedFile rename window
            return
        }
        if (raf != null && openedFile == candidate) return
        val newRaf = runCatching { RandomAccessFile(candidate, "r") }.getOrNull() ?: return
        runCatching { raf?.close() }
        raf = newRaf
        openedFile = candidate
    }

    override fun getUri(): Uri? = currentUri

    override fun close() {
        currentUri = null
        session = null
        openedFile = null
        runCatching { raf?.close() }
        raf = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }
}

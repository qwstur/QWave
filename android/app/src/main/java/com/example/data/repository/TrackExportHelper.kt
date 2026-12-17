package com.example.data.repository

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.example.QwstursApp
import com.example.data.model.Track
import com.example.data.model.upgradeArtworkUrl
import com.example.data.network.MultiSourceAudioClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets

data class TrackExportResult(
    val audioFileName: String,
    val coverFileName: String?,
    val folderLabel: String,
    val usedFallbackFolder: Boolean
)

object TrackExportHelper {

    const val DEFAULT_PUBLIC_FOLDER_LABEL = "Music/QWave Exports"
    private val INVALID_FILENAME_CHARS = Regex("""[\\/:*?"<>|\u0000-\u001F]+""")
    private val MULTI_SPACE = Regex("""\s+""")

    fun sanitizeExportName(raw: String?, fallback: String): String {
        val cleaned = raw.orEmpty()
            .replace(INVALID_FILENAME_CHARS, " ")
            .replace(MULTI_SPACE, " ")
            .trim()
        return cleaned.ifBlank { fallback }.take(110)
    }

    fun formatTreeUriLabel(context: Context, treeUri: Uri): String {
        return runCatching {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val colonIdx = docId.indexOf(':')
            if (colonIdx >= 0) {
                val volume = docId.substring(0, colonIdx)
                val relPath = docId.substring(colonIdx + 1).trim('/')
                val rootLabel = if (volume.equals("primary", ignoreCase = true)) {
                    "Память телефона"
                } else {
                    volume
                }
                if (relPath.isBlank()) rootLabel else "$rootLabel/$relPath"
            } else {
                treeUri.lastPathSegment?.takeIf { it.isNotBlank() } ?: "Выбранная папка"
            }
        }.getOrElse {
            treeUri.lastPathSegment?.takeIf { it.isNotBlank() } ?: "Выбранная папка"
        }
    }

    fun hasValidTreePermission(context: Context, treeUriString: String?): Boolean {
        val raw = treeUriString?.trim().orEmpty()
        if (raw.isBlank()) return false
        return runCatching {
            context.contentResolver.persistedUriPermissions.any { perm ->
                perm.uri.toString() == raw && perm.isWritePermission
            }
        }.getOrDefault(false)
    }

    suspend fun exportTrack(
        context: Context,
        track: Track,
        exportFolderUri: String? = null,
        exportFolderLabel: String = ""
    ): Result<TrackExportResult> = withContext(Dispatchers.IO) {
        val app = context.applicationContext as? QwstursApp
            ?: return@withContext Result.failure(IllegalStateException("Приложение не инициализировано"))
        val repository = app.repository
        val httpClient = app.okHttpClient

        val tempFiles = mutableListOf<File>()
        try {
            val configuredSettings = if (exportFolderUri == null) {
                runCatching { repository.settings.first() }.getOrNull()
            } else {
                null
            }
            val effectiveUri = (exportFolderUri ?: configuredSettings?.exportFolderUri)?.trim()?.takeIf { it.isNotBlank() }
            val effectiveLabel = exportFolderLabel.ifBlank {
                configuredSettings?.exportFolderLabel.orEmpty()
            }.ifBlank { DEFAULT_PUBLIC_FOLDER_LABEL }

            // 1. Obtain local source audio file (from offline cache or resolved stream)
            val resolvedAudio = obtainAudioSourceFile(
                cacheDir = context.cacheDir,
                repository = repository,
                httpClient = httpClient,
                track = track,
                tempFiles = tempFiles
            )
            var audioFile = resolvedAudio.file
            val audioExt = resolvedAudio.extension
            val audioMime = mimeForAudioExt(audioExt)

            // 2. Fetch cover artwork bytes (best-effort)
            val cover = obtainCoverBytes(httpClient, track.coverUrl)

            // 3. Embed ID3v2.3 metadata + attached cover into MP3 exports
            if (audioExt == "mp3") {
                val taggedMp3 = File(context.cacheDir, "qwave_export_tagged_${System.currentTimeMillis()}.mp3")
                tempFiles += taggedMp3
                val written = runCatching {
                    writeMp3WithId3v2(
                        sourceFile = audioFile,
                        destFile = taggedMp3,
                        title = track.title,
                        artist = track.artist,
                        album = track.album.ifBlank { "QWave" },
                        coverBytes = cover?.bytes,
                        coverMime = cover?.mimeType
                    )
                }.getOrDefault(false)
                if (written && taggedMp3.exists() && taggedMp3.length() > 4096L) {
                    audioFile = taggedMp3
                }
            }

            val baseName = "${sanitizeExportName(track.artist, "Unknown")} - ${sanitizeExportName(track.title, "Track")}"
            val audioDisplayName = "$baseName.$audioExt"
            val coverDisplayName = cover?.let { "$baseName.${it.extension}" }

            // 4. Write to user-selected SAF folder if available, otherwise fall back to public Music/QWave Exports
            val treeUri = effectiveUri?.let { runCatching { Uri.parse(it) }.getOrNull() }
            if (treeUri != null && hasValidTreePermission(context, effectiveUri)) {
                val safResult = runCatching {
                    writeToSafTree(
                        resolver = context.contentResolver,
                        treeUri = treeUri,
                        audioFile = audioFile,
                        audioMime = audioMime,
                        audioDisplayName = audioDisplayName,
                        cover = cover,
                        coverDisplayName = coverDisplayName
                    )
                }
                if (safResult.isSuccess) {
                    return@withContext Result.success(
                        TrackExportResult(
                            audioFileName = audioDisplayName,
                            coverFileName = if (safResult.getOrNull() == true) coverDisplayName else null,
                            folderLabel = effectiveLabel,
                            usedFallbackFolder = false
                        )
                    )
                }
            }

            val coverSaved = writeToPublicMusicFallback(
                context = context,
                track = track,
                audioFile = audioFile,
                audioMime = audioMime,
                audioDisplayName = audioDisplayName,
                cover = cover,
                coverDisplayName = coverDisplayName
            )

            Result.success(
                TrackExportResult(
                    audioFileName = audioDisplayName,
                    coverFileName = if (coverSaved) coverDisplayName else null,
                    folderLabel = DEFAULT_PUBLIC_FOLDER_LABEL,
                    usedFallbackFolder = treeUri != null
                )
            )
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            tempFiles.forEach { runCatching { if (it.exists()) it.delete() } }
        }
    }

    private data class AudioSource(val file: File, val extension: String)
    private data class CoverPayload(val bytes: ByteArray, val mimeType: String, val extension: String)

    private suspend fun obtainAudioSourceFile(
        cacheDir: File,
        repository: MusicRepository,
        httpClient: OkHttpClient,
        track: Track,
        tempFiles: MutableList<File>
    ): AudioSource {
        val localPath = track.localFilePath?.trim().orEmpty()
        if (localPath.isNotBlank()) {
            val localFile = File(localPath)
            if (localFile.exists() && localFile.isFile && localFile.length() > 4096L) {
                val ext = detectAudioExtension(localFile, localFile.extension, null)
                return AudioSource(localFile, ext)
            }
        }

        val stream = repository.resolveStreamForTrack(track, progressiveOnly = true).getOrThrow()
        if (stream.audioUrl.startsWith("file://", ignoreCase = true)) {
            val filePath = Uri.parse(stream.audioUrl).path.orEmpty()
            val localFile = File(filePath)
            if (localFile.exists() && localFile.length() > 4096L) {
                val ext = detectAudioExtension(localFile, localFile.extension, stream.mimeType)
                return AudioSource(localFile, ext)
            }
        }

        if (!stream.audioUrl.startsWith("http://", ignoreCase = true) &&
            !stream.audioUrl.startsWith("https://", ignoreCase = true)
        ) {
            throw IllegalStateException("Неподдерживаемый источник аудиопотока")
        }

        val tempSrc = File(cacheDir, "qwave_export_src_${System.currentTimeMillis()}.tmp")
        tempFiles += tempSrc

        val request = Request.Builder()
            .url(stream.audioUrl)
            .header("User-Agent", stream.audioUserAgent ?: MultiSourceAudioClient.WEB_USER_AGENT)
            .header("Accept", "*/*")
            .get()
            .build()

        var responseMime: String? = null
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("Сервер вернул код ${response.code}")
            }
            val contentType = response.header("Content-Type")?.lowercase().orEmpty()
            if (contentType.contains("text/html") || contentType.contains("mpegurl")) {
                throw IllegalStateException("Поток не является прямым аудиофайлом")
            }
            responseMime = contentType.ifBlank { stream.mimeType }
            val body = response.body ?: throw IllegalStateException("Пустой аудиопоток")
            body.byteStream().use { input ->
                FileOutputStream(tempSrc).use { output ->
                    input.copyTo(output, bufferSize = 32 * 1024)
                }
            }
        }

        if (!tempSrc.exists() || tempSrc.length() < 4096L) {
            throw IllegalStateException("Не удалось скачать аудиофайл для экспорта")
        }

        val ext = detectAudioExtension(tempSrc, Uri.parse(stream.audioUrl).lastPathSegment.orEmpty(), responseMime)
        return AudioSource(tempSrc, ext)
    }

    private fun obtainCoverBytes(httpClient: OkHttpClient, rawCoverUrl: String?): CoverPayload? {
        val upgraded = upgradeArtworkUrl(rawCoverUrl) ?: return null
        if (upgraded.startsWith("file://", ignoreCase = true)) {
            val file = File(Uri.parse(upgraded).path.orEmpty())
            if (file.exists() && file.length() > 64L) {
                val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
                val mime = when (file.extension.lowercase()) {
                    "png" -> "image/png"
                    "webp" -> "image/webp"
                    else -> "image/jpeg"
                }
                return CoverPayload(bytes, mime, extForImageMime(mime))
            }
            return null
        }
        if (!upgraded.startsWith("http://", ignoreCase = true) &&
            !upgraded.startsWith("https://", ignoreCase = true)
        ) {
            return null
        }

        return runCatching {
            val reqBuilder = Request.Builder()
                .url(upgraded)
                .header("User-Agent", MultiSourceAudioClient.WEB_USER_AGENT)
                .get()
            if (upgraded.contains("hitmcdn", ignoreCase = true) || upgraded.contains("hitmotop", ignoreCase = true)) {
                reqBuilder.header("Referer", "https://rus.hitmotop.com/")
            }
            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val rawMime = resp.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase().orEmpty()
                if (!rawMime.startsWith("image/")) return@use null
                val bytes = resp.body?.bytes() ?: return@use null
                if (bytes.size <= 64) return@use null
                val mime = when {
                    rawMime.contains("png") -> "image/png"
                    rawMime.contains("webp") -> "image/webp"
                    else -> "image/jpeg"
                }
                CoverPayload(bytes, mime, extForImageMime(mime))
            }
        }.getOrNull()
    }

    private fun writeToSafTree(
        resolver: ContentResolver,
        treeUri: Uri,
        audioFile: File,
        audioMime: String,
        audioDisplayName: String,
        cover: CoverPayload?,
        coverDisplayName: String?
    ): Boolean {
        writeSafDocument(resolver, treeUri, audioMime, audioDisplayName) { out ->
            FileInputStream(audioFile).use { input ->
                input.copyTo(out, bufferSize = 32 * 1024)
            }
        }
        if (cover != null && coverDisplayName != null) {
            return runCatching {
                writeSafDocument(resolver, treeUri, cover.mimeType, coverDisplayName) { out ->
                    out.write(cover.bytes)
                }
                true
            }.getOrDefault(false)
        }
        return false
    }

    private fun writeSafDocument(
        resolver: ContentResolver,
        treeUri: Uri,
        mimeType: String,
        displayName: String,
        writer: (java.io.OutputStream) -> Unit
    ) {
        val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)
        val existingUri = findSafChildUri(resolver, treeUri, treeDocId, displayName)
        if (existingUri != null) {
            val wroteExisting = runCatching {
                resolver.openOutputStream(existingUri, "wt")?.use(writer)
                    ?: throw IllegalStateException("Не удалось открыть поток записи")
                true
            }.getOrDefault(false)
            if (wroteExisting) return
            runCatching { DocumentsContract.deleteDocument(resolver, existingUri) }
        }

        val createdUri = DocumentsContract.createDocument(resolver, parentDocUri, mimeType, displayName)
            ?: throw IllegalStateException("Не удалось создать файл в выбранной папке")
        resolver.openOutputStream(createdUri, "w")?.use(writer)
            ?: throw IllegalStateException("Не удалось записать файл в выбранную папку")
    }

    private fun findSafChildUri(
        resolver: ContentResolver,
        treeUri: Uri,
        treeDocId: String,
        displayName: String
    ): Uri? {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME
        )
        return runCatching {
            resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                if (idIdx < 0 || nameIdx < 0) return@use null
                while (cursor.moveToNext()) {
                    if (cursor.getString(nameIdx) == displayName) {
                        val docId = cursor.getString(idIdx)
                        return@use DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    }
                }
                null
            }
        }.getOrNull()
    }

    private fun writeToPublicMusicFallback(
        context: Context,
        track: Track,
        audioFile: File,
        audioMime: String,
        audioDisplayName: String,
        cover: CoverPayload?,
        coverDisplayName: String?
    ): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val audioValues = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, audioDisplayName)
                put(MediaStore.MediaColumns.MIME_TYPE, audioMime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/QWave Exports")
                put(MediaStore.Audio.Media.TITLE, track.title)
                put(MediaStore.Audio.Media.ARTIST, track.artist)
                put(MediaStore.Audio.Media.IS_MUSIC, 1)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val audioUri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, audioValues)
                ?: throw IllegalStateException("Не удалось сохранить аудио в Music/QWave Exports")
            try {
                resolver.openOutputStream(audioUri)?.use { out ->
                    FileInputStream(audioFile).use { input ->
                        input.copyTo(out, bufferSize = 32 * 1024)
                    }
                } ?: throw IllegalStateException("Не удалось записать аудиофайл")
                audioValues.clear()
                audioValues.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(audioUri, audioValues, null, null)
            } catch (t: Throwable) {
                runCatching { resolver.delete(audioUri, null, null) }
                throw t
            }

            if (cover != null && coverDisplayName != null) {
                return runCatching {
                    val imgValues = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, coverDisplayName)
                        put(MediaStore.MediaColumns.MIME_TYPE, cover.mimeType)
                        put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/QWave Exports")
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    }
                    val imgUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, imgValues)
                        ?: return@runCatching false
                    try {
                        resolver.openOutputStream(imgUri)?.use { it.write(cover.bytes) }
                            ?: return@runCatching false
                        imgValues.clear()
                        imgValues.put(MediaStore.MediaColumns.IS_PENDING, 0)
                        resolver.update(imgUri, imgValues, null, null)
                        true
                    } catch (_: Throwable) {
                        runCatching { resolver.delete(imgUri, null, null) }
                        false
                    }
                }.getOrDefault(false)
            }
            return false
        }

        @Suppress("DEPRECATION")
        val legacyPublicDir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
            "QWave Exports"
        )
        val targetDir = runCatching {
            if (!legacyPublicDir.exists()) legacyPublicDir.mkdirs()
            check(legacyPublicDir.exists() && legacyPublicDir.canWrite())
            legacyPublicDir
        }.getOrElse {
            File(context.getExternalFilesDir(Environment.DIRECTORY_MUSIC), "QWave Exports").apply { mkdirs() }
        }

        val outAudio = File(targetDir, audioDisplayName)
        audioFile.copyTo(outAudio, overwrite = true)

        if (cover != null && coverDisplayName != null) {
            return runCatching {
                File(targetDir, coverDisplayName).writeBytes(cover.bytes)
                true
            }.getOrDefault(false)
        }
        return false
    }

    private fun detectAudioExtension(file: File, hintNameOrExt: String, mimeType: String?): String {
        val header = ByteArray(16)
        val readCount = runCatching {
            FileInputStream(file).use { it.read(header) }
        }.getOrDefault(0)
        if (readCount >= 4) {
            if (header[0] == 'I'.code.toByte() && header[1] == 'D'.code.toByte() && header[2] == '3'.code.toByte()) {
                return "mp3"
            }
            val b0 = header[0].toInt() and 0xFF
            val b1 = header[1].toInt() and 0xFF
            if (b0 == 0xFF && (b1 and 0xE0) == 0xE0) {
                return "mp3"
            }
            if (readCount >= 8 && header[4] == 'f'.code.toByte() && header[5] == 't'.code.toByte() &&
                header[6] == 'y'.code.toByte() && header[7] == 'p'.code.toByte()
            ) {
                return "m4a"
            }
            if (header[0] == 'O'.code.toByte() && header[1] == 'g'.code.toByte() &&
                header[2] == 'g'.code.toByte() && header[3] == 'S'.code.toByte()
            ) {
                return "opus"
            }
            if (header[0] == 'f'.code.toByte() && header[1] == 'L'.code.toByte() &&
                header[2] == 'a'.code.toByte() && header[3] == 'C'.code.toByte()
            ) {
                return "flac"
            }
        }
        val mime = mimeType?.lowercase().orEmpty()
        val hint = hintNameOrExt.lowercase()
        return when {
            mime.contains("mpeg") || hint.endsWith("mp3") -> "mp3"
            mime.contains("mp4") || mime.contains("aac") || hint.endsWith("m4a") -> "m4a"
            mime.contains("webm") || hint.endsWith("webm") -> "webm"
            mime.contains("opus") || mime.contains("ogg") || hint.endsWith("opus") || hint.endsWith("ogg") -> "opus"
            mime.contains("flac") || hint.endsWith("flac") -> "flac"
            else -> "m4a"
        }
    }

    private fun mimeForAudioExt(ext: String): String = when (ext.lowercase()) {
        "mp3" -> "audio/mpeg"
        "m4a", "mp4" -> "audio/mp4"
        "opus", "ogg" -> "audio/ogg"
        "webm" -> "audio/webm"
        "flac" -> "audio/flac"
        else -> "audio/mpeg"
    }

    private fun extForImageMime(mime: String): String = when {
        mime.contains("png") -> "png"
        mime.contains("webp") -> "webp"
        else -> "jpg"
    }

    private fun writeMp3WithId3v2(
        sourceFile: File,
        destFile: File,
        title: String,
        artist: String,
        album: String,
        coverBytes: ByteArray?,
        coverMime: String?
    ): Boolean {
        val framesOut = ByteArrayOutputStream()
        writeId3TextFrame(framesOut, "TIT2", title)
        writeId3TextFrame(framesOut, "TPE1", artist)
        writeId3TextFrame(framesOut, "TALB", album)
        if (coverBytes != null && coverBytes.size > 64 && !coverMime.isNullOrBlank()) {
            writeId3ApicFrame(framesOut, coverMime, coverBytes)
        }
        val frames = framesOut.toByteArray()
        val syncSafeSize = encodeSyncSafeInt(frames.size)

        var skipBytes = 0L
        val head = ByteArray(10)
        FileInputStream(sourceFile).use { input ->
            if (input.read(head) == 10 &&
                head[0] == 'I'.code.toByte() &&
                head[1] == 'D'.code.toByte() &&
                head[2] == '3'.code.toByte() &&
                (head[3].toInt() and 0xFF) in 2..4
            ) {
                val tagPayloadSize = ((head[6].toInt() and 0x7F) shl 21) or
                    ((head[7].toInt() and 0x7F) shl 14) or
                    ((head[8].toInt() and 0x7F) shl 7) or
                    (head[9].toInt() and 0x7F)
                val totalExistingTag = 10L + tagPayloadSize.toLong()
                if (totalExistingTag in 10L until sourceFile.length()) {
                    skipBytes = totalExistingTag
                }
            }
        }

        FileOutputStream(destFile).use { out ->
            out.write(byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 3, 0, 0))
            out.write(syncSafeSize)
            out.write(frames)
            FileInputStream(sourceFile).use { input ->
                if (skipBytes > 0L) {
                    var remaining = skipBytes
                    while (remaining > 0L) {
                        val skipped = input.skip(remaining)
                        if (skipped <= 0L) break
                        remaining -= skipped
                    }
                }
                input.copyTo(out, bufferSize = 32 * 1024)
            }
        }
        return true
    }

    private fun writeId3TextFrame(out: ByteArrayOutputStream, frameId: String, text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val encoded = clean.toByteArray(StandardCharsets.UTF_16LE)
        val payloadSize = 1 + 2 + encoded.size
        out.write(frameId.toByteArray(StandardCharsets.US_ASCII))
        out.write(ByteBuffer.allocate(4).putInt(payloadSize).array())
        out.write(0)
        out.write(0)
        out.write(1) // UTF-16 with BOM
        out.write(0xFF)
        out.write(0xFE)
        out.write(encoded)
    }

    private fun writeId3ApicFrame(out: ByteArrayOutputStream, mime: String, imageBytes: ByteArray) {
        val mimeBytes = mime.toByteArray(StandardCharsets.ISO_8859_1)
        val payloadSize = 1 + mimeBytes.size + 1 + 1 + 1 + imageBytes.size
        out.write("APIC".toByteArray(StandardCharsets.US_ASCII))
        out.write(ByteBuffer.allocate(4).putInt(payloadSize).array())
        out.write(0)
        out.write(0)
        out.write(0) // ISO-8859-1 encoding for mime & empty description
        out.write(mimeBytes)
        out.write(0) // null-terminated mime
        out.write(3) // Picture type: Cover (front)
        out.write(0) // empty description
        out.write(imageBytes)
    }

    private fun encodeSyncSafeInt(value: Int): ByteArray = byteArrayOf(
        ((value shr 21) and 0x7F).toByte(),
        ((value shr 14) and 0x7F).toByte(),
        ((value shr 7) and 0x7F).toByte(),
        (value and 0x7F).toByte()
    )
}

package com.ahxin.nuntia.core.common

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

data class AudioCacheStats(
    val fileCount: Int,
    val totalBytes: Long
)

/**
 * 自定义本地音频私有化存储与清理管理器。
 *
 * @description 通过 SAF 导入本地音频文件，执行 10 MB 体积与可解码性校验，按 SHA-256 哈希去重拷贝至应用私有目录 `filesDir/audio/`，并在任务删除或更换音源时回收无引用孤儿文件。
 * @author Ahxin
 * @date 2026-11-24
 */
class AudioFileManager(private val context: Context) {

    companion object {
        const val MAX_AUDIO_SIZE_BYTES = 10L * 1024L * 1024L // 10 MB
        private const val AUDIO_DIR_NAME = "audio"
    }

    private fun audioDir(): File =
        File(context.filesDir, AUDIO_DIR_NAME).apply { if (!exists()) mkdirs() }

    /**
     * Imports an audio document via SAF:
     * 1. Enforces <= 10 MB size limit.
     * 2. Verifies decodability via MediaMetadataRetriever.
     * 3. Deduplicates by SHA-256 content hash inside `filesDir/audio/`.
     */
    suspend fun importFromSafUri(uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            var displayName: String? = null
            var reportedSize = -1L
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) displayName = cursor.getString(nameIdx)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) reportedSize = cursor.getLong(sizeIdx)
                }
            }
            if (reportedSize > MAX_AUDIO_SIZE_BYTES) {
                throw IllegalArgumentException("音频文件超过 10 MB 上限，请选择更短的提示音")
            }

            val ext = displayName?.substringAfterLast('.', "")
                ?.lowercase()
                ?.takeIf { it in setOf("mp3", "ogg", "wav", "m4a", "aac", "flac") }
                ?: "audio"

            val tempFile = File.createTempFile("nuntia_import_", ".$ext", context.cacheDir)
            try {
                val digest = MessageDigest.getInstance("SHA-256")
                var totalRead = 0L
                resolver.openInputStream(uri)?.use { input ->
                    tempFile.outputStream().use { output ->
                        val buffer = ByteArray(8192)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            totalRead += read
                            if (totalRead > MAX_AUDIO_SIZE_BYTES) {
                                throw IllegalArgumentException("音频文件超过 10 MB 上限")
                            }
                            digest.update(buffer, 0, read)
                            output.write(buffer, 0, read)
                        }
                    }
                } ?: throw IllegalArgumentException("无法读取所选音频文件")

                if (totalRead <= 0L) {
                    throw IllegalArgumentException("所选音频文件为空")
                }

                // Verify decodability
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(tempFile.absolutePath)
                    val hasAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)
                    val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    if (hasAudio == null && duration <= 0L) {
                        throw IllegalArgumentException("系统无法解码该音频格式，请尝试 MP3 / OGG / WAV")
                    }
                } finally {
                    runCatching { retriever.release() }
                }

                val shaHex = digest.digest().joinToString("") { "%02x".format(it) }.take(24)
                val targetName = "${shaHex}.$ext"
                val targetFile = File(audioDir(), targetName)
                if (!targetFile.exists()) {
                    tempFile.copyTo(targetFile, overwrite = true)
                }
                targetName
            } finally {
                tempFile.delete()
            }
        }
    }

    fun resolveFile(relativeName: String?): File? {
        if (relativeName.isNullOrBlank()) return null
        val candidate = File(audioDir(), relativeName)
        return candidate.takeIf { it.exists() && it.isFile }
    }

    suspend fun cleanupOrphans(referencedRelativePaths: Set<String>): Int = withContext(Dispatchers.IO) {
        val files = audioDir().listFiles().orEmpty()
        var deleted = 0
        for (file in files) {
            if (file.isFile && file.name !in referencedRelativePaths) {
                if (file.delete()) deleted++
            }
        }
        deleted
    }

    suspend fun getCacheStats(): AudioCacheStats = withContext(Dispatchers.IO) {
        val files = audioDir().listFiles()?.filter { it.isFile }.orEmpty()
        AudioCacheStats(
            fileCount = files.size,
            totalBytes = files.sumOf { it.length() }
        )
    }
}

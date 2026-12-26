package com.willian.mp3pro.lyrics

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.willian.mp3pro.data.Http
import com.willian.mp3pro.data.Offline
import com.willian.mp3pro.data.OneDriveClient
import com.willian.mp3pro.data.OpenAudio
import okhttp3.Request
import java.io.InputStream

/**
 * Letra que acompanha a própria música: gravada dentro do arquivo ou num .lrc de mesmo nome
 * na mesma pasta (OneDrive ou pasta escolhida no celular). Falhas contam como "não tem".
 */
object FileLyrics {
    const val NAME = "arquivo da música"

    /** Na internet, lê no máximo isto do começo da música. */
    private const val REMOTE_LIMIT = 3L * 1024 * 1024

    /** Bloqueante: use fora da thread principal. */
    fun read(context: Context, mediaId: String, durationMs: Long): FoundLyrics? {
        val id = LyricsStore.normalize(mediaId)
        if (id.isEmpty()) return null
        var text: List<LyricLine>? = null
        for (step in listOf({ beside(context, id) }, { inside(context, id) })) {
            val lines = try {
                step()
            } catch (e: Exception) {
                null
            } ?: continue
            if (!LyricsStore.isPlain(lines) && LyricsMatch.linesFit(lines, durationMs)) return FoundLyrics(lines, NAME)
            if (text == null) text = LyricsStore.plainOf(lines)
        }
        return text?.takeIf { it.isNotEmpty() }?.let { FoundLyrics(it, NAME) }
    }

    private fun beside(context: Context, id: String): List<LyricLine>? {
        val bytes = when {
            id.startsWith(OpenAudio.PREFIX) -> null
            id.startsWith("local:") -> null // o Android não deixa ler o arquivo vizinho
            id.startsWith("content://") -> {
                val uri = Uri.parse(id)
                val name = DocumentsContract.getDocumentId(uri).substringBeforeLast('.') + ".lrc"
                val lrc = DocumentsContract.buildDocumentUriUsingTree(uri, name)
                context.contentResolver.openInputStream(lrc)?.use { it.readBytes() }
            }
            else -> OneDriveClient.get(context).lyricsFile(id)
        } ?: return null
        return TagLyrics.linesOf(TagLyrics.decodeText(bytes))
    }

    private fun inside(context: Context, id: String): List<LyricLine>? {
        fun open(uri: Uri): InputStream? = context.contentResolver.openInputStream(uri)
        if (id.startsWith("content://")) return open(Uri.parse(id))?.use { TagLyrics.read(it) }
        if (id.startsWith(OpenAudio.PREFIX)) {
            return OpenAudio.fileOf(context, id)?.inputStream()?.use { TagLyrics.read(it) }
        }
        if (id.startsWith("local:")) {
            val num = id.removePrefix("local:").toLongOrNull() ?: return null
            val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, num)
            return open(uri)?.use { TagLyrics.read(it) }
        }
        Offline.fileOf(id)?.let { f -> return f.inputStream().use { TagLyrics.read(it) } }

        val request = Request.Builder().url(OneDriveClient.get(context).downloadUrl(id))
            .header("Range", "bytes=0-${REMOTE_LIMIT - 1}").build()
        return Http.client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) null
            else resp.body?.byteStream()?.let { TagLyrics.read(it, REMOTE_LIMIT) }
        }
    }
}

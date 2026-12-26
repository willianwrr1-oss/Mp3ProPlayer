package com.willian.mp3pro.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** O que tocar quando outro app manda abrir uma música. */
class OpenedAudio(val queue: List<RemoteEntry>, val index: Int)

/**
 * Músicas abertas por outro app ("Abrir com" ou player padrão).
 *
 * Se a música está na lista do celular, toca de lá, com as outras da mesma pasta na fila.
 * Se não está (anexo de mensagem, nuvem, sem permissão), guarda uma cópia temporária: o
 * acesso que o outro app empresta termina quando a tela fecha, e a música pararia no meio.
 */
object OpenAudio {
    const val PREFIX = "aberta:"
    private const val COPY_LIMIT = 300L * 1024 * 1024

    suspend fun resolve(context: Context, uri: Uri, mime: String?): OpenedAudio = withContext(Dispatchers.IO) {
        val (name, size) = nameAndSize(context, uri)
        val tracks = try {
            LocalLibrary.scan(context)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList() // sem permissão "Música e áudio"
        }
        val id = mediaIdOf(uri.authority.orEmpty(), uri.path.orEmpty(), uri.lastPathSegment.orEmpty())
        val here = find(tracks, id, name, size)
        if (here != null) {
            val queue = queueOf(tracks, here)
            return@withContext OpenedAudio(queue.map { it.toEntry() }, queue.indexOf(here))
        }

        val fileName = withExtension(name, mime)
        val key = "$PREFIX$fileName|$size"
        val copy = copy(context, uri, key, fileName, size) { ensureActive() }
        val tags = tags(context, copy, uri)
        val entry = RemoteEntry(
            name = fileName, path = key, isFolder = false, size = copy?.length() ?: size,
            contentUrl = (if (copy != null) Uri.fromFile(copy) else uri).toString(),
            // sem artista na etiqueta, vale o nome do arquivo ("Título - Artista")
            metaTitle = tags.first.takeIf { tags.second.isNotBlank() }, metaArtist = tags.second
        )
        OpenedAudio(listOf(entry), 0)
    }

    /** Cópia temporária de uma música aberta, se ainda existir. */
    fun fileOf(context: Context, id: String): File? {
        val start = sha1(id) + "."
        return folder(context).listFiles()?.firstOrNull { it.name.startsWith(start) && !it.name.endsWith(".part") }
    }

    // ---- lógica sem Android ----------------------------------------------------------------

    /** Número da música no índice do Android, quando o endereço já o traz. */
    fun mediaIdOf(authority: String, path: String, last: String): Long? = when (authority.substringAfterLast('@')) {
        "media" -> if (path.contains("/audio/media/") || path.contains("/file/")) last.toLongOrNull() else null
        "com.android.providers.media.documents" -> last.takeIf { it.startsWith("audio:") }?.substringAfter(':')?.toLongOrNull()
        "com.android.providers.downloads.documents" -> last.takeIf { it.startsWith("msf:") }?.substringAfter(':')?.toLongOrNull()
        else -> null
    }

    /** Pelo número; senão, por nome e tamanho iguais (cada gerenciador de arquivos usa um endereço). */
    fun find(tracks: List<LocalTrack>, id: Long?, name: String, size: Long): LocalTrack? {
        if (id != null) tracks.firstOrNull { it.id == id }?.let { return it }
        if (name.isEmpty() || size <= 0) return null
        return tracks.firstOrNull { it.size == size && it.name.equals(name, ignoreCase = true) }
    }

    /** As músicas da mesma pasta; áudios de mensagens (Android/media) tocam sozinhos. */
    fun queueOf(tracks: List<LocalTrack>, track: LocalTrack): List<LocalTrack> =
        if (track.dir.startsWith("Android/", ignoreCase = true)) listOf(track)
        else tracks.filter { it.dir == track.dir }

    // ---- leitura -------------------------------------------------------------------------

    private fun nameAndSize(context: Context, uri: Uri): Pair<String, Long> {
        val fallback = uri.lastPathSegment.orEmpty().substringAfterLast('/')
        if (uri.scheme == "file") return fallback to File(uri.path.orEmpty()).length()
        return try {
            context.contentResolver.query(
                uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null
            )?.use { c ->
                if (!c.moveToFirst()) return@use null
                val iName = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val iSize = c.getColumnIndex(OpenableColumns.SIZE)
                val name = if (iName >= 0) c.getString(iName) else null
                val size = if (iSize >= 0 && !c.isNull(iSize)) c.getLong(iSize) else 0L
                (name?.takeIf { it.isNotBlank() } ?: fallback) to size
            } ?: (fallback to 0L)
        } catch (e: Exception) {
            fallback to 0L
        }
    }

    private fun withExtension(name: String, mime: String?): String {
        val base = name.replace('/', ' ').trim().ifEmpty { "Música" }
        if (AudioFormats.isAudio(base)) return base
        val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime?.substringBefore(';')?.trim())
        return "$base.${ext ?: "mp3"}"
    }

    private fun folder(context: Context) = File(context.cacheDir, "aberta")

    /** Null = grande demais para copiar: toca direto do endereço recebido. */
    private fun copy(
        context: Context, uri: Uri, key: String, name: String, size: Long, checkCancelled: () -> Unit
    ): File? {
        val dir = folder(context).apply { mkdirs() }
        val target = File(dir, sha1(key) + "." + name.substringAfterLast('.').lowercase())
        if (size > 0 && target.length() == size) return target
        if (size > COPY_LIMIT || size > dir.usableSpace / 2) return null

        val part = File(dir, target.name + ".part")
        val complete = try {
            val input = context.contentResolver.openInputStream(uri) ?: throw IOException("arquivo indisponível")
            input.use { source ->
                part.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (done <= COPY_LIMIT) {
                        checkCancelled()
                        val n = source.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                    }
                    if (done == 0L) throw IOException("arquivo vazio")
                    done <= COPY_LIMIT
                }
            }
        } catch (e: Exception) {
            part.delete()
            throw e
        }
        if (!complete || !part.renameTo(target)) {
            part.delete()
            return null
        }
        // Só a última música aberta fica guardada.
        dir.listFiles()?.forEach { if (it.name != target.name) it.delete() }
        return target
    }

    private fun tags(context: Context, copy: File?, uri: Uri): Pair<String, String> {
        val reader = MediaMetadataRetriever()
        return try {
            if (copy != null) reader.setDataSource(copy.path) else reader.setDataSource(context, uri)
            reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE).orEmpty().trim() to
                reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty().trim()
        } catch (e: Exception) {
            "" to ""
        } finally {
            try {
                reader.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun sha1(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}

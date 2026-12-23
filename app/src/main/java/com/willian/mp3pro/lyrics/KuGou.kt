package com.willian.mp3pro.lyrics

import com.willian.mp3pro.data.Http
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Letras com tempos do KuGou Music. API não oficial, sem chave: qualquer falha passa para a próxima fonte. */
object KuGou {
    const val NAME = "KuGou"

    private val client: OkHttpClient by lazy {
        Http.client.newBuilder().callTimeout(15, TimeUnit.SECONDS).build()
    }

    /** Músicas encontradas, ainda sem a letra (ver [lyrics]). */
    fun search(q: LyricsQuery): List<LyricsCandidate> {
        val words = listOf(q.title, q.artist).filter { it.isNotBlank() }.joinToString(" - ")
        if (words.isEmpty()) return emptyList()
        val url = "https://mobileservice.kugou.com/api/v3/search/song".toHttpUrl().newBuilder()
            .addQueryParameter("version", "9108")
            .addQueryParameter("plat", "0")
            .addQueryParameter("pagesize", "10")
            .addQueryParameter("showtype", "0")
            .addQueryParameter("keyword", words)
            .build()
        val songs = get(url)?.optJSONObject("data")?.optJSONArray("info") ?: return emptyList()
        return (0 until songs.length()).mapNotNull { i ->
            val o = songs.optJSONObject(i) ?: return@mapNotNull null
            val hash = o.optString("hash", "")
            // "filename" vem como "Artista - Título"
            val file = o.optString("filename", "")
            val title = o.optString("songname", "").ifEmpty { file.substringAfter(" - ") }
            if (hash.isEmpty() || title.isEmpty()) return@mapNotNull null
            LyricsCandidate(
                source = NAME, title = title,
                artist = o.optString("singername", "").ifEmpty { file.substringBefore(" - ", "") },
                album = o.optString("album_name", ""), durationMs = o.optLong("duration", 0L) * 1000,
                synced = null, plain = null, remoteKey = hash
            )
        }
    }

    fun lyrics(c: LyricsCandidate): List<LyricLine>? {
        val search = "https://lyrics.kugou.com/search".toHttpUrl().newBuilder()
            .addQueryParameter("ver", "1").addQueryParameter("man", "yes").addQueryParameter("client", "pc")
            .addQueryParameter("hash", c.remoteKey)
            .build()
        val first = get(search)?.optJSONArray("candidates")?.optJSONObject(0) ?: return null
        val id = first.optString("id", "")
        val key = first.optString("accesskey", "")
        if (id.isEmpty() || key.isEmpty()) return null
        val download = "https://lyrics.kugou.com/download".toHttpUrl().newBuilder()
            .addQueryParameter("ver", "1").addQueryParameter("client", "pc")
            .addQueryParameter("fmt", "lrc").addQueryParameter("charset", "utf8")
            .addQueryParameter("id", id).addQueryParameter("accesskey", key)
            .build()
        val content = get(download)?.optString("content", "").orEmpty()
        val text = try {
            String(java.util.Base64.getMimeDecoder().decode(content), Charsets.UTF_8)
        } catch (e: IllegalArgumentException) {
            return null
        }
        return LyricsCleaner.clean(LyricsStore.parse(text), c.title)
    }

    private fun get(url: HttpUrl): JSONObject? {
        client.newCall(Request.Builder().url(url).build()).execute().use { resp ->
            if (resp.code == 404) return null
            if (!resp.isSuccessful) throw IOException("KuGou (HTTP ${resp.code})")
            val text = resp.body?.string().orEmpty()
            // às vezes o JSON vem entre comentários HTML
            val from = text.indexOf('{')
            val to = text.lastIndexOf('}')
            return if (from < 0 || to < from) null else JSONObject(text.substring(from, to + 1))
        }
    }
}

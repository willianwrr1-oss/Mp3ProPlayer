package com.willian.mp3pro.lyrics

import com.willian.mp3pro.data.Http
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException

/**
 * Letras sincronizadas do NetEase Cloud Music (music.163.com). A API não é oficial,
 * então o app trata qualquer falha como "não achei" e segue para a próxima fonte.
 */
object NetEase {
    const val NAME = "NetEase"
    private const val UA =
        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"

    // Linhas de ficha técnica que vêm junto com a letra
    private val credit = Regex(
        """^\s*(作词|作曲|编曲|制作人?|监制|混音|母带|录音|和声|吉他|贝斯|鼓|键盘|词|曲|OP|SP|ISRC|lyrics?|lyricist|composer|""" +
            """composed|producer|produced|arranger|arranged|mixing|mixed|mastering|mastered|written|publisher)\s*(by)?\s*(?::|：)""",
        RegexOption.IGNORE_CASE
    )
    private val noLyrics = Regex("纯音乐|暂无歌词|没有填词")

    /** Músicas encontradas, ainda sem a letra (ver [lyrics]). */
    fun search(q: LyricsQuery): List<LyricsCandidate> {
        val query = (q.title + " " + q.artist).trim()
        if (query.isBlank()) return emptyList()
        val url = "https://music.163.com/api/search/get/web".toHttpUrl().newBuilder()
            .addQueryParameter("s", query)
            .addQueryParameter("type", "1")
            .addQueryParameter("offset", "0")
            .addQueryParameter("limit", "10")
            .addQueryParameter("total", "true")
            .build()
        val songs = JSONObject(get(url.toString()) ?: return emptyList())
            .optJSONObject("result")?.optJSONArray("songs") ?: return emptyList()
        return (0 until songs.length()).mapNotNull { i ->
            val o = songs.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optLong("id", 0L)
            if (id == 0L) return@mapNotNull null
            val people = o.optJSONArray("artists") ?: o.optJSONArray("ar")
            val artist = if (people == null) "" else (0 until people.length())
                .mapNotNull { people.optJSONObject(it)?.optString("name", "") }.joinToString(", ")
            LyricsCandidate(
                source = NAME, title = o.optString("name", ""), artist = artist,
                album = (o.optJSONObject("album") ?: o.optJSONObject("al"))?.optString("name", "").orEmpty(),
                durationMs = o.optLong("duration", o.optLong("dt", 0L)),
                synced = null, plain = null, remoteId = id
            )
        }
    }

    /** Baixa a letra com tempos de uma música encontrada em [search]. */
    fun lyrics(id: Long): List<LyricLine>? {
        val url = "https://music.163.com/api/song/lyric".toHttpUrl().newBuilder()
            .addQueryParameter("id", id.toString())
            .addQueryParameter("lv", "1")
            .addQueryParameter("kv", "1")
            .addQueryParameter("tv", "-1")
            .build()
        val text = JSONObject(get(url.toString()) ?: return null)
            .optJSONObject("lrc")?.optString("lyric", "") ?: return null
        if (noLyrics.containsMatchIn(text)) return null
        return LyricsStore.parse(text).filterNot { credit.containsMatchIn(it.text) }
            .takeIf { list -> list.count { it.text.isNotEmpty() } >= 4 }
    }

    private fun get(url: String): String? {
        val req = Request.Builder().url(url)
            .header("User-Agent", UA)
            .header("Referer", "https://music.163.com")
            .build()
        Http.client.newCall(req).execute().use { resp ->
            if (resp.code == 404) return null
            if (!resp.isSuccessful) throw IOException("NetEase (HTTP ${resp.code})")
            return resp.body?.string()
        }
    }
}

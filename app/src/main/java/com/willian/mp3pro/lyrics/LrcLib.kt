package com.willian.mp3pro.lyrics

import com.willian.mp3pro.data.Http
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Letras do LRCLIB (lrclib.net), serviço aberto e gratuito, sem chave.
 * Só o título, o artista e a duração da música são enviados.
 */
object LrcLib {
    const val NAME = "LRCLIB"
    private const val BASE = "https://lrclib.net/api"
    private const val AGENT = "MP3ProPlayer/1.12"

    private val client: OkHttpClient by lazy {
        Http.client.newBuilder().callTimeout(20, TimeUnit.SECONDS).build()
    }

    /** Busca exata; o serviço aceita cerca de 2 s de diferença na duração. */
    fun exact(q: LyricsQuery, durationMs: Long): LyricsCandidate? {
        val seconds = (durationMs + 500) / 1000
        if (q.title.isBlank() || q.artist.isBlank() || seconds <= 0) return null
        val url = "$BASE/get".toHttpUrl().newBuilder()
            .addQueryParameter("track_name", q.title)
            .addQueryParameter("artist_name", q.artist)
            .addQueryParameter("duration", seconds.toString())
            .build()
        return get(url.toString())?.let { candidate(JSONObject(it)) }
    }

    /** Busca por campos. */
    fun byFields(q: LyricsQuery): List<LyricsCandidate> {
        if (q.title.isBlank()) return emptyList()
        val b = "$BASE/search".toHttpUrl().newBuilder().addQueryParameter("track_name", q.title)
        if (q.artist.isNotBlank()) b.addQueryParameter("artist_name", q.artist)
        return list(b.build().toString())
    }

    /** Busca livre, em título, artista e álbum. */
    fun byText(text: String): List<LyricsCandidate> {
        if (text.isBlank()) return emptyList()
        return list("$BASE/search".toHttpUrl().newBuilder().addQueryParameter("q", text).build().toString())
    }

    private fun list(url: String): List<LyricsCandidate> {
        val arr = JSONArray(get(url) ?: return emptyList())
        return (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { candidate(it) } }
    }

    private fun text(o: JSONObject, key: String): String =
        if (o.isNull(key)) "" else o.optString(key, "")

    private fun candidate(o: JSONObject): LyricsCandidate = LyricsCandidate(
        source = NAME,
        title = text(o, "trackName").ifEmpty { text(o, "name") },
        artist = text(o, "artistName"),
        album = text(o, "albumName"),
        durationMs = if (o.isNull("duration")) 0L else (o.optDouble("duration", 0.0) * 1000).toLong(),
        synced = text(o, "syncedLyrics").takeIf { it.isNotBlank() }
            ?.let { LyricsStore.parse(it) }?.takeIf { it.isNotEmpty() },
        plain = text(o, "plainLyrics").takeIf { it.isNotBlank() },
        instrumental = o.optBoolean("instrumental", false)
    )

    /** Null = não achou. Tenta de novo se o serviço está sobrecarregado (HTTP 5xx ou 429). */
    private fun get(url: String): String? {
        var lastCode = 0
        for (wait in longArrayOf(0L, 1500L, 4000L)) {
            if (wait > 0) Thread.sleep(wait)
            val req = Request.Builder().url(url).header("User-Agent", AGENT).build()
            client.newCall(req).execute().use { resp ->
                lastCode = resp.code
                if (resp.isSuccessful) return resp.body?.string()
                if (resp.code < 500 && resp.code != 429) return null
            }
        }
        throw IOException("LRCLIB (HTTP $lastCode)")
    }
}

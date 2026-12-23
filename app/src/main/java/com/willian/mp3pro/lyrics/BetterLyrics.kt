package com.willian.mp3pro.lyrics

import com.willian.mp3pro.data.Http
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.IOException
import java.io.StringReader
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Better Lyrics (betterlyrics.org), projeto aberto. Sem chave, o serviço entrega só as músicas
 * que já tem guardadas; as outras respondem 401, que aqui conta como "não tem".
 * A resposta não traz o nome da música, então a duração vai sempre junto no pedido.
 */
object BetterLyrics {
    const val NAME = "Better Lyrics"
    private const val MIN_PAUSE_MS = 4_000L

    private val client: OkHttpClient by lazy {
        Http.client.newBuilder().callTimeout(15, TimeUnit.SECONDS).build()
    }

    fun fetch(q: LyricsQuery, durationMs: Long): List<LyricLine>? {
        val seconds = (durationMs + 500) / 1000
        if (q.title.isBlank() || q.artist.isBlank() || seconds <= 0) return null
        val url = "https://lyrics-api.boidu.dev/getLyrics".toHttpUrl().newBuilder()
            .addQueryParameter("s", q.title)
            .addQueryParameter("a", q.artist)
            .addQueryParameter("d", seconds.toString())
            .build()
        val req = Request.Builder().url(url).header("User-Agent", "MP3ProPlayer/1.13").build()
        client.newCall(req).execute().use { resp ->
            if (resp.code in 400..499) return null
            if (!resp.isSuccessful) throw IOException("Better Lyrics (HTTP ${resp.code})")
            val ttml = JSONObject(resp.body?.string() ?: return null).optString("ttml", "")
            return parse(ttml).takeIf { list -> list.count { it.text.isNotEmpty() } >= 3 }
        }
    }

    /** TTML (formato da Apple Music): cada <p begin end> é um verso, com <span> por palavra. */
    fun parse(ttml: String): List<LyricLine> {
        if (ttml.isBlank() || ttml.contains("<!DOCTYPE", true) || ttml.contains("<!ENTITY", true)) return emptyList()
        val doc = try {
            DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(InputSource(StringReader(ttml.removePrefix("\uFEFF").trim())))
        } catch (e: Exception) {
            return emptyList()
        }
        val verses = doc.getElementsByTagName("p")
        val out = ArrayList<LyricLine>()
        val ends = ArrayList<Long>()
        for (i in 0 until verses.length) {
            val p = verses.item(i) as? Element ?: continue
            val begin = time(p.getAttribute("begin")) ?: continue
            val text = StringBuilder().also { collect(p, it) }.toString().replace(Regex("""\s+"""), " ").trim()
            if (text.isEmpty()) continue
            out += LyricLine(begin, text)
            ends += time(p.getAttribute("end")) ?: -1L
        }
        // pausa instrumental entre um verso e o seguinte
        val withPauses = ArrayList<LyricLine>()
        out.forEachIndexed { i, line ->
            withPauses += line
            val next = out.getOrNull(i + 1)
            if (next != null && ends[i] > line.timeMs && next.timeMs - ends[i] >= MIN_PAUSE_MS) withPauses += LyricLine(ends[i], "")
        }
        return withPauses.sortedBy { it.timeMs }
    }

    /** Junta o texto, sem segunda voz, tradução nem romanização. */
    private fun collect(node: Node, out: StringBuilder) {
        val children = node.childNodes
        for (i in 0 until children.length) {
            val child = children.item(i)
            if (child is Element) {
                if (!child.getAttribute("ttm:role").startsWith("x-")) collect(child, out)
            } else if (child.nodeType == Node.TEXT_NODE || child.nodeType == Node.CDATA_SECTION_NODE) {
                out.append(child.nodeValue.orEmpty())
            }
        }
    }

    /** "1:02.345", "00:01:02.3", "62.3" ou "62.3s" em ms. */
    private fun time(value: String): Long? {
        val v = value.trim()
        if (v.isEmpty()) return null
        if (v.endsWith("ms")) return v.dropLast(2).toDoubleOrNull()?.toLong()
        var seconds = 0.0
        for (part in v.removeSuffix("s").split(':')) seconds = seconds * 60 + (part.toDoubleOrNull() ?: return null)
        return Math.round(seconds * 1000)
    }
}

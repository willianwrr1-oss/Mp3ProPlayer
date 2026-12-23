package com.willian.mp3pro.lyrics

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.security.MessageDigest

/** Uma linha da letra e o momento (em ms) em que ela começa. Texto vazio = pausa instrumental. */
data class LyricLine(val timeMs: Long, val text: String)

/** Letra guardada no celular, com a origem e o ajuste de sincronia feito pelo usuário. */
class SavedLyrics(val lines: List<LyricLine>, val source: String, val adjustMs: Long)

/**
 * Letras salvas no celular, uma por música, no formato LRC ("[mm:ss.cc]texto").
 * Ficam na pasta privada do app e valem para a música mesmo que ela venha do
 * OneDrive, das baixadas ou do Android Auto (o identificador é normalizado).
 */
object LyricsStore {
    private lateinit var dir: File
    private var started = false

    private val _version = MutableStateFlow(0)

    /** Muda a cada gravação ou exclusão: telas que mostram letra se atualizam por ele. */
    val version: StateFlow<Int> = _version.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (started) return
        started = true
        dir = File(context.applicationContext.filesDir, "lyrics").apply { mkdirs() }
    }

    /** Mesma música, mesmo identificador, venha de onde vier. */
    fun normalize(mediaId: String): String = when {
        mediaId.startsWith("dl:") -> mediaId.removePrefix("dl:")
        mediaId.startsWith("od:") -> mediaId.removePrefix("od:")
        mediaId.startsWith("lt:") -> "local:" + mediaId.removePrefix("lt:")
        else -> mediaId
    }

    private fun fileFor(mediaId: String): File = File(dir, sha1(normalize(mediaId)) + ".lrc")

    fun has(mediaId: String): Boolean = mediaId.isNotEmpty() && fileFor(mediaId).exists()

    fun load(mediaId: String): SavedLyrics? {
        if (mediaId.isEmpty()) return null
        val f = fileFor(mediaId)
        if (!f.exists()) return null
        return try {
            decode(f.readText()).takeIf { it.lines.isNotEmpty() }
        } catch (e: Exception) {
            null
        }
    }

    fun save(mediaId: String, lines: List<LyricLine>, source: String = "") {
        if (mediaId.isEmpty() || lines.isEmpty()) return
        write(mediaId, SavedLyrics(lines, source, 0L))
    }

    /** Adianta ou atrasa a letra desta música ([adjustMs] positivo = aparece mais tarde). */
    fun setAdjust(mediaId: String, adjustMs: Long) {
        val saved = load(mediaId) ?: return
        write(mediaId, SavedLyrics(saved.lines, saved.source, adjustMs.coerceIn(-30_000L, 30_000L)))
    }

    /** Grava num arquivo temporário e troca, para nunca deixar uma letra pela metade. */
    private fun write(mediaId: String, saved: SavedLyrics) {
        val target = fileFor(mediaId)
        val temp = File(target.path + ".tmp")
        temp.writeText(encode(saved))
        if (!temp.renameTo(target)) {
            target.writeText(encode(saved))
            temp.delete()
        }
        _version.value = _version.value + 1
    }

    fun delete(mediaId: String) {
        fileFor(mediaId).delete()
        _version.value = _version.value + 1
    }

    private val timeTag = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    private val offsetTag = Regex("""^\[offset:\s*([+-]?\d+)\s*]""", RegexOption.IGNORE_CASE)
    private val wordTag = Regex("""<\d{1,3}:\d{1,2}(?:[.:]\d{1,3})?>""")

    /** Pausa menor que isto não apaga o destaque da linha anterior. */
    private const val MIN_PAUSE_MS = 4_000L

    private const val PLAIN_MARK = "#plain"
    private const val SOURCE_MARK = "#fonte:"
    private const val ADJUST_MARK = "#ajuste:"

    /** Formato do arquivo: cabeçalho opcional (#fonte, #ajuste) e depois a letra. */
    fun encode(saved: SavedLyrics): String = buildString {
        if (saved.source.isNotEmpty()) append(SOURCE_MARK).append(saved.source.replace('\n', ' ')).append('\n')
        if (saved.adjustMs != 0L) append(ADJUST_MARK).append(saved.adjustMs).append('\n')
        append(format(saved.lines))
    }

    fun decode(text: String): SavedLyrics {
        var rest = text
        var source = ""
        var adjust = 0L
        while (rest.startsWith(SOURCE_MARK) || rest.startsWith(ADJUST_MARK)) {
            val head = rest.substringBefore('\n')
            if (head.startsWith(SOURCE_MARK)) source = head.removePrefix(SOURCE_MARK).trim()
            else adjust = head.removePrefix(ADJUST_MARK).trim().toLongOrNull() ?: 0L
            rest = rest.substringAfter('\n', "")
        }
        return SavedLyrics(parse(rest), source, adjust)
    }

    /** Letra sem tempos: cada linha tem timeMs = -1. */
    fun plain(text: String): List<LyricLine> =
        text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }
            .map { LyricLine(-1L, it) }.toList()

    /** A mesma letra sem os tempos. */
    fun plainOf(lines: List<LyricLine>): List<LyricLine> =
        lines.filter { it.text.isNotEmpty() }.map { LyricLine(-1L, it.text) }

    fun isPlain(lines: List<LyricLine>): Boolean = lines.isNotEmpty() && lines.all { it.timeMs < 0 }

    fun parse(text: String): List<LyricLine> =
        if (text.startsWith(PLAIN_MARK)) plain(text.substringAfter('\n', ""))
        else parseSynced(text)

    /**
     * Lê LRC: vários tempos na mesma linha (refrão repetido), a etiqueta [offset] do
     * próprio arquivo, tempos por palavra (descartados) e linhas vazias (pausas).
     */
    private fun parseSynced(text: String): List<LyricLine> {
        var offset = 0L
        val found = ArrayList<LyricLine>()
        for (raw in text.removePrefix("\uFEFF").lineSequence()) {
            val line = raw.trim()
            offsetTag.find(line)?.let { offset = it.groupValues[1].toLongOrNull() ?: 0L }
            val times = ArrayList<Long>()
            var at = 0
            while (true) {
                val m = timeTag.matchAt(line, at) ?: break
                times += timeOf(m)
                at = m.range.last + 1
                while (at < line.length && line[at] == ' ') at++
            }
            if (times.isEmpty()) continue
            val words = wordTag.replace(line.substring(at), "").replace(Regex("""\s+"""), " ").trim()
            times.forEach { found += LyricLine(it, words) }
        }
        // no LRC, offset positivo adianta a letra
        val sorted = found.map { it.copy(timeMs = (it.timeMs - offset).coerceAtLeast(0)) }.sortedBy { it.timeMs }
        return tidyPauses(sorted)
    }

    private fun timeOf(m: MatchResult): Long {
        val frac = m.groupValues[3]
        val ms = if (frac.isEmpty()) 0L else frac.padEnd(3, '0').toLong()
        return (m.groupValues[1].toLong() * 60 + m.groupValues[2].toLong()) * 1000 + ms
    }

    /** Mantém só as pausas longas entre duas linhas cantadas. */
    private fun tidyPauses(lines: List<LyricLine>): List<LyricLine> {
        val out = ArrayList<LyricLine>()
        lines.forEachIndexed { i, line ->
            if (line.text.isNotEmpty()) out += line
            else {
                val next = lines.drop(i + 1).firstOrNull { it.text.isNotEmpty() }
                if (next != null && out.isNotEmpty() && out.last().text.isNotEmpty() &&
                    next.timeMs - line.timeMs >= MIN_PAUSE_MS
                ) out += line
            }
        }
        return out
    }

    fun format(lines: List<LyricLine>): String =
        if (isPlain(lines)) PLAIN_MARK + "\n" + lines.joinToString("\n") { it.text.replace('\n', ' ') }
        else lines.joinToString("\n") {
            val total = it.timeMs.coerceAtLeast(0)
            val min = total / 60000
            val sec = (total / 1000) % 60
            val cs = (total % 1000) / 10
            "[%02d:%02d.%02d]%s".format(java.util.Locale.ROOT, min, sec, cs, it.text.replace('\n', ' '))
        }

    private fun sha1(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray())
            .joinToString("") { "%02x".format(it) }
}

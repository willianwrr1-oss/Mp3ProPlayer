package com.willian.mp3pro.lyrics

import java.io.BufferedInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset

/**
 * Letra gravada dentro do arquivo de música: MP3 (ID3v2 USLT, SYLT, TXXX), FLAC (LYRICS)
 * e M4A (©lyr). Lê só o começo do arquivo e pula capas e áudio. Sem Android, só bytes.
 */
object TagLyrics {
    private const val MAX_FIELD = 1 shl 20

    /** [limit]: máximo de bytes a percorrer (na internet, para não baixar a música inteira). */
    fun read(input: InputStream, limit: Long = Long.MAX_VALUE): List<LyricLine>? {
        val source = Source(BufferedInputStream(input, 32 * 1024), limit)
        val found = ArrayList<List<LyricLine>>()
        try {
            val head = source.bytes(4)
            when {
                head[0] == 'I'.code.toByte() && head[1] == 'D'.code.toByte() && head[2] == '3'.code.toByte() ->
                    id3(source, head[3].toInt(), found)
                String(head, Charsets.ISO_8859_1) == "fLaC" -> flac(source, found)
                else -> {
                    val size = ByteBuffer.wrap(head).int.toLong() and 0xFFFFFFFFL
                    if (source.latin(4) == "ftyp" && size >= 8) {
                        source.skip(size - 8)
                        boxes(source, Long.MAX_VALUE, found)
                    }
                }
            }
        } catch (_: EOFException) {
            // fim do arquivo ou do limite: vale o que já foi lido
        }
        return found.firstOrNull { !LyricsStore.isPlain(it) } ?: found.firstOrNull()
    }

    /** Texto de letra, com ou sem tempos (muitos programas gravam LRC no campo comum). */
    fun linesOf(text: String): List<LyricLine>? {
        val synced = LyricsStore.parse(text)
        if (!LyricsStore.isPlain(synced) && synced.count { it.text.isNotEmpty() } >= 3) return synced
        // endereço de site ou propaganda não é letra
        return LyricsStore.plain(text).takeIf { it.size >= 4 && text.length >= 60 }
    }

    /** Arquivo .lrc em UTF-8, UTF-16 ou na codificação antiga do Windows. */
    fun decodeText(b: ByteArray): String {
        if (b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte()) return String(b, 2, b.size - 2, Charsets.UTF_16LE)
        if (b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte()) return String(b, 2, b.size - 2, Charsets.UTF_16BE)
        return try {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(b)).toString().removePrefix("\uFEFF")
        } catch (e: CharacterCodingException) {
            String(b, Charset.forName("windows-1252"))
        }
    }

    // ---- MP3 -----------------------------------------------------------------------------

    private fun id3(file: Source, version: Int, found: MutableList<List<LyricLine>>) {
        file.skip(1)
        val flags = file.bytes(1)[0].toInt()
        val size = syncSafe(file.bytes(4))
        if (version !in 2..4) return
        val plainStream = file.part(size.toLong())
        // "unsync": o gravador pôs um zero depois de cada 0xFF; aqui ele sai
        val tag = if (flags and 0x80 != 0 && version < 4) Source(WithoutStuffing(plainStream), Long.MAX_VALUE) else plainStream
        if (flags and 0x40 != 0 && version > 2) {
            val b = tag.bytes(4)
            tag.skip(if (version == 4) syncSafe(b) - 4L else ByteBuffer.wrap(b).int.toLong())
        }
        while (true) {
            val id = tag.latin(if (version == 2) 3 else 4)
            if (id[0] == '\u0000') return
            val length: Int
            var frameFlags = 0
            if (version == 2) {
                val b = tag.bytes(3)
                length = (b[0].toInt() and 0xFF shl 16) or (b[1].toInt() and 0xFF shl 8) or (b[2].toInt() and 0xFF)
            } else {
                val b = tag.bytes(4)
                length = if (version == 4) syncSafe(b) else ByteBuffer.wrap(b).int
                tag.skip(1)
                frameFlags = tag.bytes(1)[0].toInt()
            }
            if (length < 0) return
            val wanted = id in setOf("USLT", "ULT", "SYLT", "SLT", "TXXX", "TXX")
            // compactado ou criptografado: não dá para ler
            val unreadable = if (version == 4) frameFlags and 0x0C != 0 else frameFlags and 0xC0 != 0
            if (!wanted || unreadable || length > MAX_FIELD) {
                tag.skip(length.toLong())
                continue
            }
            var data = tag.bytes(length)
            if (version == 4) {
                if (frameFlags and 0x01 != 0 && data.size > 4) data = data.copyOfRange(4, data.size)
                if (frameFlags and 0x02 != 0) data = WithoutStuffing(data.inputStream()).readBytes()
            }
            frame(id, data)?.let { found += it }
        }
    }

    private fun frame(id: String, data: ByteArray): List<LyricLine>? {
        if (data.size < 6) return null
        val enc = data[0].toInt()
        return when (id) {
            "USLT", "ULT" -> {
                val (_, next) = string(data, 4, enc)
                linesOf(decode(data, next, data.size, enc))
            }
            "TXXX", "TXX" -> {
                val (name, next) = string(data, 1, enc)
                if (name.contains("lyric", true)) linesOf(decode(data, next, data.size, enc)) else null
            }
            else -> syncedFrame(data, enc)
        }
    }

    /** SYLT: pedaços de texto com tempo em ms; a quebra de linha marca o verso novo. */
    private fun syncedFrame(data: ByteArray, enc: Int): List<LyricLine>? {
        if (data[4].toInt() != 2 || data[5].toInt() !in 0..2) return null
        var at = string(data, 6, enc).second
        val pieces = ArrayList<Pair<Long, String>>()
        while (at < data.size) {
            val (text, next) = string(data, at, enc)
            if (next + 4 > data.size) break
            pieces += (ByteBuffer.wrap(data, next, 4).int.toLong() and 0xFFFFFFFFL) to text
            at = next + 4
        }
        val bySyllable = pieces.any { it.second.contains('\n') }
        val lines = ArrayList<LyricLine>()
        var start = -1L
        val words = StringBuilder()
        fun close() {
            val t = words.toString().replace(Regex("""\s+"""), " ").trim()
            if (t.isNotEmpty() && start >= 0) lines += LyricLine(start, t)
            words.clear()
            start = -1L
        }
        for ((time, text) in pieces) {
            text.split('\n').forEachIndexed { i, part ->
                if (i > 0) close()
                if (part.isNotBlank() && start < 0) start = time
                words.append(part)
            }
            if (!bySyllable) close()
        }
        close()
        return lines.sortedBy { it.timeMs }.takeIf { it.size >= 3 }
    }

    /** Texto até o terminador e a posição seguinte a ele. */
    private fun string(d: ByteArray, from: Int, enc: Int): Pair<String, Int> {
        val step = if (enc == 1 || enc == 2) 2 else 1
        var i = from
        while (i + step <= d.size) {
            if (d[i].toInt() == 0 && (step == 1 || d[i + 1].toInt() == 0)) return decode(d, from, i, enc) to i + step
            i += step
        }
        return decode(d, from, d.size, enc) to d.size
    }

    private fun decode(d: ByteArray, from: Int, to: Int, enc: Int): String {
        if (from >= to) return ""
        val b = d.copyOfRange(from, to)
        val text = when (enc) {
            1 -> decodeUtf16(b)
            2 -> String(b, Charsets.UTF_16BE)
            else -> decodeText(b) // muitos gravam UTF-8 e declaram Latin-1
        }
        return text.replace("\r\n", "\n").replace('\r', '\n').trim('\u0000')
    }

    private fun decodeUtf16(b: ByteArray): String = when {
        b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte() -> String(b, 2, b.size - 2, Charsets.UTF_16BE)
        b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte() -> String(b, 2, b.size - 2, Charsets.UTF_16LE)
        else -> String(b, Charsets.UTF_16LE)
    }

    private fun syncSafe(b: ByteArray): Int =
        (b[0].toInt() and 0x7F shl 21) or (b[1].toInt() and 0x7F shl 14) or (b[2].toInt() and 0x7F shl 7) or (b[3].toInt() and 0x7F)

    // ---- FLAC ----------------------------------------------------------------------------

    private fun flac(file: Source, found: MutableList<List<LyricLine>>) {
        while (true) {
            val b = file.bytes(4)
            val size = (b[1].toInt() and 0xFF shl 16) or (b[2].toInt() and 0xFF shl 8) or (b[3].toInt() and 0xFF)
            if (b[0].toInt() and 0x7F == 4) comments(file.part(size.toLong()), found) else file.skip(size.toLong())
            if (b[0].toInt() and 0x80 != 0) return
        }
    }

    private fun comments(s: Source, found: MutableList<List<LyricLine>>) {
        fun number(): Long = Integer.reverseBytes(ByteBuffer.wrap(s.bytes(4)).int).toLong() and 0xFFFFFFFFL
        s.skip(number())
        val count = number()
        for (i in 0 until count) {
            val size = number()
            if (size > MAX_FIELD) {
                s.skip(size)
                continue
            }
            val entry = String(s.bytes(size.toInt()), Charsets.UTF_8)
            if (entry.substringBefore('=').contains("lyrics", true)) linesOf(entry.substringAfter('='))?.let { found += it }
        }
        s.finish()
    }

    // ---- M4A -----------------------------------------------------------------------------

    private fun boxes(s: Source, total: Long, found: MutableList<List<LyricLine>>) {
        var left = total
        while (left >= 8) {
            var size = ByteBuffer.wrap(s.bytes(4)).int.toLong() and 0xFFFFFFFFL
            val name = s.latin(4)
            var head = 8L
            if (size == 1L) {
                size = ByteBuffer.wrap(s.bytes(8)).long
                head = 16L
            }
            if (size < head) return
            val body = size - head
            when (name) {
                "moov", "udta", "ilst", "\u00A9lyr" -> boxes(s, body, found)
                "meta" -> {
                    s.skip(4)
                    boxes(s, body - 4, found)
                }
                "data" -> if (body in 9..MAX_FIELD.toLong()) {
                    s.skip(8)
                    linesOf(String(s.bytes((body - 8).toInt()), Charsets.UTF_8).replace('\r', '\n'))?.let { found += it }
                } else s.skip(body)
                else -> s.skip(body)
            }
            if (left != Long.MAX_VALUE) left -= size
        }
        if (left in 1..7) s.skip(left)
    }

    // ---- leitura -------------------------------------------------------------------------

    /** Leitor com limite; passar do limite conta como fim do arquivo. */
    private class Source(private val input: InputStream, private var left: Long) : InputStream() {
        fun part(size: Long) = Source(this, size)

        fun bytes(n: Int): ByteArray {
            val out = ByteArray(n)
            var done = 0
            while (done < n) {
                val r = read(out, done, n - done)
                if (r < 0) throw EOFException()
                done += r
            }
            return out
        }

        fun latin(n: Int): String = String(bytes(n), Charsets.ISO_8859_1)

        override fun skip(n: Long): Long {
            if (n > left) throw EOFException()
            var rest = n
            while (rest > 0) {
                val s = input.skip(rest)
                if (s > 0) rest -= s
                else {
                    if (input.read() < 0) throw EOFException()
                    rest--
                }
            }
            if (left != Long.MAX_VALUE) left -= n.coerceAtLeast(0)
            return n
        }

        fun finish() {
            if (left in 1 until Long.MAX_VALUE) skip(left)
        }

        override fun read(): Int {
            if (left <= 0) return -1
            val r = input.read()
            if (r >= 0 && left != Long.MAX_VALUE) left--
            return r
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (left <= 0) return -1
            val r = input.read(b, off, minOf(len.toLong(), left).toInt())
            if (r > 0 && left != Long.MAX_VALUE) left -= r
            return r
        }
    }

    private class WithoutStuffing(private val input: InputStream) : InputStream() {
        private var last = 0
        override fun read(): Int {
            var b = input.read()
            if (last == 0xFF && b == 0) b = input.read()
            last = b
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            var n = 0
            while (n < len) {
                val r = read()
                if (r < 0) break
                b[off + n++] = r.toByte()
            }
            return if (n == 0 && len > 0) -1 else n
        }

        @Throws(IOException::class)
        override fun skip(n: Long): Long {
            var done = 0L
            while (done < n && read() >= 0) done++
            return done
        }
    }
}

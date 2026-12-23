package com.willian.mp3pro.lyrics

import java.text.Normalizer
import kotlin.math.abs

/** Uma letra encontrada em algum serviço, com os dados para conferir se é da música certa. */
class LyricsCandidate(
    val source: String,
    val title: String,
    val artist: String,
    val album: String,
    /** 0 = o serviço não informou. */
    val durationMs: Long,
    val synced: List<LyricLine>?,
    val plain: String?,
    val instrumental: Boolean = false,
    /** NetEase: a letra é baixada depois, por este número. */
    val remoteId: Long = 0L,
    /** KuGou: o mesmo, por código. */
    val remoteKey: String = ""
) {
    /** A letra ainda precisa ser baixada. */
    val pending: Boolean get() = synced == null && plain == null && (remoteId != 0L || remoteKey.isNotEmpty())
}

/** Um jeito de procurar a música: título e artista já limpos. */
data class LyricsQuery(val title: String, val artist: String)

/**
 * Compara nomes de músicas. Só lógica, sem Android nem internet: limpa o nome do arquivo,
 * monta as buscas e dá nota a cada resultado para não aceitar a letra de outra música.
 */
object LyricsMatch {
    /** Diferença máxima de duração para confiar nos tempos da letra. */
    const val SYNC_TOLERANCE_MS = 5_000L

    // Enfeites do nome do arquivo, que não fazem parte do título.
    private val noise = Regex(
        """\b(official|oficial|video|videoclipe|clipe|clip|lyrics?|letra|legendado|tradu[cç][aã]o|audio|[aá]udio|""" +
            """v[ií]deo|visualizer|hd|hq|4k|1080p|720p|remaster(ed|izado)?|kbps|prod|mp3|explicit|""" +
            """feat|ft|featuring|participa[cç][aã]o|com letra|youtube|m/v|mv)\b|\bpart\.\s+\p{L}{3,}""",
        RegexOption.IGNORE_CASE
    )

    // Versões: mudam a gravação, então precisam combinar.
    private val versions = listOf(
        "live" to Regex("""\b(live|ao vivo|en vivo)\b"""),
        "acoustic" to Regex("""\b(acoustic|acustico|unplugged)\b"""),
        "remix" to Regex("""\b(remix|rmx|bootleg|mashup)\b"""),
        "karaoke" to Regex("""\b(karaoke|instrumental|playback)\b"""),
        "slowed" to Regex("""\b(slowed|sped up|nightcore|8d)\b"""),
        "cover" to Regex("""\bcover\b""")
    )
    private val neutral = Regex("""\b(radio edit|album version|single version|original mix|extended mix|extended)\b""")

    private val brackets = Regex("""[(\[{]([^()\[\]{}]*)[)\]}]""")
    private val featuring = Regex("""\s+\(?((feat|ft|featuring)\b\.?\s|part\.\s+\p{L}{3,}).*$""", RegexOption.IGNORE_CASE)
    private val artistSplit = Regex(
        """\s+-\s+|\s*[,;&+、]\s*|\s+/\s+|\s+(?:feat|ft|featuring|part|vs|x|e|y|and|with|com)\b\.?\s+""",
        RegexOption.IGNORE_CASE
    )
    private val junkArtist = setOf("", "unknown", "unknown artist", "artista desconhecido", "desconhecido", "various artists", "youtube", "null")

    /** Minúsculas, sem acentos nem pontuação. */
    fun normalize(s: String): String {
        val plain = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("""\p{M}+"""), "")
        return plain.replace(Regex("""['’`´]"""), "").replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()
    }

    /** Tira "(Official Video)", "[Letra]", "feat. Fulano", mas mantém "(Ao Vivo)" e subtítulos. */
    fun cleanTitle(raw: String): String {
        var t = raw.replace('_', ' ')
        t = brackets.replace(t) { m -> if (noise.containsMatchIn(m.groupValues[1])) " " else m.value }
        t = featuring.replace(t, "")
        // "Música - Remastered 2011", "Música | Clipe Oficial"
        val parts = t.split(Regex("""\s+[-|–—]\s+"""))
        if (parts.size > 1) {
            t = parts.first() + parts.drop(1).filterNot { noise.containsMatchIn(it) }.joinToString("") { " - $it" }
        }
        return t.replace(Regex("""\s+"""), " ").trim(' ', '-', '|').ifEmpty { raw.trim() }
    }

    private fun withoutBrackets(t: String): String =
        brackets.replace(t, " ").replace(Regex("""\s+"""), " ").trim().ifEmpty { t }

    private fun versionsOf(t: String): Set<String> {
        val n = normalize(t)
        return versions.filter { it.second.containsMatchIn(n) }.map { it.first }.toSet()
    }

    /** Título normalizado sem as palavras de versão ("ao vivo", "remix"...). */
    private fun core(t: String): String {
        val n = normalize(t)
        var c = neutral.replace(n, " ")
        for ((_, r) in versions) c = r.replace(c, " ")
        return c.replace(Regex("""\s+"""), " ").trim().ifEmpty { n }
    }

    fun artistsOf(raw: String): List<String> =
        raw.replace('_', ' ').split(artistSplit).map { cleanArtist(it) }.filter { it.isNotEmpty() }

    private fun cleanArtist(raw: String): String {
        val a = brackets.replace(raw.replace('_', ' '), " ")
            .replace(Regex("""\s+-\s+topic\s*$|vevo\s*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+"""), " ").trim(' ', '-')
        return if (normalize(a) in junkArtist) "" else a
    }

    /** Combinações de título e artista a procurar, da mais provável para a menos. */
    fun queries(rawTitle: String, rawArtist: String): List<LyricsQuery> {
        var title = rawTitle.trim()
        var artist = rawArtist.trim()
        // "01 - Faded - Alan Walker": o "título" é só o número da faixa
        if (title.matches(Regex("""0\d{1,2}""")) && artist.isNotEmpty()) {
            title = artist.substringBefore(" - ")
            artist = artist.substringAfter(" - ", "")
        }
        title = title.replace(Regex("""^\d{1,3}\s*[.\-_)]\s*(?=\p{L})"""), "")
        // etiqueta com tudo no título: "Alan Walker - Faded"
        if (cleanArtist(artist).isEmpty() && title.contains(" - ")) {
            artist = title.substringAfter(" - ")
            title = title.substringBefore(" - ")
        }

        val t = cleanTitle(title)
        val whole = cleanTitle(cleanArtist(artist)).takeIf { cleanArtist(artist).isNotEmpty() }.orEmpty()
        val main = artistsOf(artist).firstOrNull { !noise.containsMatchIn(it) }.orEmpty()
        val out = LinkedHashSet<LyricsQuery>()
        out += LyricsQuery(t, whole)
        if (main.isNotEmpty()) out += LyricsQuery(t, main)
        out += LyricsQuery(withoutBrackets(t), main)
        // arquivo com a ordem trocada: "Artista - Título"
        if (whole.isNotEmpty()) out += LyricsQuery(whole, t)
        return out.filter { it.title.isNotBlank() }
    }

    /** Semelhança de 0 a 1, por palavras e por letras (tolera erro de digitação). */
    fun similarity(a: String, b: String): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0
        val ta = a.split(' ').toSet()
        val tb = b.split(' ').toSet()
        val dice = 2.0 * ta.intersect(tb).size / (ta.size + tb.size)
        val ca = a.replace(" ", "")
        val cb = b.replace(" ", "")
        val letters = 1.0 - levenshtein(ca, cb).toDouble() / maxOf(ca.length, cb.length)
        return maxOf(dice, letters)
    }

    private fun levenshtein(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
            }
            val swap = prev
            prev = cur
            cur = swap
        }
        return prev[b.length]
    }

    private fun numbersOf(t: String): Set<String> =
        Regex("""\b\d+\b|(?<=\b(?:part|parte|pt)\s)[ivx]+\b""").findAll(normalize(t)).map { it.value }.toSet()

    fun titleScore(wanted: String, found: String): Double {
        val a = cleanTitle(wanted)
        val b = cleanTitle(found)
        val full = similarity(core(a), core(b))
        val short = similarity(core(withoutBrackets(a)), core(withoutBrackets(b))) * 0.9
        var penalty = if (versionsOf(wanted) == versionsOf(found)) 0.0 else 0.12
        // "Parte 1" não é "Parte 2"
        val na = numbersOf(a)
        val nb = numbersOf(b)
        if (na != nb) penalty += if (na.isEmpty() || nb.isEmpty()) 0.15 else 0.3
        return (maxOf(full, short) - penalty).coerceAtLeast(0.0)
    }

    fun artistScore(wanted: String, found: String): Double {
        val whole = similarity(normalize(wanted), normalize(found))
        val parts = artistsOf(wanted).maxOfOrNull { w ->
            artistsOf(found).maxOfOrNull { f -> similarity(normalize(w), normalize(f)) } ?: 0.0
        } ?: 0.0
        return maxOf(whole, parts * 0.98)
    }

    fun durationDiff(c: LyricsCandidate, durationMs: Long): Long? =
        if (c.durationMs > 0 && durationMs > 0) abs(c.durationMs - durationMs) else null

    /** Nota de 0 a 1 para uma busca; 0 = não é a mesma música. */
    private fun score(q: LyricsQuery, c: LyricsCandidate, durationMs: Long): Double {
        val title = titleScore(q.title, c.title)
        if (title < 0.74) return 0.0
        val diff = durationDiff(c, durationMs)
        val time = when {
            diff == null -> 0.5
            diff <= 2_000 -> 1.0
            else -> (1.0 - (diff - 2_000) / 13_000.0).coerceAtLeast(0.0)
        }
        if (q.artist.isEmpty()) {
            // sem artista para conferir: só com título praticamente igual e mesma duração
            return if (title >= 0.9 && diff != null && diff <= 3_000) title * 0.6 + time * 0.25 else 0.0
        }
        val artist = artistScore(q.artist, c.artist)
        if (artist < 0.7) return 0.0
        return title * 0.5 + artist * 0.3 + time * 0.2
    }

    fun score(queries: List<LyricsQuery>, c: LyricsCandidate, durationMs: Long): Double =
        queries.maxOfOrNull { score(it, c, durationMs) } ?: 0.0

    /** Os tempos servem para esta gravação? */
    fun syncFits(c: LyricsCandidate, durationMs: Long): Boolean {
        val lines = c.synced ?: return false
        return linesFit(lines, durationMs) && (durationDiff(c, durationMs) ?: 0L) <= SYNC_TOLERANCE_MS
    }

    /** Poucas linhas, ou letra que continua depois do fim da música: tempos de outra gravação. */
    fun linesFit(lines: List<LyricLine>, durationMs: Long): Boolean {
        val sung = lines.filter { it.text.isNotEmpty() }
        return sung.size >= 3 && (durationMs <= 0 || sung.last().timeMs <= durationMs + 2_000)
    }
}

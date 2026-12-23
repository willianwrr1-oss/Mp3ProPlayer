package com.willian.mp3pro.lyrics

import java.io.IOException

/** Letra escolhida e de onde ela veio. */
class FoundLyrics(val lines: List<LyricLine>, val source: String)

/** O serviço confirmou que a música não tem letra. */
class InstrumentalException : IOException("Esta música consta como instrumental, sem letra.")

/**
 * Procura a letra em várias fontes e só aceita a que é mesmo da música: o título e o artista
 * precisam combinar e, para usar os tempos, a duração também.
 *  1. o próprio arquivo;  2. LRCLIB;  3. Better Lyrics;  4. NetEase;  5. KuGou (todas com tempos);
 *  6. só o texto (arquivo, LRCLIB ou lyrics.ovh).
 */
object LyricsFinder {
    private const val EXCELLENT = 0.93

    /**
     * Bloqueante: use fora da thread principal. [own] é a letra que veio com o arquivo ([FileLyrics]).
     * Null = nenhuma fonte tem a letra desta música.
     */
    fun find(
        title: String, artist: String, durationMs: Long,
        own: FoundLyrics? = null, checkCancelled: () -> Unit = {}
    ): FoundLyrics? {
        if (own != null && !LyricsStore.isPlain(own.lines)) return own
        val queries = LyricsMatch.queries(title, artist)
        if (queries.isEmpty()) return own
        var answered = 0
        var failed = 0

        fun <T> ask(block: () -> T): T? {
            checkCancelled()
            return try {
                block().also { answered++ }
            } catch (e: IOException) {
                failed++
                null
            } catch (e: org.json.JSONException) {
                failed++
                null
            }
        }

        val pool = ArrayList<LyricsCandidate>()
        fun score(c: LyricsCandidate) = LyricsMatch.score(queries, c, durationMs)
        fun bestSynced(): LyricsCandidate? =
            pool.filter { LyricsMatch.syncFits(it, durationMs) && score(it) > 0 }.maxByOrNull { score(it) }
        fun excellent(): LyricsCandidate? = bestSynced()?.takeIf { score(it) >= EXCELLENT }
        fun result(c: LyricsCandidate) = FoundLyrics(c.synced.orEmpty(), c.source)

        // 1) LRCLIB, das buscas mais exatas para as mais amplas; para se o serviço caiu
        val main = queries.first()
        val steps = ArrayList<() -> List<LyricsCandidate>>()
        queries.take(2).forEach { q -> steps += { listOfNotNull(LrcLib.exact(q, durationMs)) } }
        queries.forEach { q -> steps += { LrcLib.byFields(q) } }
        steps += { LrcLib.byText("${main.title} ${queries.getOrNull(1)?.artist ?: main.artist}".trim()) }
        for (step in steps) {
            pool += ask(step) ?: break
            excellent()?.let { return result(it) }
        }
        bestSynced()?.let { return result(it) }

        // 2) Better Lyrics: procura pelo nome exato e pela duração
        val exactNames = queries.filter { it.artist.isNotEmpty() }.take(2)
        for (q in exactNames.reversed()) {
            val lines = (ask { listOf(BetterLyrics.fetch(q, durationMs)) } ?: break).first() ?: continue
            if (LyricsMatch.linesFit(lines, durationMs)) return FoundLyrics(lines, BetterLyrics.NAME)
        }

        // 3) catálogos: confere o nome e a duração antes de baixar a letra
        fun fromCatalog(
            search: (LyricsQuery) -> List<LyricsCandidate>, lyrics: (LyricsCandidate) -> List<LyricLine>?
        ): FoundLyrics? {
            val seen = HashSet<String>()
            for (q in listOf(queries.getOrElse(1) { main }, main).distinct()) {
                val songs = ask { search(q) } ?: return null
                val good = songs.filter { seen.add("${it.remoteId}${it.remoteKey}") && score(it) > 0 }
                    .filter { (LyricsMatch.durationDiff(it, durationMs) ?: 0L) <= LyricsMatch.SYNC_TOLERANCE_MS }
                    .sortedByDescending { score(it) }
                for (c in good.take(3)) {
                    val lines = ask { lyrics(c) } ?: continue
                    if (!LyricsStore.isPlain(lines) && LyricsMatch.linesFit(lines, durationMs)) return FoundLyrics(lines, c.source)
                }
            }
            return null
        }
        fromCatalog(NetEase::search, NetEase::lyrics)?.let { return it }
        fromCatalog(KuGou::search, KuGou::lyrics)?.let { return it }

        // 4) só o texto: o do arquivo primeiro
        if (own != null) return own
        // serve também o de outra gravação da mesma música
        val text = pool.filter { score(it) > 0 }.sortedByDescending { score(it) }
            .firstNotNullOfOrNull { c -> textOf(c)?.let { it to c.source } }
            ?: queries.filter { it.artist.isNotEmpty() }.take(2)
                .firstNotNullOfOrNull { q -> ask { LyricsOvh.fetch(q.title, q.artist) } }
                ?.let { it to LyricsOvh.NAME }
        text?.let { (body, source) ->
            LyricsStore.plain(body).takeIf { it.isNotEmpty() }?.let { return FoundLyrics(it, source) }
        }

        if (pool.any { it.instrumental && score(it) >= EXCELLENT }) throw InstrumentalException()
        if (answered == 0 && failed > 0) {
            throw IOException("Sem resposta dos serviços de letras. Confira a internet e tente de novo em alguns minutos.")
        }
        return null
    }

    private fun textOf(c: LyricsCandidate): String? =
        c.plain ?: c.synced?.filter { it.text.isNotEmpty() }?.joinToString("\n") { it.text }

    /** Busca manual: devolve as opções para o usuário escolher, as mais parecidas primeiro. */
    fun search(title: String, artist: String, durationMs: Long): List<LyricsCandidate> {
        val q = LyricsQuery(title.trim(), artist.trim())
        if (q.title.isEmpty() && q.artist.isEmpty()) return emptyList()
        var error: IOException? = null
        fun ask(block: () -> List<LyricsCandidate>): List<LyricsCandidate>? =
            try {
                block()
            } catch (e: IOException) {
                error = e
                null
            } catch (e: org.json.JSONException) {
                null
            }

        val all = ArrayList<LyricsCandidate>()
        val fields = ask { LrcLib.byFields(q) }
        if (fields != null) {
            all += fields
            all += ask { LrcLib.byText("${q.title} ${q.artist}".trim()) }.orEmpty()
        }
        all += ask {
            BetterLyrics.fetch(q, durationMs)?.let {
                listOf(LyricsCandidate(BetterLyrics.NAME, q.title, q.artist, "", durationMs, it, null))
            }.orEmpty()
        }.orEmpty()
        all += ask { NetEase.search(q) }.orEmpty()
        all += ask { KuGou.search(q) }.orEmpty()
        if (all.isEmpty() && error != null) {
            throw IOException("Sem resposta dos serviços de letras. Confira a internet e tente de novo.")
        }

        fun rank(c: LyricsCandidate): Double {
            val name = LyricsMatch.titleScore(q.title, c.title) * 0.5 +
                (if (q.artist.isEmpty()) 0.15 else LyricsMatch.artistScore(q.artist, c.artist) * 0.3)
            val diff = LyricsMatch.durationDiff(c, durationMs) ?: 10_000L
            return name + (1.0 - diff / 15_000.0).coerceAtLeast(0.0) * 0.2 +
                (if (c.synced != null || c.pending) 0.05 else 0.0)
        }
        return all.filter { it.synced != null || it.plain != null || it.pending }
            .distinctBy { listOf(it.source, LyricsMatch.normalize(it.title), LyricsMatch.normalize(it.artist), it.durationMs / 1000, it.synced != null) }
            .sortedByDescending { rank(it) }
            .take(25)
    }

    /** Letra de uma opção escolhida em [search]. Bloqueante. */
    fun open(c: LyricsCandidate): FoundLyrics? {
        c.synced?.let { return FoundLyrics(it, c.source) }
        if (c.remoteId != 0L) return NetEase.lyrics(c)?.let { FoundLyrics(it, c.source) }
        if (c.remoteKey.isNotEmpty()) return KuGou.lyrics(c)?.let { FoundLyrics(it, c.source) }
        return textOf(c)?.let { LyricsStore.plain(it) }?.takeIf { it.isNotEmpty() }?.let { FoundLyrics(it, c.source) }
    }
}

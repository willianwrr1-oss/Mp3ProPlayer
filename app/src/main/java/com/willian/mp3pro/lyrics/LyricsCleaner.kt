package com.willian.mp3pro.lyrics

/** Tira da letra a ficha técnica e o cabeçalho "Artista - Título" que NetEase e KuGou incluem. */
object LyricsCleaner {
    private val credit = Regex(
        """^\s*(作词|作曲|编曲|制作人?|监制|混音|母带|录音|和声|吉他|贝斯|鼓|键盘|词|曲|OP|SP|ISRC|lyrics?|lyricist|composer|""" +
            """composed|producer|produced|arranger|arranged|mixing|mixed|mastering|mastered|written|publisher)\s*(by)?\s*(?::|：)""",
        RegexOption.IGNORE_CASE
    )
    private val noLyrics = Regex("纯音乐|暂无歌词|没有填词")

    /** Null se não sobrar letra de verdade. */
    fun clean(lines: List<LyricLine>, title: String): List<LyricLine>? {
        if (lines.any { noLyrics.containsMatchIn(it.text) }) return null
        val name = LyricsMatch.normalize(title)
        val kept = lines.filterIndexed { i, line ->
            val header = i < 3 && line.text.contains(" - ") && name.isNotEmpty() &&
                LyricsMatch.normalize(line.text).contains(name)
            !header && !credit.containsMatchIn(line.text)
        }
        return kept.takeIf { list -> list.count { it.text.isNotEmpty() } >= 4 }
    }
}

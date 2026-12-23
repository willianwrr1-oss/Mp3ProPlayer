package com.willian.mp3pro.lyrics

/** Descobre a linha que está sendo cantada. Só lógica, sem Android. */
object LyricsSync {
    /** Destaca a linha um instante antes, para dar tempo de ler. */
    const val LEAD_MS = 150L

    /** Última linha que já começou, ou -1 antes da primeira (introdução). */
    fun lineAt(lines: List<LyricLine>, timeMs: Long): Int {
        var low = 0
        var high = lines.size - 1
        var found = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (lines[mid].timeMs <= timeMs) {
                found = mid
                low = mid + 1
            } else high = mid - 1
        }
        return found
    }

    /** [adjustMs] positivo = a letra aparece mais tarde. */
    fun current(lines: List<LyricLine>, positionMs: Long, adjustMs: Long): Int =
        lineAt(lines, positionMs - adjustMs + LEAD_MS)

    /** Ponto da música em que a linha começa. */
    fun seekTarget(line: LyricLine, adjustMs: Long): Long = (line.timeMs + adjustMs).coerceAtLeast(0)
}

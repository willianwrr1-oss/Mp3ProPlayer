package com.willian.mp3pro.audio

import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Medidor do áudio que está passando pelo player: nível dos canais esquerdo e direito e
 * 8 faixas de frequência. Quem escreve é o processador de áudio; quem lê são os
 * mostradores do visual "Gravador de rolo". Valores de 0 a 1.
 */
object AudioMeter {
    const val BANDS = 8

    @Volatile var left = 0f
    @Volatile var right = 0f
    val bands = FloatArray(BANDS)

    /** Espectro fino (31 faixas, 20 Hz a 20 kHz), calculado só quando alguma tela pede. */
    const val SPECTRUM = 31
    @Volatile var spectrumOn = false
    val spectrum = FloatArray(SPECTRUM)

    private const val FFT = 4096
    private val ring = FloatArray(FFT)
    private var ringPos = 0
    private val re = FloatArray(FFT)
    private val im = FloatArray(FFT)
    private val hann = FloatArray(FFT) { (0.5 - 0.5 * cos(2.0 * PI * it / (FFT - 1))).toFloat() }
    private val twCos = FloatArray(FFT / 2) { cos(2.0 * PI * it / FFT).toFloat() }
    private val twSin = FloatArray(FFT / 2) { -sin(2.0 * PI * it / FFT).toFloat() }

    private val freqs = floatArrayOf(60f, 150f, 400f, 1000f, 2400f, 5000f, 9000f, 14000f)
    private const val WINDOW = 1024
    private val mono = FloatArray(WINDOW)

    /** Analisa [frames] quadros PCM de 16 bits a partir de [start] (leitura absoluta, sem mover o buffer). */
    fun analyze(buf: ByteBuffer, start: Int, frames: Int, channels: Int, sampleRate: Int) {
        if (frames <= 0 || channels <= 0) return
        val bytesPerFrame = 2 * channels

        var pl = 0
        var pr = 0
        for (f in 0 until frames) {
            val base = start + f * bytesPerFrame
            val l = abs(buf.getShort(base).toInt())
            val r = if (channels > 1) abs(buf.getShort(base + 2).toInt()) else l
            if (l > pl) pl = l
            if (r > pr) pr = r
        }
        left = pl / 32768f
        right = pr / 32768f

        if (spectrumOn) analyzeSpectrum(buf, start, frames, channels, sampleRate)

        // Espectro: algoritmo de Goertzel sobre os últimos quadros (janela de Hann).
        val n = minOf(frames, WINDOW)
        if (n < 64) return
        val first = frames - n
        for (i in 0 until n) {
            val base = start + (first + i) * bytesPerFrame
            var sum = 0
            for (c in 0 until channels) sum += buf.getShort(base + c * 2).toInt()
            val w = 0.5f - 0.5f * cos(2.0 * PI * i / (n - 1)).toFloat()
            mono[i] = sum / channels / 32768f * w
        }
        for (b in 0 until BANDS) {
            val f = freqs[b]
            if (f >= sampleRate * 0.45f) {
                bands[b] = 0f
                continue
            }
            val k = 2.0 * cos(2.0 * PI * f / sampleRate)
            var s1 = 0.0
            var s2 = 0.0
            for (i in 0 until n) {
                val s0 = mono[i] + k * s1 - s2
                s2 = s1
                s1 = s0
            }
            val power = max(0.0, s1 * s1 + s2 * s2 - k * s1 * s2)
            val amp = 4.0 * sqrt(power) / n
            // Faixa de -62 a -12 dB; o "tilt" compensa a queda natural dos agudos na música.
            val db = 20.0 * log10(amp + 1e-9) + 2.5 * b
            bands[b] = ((db + 62.0) / 50.0).toFloat().coerceIn(0f, 1f)
        }
    }

    /** Guarda os últimos [FFT] quadros em mono e faz a transformada de Fourier. */
    private fun analyzeSpectrum(buf: ByteBuffer, start: Int, frames: Int, channels: Int, sampleRate: Int) {
        val bytesPerFrame = 2 * channels
        for (i in max(0, frames - FFT) until frames) {
            val base = start + i * bytesPerFrame
            var sum = 0
            for (c in 0 until channels) sum += buf.getShort(base + c * 2).toInt()
            ring[ringPos] = sum / channels / 32768f
            ringPos = (ringPos + 1) % FFT
        }
        for (i in 0 until FFT) {
            re[i] = ring[(ringPos + i) % FFT] * hann[i]
            im[i] = 0f
        }
        fft()
        val binHz = sampleRate.toDouble() / FFT
        for (b in 0 until SPECTRUM) {
            val f = 20.0 * 1000.0.pow(b / (SPECTRUM - 1.0))
            val first = (f / 1.122 / binHz).toInt().coerceIn(1, FFT / 2 - 1)
            val last = (f * 1.122 / binHz).toInt().coerceIn(first, FFT / 2 - 1)
            var power = 0f
            for (k in first..last) power = max(power, re[k] * re[k] + im[k] * im[k])
            val db = 20.0 * log10(4.0 * sqrt(power.toDouble()) / FFT + 1e-9) + 0.65 * b
            spectrum[b] = ((db + 62.0) / 50.0).toFloat().coerceIn(0f, 1f)
        }
    }

    /** FFT radix-2, no próprio vetor. */
    private fun fft() {
        var j = 0
        for (i in 1 until FFT) {
            var bit = FFT shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j or bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= FFT) {
            val step = FFT / len
            for (i in 0 until FFT step len) {
                for (k in 0 until len / 2) {
                    val wr = twCos[k * step]
                    val wi = twSin[k * step]
                    val a = i + k
                    val c = a + len / 2
                    val xr = re[c] * wr - im[c] * wi
                    val xi = re[c] * wi + im[c] * wr
                    re[c] = re[a] - xr
                    im[c] = im[a] - xi
                    re[a] += xr
                    im[a] += xi
                }
            }
            len = len shl 1
        }
    }
}

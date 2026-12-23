package com.willian.mp3pro.ui.skins

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import com.willian.mp3pro.audio.AudioMeter
import com.willian.mp3pro.audio.FxBands
import com.willian.mp3pro.audio.FxPresets
import com.willian.mp3pro.audio.FxStore
import com.willian.mp3pro.player.PlayerController
import com.willian.mp3pro.player.PlayerUi
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * Visuais de tela cheia: cada um é uma página em assets/<pagina>/index.html, que só desenha e
 * recebe os toques. A música continua sendo tocada pelo player do app.
 */
@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
fun SomSkin(controller: PlayerController, ui: PlayerUi, pagina: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val currentUi by rememberUpdatedState(ui)
    val bridge = remember { SomBridge(context.applicationContext, controller) }

    val web = remember {
        WebView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.textZoom = 100
            setBackgroundColor(0xFF0A0E14.toInt())
            overScrollMode = WebView.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            // só a página local: nada de navegar para fora dela
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
            }
            addJavascriptInterface(bridge, "AndroidSom")
            loadUrl("file:///android_asset/$pagina/index.html")
        }
    }

    DisposableEffect(Unit) {
        AudioMeter.spectrumOn = true
        onDispose {
            AudioMeter.spectrumOn = false
            web.destroy()
        }
    }

    // envia o estado ~30 vezes por segundo, só com a tela visível
    LaunchedEffect(web, owner) {
        while (true) {
            if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                val state = bridge.snapshot(currentUi)
                web.evaluateJavascript("window.Som&&Som.update($state)", null)
                delay(33)
            } else {
                delay(300)
            }
        }
    }

    AndroidView(factory = { web }, modifier = modifier)
}

/** Comandos vindos da página. Chegam em outra thread, por isso passam para a principal. */
private class SomBridge(context: Context, private val controller: PlayerController) {
    private val main = Handler(Looper.getMainLooper())
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val maxVolume = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)

    fun snapshot(ui: PlayerUi): JSONObject {
        val fx = FxStore.state.value
        return JSONObject()
            .put("play", ui.isPlaying)
            // posição lida na hora, para o braço e o relógio andarem sem saltos
            .put("pos", controller.positionNow())
            .put("dur", ui.durationMs)
            .put("title", ui.title)
            .put("artist", ui.artist)
            .put("idx", controller.queueIndex())
            .put("n", controller.queueSize())
            .put("l", AudioMeter.left.toDouble())
            .put("r", AudioMeter.right.toDouble())
            .put("bands", JSONArray().also { a -> AudioMeter.spectrum.forEach { a.put((it * 1000).roundToInt() / 1000.0) } })
            .put("vol", audio.getStreamVolume(AudioManager.STREAM_MUSIC).toDouble() / maxVolume)
            .put("eq", JSONArray().also { a -> fx.bands.forEach { a.put(it.toDouble()) } })
            .put("bass", fx.bass.toDouble())
            .put("clar", fx.clarity.toDouble())
            .put("surr", fx.surround.toDouble())
            .put("loud", fx.loudness > 0f)
            .put("on", fx.enabled)
            .put("preset", fx.presetName)
            .put("shuffle", ui.shuffle)
            .put("repeat", controller.repeatKind())
    }

    @JavascriptInterface
    fun cmd(name: String, a: Double, b: Double) {
        main.post { run(name, a, b) }
    }

    private fun run(name: String, a: Double, b: Double) {
        val v = a.toFloat().coerceIn(0f, 1f)
        when (name) {
            "play" -> controller.play()
            "pause" -> controller.pause()
            "stop" -> controller.stop()
            "prev" -> controller.previous()
            "next" -> controller.next()
            "seek" -> controller.seekTo(a.toLong().coerceAtLeast(0))
            "jump" -> controller.seekTo((controller.positionNow() + a.toLong()).coerceAtLeast(0))
            "shuffle" -> controller.toggleShuffle()
            "repeat" -> controller.cycleRepeat()
            "vol" -> audio.setStreamVolume(AudioManager.STREAM_MUSIC, (v * maxVolume).roundToInt(), 0)
            "eq" -> {
                val band = a.toInt()
                if (band in 0 until FxBands.COUNT) FxStore.update { it.withBand(band, b.toFloat()) }
            }
            "bass" -> FxStore.update { it.copy(bass = v) }
            "clar" -> FxStore.update { it.copy(clarity = v) }
            "surr" -> FxStore.update { it.copy(surround = v) }
            "loud" -> FxStore.update { it.copy(loudness = if (it.loudness > 0f) 0f else 0.6f) }
            // feito só com update/applyPreset, que existem em qualquer versão do FxStore
            "effects" -> FxStore.update { it.copy(enabled = !it.enabled) }
            "nextPreset" -> {
                val lista = FxPresets.all
                val atual = lista.indexOfFirst { it.name == FxStore.state.value.presetName }
                FxStore.applyPreset(lista[(atual + 1) % lista.size])
            }
            "preset" -> {
                val nome = listOf("Plano", "Pop", "Rock", "Vocal").getOrNull(a.toInt())
                FxPresets.all.firstOrNull { it.name == nome }?.let { FxStore.applyPreset(it) }
            }
        }
    }
}

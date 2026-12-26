package com.willian.mp3pro.data

import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings

/** Formato de música, como o Android o identifica: o app padrão é guardado para cada um. */
enum class AudioKind(val label: String, val mime: String) {
    MP3("MP3", "audio/mpeg"),
    M4A("M4A", "audio/mp4"),
    FLAC("FLAC", "audio/flac"),
    WAV("WAV", "audio/x-wav"),
    OGG("OGG", "audio/ogg")
}

/** Quem abre um formato hoje. [packageName] vazio = o Android pergunta. */
class DefaultHandler(val ours: Boolean, val label: String, val packageName: String)

/**
 * O Android não deixa um app se definir como padrão sozinho: ele mostra a janela "Abrir com"
 * e o usuário escolhe "Sempre". Aqui o app só consulta a escolha atual e abre essa janela.
 */
object DefaultPlayer {
    /** Marca o pedido feito por este app, para não tentar tocar a música de exemplo. */
    const val EXTRA_SETUP = "com.willian.mp3pro.SETUP"

    private fun intent(kind: AudioKind): Intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, 1L), kind.mime)

    fun handler(context: Context, kind: AudioKind): DefaultHandler {
        val pm = context.packageManager
        val app = pm.resolveActivity(
            intent(kind), PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())
        )?.activityInfo
        val pkg = app?.packageName.orEmpty()
        // sem padrão definido, quem responde é a própria janela de escolha do sistema
        val asks = app == null || pkg == "android" || pkg.contains("intentresolver") ||
            app.name.orEmpty().contains("Resolver")
        return DefaultHandler(
            ours = pkg == context.packageName,
            label = if (asks) "" else app?.loadLabel(pm)?.toString().orEmpty().ifEmpty { pkg },
            packageName = if (asks) "" else pkg
        )
    }

    /** Abre a janela "Abrir com" do Android. */
    fun ask(context: Context, kind: AudioKind): Boolean =
        open(context, intent(kind).putExtra(EXTRA_SETUP, true))

    /** Abre as configurações do app que hoje é o padrão, onde se limpa a escolha. */
    fun openSettings(context: Context, packageName: String): Boolean =
        open(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))

    private fun open(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent)
        true
    } catch (e: ActivityNotFoundException) {
        false
    }
}

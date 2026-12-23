package com.willian.mp3pro.ui

import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.willian.mp3pro.data.AppPrefs
import com.willian.mp3pro.lyrics.FileLyrics
import com.willian.mp3pro.lyrics.LyricsCandidate
import com.willian.mp3pro.lyrics.LyricsFinder
import com.willian.mp3pro.lyrics.LyricsJobs
import com.willian.mp3pro.lyrics.LyricsMatch
import com.willian.mp3pro.lyrics.LyricsQuery
import com.willian.mp3pro.lyrics.LyricsStage
import com.willian.mp3pro.lyrics.LyricsStore
import com.willian.mp3pro.lyrics.LyricsSync
import com.willian.mp3pro.lyrics.SavedLyrics
import com.willian.mp3pro.lyrics.WhisperEngine
import com.willian.mp3pro.lyrics.WhisperModel
import com.willian.mp3pro.lyrics.WhisperSize
import com.willian.mp3pro.player.PlayerUi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Painel de letra do player: a letra com a linha atual em destaque, o andamento da busca
 * ou os botões para procurar.
 */
@Composable
fun LyricsPanel(
    ui: PlayerUi,
    positionNow: () -> Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val version by LyricsStore.version.collectAsStateWithLifecycle()
    val job by LyricsJobs.state.collectAsStateWithLifecycle()
    val saved = remember(ui.mediaId, version) { LyricsStore.load(ui.mediaId) }
    var options by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var confirmDownload by remember { mutableStateOf(false) }

    Column(
        modifier
            .then(if (saved != null) Modifier.height(460.dp) else Modifier.aspectRatio(1f))
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        val mine = job.mediaId == ui.mediaId
        when {
            saved != null -> {
                if (LyricsStore.isPlain(saved.lines)) {
                    PlainLyrics(saved, Modifier.weight(1f).fillMaxWidth())
                } else {
                    // key: outra música ou outra letra começa do zero, sem herdar a rolagem
                    key(ui.mediaId, saved.lines) {
                        SyncedLyrics(ui.mediaId, saved, positionNow, onSeek, Modifier.weight(1f).fillMaxWidth())
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { searching = true }) { Text("Trocar letra") }
                    TextButton(onClick = { options = true }) { Text("Opções") }
                    TextButton(onClick = { LyricsStore.delete(ui.mediaId) }) { Text("Apagar") }
                }
            }

            mine && job.running -> {
                Spacer(Modifier.weight(1f))
                Text(job.message, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(12.dp))
                if (job.percent > 0) {
                    LinearProgressIndicator(progress = { job.percent / 100f }, modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Mantenha o app aberto. A letra fica salva no celular para as próximas vezes.",
                    style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { LyricsJobs.cancel() }) { Text("Cancelar") }
                Spacer(Modifier.weight(1f))
            }

            else -> {
                val failed = mine && job.stage == LyricsStage.FAILED
                Spacer(Modifier.weight(1f))
                if (failed) {
                    Text(job.message, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
                } else {
                    Text(
                        "Sem letra para esta música.",
                        style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "O app procura no próprio arquivo e em serviços gratuitos (LRCLIB, Better Lyrics, " +
                            "NetEase, KuGou e lyrics.ovh) e guarda no " +
                            "celular. Depois disso a letra abre mesmo sem internet.",
                        style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(14.dp))
                Button(
                    enabled = ui.mediaId.isNotEmpty(),
                    onClick = {
                        val size = WhisperSize.fromId(AppPrefs.whisperSize(context))
                        if (!WhisperEngine.AVAILABLE || WhisperModel.isReady(context, size)) {
                            LyricsJobs.start(context, ui.mediaId, ui.title, ui.artist, ui.durationMs)
                        } else confirmDownload = true
                    }
                ) { Text(if (failed) "Tentar de novo" else "Buscar letra") }
                OutlinedButton(enabled = ui.mediaId.isNotEmpty(), onClick = { searching = true }) {
                    Text("Procurar por nome")
                }
                TextButton(onClick = { options = true }) { Text("Opções") }
                Spacer(Modifier.weight(1f))
            }
        }
    }

    if (searching) {
        // key: se a música trocar com a janela aberta, ela recomeça com a música nova
        key(ui.mediaId) { LyricsSearchDialog(ui, onDismiss = { searching = false }) }
    }

    if (confirmDownload) {
        val size = WhisperSize.fromId(AppPrefs.whisperSize(context))
        AlertDialog(
            onDismissRequest = { confirmDownload = false },
            title = { Text("Baixar o modelo de IA?") },
            text = {
                Text(
                    "Na primeira vez é preciso baixar o modelo (${size.label}, cerca de " +
                        "${size.downloadMb} MB). Recomendo usar Wi-Fi. Depois disso a letra é " +
                        "gerada sem internet."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDownload = false
                    LyricsJobs.start(context, ui.mediaId, ui.title, ui.artist, ui.durationMs)
                }) { Text("Baixar e gerar") }
            },
            dismissButton = { TextButton(onClick = { confirmDownload = false }) { Text("Agora não") } }
        )
    }

    if (options) LyricsOptionsDialog(onDismiss = { options = false })
}

/** Letra sem tempos: só o texto, para ler rolando com o dedo. */
@Composable
private fun PlainLyrics(saved: SavedLyrics, modifier: Modifier) {
    Text(
        "Letra sem tempos: não dá para seguir a música." + sourceLabel(saved.source),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(Modifier.height(6.dp))
    LazyColumn(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(saved.lines) { _, line ->
            Text(
                line.text, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

private fun sourceLabel(source: String): String = if (source.isEmpty()) "" else " Fonte: $source."

/** Letra com tempos: destaca a linha cantada e, se "Seguir a música" estiver ligado, a mantém no centro. */
@Composable
private fun SyncedLyrics(
    mediaId: String,
    saved: SavedLyrics,
    positionNow: () -> Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier
) {
    val context = LocalContext.current
    val lines = saved.lines
    val adjust = saved.adjustMs
    val listState = rememberLazyListState()
    val readPosition by rememberUpdatedState(positionNow)
    var follow by remember { mutableStateOf(AppPrefs.followLyrics(context)) }
    var browsing by remember { mutableStateOf(false) }
    var current by remember { mutableIntStateOf(LyricsSync.current(lines, positionNow(), adjust)) }

    // Lê a posição direto do player ~15 vezes por segundo; a tela só redesenha quando a linha muda.
    LaunchedEffect(lines, adjust) {
        while (true) {
            current = LyricsSync.current(lines, readPosition(), adjust)
            delay(66)
        }
    }

    // Ao rolar com o dedo, o acompanhamento espera 4 s e depois volta sozinho.
    val dragged by listState.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(dragged) {
        if (dragged) browsing = true
        else if (browsing) {
            delay(4_000)
            browsing = false
        }
    }
    LaunchedEffect(current, follow, browsing) {
        if (follow && !browsing) listState.centerOn(current.coerceAtLeast(0))
    }

    LazyColumn(
        state = listState,
        modifier = modifier,
        contentPadding = PaddingValues(vertical = 130.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        itemsIndexed(lines) { i, line ->
            val on = i == current
            Text(
                line.text.ifEmpty { "♪" },
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        browsing = false
                        onSeek(LyricsSync.seekTarget(line, adjust))
                    }
                    .padding(vertical = 4.dp),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                color = when {
                    on -> MaterialTheme.colorScheme.primary
                    i < current -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                    else -> MaterialTheme.colorScheme.onSurface
                }
            )
        }
    }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        FilterChip(
            selected = follow,
            onClick = {
                follow = !follow
                browsing = false
                AppPrefs.setFollowLyrics(context, follow)
            },
            label = { Text("Seguir a música") }
        )
        Spacer(Modifier.weight(1f))
        TextButton(onClick = { LyricsStore.setAdjust(mediaId, adjust - 250) }) { Text("−") }
        Text(
            if (adjust == 0L) "Ajuste" else "%+.2f s".format(adjust / 1000f),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        TextButton(onClick = { LyricsStore.setAdjust(mediaId, adjust + 250) }) { Text("+") }
    }
    Text(
        "− adianta a letra, + atrasa." + sourceLabel(saved.source),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

/** Leva a linha ao centro da lista, qualquer que seja a altura dela. */
private suspend fun LazyListState.centerOn(index: Int) {
    fun distance(): Float? {
        val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index } ?: return null
        val center = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2f
        return item.offset + item.size / 2f - center
    }
    // longe da tela (pulo na música): vai direto e só ajusta o final com animação
    if (distance() == null) scrollToItem(index)
    distance()?.let { animateScrollBy(it, tween(durationMillis = 350)) }
}

/** Busca manual: o usuário corrige o nome e escolhe a letra certa na lista. */
@Composable
private fun LyricsSearchDialog(ui: PlayerUi, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val first = remember { LyricsMatch.queries(ui.title, ui.artist).firstOrNull() ?: LyricsQuery(ui.title, ui.artist) }
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf(first.title) }
    var artist by remember { mutableStateOf(first.artist) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<LyricsCandidate>>(emptyList()) }

    // Uma tarefa por vez; erros viram mensagem na própria janela.
    fun task(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        message = ""
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "Sem resposta dos serviços de letras. Confira a internet e tente de novo."
            } finally {
                busy = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Procurar letra") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = title, onValueChange = { title = it },
                    label = { Text("Título") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = artist, onValueChange = { artist = it },
                    label = { Text("Artista") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Button(
                    enabled = !busy && (title.isNotBlank() || artist.isNotBlank()),
                    onClick = {
                        task {
                            results = withContext(Dispatchers.IO) {
                                val own = FileLyrics.read(context, ui.mediaId, ui.durationMs)?.let {
                                    val plain = LyricsStore.isPlain(it.lines)
                                    LyricsCandidate(
                                        source = it.source, title = "Letra que veio com a música", artist = "", album = "",
                                        durationMs = 0L, synced = if (plain) null else it.lines,
                                        plain = if (plain) it.lines.joinToString("\n") { l -> l.text } else null
                                    )
                                }
                                val online = try {
                                    LyricsFinder.search(title, artist, ui.durationMs)
                                } catch (e: java.io.IOException) {
                                    if (own == null) throw e else emptyList()
                                }
                                listOfNotNull(own) + online
                            }
                            if (results.isEmpty()) message = "Nada encontrado com esse nome."
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Procurar") }
                if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                if (message.isNotEmpty()) {
                    Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                if (results.isNotEmpty()) {
                    Text(
                        "Sua música: ${formatTime(ui.durationMs)}. Prefira “com tempos” e duração igual.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 260.dp)) {
                        itemsIndexed(results) { _, c ->
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !busy) {
                                        task {
                                            val found = withContext(Dispatchers.IO) { LyricsFinder.open(c) }
                                            if (found == null) message = "Esta opção não tem letra. Escolha outra."
                                            else {
                                                LyricsJobs.cancel() // uma busca automática não pode trocar a escolha
                                                LyricsStore.save(ui.mediaId, found.lines, found.source)
                                                onDismiss()
                                            }
                                        }
                                    }
                                    .padding(vertical = 8.dp)
                            ) {
                                Text(c.title, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    listOf(
                                        c.artist,
                                        if (c.durationMs > 0) formatTime(c.durationMs) else "",
                                        if (c.synced != null) "com tempos" else if (c.pending) "" else "só texto",
                                        c.source
                                    ).filter { it.isNotEmpty() }.joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fechar") } }
    )
}

private val languages = listOf(
    "auto" to "Automático", "pt" to "Português", "en" to "Inglês", "es" to "Espanhol"
)

@Composable
private fun LyricsOptionsDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var size by remember { mutableStateOf(WhisperSize.fromId(AppPrefs.whisperSize(context))) }
    var lang by remember { mutableStateOf(AppPrefs.lyricsLanguage(context)) }
    var auto by remember { mutableStateOf(AppPrefs.autoLyrics(context)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Opções da letra") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // idioma e modelo só interessam quando a transcrição por IA estiver disponível
                if (WhisperEngine.AVAILABLE) {
                    Text("Idioma da música", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        languages.forEach { (code, label) ->
                            FilterChip(
                                selected = lang == code,
                                onClick = {
                                    lang = code
                                    AppPrefs.setLyricsLanguage(context, code)
                                },
                                label = { Text(label) }
                            )
                        }
                    }
                    Text("Precisão do modelo", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        WhisperSize.entries.forEach { option ->
                            FilterChip(
                                selected = size == option,
                                onClick = {
                                    size = option
                                    AppPrefs.setWhisperSize(context, option.id)
                                },
                                label = { Text(option.label) }
                            )
                        }
                    }
                    Text(
                        "Equilibrado acerta mais; Leve é mais rápido. " +
                            if (WhisperModel.isReady(context, size)) "Este modelo já está baixado."
                            else "Este modelo ainda não foi baixado (${size.downloadMb} MB).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Buscar a letra automaticamente", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Procura e salva no celular quando a música toca, sem você precisar tocar em nada.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = auto, onCheckedChange = {
                        auto = it
                        AppPrefs.setAutoLyrics(context, it)
                    })
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fechar") } }
    )
}

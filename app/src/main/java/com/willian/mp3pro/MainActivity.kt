package com.willian.mp3pro

import android.Manifest
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.willian.mp3pro.data.AppPrefs
import com.willian.mp3pro.data.DefaultPlayer
import com.willian.mp3pro.lyrics.LyricsJobs
import com.willian.mp3pro.lyrics.LyricsStore
import com.willian.mp3pro.lyrics.WhisperEngine
import com.willian.mp3pro.lyrics.WhisperModel
import com.willian.mp3pro.lyrics.WhisperSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.willian.mp3pro.ui.AboutDialog
import com.willian.mp3pro.ui.DefaultPlayerDialog
import com.willian.mp3pro.ui.DownloadsScreen
import com.willian.mp3pro.ui.EqualizerScreen
import com.willian.mp3pro.ui.LibraryScreen
import com.willian.mp3pro.ui.LocalScreen
import com.willian.mp3pro.ui.MiniPlayer
import com.willian.mp3pro.ui.Mp3ProTheme
import com.willian.mp3pro.ui.PlayerScreen
import com.willian.mp3pro.ui.SettingsDialog
import com.willian.mp3pro.ui.UpdateScreen
import com.willian.mp3pro.update.Updater
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

class MainActivity : ComponentActivity() {

    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Apaga o APK que sobrou de uma atualização anterior (instalada ou desistida).
        Updater.cleanup(this)
        setContent {
            Mp3ProTheme {
                AppRoot(vm)
            }
        }
        // Só na primeira criação: ao girar a tela ou voltar pelos recentes, não toca de novo.
        val fromRecents = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (savedInstanceState == null && !fromRecents) handleOpen(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleOpen(intent)
    }

    /** Outro app pediu para abrir uma música com este player. */
    private fun handleOpen(intent: Intent) {
        if (intent.action != Intent.ACTION_VIEW) return
        if (intent.hasExtra(DefaultPlayer.EXTRA_SETUP)) return // veio da tela "Player padrão"
        val uri = intent.data ?: return
        vm.openExternal(uri, intent.type)
    }

    override fun onResume() {
        super.onResume()
        // Busca automática de versão nova, conforme a frequência escolhida na tela Update.
        Updater.autoCheckIfDue(this)
    }
}

@Composable
private fun AppRoot(vm: MainViewModel) {
    var tab by remember { mutableIntStateOf(0) }
    var showPlayer by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var showUpdate by remember { mutableStateOf(false) }
    var showDefault by remember { mutableStateOf(false) }
    val shareUrl by vm.shareUrl.collectAsStateWithLifecycle()
    val upd by Updater.ui.collectAsStateWithLifecycle()

    // Música aberta por outro app: vai direto para o player.
    val openPlayer by vm.showPlayer.collectAsStateWithLifecycle()
    LaunchedEffect(openPlayer) {
        if (openPlayer) {
            showUpdate = false
            showPlayer = true
            vm.playerShown()
        }
    }

    // Android 13+: pede permissão para mostrar a notificação de reprodução.
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    LaunchedEffect(Unit) {
        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    // Letra automática: na primeira vez que uma música toca, se o usuário ligou a opção
    // (ligada por padrão): busca nas fontes de letra e salva no celular.
    val context = LocalContext.current
    val playing by vm.player.ui.collectAsStateWithLifecycle()
    val tried = remember { mutableSetOf<String>() } // não insiste em músicas sem letra
    // Se a música trocar durante uma busca, a nova entra assim que a anterior terminar.
    val searching by remember {
        LyricsJobs.state.map { it.running }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)
    LaunchedEffect(playing.mediaId, playing.title, playing.durationMs > 0, searching) {
        val id = playing.mediaId
        if (id.isNotEmpty() && playing.durationMs > 0 && id !in tried &&
            AppPrefs.autoLyrics(context) && !LyricsStore.has(id) &&
            (!WhisperEngine.AVAILABLE ||
                WhisperModel.isReady(context, WhisperSize.fromId(AppPrefs.whisperSize(context))))
        ) {
            if (!LyricsJobs.state.value.running) {
                tried.add(id)
                LyricsJobs.start(context, id, playing.title, playing.artist, playing.durationMs)
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            bottomBar = {
                Column {
                    MiniPlayer(vm.player, onOpen = { showPlayer = true })
                    NavigationBar {
                        NavigationBarItem(
                            selected = tab == 0, onClick = { tab = 0 },
                            icon = { Icon(Icons.Filled.LibraryMusic, contentDescription = null) },
                            label = { Text("OneDrive") }
                        )
                        NavigationBarItem(
                            selected = tab == 1, onClick = { tab = 1 },
                            icon = { Icon(Icons.Filled.CloudDownload, contentDescription = null) },
                            label = { Text("Baixadas") }
                        )
                        NavigationBarItem(
                            selected = tab == 2, onClick = { tab = 2 },
                            icon = { Icon(Icons.Filled.PhoneAndroid, contentDescription = null) },
                            label = { Text("Celular") }
                        )
                        NavigationBarItem(
                            selected = tab == 3, onClick = { tab = 3 },
                            icon = { Icon(Icons.Filled.GraphicEq, contentDescription = null) },
                            label = { Text("Equalizador") }
                        )
                    }
                }
            }
        ) { padding ->
            Box(Modifier.padding(padding)) {
                when (tab) {
                    0 -> LibraryScreen(
                        vm = vm,
                        onOpenSettings = { showSettings = true },
                        onOpenAbout = { showAbout = true },
                        onShowDownloads = { tab = 1 },
                        updateBadge = upd.hasNew,
                        onOpenUpdate = { showUpdate = true },
                        onOpenDefault = { showDefault = true }
                    )
                    1 -> DownloadsScreen(vm)
                    2 -> LocalScreen(vm)
                    else -> EqualizerScreen()
                }
            }
        }

        if (showPlayer) {
            PlayerScreen(controller = vm.player, onClose = { showPlayer = false })
        }

        if (showUpdate) {
            UpdateScreen(onClose = { showUpdate = false })
        }
    }

    if (showAbout) {
        AboutDialog(onDismiss = { showAbout = false })
    }

    if (showDefault) {
        DefaultPlayerDialog(onDismiss = { showDefault = false })
    }

    if (showSettings) {
        SettingsDialog(
            currentUrl = shareUrl,
            onSave = {
                vm.saveShareUrl(it)
                showSettings = false
                tab = 0
            },
            onDismiss = { showSettings = false }
        )
    }
}

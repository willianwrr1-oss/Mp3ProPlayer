package com.willian.mp3pro.ui

import android.app.TimePickerDialog
import android.content.ActivityNotFoundException
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.willian.mp3pro.update.UpdateFreq
import com.willian.mp3pro.update.UpdateUi
import com.willian.mp3pro.update.Updater
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val BadgeGreen = Color(0xFF1D9E75)
private val BadgeYellow = Color(0xFFFAC775)

/** Selo de "versão nova": círculo verde com "!" amarelo e um halo que pulsa. */
@Composable
fun UpdateBadge(size: Dp = 16.dp) {
    val context = LocalContext.current
    // Respeita "remover animações" do Android: sem animação, o halo fica parado.
    val animate = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f
    }
    val transition = rememberInfiniteTransition(label = "halo")
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart),
        label = "pulso"
    )
    val p = if (animate) pulse else 0f
    Box(
        modifier = Modifier
            .size(size)
            .drawBehind {
                val r = this.size.minDimension / 2f
                drawCircle(
                    color = BadgeGreen.copy(alpha = 0.55f * (1f - p)),
                    radius = r * (1f + 0.9f * p)
                )
            }
            .background(BadgeGreen, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            "!",
            color = BadgeYellow,
            fontWeight = FontWeight.Bold,
            fontSize = (size.value * 0.72f).sp
        )
    }
}

private fun mb(bytes: Long): String =
    String.format(Locale("pt", "BR"), "%.1f MB", bytes / 1048576.0)

private fun dateTime(millis: Long): String =
    SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("pt", "BR")).format(Date(millis))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdateScreen(onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val context = LocalContext.current
    val s by Updater.ui.collectAsStateWithLifecycle()
    // "Agora não": esconde o cartão só nesta visita à tela.
    var hidden by remember { mutableStateOf(false) }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            TopAppBar(
                title = { Text("Update") },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar")
                    }
                }
            )
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                InstalledCard(s)
                if (s.newer) {
                    if (s.ignoredCode == s.release?.versionCode) {
                        IgnoredCard(s)
                    } else if (!hidden || s.downloading || s.readyToInstall || s.downloadError != null) {
                        NewVersionCard(s, onLater = { hidden = true })
                    }
                }
                AutoCard(s)
            }
        }
    }
}

@Composable
private fun cardColors() = CardDefaults.cardColors(
    containerColor = MaterialTheme.colorScheme.surfaceContainer
)

@Composable
private fun Row2(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun InstalledCard(s: UpdateUi) {
    val context = LocalContext.current
    Card(colors = cardColors(), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row2("Versão instalada", s.installedName)
            Row2("Última verificação", if (s.lastCheck > 0) dateTime(s.lastCheck) else "nunca")
            if (s.checkError != null) {
                Text(s.checkError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            } else if (s.release != null && !s.newer && s.lastCheck > 0) {
                Text(
                    "Você está na versão mais recente.",
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Button(
                onClick = { Updater.check(context) },
                enabled = !s.checking && !s.downloading,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (s.checking) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.size(8.dp))
                    Text("Verificando...")
                } else {
                    Text("Verificar agora")
                }
            }
        }
    }
}

@Composable
private fun IgnoredCard(s: UpdateUi) {
    val context = LocalContext.current
    Card(colors = cardColors(), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "Versão ${s.release?.versionName} ignorada",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                "O selo do menu está desligado para esta versão.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(onClick = { Updater.setIgnored(context, false) }) { Text("Voltar a avisar") }
        }
    }
}

@Composable
private fun NewVersionCard(s: UpdateUi, onLater: () -> Unit) {
    val context = LocalContext.current
    val rel = s.release ?: return
    Card(colors = cardColors(), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                UpdateBadge(18.dp)
                Text(
                    "Nova versão ${rel.versionName}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            val date = rel.publishedLabel()
            val size = if (rel.size > 0) mb(rel.size) else ""
            val meta = listOf(date, size).filter { it.isNotEmpty() }.joinToString(" · ")
            if (meta.isNotEmpty()) {
                Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (rel.notes.isNotBlank()) {
                Text("Novidades", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(rel.notes, style = MaterialTheme.typography.bodyMedium)
            }

            if (s.message != null) {
                Text(s.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
            }

            if (s.downloading) {
                val frac = if (s.total > 0) (s.done.toFloat() / s.total).coerceIn(0f, 1f) else 0f
                if (s.total > 0) {
                    LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth())
                    Text(
                        "Baixando ${(frac * 100).toInt()}% (${mb(s.done)} de ${mb(s.total)})",
                        style = MaterialTheme.typography.bodySmall
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text("Baixando ${mb(s.done)}...", style = MaterialTheme.typography.bodySmall)
                }
            } else if (s.readyToInstall) {
                Text(
                    "Download concluído. Confirme a instalação na tela do Android.",
                    style = MaterialTheme.typography.bodySmall
                )
                Button(onClick = { Updater.installDownloaded(context) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Instalar")
                }
            } else {
                if (s.downloadError != null) {
                    Text(
                        "Não foi possível atualizar dentro do app: ${s.downloadError}",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedButton(
                        onClick = {
                            val intent = Updater.browserIntent()
                            if (intent != null) {
                                try {
                                    context.startActivity(intent)
                                } catch (e: ActivityNotFoundException) {
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Baixar pelo navegador") }
                }
                Button(onClick = { Updater.startUpdate(context) }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (s.downloadError != null) "Tentar de novo" else "Atualizar agora")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = onLater, modifier = Modifier.weight(1f)) { Text("Agora não") }
                    OutlinedButton(
                        onClick = { Updater.setIgnored(context, true) },
                        modifier = Modifier.weight(1f)
                    ) { Text("Ignorar esta versão") }
                }
            }
        }
    }
}

@Composable
private fun AutoCard(s: UpdateUi) {
    val context = LocalContext.current
    Card(colors = cardColors(), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Busca automática", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            UpdateFreq.entries.forEach { f ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { Updater.setFreq(context, f) },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = s.freq == f, onClick = { Updater.setFreq(context, f) })
                    Text(f.label, style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (s.freq == UpdateFreq.DAILY || s.freq == UpdateFreq.WEEKLY) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Horário: ", style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = {
                        TimePickerDialog(
                            context,
                            { _, h, m -> Updater.setTime(context, h, m) },
                            s.hour, s.minute, true
                        ).show()
                    }) { Text(String.format(Locale.US, "%02d:%02d", s.hour, s.minute)) }
                }
            }
            Text(
                "A busca roda com o app aberto ou quando ele volta ao primeiro plano. " +
                    "Nada é baixado nem instalado sem você tocar em Atualizar agora.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

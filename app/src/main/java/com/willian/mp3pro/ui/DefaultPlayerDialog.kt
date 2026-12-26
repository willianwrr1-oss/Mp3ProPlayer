package com.willian.mp3pro.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.willian.mp3pro.data.AudioKind
import com.willian.mp3pro.data.DefaultPlayer

/** Mostra quem abre cada formato de música e leva à escolha do Android. */
@Composable
fun DefaultPlayerDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    fun read() = AudioKind.entries.map { it to DefaultPlayer.handler(context, it) }
    var handlers by remember { mutableStateOf(read()) }
    // Ao voltar da janela do Android, mostra a escolha nova.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { handlers = read() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Player padrão") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Toque em Definir, escolha MP3 Pro Player e depois “Sempre”. " +
                        "O Android guarda a escolha para cada formato.",
                    style = MaterialTheme.typography.bodyMedium
                )
                handlers.forEach { (kind, handler) ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(kind.label, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                when {
                                    handler.ours -> "Abre com o MP3 Pro Player"
                                    handler.packageName.isEmpty() -> "O Android pergunta"
                                    else -> "Abre com ${handler.label}"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (handler.ours) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (!handler.ours) {
                            TextButton(onClick = {
                                if (handler.packageName.isEmpty()) DefaultPlayer.ask(context, kind)
                                else DefaultPlayer.openSettings(context, handler.packageName)
                            }) { Text(if (handler.packageName.isEmpty()) "Definir" else "Liberar") }
                        }
                    }
                }
                if (handlers.any { !it.second.ours && it.second.packageName.isNotEmpty() }) {
                    Text(
                        "“Liberar” abre as configurações do app que hoje é o padrão. Lá, entre em " +
                            "“Definir como padrão” (ou “Abrir por padrão”), toque em “Limpar padrões” e volte aqui.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fechar") } }
    )
}

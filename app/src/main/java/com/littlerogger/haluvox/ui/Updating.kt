package com.littlerogger.haluvox.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.littlerogger.haluvox.data.UpdateState
import com.littlerogger.haluvox.ui.kit.ConfirmSheet
import com.littlerogger.haluvox.ui.kit.Icons
import com.littlerogger.haluvox.ui.kit.ProgressLine
import kotlin.math.roundToInt

/** Executa [then] depois de garantir que o Android deixa o Haluvox instalar a própria atualização. */
@Composable
fun rememberInstallPermission(then: () -> Unit): () -> Unit {
    val updates = LocalContext.current.core.updates
    var asking by remember { mutableStateOf(false) }
    val screen = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { if (updates.allowed()) then() }
    if (asking) ConfirmSheet(
        "Deixar o Haluvox se atualizar?", "Na próxima tela do Android, ligue a chave que permite instalar aplicativos por aqui e volte. É só desta vez.",
        "Continuar", danger = false, onClose = { asking = false },
    ) { screen.launch(updates.permission()) }
    return { if (updates.allowed()) then() else asking = true }
}

fun UpdateState.step(): String? = progress?.let { if (it < 1f) "BAIXANDO ${(it * 100).roundToInt()}%" else "INSTALANDO" }

/** Convite no alto do início quando há uma versão mais nova. */
@Composable
fun UpdateCard(state: UpdateState, modifier: Modifier = Modifier) {
    val c = Tokens.colors
    val updates = LocalContext.current.core.updates
    val install = rememberInstallPermission(updates::install)
    val step = state.step()
    Column(
        modifier.fillMaxWidth().clip(Tokens.Radius.button).background(c.surface).border(1.dp, c.hairline, Tokens.Radius.button)
            .clickable(enabled = step == null, onClick = install).padding(16.dp, 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.padding(end = 7.dp).size(4.dp).background(c.accent, CircleShape))
                    Text(step ?: "ATUALIZAR PARA A ${state.version}", style = Tokens.Type.micro, color = c.text)
                }
                val news = state.notes.lineSequence().map { it.trim().trimStart('-', '*', '#', ' ') }.firstOrNull { it.isNotEmpty() }
                Text(
                    if (step == null) news ?: "Toque para baixar e instalar" else "O app fecha para trocar de versão; é só abrir de novo.",
                    Modifier.padding(top = 5.dp), style = Tokens.Type.small, color = c.secondary, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
            if (step == null) Icon(Icons.Download, null, Modifier.padding(start = 12.dp).size(18.dp), tint = c.secondary)
        }
        if (step != null) ProgressLine(state.progress?.takeIf { it < 1f }, Modifier.padding(top = 12.dp))
    }
}

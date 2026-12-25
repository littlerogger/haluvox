package com.littlerogger.lensphoto.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.littlerogger.lensphoto.EditorViewModel
import com.littlerogger.lensphoto.model.Cameras
import java.io.File

@Composable
fun HomeScreen(model: EditorViewModel) {
    val context = LocalContext.current
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    var about by rememberSaveable { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(model::open) }
    val shoot = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) pending?.let { model.open(Uri.parse(it)) }
    }
    val variants = remember { model.catalog.films.sumOf { it.variants.size } }

    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())) {
        FilmStripArt(Modifier.fillMaxWidth().height(330.dp))
        Column(Modifier.padding(horizontal = 24.dp)) {
            Text("LensPhoto", fontSize = 40.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp, color = Cream)
            Text(
                "Suas fotos com a cor dos filmes que marcaram época.",
                Modifier.padding(top = 6.dp), color = Muted, style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                "${model.catalog.films.size} filmes · $variants revelações · ${Cameras.all.size} câmeras",
                Modifier.padding(top = 14.dp), color = Amber, style = EdgePrint,
            )
            Spacer(Modifier.height(28.dp))
            Button(
                onClick = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(16.dp),
            ) {
                Icon(Icons.Outlined.PhotoLibrary, null)
                Text("Abrir foto", Modifier.padding(start = 10.dp), fontSize = 16.sp)
            }
            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = {
                    val file = File(File(context.cacheDir, "shared").apply { mkdirs() }, "capture.jpg")
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
                    pending = uri.toString()
                    try {
                        shoot.launch(uri)
                    } catch (_: android.content.ActivityNotFoundException) {
                        model.message("Nenhum app de câmera encontrado")
                    }
                },
                Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(16.dp),
            ) {
                Icon(Icons.Outlined.PhotoCamera, null)
                Text("Tirar foto", Modifier.padding(start = 10.dp), fontSize = 16.sp)
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp), Arrangement.Center) {
                TextButton(onClick = { about = true }) { Text("Créditos e licenças", color = Muted) }
            }
        }
    }
    if (about) AboutDialog { about = false }
}

@Composable
private fun FilmStripArt(modifier: Modifier) {
    val frames = listOf(
        listOf(Color(0xFFF6C56B), Color(0xFFE2683C), Color(0xFF51263B)),
        listOf(Color(0xFFBFE0DA), Color(0xFF4F9A8B), Color(0xFF17433F)),
        listOf(Color(0xFFF7DDC7), Color(0xFFD98D79), Color(0xFF6B3A3F)),
        listOf(Color(0xFFE9E9E6), Color(0xFF8E8D89), Color(0xFF1E1D1C)),
        listOf(Color(0xFF7FA9D8), Color(0xFF8A5AA5), Color(0xFF2B1743)),
    )
    Canvas(modifier) {
        rotate(-11f) {
            val strip = size.height * 0.62f
            val top = size.height * 0.16f
            drawRect(Color(0xFF241E19), Offset(-size.width, top), Size(size.width * 3, strip))
            val hole = strip * 0.075f
            var x = -size.width * 0.5f
            while (x < size.width * 1.5f) {
                for (y in listOf(top + hole * 0.6f, top + strip - hole * 1.6f)) {
                    drawRoundRect(Ink, Offset(x, y), Size(hole * 1.3f, hole), CornerRadius(hole * 0.25f))
                }
                x += hole * 2.4f
            }
            val h = strip - hole * 4.4f
            val w = h * 0.82f
            frames.forEachIndexed { i, colors ->
                val left = -w * 0.75f + i * (w + hole * 0.7f)
                val origin = Offset(left, top + hole * 2.2f)
                drawRect(Brush.verticalGradient(colors, origin.y, origin.y + h), origin, Size(w, h))
                drawCircle(colors[0].copy(alpha = 0.95f), h * 0.12f, Offset(left + w * (0.3f + 0.12f * (i % 3)), origin.y + h * 0.36f))
                drawRect(colors[2].copy(alpha = 0.85f), Offset(left, origin.y + h * 0.74f), Size(w, h * 0.26f))
            }
        }
    }
}

@Composable
private fun AboutDialog(onClose: () -> Unit) = AlertDialog(
    onDismissRequest = onClose,
    confirmButton = { TextButton(onClick = onClose) { Text("Fechar") } },
    title = { Text("Créditos e licenças") },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(
                "As simulações de filme são obras da comunidade de fotografia livre, sob licença Creative Commons " +
                    "Atribuição-CompartilhaIgual 4.0 (CC BY-SA 4.0). Foram convertidas para cubos de 33 pontos para uso no celular.\n\n" +
                    "• RawTherapee Film Simulation Collection: Pat David, Pavlov Dmitry e Michael Ezra\n" +
                    "• PictureFX: Marc Roovers\n" +
                    "• Cópias de cinema (2383, 2393, 3510, 3513): Juan Melara\n" +
                    "• Coleção Vintage: repositório cyangraphics/clut\n\n" +
                    "creativecommons.org/licenses/by-sa/4.0\n\n" +
                    "Os nomes de marcas e filmes servem apenas para indicar qual película cada simulação procura imitar. " +
                    "LensPhoto não tem vínculo com Kodak, Fujifilm, Polaroid, Ilford, Agfa, Rollei ou Lomography, nem é endossado por elas.\n\n" +
                    "A sugestão automática usa o ML Kit do Google direto no aparelho. O app não tem acesso à internet: suas fotos não saem do celular.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    },
)

package com.littlerogger.lensphoto.ui

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.littlerogger.lensphoto.EditorViewModel
import com.littlerogger.lensphoto.GalleryViewModel
import com.littlerogger.lensphoto.data.Gallery
import com.littlerogger.lensphoto.data.GalleryAccess
import com.littlerogger.lensphoto.data.GalleryPhoto
import com.littlerogger.lensphoto.model.Cameras

private val Gap = Arrangement.spacedBy(3.dp)

/** Início: a câmera a um toque e as fotos do aparelho logo abaixo. */
@Composable
fun HomeScreen(model: EditorViewModel, onCamera: () -> Unit) {
    val photos: GalleryViewModel = viewModel()
    val ui by photos.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var about by rememberSaveable { mutableStateOf(false) }
    var album by rememberSaveable { mutableStateOf<Long?>(null) }
    var viewing by rememberSaveable { mutableStateOf<String?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(model::open) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        photos.refresh()
        // Negada de vez: o sistema nem mostra mais a pergunta, só dá para liberar nas configurações.
        if (result.values.none { it } && !(context as Activity).shouldShowRequestPermissionRationale(Gallery.PERMISSIONS[0])) openSettings(context)
    }
    LifecycleResumeEffect(Unit) { photos.refresh(); onPauseOrDispose { } }
    val shown = remember(ui.photos, album) { ui.photos.filter { album == null || it.albumId == album }.ifEmpty { ui.photos } }

    LazyVerticalGrid(
        GridCells.Adaptive(110.dp), Modifier.fillMaxSize(), horizontalArrangement = Gap, verticalArrangement = Gap,
        contentPadding = WindowInsets.safeDrawing.asPaddingValues(),
    ) {
        item(key = "header", span = { GridItemSpan(maxLineSpan) }) {
            Column {
                Box(Modifier.fillMaxWidth().height(190.dp).clipToBounds()) {
                    FilmStripArt(Modifier.fillMaxSize())
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to Ink)))
                    Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("LensPhoto", fontSize = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp, color = Cream)
                            Text("${model.catalog.films.size} filmes · ${Cameras.all.size} câmeras", color = Amber, style = EdgePrint)
                        }
                        IconButton(onClick = { about = true }) { Icon(Icons.Outlined.Info, "Créditos e licenças", tint = Muted) }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(10.dp)) {
                    Button(onClick = onCamera, Modifier.weight(1f).height(56.dp), shape = RoundedCornerShape(16.dp)) {
                        Icon(Icons.Outlined.PhotoCamera, null)
                        Text("Câmera", Modifier.padding(start = 8.dp), fontSize = 16.sp)
                    }
                    OutlinedButton(
                        onClick = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        Modifier.weight(1f).height(56.dp), shape = RoundedCornerShape(16.dp), contentPadding = PaddingValues(horizontal = 8.dp),
                    ) {
                        Icon(Icons.Outlined.PhotoLibrary, null)
                        Text("Buscar foto", Modifier.padding(start = 8.dp), fontSize = 16.sp, maxLines = 1, color = Cream)
                    }
                }
                when {
                    ui.access == GalleryAccess.NONE -> AccessCard(
                        "Suas fotos aqui", "Veja a galeria do celular nesta tela e abra qualquer foto com um toque. Nada sai do aparelho.", "Mostrar minhas fotos",
                    ) { ask.launch(Gallery.PERMISSIONS) }
                    ui.access == GalleryAccess.PARTIAL -> Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Mostrando só as fotos que você liberou", Modifier.weight(1f), color = Muted, fontSize = 13.sp)
                        TextButton(onClick = { ask.launch(Gallery.PERMISSIONS) }) { Text("Mudar") }
                    }
                    !ui.loading && ui.photos.isEmpty() -> Text("Nenhuma foto no aparelho ainda.", Modifier.padding(16.dp), color = Muted)
                }
                if (ui.albums.size > 1) LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { Chip("Todas", album == null) { album = null } }
                    items(ui.albums, key = { it.id }) { a -> Chip("${a.name} ${a.count}", album == a.id) { album = a.id } }
                }
            }
        }
        items(shown, key = { it.uri.toString() }) { photo ->
            GalleryThumb(photos.gallery, photo.uri, Modifier.fillMaxWidth().aspectRatio(1f).clickable { viewing = photo.uri.toString() })
        }
    }

    viewing?.let { uri ->
        val start = shown.indexOfFirst { it.uri.toString() == uri }
        if (start >= 0) GalleryViewer(
            photos.gallery, shown, start, onMove = { viewing = it.uri.toString() }, onClose = { viewing = null },
            onShare = { sharePhoto(context, it.uri) }, onEdit = { model.open(it.uri) },
        ) else if (!ui.loading) LaunchedEffect(uri) { viewing = null }
    }
    if (about) AboutDialog { about = false }
}

@Composable
private fun GalleryThumb(gallery: Gallery, uri: Uri, modifier: Modifier) {
    val thumb by produceState(gallery.cached(uri), uri) { value = gallery.thumb(uri) }
    Box(modifier.background(PanelHigh)) {
        thumb?.let { Image(remember(it) { it.asImageBitmap() }, "Foto da galeria", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

/** Fotos em tela cheia: deslize para passar, toque para esconder os botões, dois toques para aproximar. */
@Composable
private fun GalleryViewer(
    gallery: Gallery, photos: List<GalleryPhoto>, start: Int, onMove: (GalleryPhoto) -> Unit,
    onClose: () -> Unit, onShare: (GalleryPhoto) -> Unit, onEdit: (GalleryPhoto) -> Unit,
) {
    val pager = rememberPagerState(start) { photos.size }
    var controls by rememberSaveable { mutableStateOf(true) }
    val move by rememberUpdatedState(onMove)
    val current by rememberUpdatedState(photos)
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect { page -> current.getOrNull(page)?.let(move) } }
    FullScreen(onClose) {
        HorizontalPager(pager, Modifier.fillMaxSize(), pageSpacing = 12.dp, key = { photos[it].uri.toString() }) { page ->
            val uri = photos[page].uri
            var failed by remember { mutableStateOf(false) }
            val image by produceState(gallery.cached(uri), uri) { gallery.large(uri)?.let { value = it } ?: run { failed = true } }
            Box(Modifier.fillMaxSize(), Alignment.Center) {
                image?.let { ZoomableImage(it, Modifier.fillMaxSize(), doubleTap = true) { controls = !controls } }
                    ?: if (failed) Text("Não foi possível abrir esta foto", color = Muted) else CircularProgressIndicator(color = Amber)
            }
        }
        AnimatedVisibility(controls, Modifier.align(Alignment.TopStart), enter = fadeIn(), exit = fadeOut()) {
            IconButton(onClick = onClose, Modifier.safeDrawingPadding().padding(8.dp).background(Ink.copy(alpha = 0.6f), CircleShape)) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Voltar")
            }
        }
        AnimatedVisibility(controls, Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) {
            Row(
                Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Ink))).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 24.dp),
                Arrangement.spacedBy(10.dp),
            ) {
                fun selected() = photos.getOrNull(pager.currentPage)
                OutlinedButton(onClick = { selected()?.let(onShare) }, Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(16.dp)) {
                    Icon(Icons.Outlined.Share, null, Modifier.size(20.dp)); Text("Compartilhar", Modifier.padding(start = 8.dp))
                }
                Button(onClick = { selected()?.let(onEdit) }, Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(16.dp)) {
                    Icon(Icons.Outlined.Tune, null, Modifier.size(20.dp)); Text("Editar", Modifier.padding(start = 8.dp))
                }
            }
        }
    }
}

@Composable
internal fun AccessCard(title: String, text: String, action: String, onClick: () -> Unit) = Column(
    Modifier.padding(horizontal = 16.dp).fillMaxWidth().background(Panel, RoundedCornerShape(20.dp)).padding(20.dp),
) {
    Text(title, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
    Text(text, Modifier.padding(top = 6.dp, bottom = 14.dp), color = Muted, fontSize = 14.sp)
    Button(onClick) { Text(action) }
}

internal fun openSettings(context: Context) = context.startActivity(
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
)

internal fun sharePhoto(context: Context, uri: Uri) {
    val send = Intent(Intent.ACTION_SEND).setType("image/*").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(null, uri)
    context.startActivity(Intent.createChooser(send, "Compartilhar foto"))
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

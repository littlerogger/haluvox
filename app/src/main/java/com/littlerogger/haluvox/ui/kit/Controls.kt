package com.littlerogger.haluvox.ui.kit

import android.graphics.Bitmap as AndroidBitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.littlerogger.haluvox.R
import com.littlerogger.haluvox.tr
import com.littlerogger.haluvox.ui.Tokens

/** Botão só de ícone, com alvo de 48 dp. */
@Composable
fun IconTap(
    icon: ImageVector, label: String, modifier: Modifier = Modifier, enabled: Boolean = true,
    tint: Color = Tokens.colors.text, size: Dp = 22.dp, onClick: () -> Unit,
) = Box(
    modifier.size(48.dp).clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = label },
    Alignment.Center,
) { Icon(icon, null, Modifier.size(size).alpha(if (enabled) 1f else 0.3f), tint = tint) }

@Composable
fun PrimaryButton(
    text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true, height: Dp = 50.dp, side: Dp = 16.dp, onClick: () -> Unit,
) = ButtonBody(text, icon, modifier.height(height).alpha(if (enabled) 1f else 0.4f).clip(Tokens.Radius.button).background(Tokens.colors.text), Tokens.colors.canvas, enabled, side, onClick)

@Composable
fun SecondaryButton(
    text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true, height: Dp = 50.dp,
    color: Color = Tokens.colors.text, side: Dp = 16.dp, onClick: () -> Unit,
) = ButtonBody(
    text, icon, modifier.height(height).alpha(if (enabled) 1f else 0.4f).clip(Tokens.Radius.button).border(1.dp, Tokens.colors.strong, Tokens.Radius.button),
    color, enabled, side, onClick,
)

@Composable
private fun ButtonBody(text: String, icon: ImageVector?, modifier: Modifier, color: Color, enabled: Boolean, side: Dp, onClick: () -> Unit) = Row(
    modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = side),
    Arrangement.Center, Alignment.CenterVertically,
) {
    if (icon != null) Icon(icon, null, Modifier.padding(end = 8.dp).size(18.dp), tint = color)
    Text(text.uppercase(), style = Tokens.Type.button, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** Aba de texto: ativa fica clara, com um ponto âmbar embaixo. */
@Composable
fun TextTab(label: String, selected: Boolean, modifier: Modifier = Modifier, marked: Boolean = false, onClick: () -> Unit) {
    val c = Tokens.colors
    val color by animateColorAsState(if (selected) c.text else c.secondary, Tokens.Motion.quick())
    Column(
        modifier.clip(Tokens.Radius.frame).clickable(role = Role.Tab, onClick = onClick).semantics { this.selected = selected }
            .heightIn(min = 40.dp).padding(horizontal = 10.dp),
        Arrangement.Center, Alignment.CenterHorizontally,
    ) {
        Text(label.uppercase(), style = Tokens.Type.micro, color = color, maxLines = 1, softWrap = false)
        Dot(selected, Modifier.padding(top = 4.dp), marked)
    }
}

/** Ponto âmbar de 4 dp; [marked] deixa um traço discreto em quem foi alterado mas não está ativo. */
@Composable
fun Dot(visible: Boolean, modifier: Modifier = Modifier, marked: Boolean = false) {
    val c = Tokens.colors
    val lit by animateFloatAsState(if (visible) 1f else 0f, Tokens.Motion.normal())
    Box(modifier.size(4.dp).drawBehind {
        if (marked && lit < 1f) drawCircle(c.muted)
        if (lit > 0f) drawCircle(c.accent, size.minDimension / 2 * lit)
    })
}

@Composable
fun Pill(label: String, selected: Boolean, modifier: Modifier = Modifier, icon: ImageVector? = null, dot: Color? = null, onClick: () -> Unit) {
    val c = Tokens.colors
    Row(
        modifier.height(34.dp).clip(Tokens.Radius.control).background(if (selected) c.accentSoft else c.elevated)
            .border(1.dp, if (selected) c.accent else c.hairline, Tokens.Radius.control)
            .clickable(role = Role.Button, onClick = onClick).semantics { this.selected = selected }.padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot != null) Box(Modifier.padding(end = 7.dp).size(12.dp).background(dot, CircleShape).border(1.dp, c.strong, CircleShape))
        if (icon != null) Icon(icon, null, Modifier.padding(end = 6.dp).size(15.dp), tint = if (selected) c.accent else c.secondary)
        Text(label, style = Tokens.Type.small, color = if (selected) c.text else c.secondary, maxLines = 1)
    }
}

@Composable
fun <T> Segmented(options: List<T>, selected: T, modifier: Modifier = Modifier, enabled: Boolean = true, label: (T) -> String, onSelect: (T) -> Unit) {
    val c = Tokens.colors
    val at by animateFloatAsState(options.indexOf(selected).toFloat(), Tokens.Motion.long())
    Row(
        modifier.fillMaxWidth().height(44.dp).clip(Tokens.Radius.control).background(c.elevated).border(1.dp, c.hairline, Tokens.Radius.control).padding(3.dp)
            .drawBehind { val cell = size.width / options.size; if (at > -1f) drawRoundRect(c.text, Offset(at * cell, 0f), Size(cell, size.height), CornerRadius(6.dp.toPx())) },
    ) {
        options.forEach { o ->
            val on = o == selected
            val ink by animateColorAsState(if (on) c.canvas else c.secondary, Tokens.Motion.normal())
            Box(
                Modifier.weight(1f).fillMaxSize().clip(Tokens.Radius.frame)
                    .clickable(enabled = enabled, role = Role.RadioButton) { onSelect(o) }.semantics { this.selected = on },
                Alignment.Center,
            ) { Text(label(o).uppercase(), style = Tokens.Type.micro, color = ink, maxLines = 1) }
        }
    }
}

/** Linha com rótulo e chave minimalista. */
@Composable
fun ToggleRow(label: String, checked: Boolean, modifier: Modifier = Modifier, detail: String? = null, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val c = Tokens.colors
    val track by animateColorAsState(if (checked) c.accent else c.strong, Tokens.Motion.quick())
    val x by animateDpAsState(if (checked) 20.dp else 2.dp, Tokens.Motion.quick())
    Row(
        modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.4f).toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 50.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(label, style = Tokens.Type.body, color = c.text)
            if (detail != null) Text(detail, style = Tokens.Type.small, color = c.secondary)
        }
        Box(Modifier.size(42.dp, 24.dp).background(track, CircleShape)) {
            Box(Modifier.offset(x = x, y = 2.dp).size(20.dp).background(if (c.dark) c.text else c.elevated, CircleShape))
        }
    }
}

@Composable
fun Hairline(modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(1.dp).background(Tokens.colors.hairline))

/** Fotograma: miniatura de canto de 6 dp, borda fina e legenda em caixa alta. */
@Composable
fun FrameTile(
    title: String, selected: Boolean, thumb: AndroidBitmap?, modifier: Modifier = Modifier, icon: ImageVector? = null, code: String? = null,
    favorite: Boolean = false, description: String = title, onLongClick: (() -> Unit)? = null, longClickLabel: String? = null, onClick: () -> Unit,
) {
    val c = Tokens.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.94f else 1f, tween(120))
    // O escolhido se levanta da tira; a miniatura aparece aos poucos na primeira vez, como na bandeja.
    val lift by animateFloatAsState(if (selected) 1f else 0f, Tokens.Motion.long())
    val waited = remember { thumb == null }
    val seen by animateFloatAsState(if (thumb == null) 0f else 1f, if (waited) tween(360) else snap())
    val edge by animateColorAsState(if (selected) c.accent else c.hairline, Tokens.Motion.normal())
    Column(
        modifier.width(68.dp).graphicsLayer { scaleX = scale; scaleY = scale; translationY = -3.dp.toPx() * lift }
            .combinedClickable(source, null, role = Role.Button, onLongClickLabel = longClickLabel, onLongClick = onLongClick, onClick = onClick)
            .semantics { this.selected = selected; contentDescription = description },
    ) {
        Box(
            Modifier.fillMaxWidth().height(68.dp).clip(Tokens.Radius.frame).background(c.elevated)
                .border(if (selected) 1.5.dp else 1.dp, edge, Tokens.Radius.frame),
            Alignment.Center,
        ) {
            thumb?.let { Picture(it, Modifier.fillMaxSize().padding(if (selected) 1.5.dp else 1.dp).clip(Tokens.Radius.frame).graphicsLayer { alpha = seen; (1.12f - 0.12f * seen + 0.06f * lift).let { scaleX = it; scaleY = it } }) }
            if (icon != null) Icon(icon, null, Modifier.size(20.dp), tint = c.accent)
            if (favorite) Icon(Icons.HeartFull, tr(R.string.favorite), Modifier.align(Alignment.TopEnd).padding(5.dp).size(11.dp), tint = Color.White)
            if (code != null) Text(
                code, Modifier.align(Alignment.BottomStart).padding(4.dp).background(Color(0xB80C0C0B), Tokens.Radius.frame).padding(horizontal = 4.dp),
                style = Tokens.Type.code.copy(fontSize = Tokens.Type.code.fontSize * 0.8f), color = Color(0xFFF2EFEA), maxLines = 1,
            )
        }
        Text(
            title.uppercase(), Modifier.fillMaxWidth().padding(top = 5.dp), style = Tokens.Type.micro.copy(fontSize = Tokens.Type.micro.fontSize * 0.86f, lineHeight = Tokens.Type.micro.fontSize * 1.08f, letterSpacing = Tokens.Type.micro.letterSpacing * 0.2f),
            color = if (selected) c.text else c.secondary, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
    }
}

/** Imagem que não recria a textura a cada recomposição. */
@Composable
fun Picture(bitmap: AndroidBitmap, modifier: Modifier = Modifier, description: String? = null, scale: ContentScale = ContentScale.Crop) =
    Image(remember(bitmap) { bitmap.asImageBitmap() }, description, modifier, contentScale = scale)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(onClose: () -> Unit, title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val c = Tokens.colors
    ModalBottomSheet(
        onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), shape = Tokens.Radius.sheet, containerColor = c.elevated,
        contentColor = c.text, scrimColor = Color.Black.copy(alpha = 0.55f), tonalElevation = 0.dp,
        dragHandle = { Box(Modifier.padding(vertical = 10.dp).size(32.dp, 3.dp).background(c.strong, CircleShape)) },
    ) {
        if (title != null) Text(title.uppercase(), Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = Tokens.Type.micro, color = c.secondary)
        content()
        Box(Modifier.navigationBarsPadding().height(12.dp))
    }
}

@Composable
fun ConfirmSheet(title: String, text: String?, action: String, danger: Boolean = true, onClose: () -> Unit, onConfirm: () -> Unit) = Sheet(onClose) {
    Column(Modifier.padding(horizontal = 16.dp)) {
        Text(title, style = Tokens.Type.title)
        if (text != null) Text(text, Modifier.padding(top = 6.dp), style = Tokens.Type.body, color = Tokens.colors.secondary)
        Row(Modifier.padding(top = 20.dp), Arrangement.spacedBy(10.dp)) {
            SecondaryButton(tr(R.string.cancel), Modifier.weight(1f), onClick = onClose)
            SecondaryButton(action, Modifier.weight(1f), color = if (danger) Tokens.colors.danger else Tokens.colors.text) { onConfirm(); onClose() }
        }
    }
}

/** Barra de 2 dp: progresso real, ou um traço correndo quando não dá para medir. */
@Composable
fun ProgressLine(progress: Float?, modifier: Modifier = Modifier) {
    val c = Tokens.colors
    val shown by animateFloatAsState(progress ?: 0f, Tokens.Motion.normal())
    val run by rememberInfiniteTransition().animateFloat(0f, 1f, infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart))
    Canvas(modifier.fillMaxWidth().height(2.dp).clipToBounds()) {
        drawRect(c.hairline)
        if (progress != null) drawRect(c.accent, size = Size(size.width * shown, size.height))
        else drawRect(c.accent, Offset(size.width * (run * 1.3f - 0.3f), 0f), Size(size.width * 0.3f, size.height))
    }
}

@Composable
fun BoxScope.Toast(text: String?, bottom: Dp) {
    val c = Tokens.colors
    AnimatedVisibility(
        text != null, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 24.dp, end = 24.dp, bottom = bottom),
        enter = fadeIn(Tokens.Motion.normal()) + slideInVertically(Tokens.Motion.normal()) { it / 3 },
        exit = fadeOut(Tokens.Motion.quick()) + slideOutVertically(Tokens.Motion.quick()) { it / 3 },
    ) {
        val kept = remember { text.orEmpty() }
        Text(
            text ?: kept, Modifier.clip(Tokens.Radius.control).background(c.elevated).border(1.dp, c.hairline, Tokens.Radius.control).padding(horizontal = 16.dp, vertical = 11.dp),
            style = Tokens.Type.small, color = c.text,
        )
    }
}

/** Cantos de visor: usado em estados vazios. */
@Composable
fun ViewfinderCorners(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit = {}) {
    val color = Tokens.colors.strong
    Box(modifier, Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val arm = 22.dp.toPx()
            val thick = 1.dp.toPx()
            for ((x, sx) in listOf(0f to 1f, size.width to -1f)) for ((y, sy) in listOf(0f to 1f, size.height to -1f)) {
                drawLine(color, Offset(x, y), Offset(x + arm * sx, y), thick)
                drawLine(color, Offset(x, y), Offset(x, y + arm * sy), thick)
            }
        }
        content()
    }
}

@Composable
fun Input(
    value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier,
    icon: ImageVector? = null, singleLine: Boolean = true, action: ImeAction = ImeAction.Done, focus: Boolean = false, onAction: () -> Unit = {},
) {
    val c = Tokens.colors
    val focuser = remember { FocusRequester() }
    if (focus) LaunchedEffect(Unit) { focuser.requestFocus() }
    BasicTextField(
        value, onChange, modifier.fillMaxWidth().focusRequester(focuser), textStyle = Tokens.Type.body.copy(color = c.text), singleLine = singleLine, maxLines = 4,
        cursorBrush = SolidColor(c.accent), keyboardOptions = KeyboardOptions(imeAction = if (singleLine) action else ImeAction.Default),
        keyboardActions = KeyboardActions { onAction(); defaultKeyboardAction(action) },
        decorationBox = { field ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 46.dp).clip(Tokens.Radius.control).background(c.surface).border(1.dp, c.strong, Tokens.Radius.control).padding(horizontal = 12.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (icon != null) Icon(icon, null, Modifier.padding(end = 10.dp).size(18.dp), tint = c.secondary)
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text(placeholder, style = Tokens.Type.body, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    field()
                }
                if (value.isNotEmpty() && singleLine) Icon(Icons.Close, tr(R.string.clear), Modifier.size(18.dp).clip(CircleShape).clickable { onChange("") }, tint = c.secondary)
            }
        },
    )
}

/** Linha de lista tocável, com ícone à esquerda. */
@Composable
fun ActionRow(icon: ImageVector, label: String, detail: String? = null, color: Color = Tokens.colors.text, enabled: Boolean = true, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.4f).clickable(enabled = enabled, role = Role.Button, onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Icon(icon, null, Modifier.size(20.dp), tint = color)
    Column(Modifier.weight(1f).padding(start = 14.dp)) {
        Text(label, style = Tokens.Type.body, color = color)
        if (detail != null) Text(detail, style = Tokens.Type.small, color = Tokens.colors.secondary)
    }
}

/** Barra de cima: voltar à esquerda, título em gravação ao centro, ações à direita. */
@Composable
fun TopBar(title: String?, onBack: () -> Unit, modifier: Modifier = Modifier, back: ImageVector = Icons.Back, actions: @Composable () -> Unit = {}) =
    Box(modifier.fillMaxWidth().height(52.dp).padding(horizontal = 4.dp)) {
        IconTap(back, tr(R.string.back), Modifier.align(Alignment.CenterStart), onClick = onBack)
        if (title != null) Text(title.uppercase(), Modifier.align(Alignment.Center), style = Tokens.Type.micro, color = Tokens.colors.secondary, maxLines = 1)
        Row(Modifier.align(Alignment.CenterEnd), verticalAlignment = Alignment.CenterVertically) { actions() }
    }

val RowEdge = PaddingValues(horizontal = 12.dp)
val RowGap = Arrangement.spacedBy(8.dp)

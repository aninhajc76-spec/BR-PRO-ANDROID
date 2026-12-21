package com.viraplay.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.ui.platform.LocalContext
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

@Composable
fun BrandWordmark(
    modifier: Modifier = Modifier,
    large: Boolean = false,
    showBeta: Boolean = false
) {
    val wide = LocalConfiguration.current.screenWidthDp >= 700
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        if (large) {
            val logoWidth = if (wide) 228.dp else 182.dp
            val logoHeight = if (wide) 112.dp else 98.dp
            androidx.compose.foundation.Image(
                painter = painterResource(R.drawable.brpro_logo_clean),
                contentDescription = "BR PRO",
                contentScale = ContentScale.Fit,
                modifier = Modifier.width(logoWidth).height(logoHeight)
            )
        } else {
            Surface(
                color = Color.White.copy(alpha = 0.05f),
                border = BorderStroke(1.dp, VpBorder.copy(alpha = 0.68f)),
                shape = RoundedCornerShape(16.dp)
            ) {
                androidx.compose.foundation.Image(
                    painter = painterResource(R.drawable.brpro_launcher_icon),
                    contentDescription = "BR PRO",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(42.dp).padding(4.dp)
                )
            }
            Spacer(Modifier.width(10.dp))
            Text("BR PRO", color = Color.White, fontWeight = FontWeight.Black, fontSize = 16.sp)
        }

        if (showBeta) {
            Surface(
                color = VpPurple.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, VpPurple.copy(alpha = 0.72f)),
                shape = RoundedCornerShape(50),
                modifier = Modifier.padding(start = if (large) 10.dp else 6.dp)
            ) {
                Text(
                    "BETA",
                    color = Color.White,
                    fontSize = if (large) 10.sp else 8.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                )
            }
        }
    }
}

@Composable
fun PremiumBackdrop(
    modifier: Modifier = Modifier,
    imageAlpha: Float = 0.18f
) {
    // Fundo limpo do Samsung final: azul profundo com brilho vermelho/azul
    // bem sutil nas bordas, sem imagem pesada atras do conteudo.
    // Samsung final: fundo quase preto #020711, brilho azul embaixo e
    // vermelho no topo bem sutis (nada de azul saturado em degrade).
    Box(
        modifier.background(
            Brush.verticalGradient(
                listOf(Color(0xFF030B18), VpBg, Color(0xFF01040B))
            )
        )
    ) {
        Box(
            Modifier.fillMaxSize().background(
                Brush.radialGradient(
                    listOf(VpPurple.copy(alpha = .10f), Color.Transparent),
                    center = androidx.compose.ui.geometry.Offset(0f, 1400f),
                    radius = 1100f
                )
            )
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.radialGradient(
                    listOf(VpCyan.copy(alpha = .07f), Color.Transparent),
                    center = androidx.compose.ui.geometry.Offset(2400f, 0f),
                    radius = 1000f
                )
            )
        )
    }
}

@Composable
fun FocusTile(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onFocused: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.03f else 1f,
        animationSpec = tween(120),
        label = "vp_focus_scale"
    )

    // Foco igual ao Samsung final: anel branco de 3dp + escala, sem
    // fundo rosa/roxo lavado. Raio 12dp (nao pilula).
    Surface(
        color = if (focused) Color(0xFF0D1B2E) else Color(0xFF071320),
        border = BorderStroke(
            if (focused) 3.dp else 1.dp,
            if (focused) Color.White else VpBorderSoft
        ),
        shape = RoundedCornerShape(12.dp),
        tonalElevation = 0.dp,
        shadowElevation = if (focused) 18.dp else 2.dp,
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused?.invoke()
            }
            .clickable(onClick = onClick)
    ) {
        Column(content = content)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PosterCard(
    item: CatalogItem,
    width: Dp,
    onClick: () -> Unit,
    onFocused: (() -> Unit)? = null,
    onFavorite: (() -> Unit)? = null,
    favoriteFocusable: Boolean = true,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var focused by remember(item.itemKey) { mutableStateOf(false) }
    var favoriteFocused by remember(item.itemKey) { mutableStateOf(false) }
    var favorite by remember(item.itemKey, item.favorite) { mutableStateOf(item.favorite) }
    val toggle: (() -> Unit)? = onFavorite?.let { action ->
        { action(); favorite = !favorite; Toast.makeText(context, if (favorite) "Adicionado aos favoritos" else "Removido dos favoritos", Toast.LENGTH_SHORT).show() }
    }
    val shape = RoundedCornerShape(12.dp)
    Box(modifier.width(width).aspectRatio(0.68f)) {
        Box(
            Modifier.fillMaxSize().clip(shape)
                .background(VpPanel)
                .border(if (focused) 3.dp else 1.dp, if (focused) Color.White else VpBorderSoft, shape)
                .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused?.invoke() }
                .combinedClickable(onClick = onClick, onLongClick = toggle, onLongClickLabel = "Alternar favorito")
        ) {
            AsyncImage(
                // Capa no tamanho do card (nitida sem baixar gigante):
                // leveza no catalogo grande e textura HD uniforme.
                model = coil.request.ImageRequest.Builder(context)
                    .data(item.image)
                    .size((width.value * 3).toInt(), (width.value * 4.4f).toInt())
                    .crossfade(true)
                    .build(),
                contentDescription = item.name,
                placeholder = painterResource(R.drawable.brpro_neutral_poster),
                error = painterResource(R.drawable.brpro_neutral_poster),
                fallback = painterResource(R.drawable.brpro_neutral_poster),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .94f))))
                .padding(start = 9.dp, end = 9.dp, top = 28.dp, bottom = 9.dp)) {
                Text(item.name, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (focused && toggle != null) Text("Segure OK para favoritar", color = Color.White, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                else item.rating?.takeIf { it.isNotBlank() }?.let { Text("★ $it", color = VpGold, fontSize = 10.sp) }
            }
            if (item.progressFraction > 0f) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(item.progressFraction).height(3.dp).background(VpCyan))
        }
        if (favorite || toggle != null) {
            Surface(color = if (favoriteFocused) VpPurple else Color.Black.copy(alpha = .8f),
                shape = RoundedCornerShape(50), border = BorderStroke(if (favoriteFocused) 2.dp else 1.dp, if (favoriteFocused) Color.White else VpBorder),
                modifier = Modifier.align(Alignment.TopEnd).padding(7.dp)
                    .onFocusChanged { favoriteFocused = it.isFocused }
                    // Na TV o selo nao e foco (favoritar e segurar OK):
                    // selo focavel virava marcador de foco falso.
                    .clickable(enabled = toggle != null && favoriteFocusable) { toggle?.invoke() }) {
                Text(if (favorite) "♥" else "+", color = if (favorite) VpCyan else Color.White,
                    fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LiveRow(
    item: CatalogItem,
    selected: Boolean,
    onClick: () -> Unit,
    onFavorite: () -> Unit,
    onFocused: () -> Unit = {},
    favoriteFocusable: Boolean = true
) {
    val context = LocalContext.current
    var favorite by remember(item.itemKey, item.favorite) { mutableStateOf(item.favorite) }
    val toggle: () -> Unit = { onFavorite(); favorite = !favorite; Toast.makeText(context, if (favorite) "Canal favoritado" else "Canal removido dos favoritos", Toast.LENGTH_SHORT).show() }
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.012f else 1f,
        animationSpec = tween(85),
        label = "live_row_focus"
    )

    val container = when {
        focused -> VpCyan.copy(alpha = 0.16f)
        selected -> VpPanelAlt
        else -> Color(0xFF071320)
    }
    val borderColor = when {
        focused -> Color.White
        selected -> VpCyan
        else -> VpBorderSoft
    }
    val borderWidth = when {
        focused -> 3.dp
        selected -> 2.dp
        else -> 1.dp
    }

    Surface(
        color = container,
        border = BorderStroke(borderWidth, borderColor),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .combinedClickable(onClick = onClick, onLongClick = toggle, onLongClickLabel = "Alternar favorito")
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AsyncImage(
                model = item.image,
                contentDescription = null,
                placeholder = painterResource(R.drawable.brpro_logo_clean),
                error = painterResource(R.drawable.brpro_logo_clean),
                fallback = painterResource(R.drawable.brpro_logo_clean),
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White.copy(alpha = 0.06f))
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    item.name,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    item.categoryName,
                    color = VpMuted,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            var favoriteFocused by remember(item.itemKey, item.favorite) { mutableStateOf(false) }
            Surface(
                color = if (favoriteFocused) VpPurple.copy(alpha = .22f) else Color.Transparent,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(if (favoriteFocused) 1.dp else 0.dp, if (favoriteFocused) Color.White else Color.Transparent),
                modifier = Modifier
                    .onFocusChanged { favoriteFocused = it.isFocused }
                    // Na TV nao e foco: favoritar e segurar OK na linha.
                    .clickable(enabled = favoriteFocusable, onClick = toggle)
            ) {
                Text(
                    if (favorite) "♥ FAV" else "+FAV",
                    color = if (favorite) VpCyan else VpMuted,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)
                )
            }
        }
    }
}

fun formatProgress(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) "%d:%02d:%02d".format(hours, minutes, seconds)
    else "%02d:%02d".format(minutes, seconds)
}

/**
 * Anel de carregamento do Samsung/Roku final: trilho branco suave, arco
 * azul em cima e vermelho a direita, girando no proprio eixo no sentido
 * horario (rotationZ positivo no Compose), ponto branco no centro.
 * Referencia: .login-entering-ring do BRPRO_SAMSUNG_FINAL.
 */
@Composable
fun BrProLoadingRing(modifier: Modifier = Modifier, size: Dp = 72.dp) {
    // Relogio de frames (withFrameMillis), nao transicao infinita do Compose:
    // caixa/TV com escala de animacao zerada congelava o anel parado.
    // O frame clock gira no proprio eixo, sentido horario, sempre.
    var rotation by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val start = withFrameMillis { it }
        while (true) {
            withFrameMillis { now ->
                rotation = ((now - start) % 900L) / 900f * 360f
            }
        }
    }
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().graphicsLayer { rotationZ = rotation }) {
            val stroke = size.toPx() * 0.085f
            val inset = stroke / 2f
            val arcSize = androidx.compose.ui.geometry.Size(this.size.width - stroke, this.size.height - stroke)
            drawArc(Color.White.copy(alpha = .14f), 0f, 360f, false,
                topLeft = androidx.compose.ui.geometry.Offset(inset, inset), size = arcSize,
                style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
            drawArc(Color(0xFF29A9FF), -90f, 110f, false,
                topLeft = androidx.compose.ui.geometry.Offset(inset, inset), size = arcSize,
                style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
            drawArc(Color(0xFFFF2A2F), 20f, 110f, false,
                topLeft = androidx.compose.ui.geometry.Offset(inset, inset), size = arcSize,
                style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
        }
        Box(Modifier.size(size * 0.22f).clip(RoundedCornerShape(50)).background(Color.White))
    }
}

/** Barra de duas cores do Samsung final: azul -> branco -> vermelho deslizando. */
@Composable
fun BrProLoadingBar(modifier: Modifier = Modifier) {
    // Mesma protecao do anel: frame clock, barra varrendo mesmo com
    // escala de animacao zerada no aparelho.
    var offset by remember { mutableFloatStateOf(-0.45f) }
    LaunchedEffect(Unit) {
        val start = withFrameMillis { it }
        while (true) {
            withFrameMillis { now ->
                val phase = ((now - start) % 1400L) / 1400f
                offset = -0.45f + phase * 1.45f
            }
        }
    }
    Box(
        modifier.height(4.dp).clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = .14f))
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .width(maxWidth * 0.45f)
                    .fillMaxHeight()
                    .offset(x = maxWidth * offset)
                    .clip(RoundedCornerShape(50))
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color(0xFF159CFF), Color.White, Color(0xFFFF242C))
                        )
                    )
            )
        }
    }
}

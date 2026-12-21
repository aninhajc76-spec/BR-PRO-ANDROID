package com.viraplay.player

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Sessao da previa do Ao Vivo. O segundo OK promove ESTE player para a
 * tela cheia (mesma reproducao, sem recarregar e com som desde a previa),
 * igual ao Samsung final/Roku. Quem promove assume o release.
 */
object LivePreviewSession {
    var player: ExoPlayer? = null
        private set
    var itemKey: String? = null
        private set
    var url: String? = null
        private set
    private var transferred = false

    fun register(player: ExoPlayer, itemKey: String, url: String) {
        this.player = player
        this.itemKey = itemKey
        this.url = url
        transferred = false
    }

    /** Entrega o player da previa para o player de tela cheia, se for o mesmo canal. */
    fun promote(itemKey: String): Pair<ExoPlayer, String>? {
        val current = player ?: return null
        if (this.itemKey != itemKey || transferred) return null
        if (current.currentMediaItem == null || current.playerError != null) return null
        transferred = true
        return current to url.orEmpty()
    }

    fun isTransferred(player: ExoPlayer): Boolean = transferred && this.player === player

    // URL resolvida por canal nesta sessao: reabrir a previa do
    // mesmo canal nao repete a chamada ao painel.
    private val resolvedUrls = mutableMapOf<String, String>()
    fun cachedUrl(itemKey: String): String? = resolvedUrls[itemKey]
    fun cacheUrl(itemKey: String, url: String) { resolvedUrls[itemKey] = url }

    fun clear(player: ExoPlayer) {
        if (this.player === player) {
            this.player = null
            itemKey = null
            url = null
            transferred = false
        }
    }
}

private fun previewMediaItem(url: String): MediaItem {
    val hls = url.contains("ext=m3u8", ignoreCase = true) ||
        url.substringBefore('?').endsWith(".m3u8", ignoreCase = true)
    val builder = MediaItem.Builder().setUri(url)
    if (hls) builder.setMimeType(MimeTypes.APPLICATION_M3U8)
    return builder.build()
}

@Composable
fun LivePreviewPlayer(
    item: CatalogItem,
    modifier: Modifier = Modifier,
    muted: Boolean = false
) {
    val context = LocalContext.current
    val prefs = remember { PlaybackPreferences(context) }
    var buffering by remember(item.itemKey) { mutableStateOf(true) }
    var failed by remember(item.itemKey) { mutableStateOf(false) }
    val player = remember {
        ExoPlayer.Builder(context)
            // Buffer maior que o padrao: a previa ja entra com folga
            // e ampliar nao esvazia a reproducao (travada relatada).
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(15_000, 50_000, 1_500, 3_000)
                    .build()
            )
            .build().apply {
            // Previa COM som (prioridade do usuario): primeiro OK ja ouve.
            volume = if (muted) 0f else 1f
            repeatMode = Player.REPEAT_MODE_OFF
            addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    buffering = playbackState == Player.STATE_BUFFERING
                    if (playbackState == Player.STATE_READY) failed = false
                }
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    if (isPlaying) buffering = false
                }
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    buffering = false
                    failed = true
                }
            })
        }
    }

    LaunchedEffect(item.itemKey) {
        buffering = true
        failed = false
        player.volume = if (muted) 0f else 1f
        player.playWhenReady = false
        player.stop()
        player.clearMediaItems()

        // URLs salvas no catalogo local podem ter token vencido: resolve
        // pela sessao ativa e pelo formato escolhido, nao pela URL guardada.
        // Demo toca o video local, sem chamar o painel.
        val url = LivePreviewSession.cachedUrl(item.itemKey) ?: withContext(Dispatchers.IO) {
            val session = BrProRuntime.session
            when {
                session == null || session.token == "BRPRO_LOCAL_DEMO" ||
                    item.sourceId?.startsWith("demo") == true ->
                    "android.resource://${context.packageName}/${R.raw.nature_demo}"
                item.sourceId != null ->
                    BrProPanel.playbackUrl(session, item, prefs.liveFormat)
                else -> item.url.orEmpty()
            }
        }
        if (url.isBlank()) {
            buffering = false
            failed = true
            return@LaunchedEffect
        }
        LivePreviewSession.cacheUrl(item.itemKey, url)
        // Espera curta so para o foco assentar; 350ms somava na
        // sensacao de previa lenta.
        delay(120)
        player.repeatMode = if (url.startsWith("android.resource://")) {
            Player.REPEAT_MODE_ONE
        } else {
            Player.REPEAT_MODE_OFF
        }
        player.setMediaItem(previewMediaItem(url))
        player.prepare()
        player.playWhenReady = true
        LivePreviewSession.register(player, item.itemKey, url)
    }

    DisposableEffect(Unit) {
        onDispose {
            // Se foi promovido para tela cheia, quem libera e o player
            // grande; parar aqui cortaria o som/imagem ao ampliar.
            if (!LivePreviewSession.isTransferred(player)) {
                LivePreviewSession.clear(player)
                player.release()
            }
        }
    }

    Box(modifier.background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = false
                    keepScreenOn = true
                    setBackgroundColor(AndroidColor.BLACK)
                    setShutterBackgroundColor(AndroidColor.BLACK)
                    setKeepContentOnPlayerReset(true)
                    alpha = 1f
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    // Sem spinner proprio do PlayerView sobre o video:
                    // o "Carregando..." abaixo so aparece bufferizando.
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                }
            },
            update = { view ->
                view.player = player
                view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                view.setBackgroundColor(AndroidColor.BLACK)
                view.requestLayout()
            },
            modifier = Modifier.matchParentSize()
        )
        if (buffering && !failed) {
            Column(
                Modifier.align(Alignment.Center).padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                BrProLoadingRing(size = 44.dp)
                Spacer(Modifier.height(8.dp))
                Text(tr("Carregando prévia...", "Loading preview...", "Cargando vista previa..."), color = Color.White, fontSize = 11.sp)
            }
        }
        if (failed) {
            Text(
                tr(
                    "Prévia indisponível neste canal • OK novamente: tela cheia",
                    "Preview unavailable on this channel • OK again: fullscreen",
                    "Vista previa no disponible • OK de nuevo: pantalla completa"
                ),
                color = Color.White,
                fontSize = 11.sp,
                modifier = Modifier.align(Alignment.Center).padding(12.dp)
            )
        }
    }
}

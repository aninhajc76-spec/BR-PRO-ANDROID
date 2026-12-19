package com.viraplay.player

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

@Composable
fun StartupGate(content: @Composable () -> Unit) {
    var finished by remember { mutableStateOf(false) }
    if (finished) {
        content()
        return
    }

    // Progresso pelo relogio de frames com tempo minimo real (~1,6s):
    // Animacao comum com escala de animacao zerada na TV terminava na hora
    // e a inicializacao parecia nao existir, sem barrinha passando.
    var progress by remember { mutableFloatStateOf(0f) }
    var exiting by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val start = withFrameMillis { it }
        while (progress < 1f) {
            withFrameMillis { now ->
                progress = ((now - start) / 1600f).coerceIn(0f, 1f)
            }
        }
        exiting = true
        delay(120)
        finished = true
    }
    val iconAlpha = (progress / 0.18f).coerceIn(0f, 1f)
    val iconScale = 0.70f + 0.36f * (progress / 0.35f).coerceIn(0f, 1f)
    val iconRotation = -10f + 10f * (progress / 0.35f).coerceIn(0f, 1f)
    val wordAlpha = ((progress - 0.10f) / 0.22f).coerceIn(0f, 1f)
    val wordOffset = 18f * (1f - wordAlpha)
    val glowScale = 0.55f + 0.63f * (progress / 0.48f).coerceIn(0f, 1f)
    val exitAlpha = if (exiting) 0f else 1f
    val barProgress = progress

    // Fundo opaco ate o fim: o fade de saida e so do conteudo, para nao
    // revelar a janela por baixo (flash branco na abertura da TV).
    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    listOf(
                        Color(0xFF071629),
                        Color(0xFF020711),
                        Color.Black
                    )
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier
                .size(310.dp)
                .graphicsLayer {
                    scaleX = glowScale
                    scaleY = glowScale
                    alpha = (1.25f - glowScale).coerceIn(.08f, .44f)
                }
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        listOf(
                            VpCyan.copy(alpha = .40f),
                            VpPurple.copy(alpha = .18f),
                            Color.Transparent
                        )
                    )
                )
        )

        // Single centered BR PRO identity. One icon + one title only.
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.alpha(exitAlpha).graphicsLayer { translationY = wordOffset }) {
            Image(
                painter = painterResource(R.drawable.brpro_logo_clean),
                contentDescription = "BR PRO",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .width(260.dp).height(150.dp)
                    .graphicsLayer {
                        scaleX = iconScale
                        scaleY = iconScale
                        rotationZ = iconRotation
                        alpha = iconAlpha
                    }
            )
            Spacer(Modifier.height(18.dp))
            BrProLoadingRing(size = 54.dp)
            Spacer(Modifier.height(16.dp))
            Text(
                tr("Preparando sua experiência", "Preparing your experience", "Preparando tu experiencia"),
                color = Color.White.copy(alpha = .72f * wordAlpha),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(16.dp))
            // Barrinha junto ao texto (longe da borda/overscan da TV),
            // varrendo com o progresso real da inicializacao.
            Box(
                Modifier
                    .width(220.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = .14f))
                    .alpha(wordAlpha)
            ) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(barProgress.coerceIn(0f, 1f))
                        .clip(CircleShape)
                        .background(
                            Brush.horizontalGradient(
                                listOf(Color(0xFF159CFF), Color.White, Color(0xFFFF242C))
                            )
                        )
                )
            }
        }
    }
}

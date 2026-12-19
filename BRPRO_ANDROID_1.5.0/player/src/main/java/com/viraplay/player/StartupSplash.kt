package com.viraplay.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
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
import kotlinx.coroutines.launch

@Composable
fun StartupGate(content: @Composable () -> Unit) {
    var finished by remember { mutableStateOf(false) }
    if (finished) {
        content()
        return
    }

    val iconAlpha = remember { Animatable(0f) }
    val iconScale = remember { Animatable(0.70f) }
    val iconRotation = remember { Animatable(-10f) }
    val wordAlpha = remember { Animatable(0f) }
    val wordOffset = remember { Animatable(18f) }
    val glowScale = remember { Animatable(0.55f) }
    val exitAlpha = remember { Animatable(1f) }
    val barProgress = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        launch { iconAlpha.animateTo(1f, tween(260)) }
        launch { iconScale.animateTo(1.06f, tween(520, easing = FastOutSlowInEasing)) }
        launch { iconRotation.animateTo(0f, tween(520, easing = FastOutSlowInEasing)) }
        launch { glowScale.animateTo(1.18f, tween(720, easing = LinearEasing)) }
        delay(140)
        launch { wordAlpha.animateTo(1f, tween(330)) }
        launch { wordOffset.animateTo(0f, tween(360, easing = FastOutSlowInEasing)) }
        // Tempo minimo visivel (TV passava rapido demais, sem barrinha):
        // barra azul->branco->vermelho varrendo ate o fim, ~1,5s no total.
        barProgress.animateTo(1f, tween(1050, easing = LinearEasing))
        exitAlpha.animateTo(0f, tween(140))
        finished = true
    }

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
                    scaleX = glowScale.value
                    scaleY = glowScale.value
                    alpha = (1.25f - glowScale.value).coerceIn(.08f, .44f)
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
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.alpha(exitAlpha.value)) {
            Image(
                painter = painterResource(R.drawable.brpro_logo_clean),
                contentDescription = "BR PRO",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .width(260.dp).height(150.dp)
                    .graphicsLayer {
                        scaleX = iconScale.value
                        scaleY = iconScale.value
                        rotationZ = iconRotation.value
                        alpha = iconAlpha.value
                    }
            )
            Spacer(Modifier.height(18.dp))
            BrProLoadingRing(size = 54.dp)
            Spacer(Modifier.height(16.dp))
            Text(
                tr("Preparando sua experiência", "Preparing your experience", "Preparando tu experiencia"),
                color = Color.White.copy(alpha = .72f * wordAlpha.value),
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
                    .alpha(wordAlpha.value)
            ) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(barProgress.value.coerceIn(0f, 1f))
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
